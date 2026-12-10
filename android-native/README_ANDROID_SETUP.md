# Doom Android Native Setup Guide (Windows PC + Android Studio)

This workspace compiles the **Doom** offline gallery, player, document/code viewer, and file manager bundle (`dist/`).

## 1. Sync Web Build & Native Files
Run in PowerShell inside your project folder:

```powershell
npm run build
npx cap sync android
Copy-Item ".\android-native\AndroidManifest.xml" ".\android\app\src\main\AndroidManifest.xml" -Force
Copy-Item ".\android-native\java\com\doom\media\*.kt" ".\android\app\src\main\java\com\doom\media\" -Force
Copy-Item ".\android-native\res\*" ".\android\app\src\main\res\" -Recurse -Force
```

## 2. Remove Slow Splash Delay (`capacitor.config.json`)
Make sure `"plugins": { "SplashScreen": { "launchShowDuration": 0 } }` is set in `capacitor.config.json` so tapping the Captain America shield icon lands straight on the Home Page with zero movie-style title card delay.

## 3. Update App Name in `strings.xml`
In `android/app/src/main/res/values/strings.xml`, set:

```xml
<string name="app_name">Doom</string>
<string name="title_activity_main">Doom</string>
```

## 4. Build Debug / Release APK in Android Studio
1. Click **File → Sync Project with Gradle Files**
2. Click **Build → Build Bundle(s) / APK(s) → Build APK(s)**
3. Install `app-debug.apk` on your device.
