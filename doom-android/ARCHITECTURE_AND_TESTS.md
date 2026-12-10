# PROJECT DOOM — Native Android Architecture, Engineering & Verification Guide

**Package:** `com.doom.media`  
**Target Device:** OPPO A96 · Android 13 (API 33) · ColorOS 13 · Snapdragon 680  
**Permissions Posture:** Strictly Offline (**NO** `android.permission.INTERNET` anywhere in `AndroidManifest.xml`)

---

## 1. Architectural Mistakes Fixed From the Old WebView/Capacitor APK

| Legacy Defect (Old ~8–22 MB APK) | Native Rebuild Solution (`doom-android/`) |
| :--- | :--- |
| Web/DOM file reader + `<video>` / `<audio>` tags inside WebView | Native `MediaStore` + `DocumentFile` (SAF) + **Single-Engine Media3 `ExoPlayer` + `PlayerView`** inside `DoomPlaybackService` |
| Dual competing playback states (Web `<audio>` vs Android MediaSession) causing frozen lock-screen icons & stale artwork | One authoritative `ExoPlayer` instance inside `DoomPlaybackService` synchronized via `PlaybackCoordinator` + real JPEG cover art bytes in `MediaMetadata` |
| Missing/broken Lock-Screen card on Android 13 / ColorOS 13 | Explicit `NotificationChannel("doom_media_playback", IMPORTANCE_LOW, VISIBILITY_PUBLIC)`, `POST_NOTIFICATIONS` permission flow, `foregroundServiceType="mediaPlayback"`, and ColorOS battery/auto-launch settings helpers |
| Slow cold storage scans blocking the main thread with missing/broken file opens | Instant Light/White startup from **Room WAL database** while `MediaDiscoveryRepository.scanDeviceIncremental` runs concurrently across Collections on `Dispatchers.IO` |
| Unbounded thumbnail decoding causing OOM / stalled covers | `ThumbnailEngine` using bounded `Semaphore(6)`, `LruCache` (1/8 VM heap), disk JPEG cache (`doom_thumbs`), and downsampled `BitmapFactory` / `MediaStore.loadThumbnail` / `MediaMetadataRetriever` / `PdfRenderer` |
| Unprotected or broken document scrolling vs switching files | Dedicated internal scroll containers paired with an independent right-edge slider featuring **BOTH Up Arrow (previous file) and Down Arrow (next file)** |
| No real file encryption in Vault | **Android Keystore AES-256-GCM** encrypted blobs inside `noBackupFilesDir/doom_vault`, PBKDF2-HMAC-SHA256 (100k iterations) 6-digit PIN + rate limiting, ephemeral preview cache wiped immediately on backgrounding |

---

## 2. Module Map (`/doom-android/app/src/main/java/com/doom/media/`)

- `DoomApplication.kt` — App-wide dependency container, `WorkManager` daily 30-day Trash expiry scheduler, cold-start Private Safe lock enforcement.
- `MainActivity.kt` — Edge-to-edge Compose host, granular Android 13/14 permissions, `IntentSender` MediaStore Trash/Delete consent, `OpenDocumentTree` SAF picker, Picture-in-Picture (`onUserLeaveHint`), external `ACTION_VIEW` URI handler, predictive `BackHandler` + `onStop` lifecycle coordination.
- `model/`
  - `MediaModels.kt` — Immutable models (`MediaRecord`, `FolderSummary`, `OrganizedFolders`, `StorageVolumeInfo`, `DirectoryEntry`, `FileOperationProgress`, `AppSettings`).
  - `NaturalSort.kt` — Numeric natural comparator (`1_arun < 1.3_sanjay < 2.0_ganesh < 10_dinesh`), Primary/Local grouping, byte/duration/trash-day formatters.
- `data/db/`
  - `DoomEntities.kt`, `DoomDao.kt`, `DoomDatabase.kt` — WAL-mode Room SQLite cache storing scanned media metadata, playback resume timestamps (`Continue Watching`), favorites, playlists, timestamps/bookmarks, and settings preferences.
- `data/storage/`
  - `MediaDiscoveryRepository.kt` — Concurrent `MediaStore` + `SAF` indexer, live `ContentObserver` auto-refresh, real `StorageManager` volume probes (Internal, SD, OTG), real directory listing.
  - `ThumbnailEngine.kt` — 6-permit `Dispatchers.IO` semaphore, JVM `LruCache` + disk cache for Images, Videos, Audio embedded album art, and PDF page 0 renders.
  - `FileOperationsManager.kt` — Real Copy, Move, Rename, Create Folder, `FileProvider` Share, `WallpaperManager` set, Android `createTrashRequest` / `createDeleteRequest` `IntentSender` builders, and 30-day Trash purging.
  - `TrashExpiryWorker.kt` & `DoomPreferencesRepository.kt` — Background Trash cleanup worker & Settings/Playlist persistence.
- `document/DocumentParser.kt` — Native offline `PdfRenderer`, pure-Kotlin FlateDecode/uncompressed PDF text stream search, DOCX `word/document.xml` pull parser, `.ipynb` Jupyter Notebook parser, CSV/TSV spreadsheet parser, and syntax tokenizer.
- `security/VaultManager.kt` — Android Keystore AES-256-GCM encryption + PBKDF2 6-digit PIN + 5-attempt 30s lockout + ephemeral cache shredder.
- `playback/`
  - `DoomPlaybackService.kt` — `MediaSessionService` with single `ExoPlayer`, `AudioAttributes` focus handling, `setHandleAudioBecomingNoisy(true)`, and `VISIBILITY_PUBLIC` foreground notification.
  - `PlaybackCoordinator.kt` — Single authoritative queue/metadata/artwork/Android `Equalizer`/Sleep Timer/Continue-Watching controller.
- `ui/`
  - `DoomViewModel.kt`, `theme/DoomTheme.kt` (Light/White default), `components/` (`TopBarAndOverlays.kt`, `ThumbnailImage.kt`, `DialogsAndSheets.kt`), `screens/` (`HomeScreen.kt`, `FolderDetailScreen.kt`, `ViewerHostScreen.kt`, `ImageViewerContent.kt`, `VideoPlayerContent.kt`, `AudioPlayerContent.kt`, `DocumentCodeViewerContent.kt`, `VaultAndTrashScreens.kt`, `SearchAndSettingsScreens.kt`).

---

## 3. Media3 Single-Engine State Machine

```
[Grid / List / Search / Continue / External Intent]
                      │
                      ▼
        PlaybackCoordinator.playItem(item, queue)
                      │  (binds DoomPlaybackService once)
                      ▼
      ┌────────────────────────────────────────┐
      │   DoomPlaybackService.exoPlayer        │◄── Android AudioFocus / BT / Headset
      │   + MediaSession (VISIBILITY_PUBLIC)   │───► Lock-Screen Card + System Notification
      └──────┬─────────────────────┬───────────┘
             │                     │
             ▼                     ▼
     Video PlayerView      AudioPlayerContent
     (or MiniPlayer)       + 5-Band Equalizer
```

---

## 4. ColorOS 13 / OPPO A96 Physical Verification & Build Status

### Environment Disclosure
Because this build workspace runs in a Linux Node.js container without Android SDK, JDK, Gradle, or ADB installed, **compilation of `/doom-android/` and on-device OPPO A96 testing have NOT been executed inside this container**. All Kotlin, XML, Compose, Room, Media3, and Security sources are implemented in full ready for Gradle compilation on your Windows machine.

### Physical OPPO A96 ColorOS 13 Checklist (Execute After Building APK)
1. Open **DOOM Settings -> Allow Unrestricted Battery** (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) so ColorOS 13 does not suspend `DoomPlaybackService` when the screen locks during background audio or video-to-audio playback.
2. Open **DOOM Settings -> ColorOS Auto-Launch** and allow background activity if ColorOS aggressively kills foreground media services under memory pressure.
3. Grant **Notifications**, **Photos & Videos**, and **Music & Audio** when prompted on first launch.
4. For removable **SD Card / USB OTG** drives or non-media root folders in **File Manager**, tap **Pick SD/SAF** or optionally grant **All-Files Access**.
5. Known platform constraints on Android 13 without external native C++ libraries:
   - Scanned image-only PDFs (without embedded text streams) render crisply via `PdfRenderer` but cannot return text hits in offline PDF text search.
   - Legacy binary `.doc` files (Word 97–2003) are not OOXML ZIP containers; modern `.docx` files parse cleanly via `word/document.xml`.
   - `MediaStore.createTrashRequest` / `createDeleteRequest` requires one OS confirmation dialog for non-app-owned media under Android 13 scoped storage.
