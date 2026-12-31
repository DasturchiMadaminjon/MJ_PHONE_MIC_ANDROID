package uz.mj.phonemic

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

class MainActivity : AppCompatActivity() {

    private lateinit var rgMode: RadioGroup
    private lateinit var rbWifi: RadioButton
    private lateinit var rbLocal: RadioButton
    private lateinit var layoutWifi: LinearLayout
    private lateinit var layoutBt: LinearLayout
    private lateinit var layoutLocal: LinearLayout
    private lateinit var sbGain: SeekBar
    private lateinit var tvGain: TextView
    private lateinit var etIp: EditText
    private lateinit var etPort: EditText
    private lateinit var spBtDevices: Spinner
    private lateinit var btnRefreshBt: Button
    private lateinit var etBtChannel: EditText
    private lateinit var spSampleRate: Spinner
    private lateinit var pbLevel: ProgressBar
    private lateinit var btnToggle: Button
    private lateinit var btnMute: Button
    private lateinit var tvStatus: TextView

    private val isStreaming = AtomicBoolean(false)
    private val isMuted = AtomicBoolean(false)
    @Volatile private var localGain = 1.0f
    private var workerThread: Thread? = null
    private var btDevices: List<BluetoothDevice> = emptyList()

    private val sampleRates = listOf(48000, 44100, 16000)
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        rgMode = findViewById(R.id.rgMode)
        rbWifi = findViewById(R.id.rbWifi)
        rbLocal = findViewById(R.id.rbLocal)
        layoutWifi = findViewById(R.id.layoutWifi)
        layoutBt = findViewById(R.id.layoutBt)
        layoutLocal = findViewById(R.id.layoutLocal)
        sbGain = findViewById(R.id.sbGain)
        tvGain = findViewById(R.id.tvGain)
        etIp = findViewById(R.id.etIp)
        etPort = findViewById(R.id.etPort)
        spBtDevices = findViewById(R.id.spBtDevices)
        btnRefreshBt = findViewById(R.id.btnRefreshBt)
        etBtChannel = findViewById(R.id.etBtChannel)
        spSampleRate = findViewById(R.id.spSampleRate)
        pbLevel = findViewById(R.id.pbLevel)
        btnToggle = findViewById(R.id.btnToggle)
        btnMute = findViewById(R.id.btnMute)
        tvStatus = findViewById(R.id.tvStatus)

        spSampleRate.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            sampleRates.map { "$it Hz" }
        )

        val prefs = getSharedPreferences("mj_mic", Context.MODE_PRIVATE)
        etIp.setText(prefs.getString("last_ip", "192.168.1.100"))
        etPort.setText(prefs.getString("last_port", "50005"))

        rgMode.setOnCheckedChangeListener { _, checkedId ->
            layoutWifi.visibility = if (checkedId == R.id.rbWifi) View.VISIBLE else View.GONE
            layoutBt.visibility = if (checkedId == R.id.rbBt) View.VISIBLE else View.GONE
            layoutLocal.visibility = if (checkedId == R.id.rbLocal) View.VISIBLE else View.GONE
            if (checkedId == R.id.rbBt) {
                loadPairedBluetoothDevices()
            }
        }

        sbGain.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val percent = progress + GAIN_MIN_PERCENT
                localGain = percent / 100f
                tvGain.text = "Kuchaytirish: $percent%"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        btnRefreshBt.setOnClickListener { loadPairedBluetoothDevices() }

        btnMute.setOnClickListener {
            val next = !isMuted.get()
            isMuted.set(next)
            btnMute.text = if (next) "Ovozni yoqish (Unmute)" else "Ovozni o'chirish (Mute)"
        }

        btnToggle.setOnClickListener {
            if (isStreaming.get()) {
                stopStreaming()
            } else {
                if (ensurePermissions()) {
                    startStreaming()
                }
            }
        }

        ensurePermissions()
    }

    private fun ensurePermissions(): Boolean {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        return if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
            false
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    private fun loadPairedBluetoothDevices() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 102)
            return
        }
        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter: BluetoothAdapter? = manager.adapter
        if (adapter == null || !adapter.isEnabled) {
            setStatus("Bluetooth o'chiq! Avval telefonda Bluetooth'ni yoqing.")
            return
        }
        btDevices = adapter.bondedDevices?.toList() ?: emptyList()
        val names = if (btDevices.isEmpty()) {
            listOf("Juftlangan qurilma topilmadi")
        } else {
            btDevices.map { "${it.name ?: "Noma'lum"} (${it.address})" }
        }
        spBtDevices.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
    }

    private fun startStreaming() {
        val sampleRate = sampleRates[spSampleRate.selectedItemPosition]
        val isWifi = rbWifi.isChecked

        if (rbLocal.isChecked) {
            if (!hasExternalOutput()) {
                setStatus("Karnay/quloqchin ulanmagan. Avval telefonda Bluetooth karnayni ulang (aks holda telefon karnayidan chiyillaydi).")
                return
            }
            isStreaming.set(true)
            btnToggle.text = "To'xtatish"
            workerThread = Thread { runLocalLoop(sampleRate) }.apply { start() }
        } else if (isWifi) {
            val ip = etIp.text.toString().trim()
            val port = etPort.text.toString().trim().toIntOrNull() ?: 50005
            getSharedPreferences("mj_mic", Context.MODE_PRIVATE).edit()
                .putString("last_ip", ip)
                .putString("last_port", port.toString())
                .apply()

            isStreaming.set(true)
            btnToggle.text = "To'xtatish"
            workerThread = Thread { runWifiLoop(ip, port, sampleRate) }.apply { start() }
        } else {
            if (btDevices.isEmpty()) {
                setStatus("Avval kompyuterni Bluetooth orqali juftlang.")
                return
            }
            val device = btDevices[spBtDevices.selectedItemPosition]
            val channel = etBtChannel.text.toString().trim().toIntOrNull() ?: 4
            isStreaming.set(true)
            btnToggle.text = "To'xtatish"
            workerThread = Thread { runBluetoothLoop(device, sampleRate, channel) }.apply { start() }
        }
    }

    private fun stopStreaming() {
        isStreaming.set(false)
        workerThread?.interrupt()
        workerThread = null
        runOnUiThread {
            btnToggle.text = "Ulanish va uzatish"
            pbLevel.progress = 0
            setStatus("To'xtatildi.")
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(sampleRate: Int): Pair<AudioRecord, Int> {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val chunkBytes = (sampleRate / 100) * 2 * 2 // ~20ms
        val bufSize = maxOf(minBuf * 2, chunkBytes * 2)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufSize
        )
        if (NoiseSuppressor.isAvailable()) {
            NoiseSuppressor.create(recorder.audioSessionId)?.enabled = true
        }
        return recorder to chunkBytes
    }

    private fun updateMeterFromPcm(bytes: ByteArray, length: Int) {
        var sumSq = 0.0
        val sampleCount = length / 2
        if (sampleCount <= 0) return
        var i = 0
        while (i + 1 < length) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort() / 32768.0
            sumSq += sample * sample
            i += 2
        }
        val rms = sqrt(sumSq / sampleCount)
        val pct = (rms * 350.0).toInt().coerceIn(0, 100)
        runOnUiThread { pbLevel.progress = pct }
    }

    private fun runWifiLoop(ip: String, port: Int, sampleRate: Int) {
        var recorder: AudioRecord? = null
        var socket: DatagramSocket? = null
        try {
            val address = InetAddress.getByName(ip)
            socket = DatagramSocket()
            val (rec, chunkBytes) = createAudioRecord(sampleRate)
            recorder = rec
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                setStatus("Mikrofonni ishga tushirib bo'lmadi.")
                stopStreaming()
                return
            }

            val buffer = ByteArray(chunkBytes)
            rec.startRecording()
            setStatus("Wi-Fi orqali uzatilmoqda → $ip:$port")

            while (isStreaming.get() && !Thread.currentThread().isInterrupted) {
                val read = rec.read(buffer, 0, buffer.size)
                if (read > 0 && !isMuted.get()) {
                    val packet = DatagramPacket(buffer, read, address, port)
                    socket.send(packet)
                    updateMeterFromPcm(buffer, read)
                } else if (isMuted.get()) {
                    runOnUiThread { pbLevel.progress = 0 }
                }
            }
        } catch (e: Exception) {
            setStatus("Wi-Fi xatosi: ${e.message}")
        } finally {
            try { recorder?.stop() } catch (_: Exception) {}
            try { recorder?.release() } catch (_: Exception) {}
            try { socket?.close() } catch (_: Exception) {}
            runOnUiThread {
                if (isStreaming.get()) {
                    isStreaming.set(false)
                    btnToggle.text = "Ulanish va uzatish"
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun runBluetoothLoop(device: BluetoothDevice, sampleRate: Int, channel: Int) {
        var recorder: AudioRecord? = null
        var btSocket: BluetoothSocket? = null
        var out: OutputStream? = null
        try {
            setStatus("Bluetooth ulanmoqda (kanal $channel): ${device.name}...")
            val connectedSocket: BluetoothSocket = try {
                // Direct RFCOMM channel connection (Windows Python socket has no SDP record)
                val method = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                (method.invoke(device, channel) as BluetoothSocket).also { it.connect() }
            } catch (_: Exception) {
                device.createRfcommSocketToServiceRecord(sppUuid).also { it.connect() }
            }
            btSocket = connectedSocket
            val stream: OutputStream = connectedSocket.outputStream
            out = stream

            val (rec, chunkBytes) = createAudioRecord(sampleRate)
            recorder = rec
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                setStatus("Mikrofonni ishga tushirib bo'lmadi.")
                stopStreaming()
                return
            }

            val buffer = ByteArray(chunkBytes)
            rec.startRecording()
            setStatus("Bluetooth orqali uzatilmoqda → ${device.name}")

            while (isStreaming.get() && !Thread.currentThread().isInterrupted) {
                val read = rec.read(buffer, 0, buffer.size)
                if (read > 0 && !isMuted.get()) {
                    stream.write(buffer, 0, read)
                    updateMeterFromPcm(buffer, read)
                } else if (isMuted.get()) {
                    runOnUiThread { pbLevel.progress = 0 }
                }
            }
        } catch (e: Exception) {
            setStatus("Bluetooth xatosi: ${e.message}")
        } finally {
            try { recorder?.stop() } catch (_: Exception) {}
            try { recorder?.release() } catch (_: Exception) {}
            try { out?.close() } catch (_: Exception) {}
            try { btSocket?.close() } catch (_: Exception) {}
            runOnUiThread {
                if (isStreaming.get()) {
                    isStreaming.set(false)
                    btnToggle.text = "Ulanish va uzatish"
                }
            }
        }
    }

    /** Telefonning tashqi chiqishi (Bluetooth karnay, quloqchin, USB) ulanganmi. */
    private fun hasExternalOutput(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isExternalOutput(it.type) }
    }

    private fun isExternalOutput(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE -> true
        else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
    }

    private fun updateMeterFromShorts(samples: ShortArray, count: Int) {
        if (count <= 0) return
        var sumSq = 0.0
        for (i in 0 until count) {
            val v = samples[i] / 32768.0
            sumSq += v * v
        }
        val pct = (sqrt(sumSq / count) * 350.0).toInt().coerceIn(0, 100)
        runOnUiThread { pbLevel.progress = pct }
    }

    /** Mikrofon -> telefonning o'z audio chiqishi (Bluetooth karnay), kompyutersiz. */
    private fun runLocalLoop(sampleRate: Int) {
        var recorder: AudioRecord? = null
        var track: AudioTrack? = null
        try {
            val (rec, chunkBytes) = createAudioRecord(sampleRate)
            recorder = rec
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                setStatus("Mikrofonni ishga tushirib bo'lmadi.")
                stopStreaming()
                return
            }

            val minTrackBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val builder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(maxOf(minTrackBuf, chunkBytes * 2))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }
            val out = builder.build()
            track = out
            if (out.state != AudioTrack.STATE_INITIALIZED) {
                setStatus("Audio chiqishini ishga tushirib bo'lmadi.")
                stopStreaming()
                return
            }

            val samples = ShortArray(chunkBytes / 2)
            rec.startRecording()
            out.play()
            setStatus("Mikrofon → telefon karnayi/Bluetooth. Telefonni karnaydan uzoqroq tuting.")

            var routeCheck = 0
            while (isStreaming.get() && !Thread.currentThread().isInterrupted) {
                val read = rec.read(samples, 0, samples.size)
                if (read <= 0) continue

                if (isMuted.get()) {
                    runOnUiThread { pbLevel.progress = 0 }
                    continue
                }

                val gain = localGain
                for (i in 0 until read) {
                    samples[i] = (samples[i] * gain).toInt().coerceIn(-32768, 32767).toShort()
                }
                out.write(samples, 0, read)
                updateMeterFromShorts(samples, read)

                // Karnay uzilib qolsa, ovoz telefon karnayiga o'tib chiyillamasligi uchun to'xtatamiz.
                if (++routeCheck >= ROUTE_CHECK_EVERY) {
                    routeCheck = 0
                    if (!hasExternalOutput()) {
                        setStatus("Karnay/quloqchin uzildi. Uzatish to'xtatildi.")
                        stopStreaming()
                        return
                    }
                }
            }
        } catch (e: Exception) {
            setStatus("Karnay rejimi xatosi: ${e.message}")
        } finally {
            try { recorder?.stop() } catch (_: Exception) {}
            try { recorder?.release() } catch (_: Exception) {}
            try { track?.stop() } catch (_: Exception) {}
            try { track?.release() } catch (_: Exception) {}
            runOnUiThread {
                if (isStreaming.get()) {
                    isStreaming.set(false)
                    btnToggle.text = "Ulanish va uzatish"
                }
            }
        }
    }

    private fun setStatus(msg: String) {
        runOnUiThread { tvStatus.text = "Holat: $msg" }
    }

    override fun onDestroy() {
        stopStreaming()
        super.onDestroy()
    }

    private companion object {
        const val GAIN_MIN_PERCENT = 50
        const val ROUTE_CHECK_EVERY = 50 // ~1 soniya (20 ms bo'laklar)
    }
}
