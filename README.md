# MJ Phone Mic (Android)

Telefon mikrofonini kompyuterga (Wi-Fi yoki Bluetooth orqali) yoki Bluetooth karnayga uzatuvchi ilova.

Kompyuter dasturi: [MJ_PHONE_MIC_WINDOWS](https://github.com/DasturchiMadaminjon/MJ_PHONE_MIC_WINDOWS)

## Rejimlar
- **Wi-Fi (UDP):** kompyuter IP manziliga ovoz yuboradi (port `50005`)
- **Bluetooth (SPP):** juftlangan kompyuterga RFCOMM kanal orqali yuboradi
- **Karnay:** mikrofonni telefon bilan ulangan Bluetooth karnayga chiqaradi (kompyutersiz). Telefon karnaydan uzoqroq tutilmasa, chiyillashi mumkin. Bu rejim hali keng sinovdan o'tmagan.

Ovoz formati: 16-bit PCM, mono. Chastota (48000, 44100 yoki 16000 Hz) kompyuter dasturidagi bilan bir xil bo'lishi kerak.

## Talablar
- Android 6.0 (API 23) yoki yangiroq
- Android Studio, JDK 17

## APK yig'ish
1. Loyihani Android Studio'da oching (`android_app` papkasi).
2. Gradle sync tugashini kuting.
3. **Build → Build APK(s)**. Fayl `app/build/outputs/apk/debug/app-debug.apk` da bo'ladi.
4. APK ni telefonga o'rnating (yoki USB orqali **Run** bosing).

## Ruxsatlar
Mikrofon (`RECORD_AUDIO`), Bluetooth (`BLUETOOTH_CONNECT`, Android 12+), tarmoq (`INTERNET`).

## Foydalanish
1. Rejimni tanlang, chastotani belgilang.
2. Wi-Fi uchun kompyuter IP manzili va portni kiriting. Bluetooth uchun juftlangan kompyuterni va kompyuter dasturidagi RFCOMM kanal raqamini tanlang.
3. **Ulanish va uzatish** ni bosing.

## Litsenziya
Muallif: DasturchiMadaminjon
