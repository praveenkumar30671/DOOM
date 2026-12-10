# DOOM — Native Android Project (`com.doom.media`)

Complete native **Kotlin + Jetpack Compose + Room + Media3 ExoPlayer + Android Keystore** rebuild targeting **OPPO A96 (Android 13 / ColorOS 13)**. Strictly offline (zero `INTERNET` permission).

## Building the APK on Windows with Android Studio

1. **Copy/Pull `/doom-android/`** to your local Windows workspace (e.g., `C:\Users\PRAVEENKUMAR\OneDrive\Pictures\doom-android` or any short ASCII path without spaces like `C:\dev\doom-android`).
2. **Open Android Studio (Ladybug / Koala or newer)**:
   - Click **File -> Open** and select the `doom-android` folder (the folder containing `settings.gradle.kts`).
   - Wait for **Gradle Sync** to download dependencies (Gradle `8.9`, AGP `8.6.1`, Kotlin `2.0.21`, SDK `35`).
3. **Install & Run Debug APK directly on OPPO A96**:
   - Enable **Developer Options -> USB Debugging** on OPPO A96 and plug in USB.
   - Select your OPPO A96 device in Android Studio and click **Run ▶** (or from PowerShell inside `doom-android`):
     ```powershell
     .\gradlew.bat assembleDebug
     adb install -r app\build\outputs\apk\debug\app-debug.apk
     ```
4. **Build Signed Release APK (R8 shrunk for fast launch & compact size)**:
   - In Android Studio: **Build -> Generate Signed Bundle / APK -> APK -> Next**
   - Create or choose your `.jks` keystore, select **release**, check **V1 + V2 APK signatures**, and finish.
   - Output APK appears under `app\build\outputs\apk\release\app-release.apk`.

See `ARCHITECTURE_AND_TESTS.md` for module layout, OPPO A96 ColorOS 13 battery/lock-screen configuration, and acceptance test steps.
