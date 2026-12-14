# MorphPlayerMobile

**MorphPlayerMobile** is the phone and tablet version of [MorphPlayer](https://github.com/DaanishSuhood/MorphPlayer)
(and sibling of [MorphPlayerTV](https://github.com/DaanishSuhood/MorphPlayerTV)): a media player for Android built on
[LibVLC](https://www.videolan.org/vlc/libvlc.html), the playback engine behind VLC.

Because LibVLC does the decoding, it plays practically anything VLC plays: MKV, MP4, AVI, WebM, FLAC, MP3, Opus,
HLS and RTSP streams and more, using the phone's video chip for 4K and HEVC. Around that engine it puts a touch
interface with swipe gestures, music that plays on in the background, picture-in-picture, and the same themes,
accent colours, subtitle matching and resume rules as the desktop and TV versions.

Last updated: 23 November 2026

---

## Install

MorphPlayerMobile isn't on the Play Store; it's installed from its APK.

1. On the phone, open the [latest release](https://github.com/DaanishSuhood/MorphPlayerMobile/releases/latest) and
   download `MorphPlayerMobile-<version>.apk`.
2. Open the download, and allow your browser to install apps when Android asks.
3. Open **MorphPlayer** from your apps.

It runs on Android 8.0 and later, 32-bit and 64-bit ARM. Later versions install from inside the app:
**Settings → Update to MorphPlayer x.y.z**.

---

## Finding your videos and music

| On the home screen | What it is |
| --- | --- |
| **Continue watching** | Files you stopped part-way through, with how far you got |
| **Folders with videos and music** | Every folder that has any (Camera, Download, WhatsApp, Movies…), newest first |
| **Storage** | The phone's storage, a memory card or a USB drive, to browse folder by folder |
| **Streams** | Open a stream address, and the ones you opened before |

**Pull down** on the home screen or in a folder to look again. On the home screen this also finds files Android
hasn't noticed yet (it can be minutes behind, or wait for a restart) and drops ones deleted elsewhere. A folder you
have open looks again by itself when you come back to MorphPlayer.

Pick a file and its folder becomes the playlist. Files from other apps work too: **Open with → MorphPlayer** from a
file manager, or **Share → MorphPlayer** for a video, a song, or a message with a stream link in it.

### Subtitle files

With only the media permission, Android shows MorphPlayer videos and music but hides every other file, **subtitle
files among them**. Tap **Allow** on the home screen (or **Settings → Storage access**) to give it **All files
access**, and `.srt` and other subtitle files beside your videos are found automatically, matched as desktop
MorphPlayer matches them:

| Subtitle file | Found for |
| --- | --- |
| `Movie.srt`, `Movie.en.srt`, `Movie.eng.forced.srt` | `Movie.mkv`: the same name, or the same name with more after it |
| `The.Movie.2020.WEB-DL.en.srt` | `The.Movie.2020.1080p.BluRay.x264-GRP.mkv`: the same title and year, from another release |
| `Show Name - 1x02.srt` | `Show.Name.S01E02.720p.mkv`: the same title, season and episode |
| `Subs/Movie/2_English.srt` | `Movie.mkv`, in a `Subs` folder named after it |
| `Subs/2_English.srt` | the video beside the `Subs` folder, when it's the only video there |

Each is named by its language in the **Subtitles** menu, and one is turned on straight away: full subtitles before
forced-only ones, then the phone's language. Any other subtitle file can be added from **Subtitles → Add a subtitle
file…**, without All files access.

---

## The player

### Touch

| Gesture | Action |
| --- | --- |
| **Tap** | Show or hide the controls |
| **Double-tap** left or right | Back or ahead 10 s |
| **Double-tap** the middle | Pause or play |
| **Swipe up or down**, left side | Brightness (for the player only) |
| **Swipe up or down**, right side | Volume |
| **Swipe left or right** | Seek: the whole width is 2 minutes, shown as you go |
| **Pinch** out or in | Fill the screen (cropping the edges) or fit the whole picture |

### Controls

The top bar has **Back**, the title, **picture-in-picture**, **audio track** (when there's a choice), **subtitles**
and **options**. In the middle are **previous / play / next**; **Previous** restarts the file if it's more than
3 seconds in, as in VLC. At the bottom are the seek bar, **lock** (touches are ignored until you tap the unlock
button that appears), **zoom** (Fit, Fill, Stretch) and **playlist**.

**Options** has playback speed (0.25× to 4×, pitch kept), shuffle, repeat (off, all, one), zoom, turning the
screen, stereo mode and audio passthrough.

### Turning the screen

By default the player turns to suit the video: films play sideways and upright phone videos upright, whichever
way you hold the phone. **Settings → Turning the screen → Turn with the phone** leaves it to the phone instead.

### Music and the background

Music keeps playing when you leave the player, switch apps or turn the screen off, with a media notification,
lock-screen controls, and headset and Bluetooth buttons. A mini player sits under the other screens; tap it for
the player. Its cover comes from the file, or a `cover.jpg` / `folder.jpg` beside it (Android shows MorphPlayer
those only with All files access).

A video pauses when you leave the app, unless **picture-in-picture** shrinks it into a small window (on by default),
or **Settings → Play videos' sound in the background** keeps its sound going. Playback pauses for a phone call and
when headphones are unplugged, and other apps' sound pauses MorphPlayer, as Android expects.

### Resume

Files longer than 3 minutes start where you left them, and **Start over** is offered for a few seconds. Positions
near either end aren't kept.

---

## Streams

**Open a stream** plays an address: an HLS (`.m3u8`) stream, an M3U or PLS playlist, a video or audio file on a web
server, or an `rtsp://` camera. M3U and PLS playlists open as playlists, so next and previous work. Streams you open
are listed for next time; hold one to remove it.

---

## Settings

| Setting | What it does |
| --- | --- |
| **Storage access** | Shows what MorphPlayer can see, and opens the screen for All files access |
| **Play videos' sound in the background** | Leaving the app keeps a video's sound playing, like music. Off by default |
| **Picture-in-picture** | Leaving the app while a video plays shrinks it into a small window. On by default |
| **Turning the screen** | Match the video (the default), or turn with the phone |
| **Hardware decoding** | On by default. Turn off only for a file that shows a green or broken picture |
| **Stereo mode** | Original, Stereo, Mono, Left or Right only, Reverse stereo, Headphones (a binaural mix of 5.1 and 7.1) |
| **Audio passthrough** | Sends Dolby and DTS sound untouched to an HDMI or USB-C adapter, for a soundbar or AV receiver |
| **Theme** | **Match phone**, **Dark** (the default), **Black**, **Midnight**, **Forest**, **Plum** or **Light**, as in desktop MorphPlayer. The player stays light on dark over the video in every theme |
| **Accent colour** | **Phone accent** (Android 12 and later), **Orange** (the default), **Red**, **Pink**, **Purple**, **Blue**, **Teal**, **Green** or **Gold**, or any colour by hex code. One that would be hard to see is lightened or darkened just enough to stand out |
| **Check for updates automatically** | Once a day, asks GitHub for a newer release |
| **Open-source licences** | MorphPlayer's MIT licence, and the licences of LibVLC and the other libraries it uses |

---

## Building from source

| Needed | How to get it |
| --- | --- |
| Android Studio (includes the JDK) | `winget install --id Google.AndroidStudio -e` |
| Android SDK platform 37 | Android Studio's SDK Manager |

Open the folder in Android Studio and run, or from a terminal with `JAVA_HOME` set to Android Studio's `jbr`:

```
gradlew assembleDebug testDebugUnitTest
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

The debug build also includes x86_64, for the emulator.

### Release signing

Every release must be signed with the same key, or installed copies refuse to update. Make the key once and keep
it, with its passwords, somewhere safe outside the repository:

```
keytool -genkeypair -v -keystore C:\path\to\morphplayermobile-release.jks -alias morphplayermobile -keyalg RSA -keysize 4096 -validity 36500
```

Then create `keystore.properties` in the repository root (it's git-ignored):

```
storeFile=C:/path/to/morphplayermobile-release.jks
storePassword=…
keyAlias=morphplayermobile
keyPassword=…
```

`.\publish.ps1` then builds `artifacts\MorphPlayerMobile-<version>.apk` and `artifacts\SHA256SUMS.txt`. Raise
`versionCode` and `versionName` in `app/build.gradle.kts` first, and publish both files on a release tagged
`v<version>`: the in-app updater needs both.

---

## How it works

| File | Purpose |
| --- | --- |
| `MainActivity.kt` | The screens and the Back stack; "Open with" and "Share"; picture-in-picture |
| `player/PlayerController.kt` | The LibVLC player: playlist, shuffle, repeat, resume, tracks, subtitle files, audio settings, audio focus, background playback |
| `player/PlaybackService.kt` | Keeps playing in the background; the media session and notification |
| `player/PlayerActionReceiver.kt` | The notification's and picture-in-picture window's buttons |
| `ui/PlayerScreen.kt` | Video, gestures, controls, options sheets, turning the screen |
| `ui/HomeScreen.kt` | Continue watching, media folders, storage, streams |
| `ui/BrowserScreen.kt` | Folder browsing; a folder's media becomes the playlist |
| `ui/StreamsScreen.kt`, `ui/SettingsScreen.kt` | Opening streams; settings |
| `ui/LicencesScreen.kt`, `data/Notices.kt` | The licences screen; reads the licence files the build copies into the APK |
| `ui/Themes.kt`, `ui/Theme.kt` | The themes and accent colours (ported from desktop MorphPlayer), and the palette the screens draw with |
| `ui/Common.kt` | The top bar, list rows and the mini player |
| `data/SubtitleFinder.kt` | Finds a video's subtitle files and names them by language (ported from desktop MorphPlayer) |
| `data/Storage.kt` | Storage, media folders, permissions, and turning "Open with" links back into files |
| `data/CoverArt.kt` | Songs' tags and cover art |
| `data/Playlists.kt` | Reads M3U and PLS playlists |
| `data/AppState.kt` | What's remembered: resume positions, recent streams, settings |
| `net/Updates.kt` | Checks GitHub for a release, downloads it, checks its SHA-256 and installs it |

- **Playback**: one LibVLC `MediaPlayer`, owned by the app rather than the screen, so it carries on in the
  background. The app sizes the video surface itself, from the file's own picture shape.
- **Stereo mode** is a LibVLC start-up option on Android, so changing it restarts the engine where playback was.
- **Threading**: LibVLC posts its events to the main thread, where all player state lives.

## Limitations

- **No YouTube or website links.** The libraries that read them on Android are GPL-licensed, which would rule out
  MorphPlayer's MIT licence.
- **No network shares (SMB, DLNA) yet.**
- **Subtitle files beside videos need All files access** (see above); picked ones don't.
- **No seek bar previews** or playlist thumbnails.

## Licence

MIT; see [LICENSE](LICENSE). LibVLC and the other libraries are under their own licences; see
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). The app carries both and shows them under **Settings → Open-source licences**.
