# LibVLC's native code calls back into these classes by name.
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**

# R8's optimiser breaks LibVLC's native event callbacks: playback runs but the player never hears its time,
# length or picture. Shrinking and renaming are fine; only optimisation is off. The APK is mostly LibVLC's
# native libraries, so this costs next to nothing.
-dontoptimize
