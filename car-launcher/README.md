# شاشة السيارة

An Arabic home screen for a car head unit running Android 8 or newer, in the visual style of the التلفاز app. Designed for 1280×720 landscape on a slow 32-bit chip (Allwinner A133, really Android 10).

- **الرئيسية:** clock, audio controls, six prayer times and eight large buttons. Hold a button to choose another app for it.
- **الصلاة:** prayer times, worked out on the unit without internet. Al-Ahsa is the default; pick another city or use GPS. Umm al-Qura in Saudi Arabia, the Survey Authority method in Egypt, Muslim World League elsewhere. Each time can be corrected by the minute.
- **الإذاعة:** Quran radio from Cairo. Needs internet. It can start by itself once per trip, and the stream link can be changed on the page.
Six more Egyptian stations play from the broadcaster's own pages, which run behind the launcher.
- **التطبيقات:** every installed app. Hold one for its details or to uninstall it.
- **المظهر:** five colours, three shapes, day and night, and a wallpaper for each tab: nine photos of Makkah, Madinah and Cairo (`WALLPAPERS.md`) or your own.

## Build

Open this folder in Android Studio, or with the Android SDK installed:

```
gradle testCarDebugUnitTest testPhoneDebugUnitTest   # tests; screenshots go to app/build/shots
gradle assembleCarRelease assemblePhoneRelease assembleRadioRelease     # needs keystore.properties
gradle assembleDebug       # works without a key
```

`keystore.properties` holds `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. It and the key stay out of git. Updates install over the old version only when signed with the same key.

The Cairo font is under the SIL Open Font License (`CAIRO_LICENSE.txt`). The radio uses AndroidX Media3 (Apache 2.0). Prayer times use [Adhan](https://github.com/batoulapps/adhan-java) (MIT).
