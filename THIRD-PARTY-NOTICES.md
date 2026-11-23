# Third-party notices

MorphPlayerMobile's own source code is under the MIT License (see [LICENSE](LICENSE)). It depends on the
libraries below, which Gradle downloads at build time and which ship inside the APK. They are **not**
covered by MorphPlayerMobile's MIT License.

| Component | Version | Licence | Source |
| --- | --- | --- | --- |
| LibVLC for Android (`org.videolan.android:libvlc-all`) | 3.7.7 | LGPL-2.1-or-later | [code.videolan.org/videolan/vlc-android](https://code.videolan.org/videolan/vlc-android), [code.videolan.org/videolan/vlc](https://code.videolan.org/videolan/vlc) |
| AndroidX (Compose, Material 3, Activity, Core, Lifecycle) | see `gradle/libs.versions.toml` | Apache-2.0 | [developer.android.com/jetpack/androidx](https://developer.android.com/jetpack/androidx) |
| Kotlin standard library and kotlinx.coroutines | see `gradle/libs.versions.toml` | Apache-2.0 | [github.com/JetBrains/kotlin](https://github.com/JetBrains/kotlin), [github.com/Kotlin/kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) |

LibVLC bundles further open-source libraries (for example FFmpeg's libavcodec) under their own licences.
Copyright notices for those are part of the VLC source tree.

## Your rights under the LGPL

LibVLC is linked dynamically: its native libraries (`libvlc.so`, `libvlcjni.so`) sit in the APK as separate
files. You may replace them with your own modified or newer builds by changing the `libvlc` version in
`gradle/libs.versions.toml`, or pointing it at your own build, and rebuilding. The complete source code of
LibVLC is available at the links above.

The full text of the GNU Lesser General Public License, version 2.1, is at
<https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html>.

## Trademarks

VLC, VideoLAN and the VLC cone logo are trademarks of VideoLAN. MorphPlayerMobile is an independent project
and is not affiliated with or endorsed by VideoLAN.
