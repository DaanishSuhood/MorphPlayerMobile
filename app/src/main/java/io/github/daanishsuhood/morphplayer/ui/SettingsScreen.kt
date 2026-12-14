package io.github.daanishsuhood.morphplayer.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.daanishsuhood.morphplayer.MorphApp
import io.github.daanishsuhood.morphplayer.R
import io.github.daanishsuhood.morphplayer.data.Storage
import io.github.daanishsuhood.morphplayer.data.StorageAccess
import io.github.daanishsuhood.morphplayer.net.Updates
import io.github.daanishsuhood.morphplayer.player.PlayerController
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenLicences: () -> Unit) {
    val context = LocalContext.current
    val app = MorphApp.instance
    val state = app.state
    val scope = rememberCoroutineScope()
    val stateVersion by state.changes.collectAsState()
    val update by Updates.available.collectAsState()
    val status by Updates.status.collectAsState()
    var access by remember { mutableStateOf(Storage.access(context)) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var customAccent by remember { mutableStateOf(false) }
    val askForMedia = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = Storage.access(context)
    }
    LifecycleResumeEffect(Unit) {
        access = Storage.access(context)
        onPauseOrDispose {}
    }
    // Read here, against stateVersion, so the rows below redraw when a setting changes.
    val passthrough = stateVersion.let { state.passthrough }
    val stereoMode = stateVersion.let { state.stereoMode }
    val hardwareDecoding = stateVersion.let { state.hardwareDecoding }
    val backgroundVideo = stateVersion.let { state.backgroundVideo }
    val autoPip = stateVersion.let { state.autoPip }
    val rotateToVideo = stateVersion.let { state.rotateToVideo }
    val checkForUpdates = stateVersion.let { state.checkForUpdates }
    val themeId = stateVersion.let { state.theme }
    val accent = stateVersion.let { state.accent }
    val accentName = when (accent) {
        Themes.PHONE_ACCENT -> "Phone accent"
        else -> Themes.accentName(accent)
    }
    val hasPhoneAccent = Build.VERSION.SDK_INT >= 31

    fun toggle(section: String) {
        open = if (open == section) null else section
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "Settings", onBack = onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            item { SectionTitle("Storage") }
            item {
                ListRow(
                    title = "Storage access",
                    subtitle = when (access) {
                        StorageAccess.Full -> "All files: videos, music and subtitle files"
                        StorageAccess.MediaOnly -> "Videos and music only: subtitle files beside your videos are hidden. Tap to allow All files access."
                        StorageAccess.None -> "None yet. Tap to allow access to your videos and music."
                    },
                    icon = R.drawable.ic_drive,
                    iconTint = Accent,
                    onClick = {
                        when (access) {
                            StorageAccess.None -> askForMedia.launch(Storage.mediaPermissions)
                            StorageAccess.MediaOnly -> Storage.allFilesAccessIntent(context)?.let(context::startActivity)
                            StorageAccess.Full -> {}
                        }
                    },
                )
            }

            item { SectionTitle("Playback") }
            item {
                SwitchRow(
                    title = "Play videos' sound in the background",
                    detail = "Leaving the app keeps a video's sound playing, like music, instead of pausing it. Music always plays on.",
                    icon = R.drawable.ic_music,
                    checked = backgroundVideo,
                ) { state.backgroundVideo = it; state.save() }
            }
            item {
                SwitchRow(
                    title = "Picture-in-picture",
                    detail = "Leaving the app while a video plays shrinks it into a small window over other apps.",
                    icon = R.drawable.ic_pip,
                    checked = autoPip,
                ) { state.autoPip = it; state.save() }
            }
            item {
                ListRow(
                    title = "Turning the screen",
                    subtitle = if (rotateToVideo) "Match the video: films play sideways, upright videos upright" else "Turn with the phone",
                    icon = R.drawable.ic_rotate,
                    iconTint = Accent,
                    onClick = { toggle("rotation") },
                )
            }
            if (open == "rotation") {
                item { ChoiceRow("Match the video", "Films play sideways, upright videos upright, whichever way the phone is held", rotateToVideo) { state.rotateToVideo = true; state.save() } }
                item { ChoiceRow("Turn with the phone", "As the phone's auto-rotate setting allows", !rotateToVideo) { state.rotateToVideo = false; state.save() } }
            }
            item {
                SwitchRow(
                    title = "Hardware decoding",
                    detail = "Decodes video on the phone's video chip: smoother 4K and HEVC, and less battery. Turn off only if a video shows a green or broken picture.",
                    icon = R.drawable.ic_movie,
                    checked = hardwareDecoding,
                ) { app.player.setHardwareDecoding(it) }
            }

            item { SectionTitle("Sound") }
            item {
                ListRow(
                    title = "Stereo mode",
                    subtitle = PlayerController.StereoModes.firstOrNull { it.value == stereoMode }?.name ?: "Original",
                    icon = R.drawable.ic_tune,
                    iconTint = Accent,
                    onClick = { toggle("stereo") },
                )
            }
            if (open == "stereo") {
                items(PlayerController.StereoModes, key = { "stereo${it.value}" }) { mode ->
                    ChoiceRow(mode.name, mode.description, stereoMode == mode.value) { app.player.setStereoMode(mode.value) }
                }
            }
            item {
                SwitchRow(
                    title = "Audio passthrough",
                    detail = "Sends Dolby and DTS sound untouched to an HDMI or USB-C adapter, for a soundbar or AV receiver to decode. Leave off for headphones and the phone's speakers.",
                    icon = R.drawable.ic_volume,
                    checked = passthrough,
                ) { app.player.setPassthrough(it) }
            }

            item { SectionTitle("Look") }
            item {
                ListRow(
                    title = "Theme",
                    subtitle = if (themeId == Themes.MATCH_PHONE) "Match phone" else Themes.theme(themeId).name,
                    icon = R.drawable.ic_palette,
                    iconTint = Accent,
                    onClick = { toggle("theme") },
                )
            }
            if (open == "theme") {
                item(key = "themeSystem") {
                    ChoiceRow("Match phone", "Dark or Light, as the phone is set", themeId == Themes.MATCH_PHONE) {
                        state.theme = Themes.MATCH_PHONE
                        state.save()
                    }
                }
                items(Themes.All, key = { "theme${it.id}" }) { theme ->
                    ChoiceRow(
                        theme.name,
                        if (theme.id == "light") "The player stays dark, so the picture is framed in black" else null,
                        themeId == theme.id,
                        trailing = { Swatch(Color(0xFF000000.toInt() or theme.raised), Color(0xFF000000.toInt() or theme.screen)) },
                    ) {
                        state.theme = theme.id
                        state.save()
                    }
                }
            }
            item {
                ListRow(
                    title = "Accent colour",
                    subtitle = (accentName ?: "Custom ($accent)") + ": the seek bar, progress bars, icons and buttons",
                    icon = R.drawable.ic_palette,
                    iconTint = Accent,
                    onClick = { toggle("accent") },
                )
            }
            if (open == "accent") {
                if (hasPhoneAccent) {
                    item(key = "accentPhone") {
                        ChoiceRow(
                            "Phone accent",
                            "The colour Android picked from your wallpaper",
                            accent == Themes.PHONE_ACCENT,
                            trailing = { Swatch(Color(0xFF000000.toInt() or accentColor(context, Themes.PHONE_ACCENT))) },
                        ) {
                            state.accent = Themes.PHONE_ACCENT
                            state.save()
                        }
                    }
                }
                items(Themes.Accents, key = { "accent${it.second}" }) { (name, hex) ->
                    ChoiceRow(name, null, accent.equals(hex, ignoreCase = true), trailing = { Swatch(Color(0xFF000000.toInt() or Themes.parse(hex)!!)) }) {
                        state.accent = hex
                        state.save()
                    }
                }
                item(key = "accentCustom") {
                    val custom = accentName == null
                    ChoiceRow(
                        if (custom) "Custom ($accent)" else "Custom…",
                        "Any colour, as a hex code such as #FF8800",
                        custom,
                        trailing = if (custom) {
                            { Swatch(Color(0xFF000000.toInt() or (Themes.parse(accent) ?: 0))) }
                        } else null,
                    ) { customAccent = true }
                }
            }

            item { SectionTitle("Updates") }
            item {
                SwitchRow(
                    title = "Check for updates automatically",
                    detail = "Once a day, asks GitHub whether a newer MorphPlayer is out.",
                    icon = R.drawable.ic_update,
                    checked = checkForUpdates,
                ) { state.checkForUpdates = it; state.save() }
            }
            item {
                val release = update
                ListRow(
                    title = if (release != null) "Update to MorphPlayer ${release.version}" else "Check for updates",
                    subtitle = when (val s = status) {
                        Updates.Status.Checking -> "Checking…"
                        Updates.Status.CheckFailed -> "Couldn't reach GitHub. Check the phone's connection."
                        Updates.Status.UpToDate -> "You have the latest version, ${Updates.currentVersion}."
                        is Updates.Status.Downloading -> "Downloading… ${s.percent}%"
                        is Updates.Status.Failed -> s.message
                        is Updates.Status.NeedsInstallPermission ->
                            if (s.manual) "Allow MorphPlayer to install apps (Settings → Apps → Special app access → Install unknown apps), then tap this again."
                            else "Allow MorphPlayer to install apps, then tap this again."
                        Updates.Status.Idle ->
                            if (release != null) "You have ${Updates.currentVersion}. Downloads the new version and installs it; your positions and settings are kept."
                            else "You have ${Updates.currentVersion}."
                    },
                    icon = R.drawable.ic_update,
                    iconTint = Accent,
                    onClick = {
                        if (release != null) Updates.downloadAndInstall(context, app.scope)
                        else scope.launch { Updates.check(state) }
                    },
                )
            }
            item {
                ListRow(
                    title = "About MorphPlayer ${Updates.currentVersion}",
                    subtitle = "MIT licence · github.com/DaanishSuhood/MorphPlayerMobile. Uses LibVLC (LGPL 2.1), AndroidX and Kotlin (Apache 2.0).",
                    icon = R.drawable.ic_play,
                    iconTint = Accent,
                    onClick = {},
                )
            }
            item {
                ListRow(
                    title = "Open-source licences",
                    subtitle = "MorphPlayer's MIT licence, and the licences of LibVLC and the other libraries it uses",
                    icon = R.drawable.ic_play,
                    iconTint = Accent,
                    onClick = onOpenLicences,
                )
            }
            item { NavigationBarSpace() }
        }
    }

    if (customAccent) {
        CustomAccentDialog(
            initial = Themes.parse(accent)?.let(Themes::toHex) ?: Themes.DEFAULT_ACCENT,
            onDone = { hex ->
                customAccent = false
                if (hex != null) {
                    state.accent = hex
                    state.save()
                }
            },
        )
    }
}

@Composable
private fun CustomAccentDialog(initial: String, onDone: (String?) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val typed = text.trim().let { if (it.startsWith("#")) it else "#$it" }
    val colour = Themes.parse(typed.uppercase())
    val palette = LocalPalette.current
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Custom accent colour") },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(7) },
                    singleLine = true,
                    label = { Text("Hex code") },
                    isError = colour == null,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        cursorColor = palette.accent,
                        focusedLabelColor = palette.accent,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Swatch(if (colour != null) Color(0xFF000000.toInt() or colour) else Color.Transparent, size = 40)
            }
        },
        confirmButton = {
            TextButton(onClick = { onDone(colour?.let(Themes::toHex)) }, enabled = colour != null) { Text("Use it", color = Accent) }
        },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel", color = FgDim) } },
    )
}

/** A round sample of a colour; with [inner], a ring of [color] around it, for a theme's cards on its background. */
@Composable
private fun Swatch(color: Color, inner: Color? = null, size: Int = 24) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(color).border(1.dp, Color(0x40808080), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (inner != null) Box(Modifier.size((size / 2).dp).clip(CircleShape).background(inner))
    }
}

@Composable
private fun SwitchRow(title: String, detail: String, icon: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListRow(
        title = title,
        subtitle = detail,
        icon = icon,
        iconTint = Accent,
        trailing = { MorphSwitch(checked, onChange) },
        onClick = { onChange(!checked) },
    )
}

@Composable
private fun ChoiceRow(
    title: String,
    detail: String?,
    selected: Boolean,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column(Modifier.padding(start = 24.dp)) {
        ListRow(
            title = title,
            subtitle = detail,
            leading = { MorphRadio(selected, onClick) },
            trailing = trailing,
            onClick = onClick,
        )
    }
}
