# MorphPlayerMobile

Phone and tablet version of desktop MorphPlayer (github.com/DaanishSuhood/MorphPlayer, C#/WPF), built from
MorphPlayerTV's code (github.com/DaanishSuhood/MorphPlayerTV). Kotlin, Jetpack Compose with Material 3, LibVLC for
Android (`org.videolan.android:libvlc-all` 3.x). Single module `:app`, package `io.github.daanishsuhood.morphplayer`.

## Build

- JDK: Android Studio's bundled one. In Git Bash: `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`.
- `./gradlew assembleDebug testDebugUnitTest` (debug adds x86_64 for the emulator); `.\publish.ps1` for a signed
  release. Run gradle from Git Bash: publish.ps1's output redirection trips PowerShell 5.1.
- compileSdk 37 (current AndroidX needs it), targetSdk 36, minSdk 26 (notification channels, audio focus requests).
- AGP 9 has built-in Kotlin: don't add the `org.jetbrains.kotlin.android` plugin, only `kotlin.plugin.compose`.
- Release builds keep `-dontoptimize` in `proguard-rules.pro`: R8's optimiser breaks LibVLC's event callbacks
  (no time/length/picture, though audio plays). Test release builds, not just debug, before publishing.
- Emulator: AVD for a phone (4 GB RAM), run headless with `-gpu swiftshader_indirect` (host GPU gives black
  screencaps). It is too slow for much: ANR dialogs and LibVLC "late video" drops there are the emulator's, and
  hardware decoding stalls video there though it works on a real phone. Check playback on a phone.

## Decisions to keep

- **MIT licence: no GPL dependencies.** That is why there is no YouTube/yt-dlp/NewPipeExtractor support.
  `THIRD-PARTY-NOTICES.md` (with the full LGPL and Apache texts) and `LICENSE` stay at the repo root; the
  `copyLicences` task in `app/build.gradle.kts` copies them into the APK's assets, and Settings → Open-source
  licences (`LicencesScreen`, parsed by `data/Notices.kt`) shows them. Releases still attach the notices for the
  download page. Keep them and the About line in Settings in step with the dependencies. `Notices` only handles the
  Markdown those files use: check the screen after changing their layout.
- Separate repo from desktop MorphPlayer and MorphPlayerTV: each updater reads "latest release" of its own repo.
- Sideloaded only (no Play Store). Self-update downloads the release APK and refuses it unless the release's
  `SHA256SUMS.txt` lists its hash. All releases must use the same signing key (`keystore.properties`, git-ignored).
- Behaviour mirrors desktop MorphPlayer and MorphPlayerTV where it applies: resume rules (≥3 min long, not within
  30 s of either end), shuffle rounds, "previous" restarts after 3 s, speed list, stereo modes, `SubtitleFinder`
  rules, themes and accents. Port changes across when one side changes.
- LibVLC starts with VLC for Android's audio options (`--audio-resampler=soxr`, `--audiotrack-session-id`, and
  `--stereo-mode` only when one is chosen). Without them, voices in videos sounded thin and crackly on an Exynos 1380
  phone (LibVLC resamples continuously to keep sound in sync). MorphPlayerTV keeps its own options on purpose: it
  doesn't have the problem on the TV box, so this is not ported there.
- Stereo mode is a LibVLC start-up option (`--stereo-mode`) because the Android bindings have no `setChannel`;
  changing it rebuilds LibVLC and the player.
- The app places the video, not LibVLC's `VLCVideoLayout`/VideoHelper: `PlayerController` attaches `VideoView`'s
  surfaces through `IVLCVout.attachViews(listener)`, and `PlayerScreen`'s `VideoArea` sizes the view from
  `PlayerUi.videoAspect` (the file's video track first, the video output second) for Fit, Fill and Stretch.
  VideoHelper zoomed films on Amlogic decoders (vlc-android issue 2423). Logcat tag `MorphPlayer`.
- `PlayerController` lives in `MorphApp`, not the activity: playback outlives the screen. `MainActivity.onStop` →
  `onUiHidden()` pauses a video (unless "Play videos' sound in the background") and lets go of the surface; music
  plays on. `startItem` waits for the player screen's surface only for a video while the app is visible
  (`waitingForScreen` makes `AppRoot` open the player). Leaving the player stops a video but keeps music (mini player).
- `PlaybackService` (foreground, `mediaPlayback`) holds the platform `MediaSession` and the `MediaStyle`
  notification. Foreground only while playing; paused, the notification is detached and swiping it away stops
  playback if the app isn't visible. Notification and picture-in-picture buttons go through `PlayerActionReceiver`.
  Audio focus and "becoming noisy" (headphones out) are handled in `PlayerController`.
- Picture-in-picture: `MainActivity.updatePip` keeps the params (video shape, buttons, Android 12 auto-enter) in step;
  before Android 12, `onUserLeaveHint` enters it. Turning and PiP never recreate the activity (`configChanges`).
- Themes and accents mirror desktop `Themes.cs` (same ids, colours, accent list, 3:1 `readable` rule), including
  "Match phone" (`system`, like desktop's Match Windows) and "Phone accent" (Android 12 `system_accent1_500`).
  Screens read colours through `LocalPalette` (`Accent`, `Fg`, …); the player uses `OverVideoTheme`, always light on
  dark. Give `RadioButton`/`Switch`/`Slider` explicit colours (`MorphRadio`, `MorphSwitch`, `morphSliderColors`).
- Storage: media permissions show only video/audio; subtitle files need `MANAGE_EXTERNAL_STORAGE` (All files
  access). The home screen's folders come from MediaStore (`Storage.mediaFolders`); pull-to-refresh first runs
  `Storage.updateMediaIndex`, which walks the drives and hands MediaStore only the files it's missing or still lists
  after deletion (a whole-volume rescan would be slow). The browser lists with `File.listFiles`, again on resume. "Open with" content:// links are
  turned back into files where possible (`Storage.fileFor`) so subtitles and resume work.

## Style

Comments and user-facing text are plain and explain why. Strings are inline (one language). Keep the README's
tables in step with behaviour.
