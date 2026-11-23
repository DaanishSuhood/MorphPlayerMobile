package io.github.daanishsuhood.morphplayer.ui

import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import io.github.daanishsuhood.morphplayer.MorphApp

/**
 * The colours in use. Screens read them through [Accent], [Fg] and the rest, which follow [LocalPalette]: the
 * chosen theme in the menus, and [Palette.overVideo] in the player.
 */
@Immutable
data class Palette(
    val dark: Boolean,
    val screen: Color,
    /** Sheets and dialogs. */
    val panel: Color,
    /** Cards and boxes on the screens. */
    val raised: Color,
    val fg: Color,
    val fgDim: Color,
    /** The empty part of progress bars and sliders, and dividers. */
    val track: Color,
    val accent: Color,
    val onAccent: Color,
) {
    companion object {
        fun of(theme: AppTheme, accent: Int): Palette {
            val readable = Themes.readable(accent, theme.screen, theme.raised)
            val ink = if (theme.dark) Color.White else Color.Black
            return Palette(
                dark = theme.dark,
                screen = rgb(theme.screen),
                // The Light theme's "card" is the dark options panel over the video; its sheets are white.
                panel = if (theme.dark) rgb(theme.card) else rgb(theme.raised),
                raised = rgb(theme.raised),
                fg = rgb(theme.text),
                fgDim = rgb(theme.textDim),
                track = ink.copy(alpha = if (theme.dark) 0x20 / 255f else 0x26 / 255f),
                accent = rgb(readable),
                onAccent = rgb(Themes.inkOn(readable)),
            )
        }

        /**
         * What's drawn over the video. The picture can be any colour, so it keeps to light on dark whatever the
         * theme; only the options sheet's colour and the accent follow the choice, as on the desktop.
         */
        fun overVideo(theme: AppTheme, accent: Int): Palette {
            val readable = Themes.readable(accent, theme.stage, theme.card)
            return Palette(
                dark = true,
                screen = rgb(theme.stage),
                panel = rgb(theme.card),
                raised = Color.White.copy(alpha = 0x10 / 255f).compositeOver(rgb(theme.card)),
                fg = Color(0xFFE6E6E6),
                fgDim = Color(0xFF9A9A9A),
                track = Color(0x55FFFFFF),
                accent = rgb(readable),
                onAccent = rgb(Themes.inkOn(readable)),
            )
        }

        private fun rgb(value: Int) = Color(0xFF000000.toInt() or value)
    }
}

val LocalPalette = staticCompositionLocalOf { Palette.of(Themes.theme(null), Themes.parse(Themes.DEFAULT_ACCENT)!!) }

val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
val Fg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.fg
val FgDim: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.fgDim
val Raised: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.raised

/** The accent as 0xRRGGBB: the chosen colour, or the phone's own accent colour where it has one. */
fun accentColor(context: Context, setting: String): Int {
    if (setting == Themes.PHONE_ACCENT) {
        return if (Build.VERSION.SDK_INT >= 31) {
            context.getColor(android.R.color.system_accent1_500) and 0xFFFFFF
        } else {
            Themes.parse(Themes.DEFAULT_ACCENT)!!
        }
    }
    return Themes.parse(setting) ?: Themes.parse(Themes.DEFAULT_ACCENT)!!
}

/** The theme and accent chosen in Settings, resolved against the phone's dark mode and accent colour. */
@Composable
private fun chosenLook(): Pair<AppTheme, Int> {
    val state = MorphApp.instance.state
    val version by state.changes.collectAsState()
    val themeId = version.let { state.theme }
    val accentSetting = version.let { state.accent }
    val phoneDark = isSystemInDarkTheme()
    val context = LocalContext.current
    // The phone's accent can change while the app runs (a new wallpaper): read it on every composition here.
    return Themes.resolve(themeId, phoneDark) to accentColor(context, accentSetting)
}

/** The app's look: the theme and accent chosen in Settings, changing at once when they change. */
@Composable
fun MorphTheme(content: @Composable () -> Unit) {
    val (theme, accent) = chosenLook()
    val palette = remember(theme, accent) { Palette.of(theme, accent) }
    // Status and navigation bar icons dark on the Light theme, light on the rest.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !palette.dark
                isAppearanceLightNavigationBars = !palette.dark
            }
        }
    }
    PaletteTheme(palette) {
        Box(Modifier.background(palette.screen)) { content() }
    }
}

/** The player's look: light on dark over the video, in whatever theme. */
@Composable
fun OverVideoTheme(content: @Composable () -> Unit) {
    val (theme, accent) = chosenLook()
    val palette = remember(theme, accent) { Palette.overVideo(theme, accent) }
    PaletteTheme(palette, content)
}

@Composable
private fun PaletteTheme(palette: Palette, content: @Composable () -> Unit) {
    val p = palette
    val variant = p.track.compositeOver(p.raised)
    val scheme = if (p.dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.onAccent,
            primaryContainer = p.accent, onPrimaryContainer = p.onAccent,
            secondary = p.accent, onSecondary = p.onAccent,
            secondaryContainer = variant, onSecondaryContainer = p.fg,
            tertiary = p.accent, onTertiary = p.onAccent,
            background = p.screen, onBackground = p.fg,
            surface = p.screen, onSurface = p.fg,
            surfaceVariant = p.raised, onSurfaceVariant = p.fgDim,
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = p.screen, surfaceContainerLow = p.panel, surfaceContainer = p.panel,
            surfaceContainerHigh = p.panel, surfaceContainerHighest = p.raised,
            outline = p.fgDim, outlineVariant = p.track,
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = p.onAccent,
            primaryContainer = p.accent, onPrimaryContainer = p.onAccent,
            secondary = p.accent, onSecondary = p.onAccent,
            secondaryContainer = variant, onSecondaryContainer = p.fg,
            tertiary = p.accent, onTertiary = p.onAccent,
            background = p.screen, onBackground = p.fg,
            surface = p.screen, onSurface = p.fg,
            surfaceVariant = p.raised, onSurfaceVariant = p.fgDim,
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = p.raised, surfaceContainerLow = p.panel, surfaceContainer = p.panel,
            surfaceContainerHigh = p.panel, surfaceContainerHighest = p.raised,
            outline = p.fgDim, outlineVariant = p.track,
        )
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/*
 * Radio buttons, switches and sliders with the palette's colours given outright. Their default colours are cached
 * on the colour scheme, so they could keep the old accent after a change (MorphPlayerTV found this).
 */

@Composable
fun MorphRadio(selected: Boolean, onClick: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    RadioButton(
        selected = selected,
        onClick = onClick,
        colors = RadioButtonDefaults.colors(selectedColor = palette.accent, unselectedColor = palette.fgDim),
    )
}

@Composable
fun MorphSwitch(checked: Boolean, onChange: ((Boolean) -> Unit)? = null) {
    val palette = LocalPalette.current
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = palette.onAccent,
            checkedTrackColor = palette.accent,
            checkedBorderColor = palette.accent,
            uncheckedThumbColor = palette.fgDim,
            uncheckedTrackColor = palette.raised,
            uncheckedBorderColor = palette.fgDim,
        ),
    )
}

@Composable
fun morphSliderColors(): SliderColors {
    val palette = LocalPalette.current
    return SliderDefaults.colors(
        thumbColor = palette.accent,
        activeTrackColor = palette.accent,
        inactiveTrackColor = palette.track,
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = Accent,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(LocalPalette.current.track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(3.dp).background(Accent))
    }
}
