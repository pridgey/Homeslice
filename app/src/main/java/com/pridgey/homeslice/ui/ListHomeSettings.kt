package com.pridgey.homeslice.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.settings.LauncherSettings
import kotlin.math.roundToInt

/** Colours offered for accents and custom text: picked to read well over most wallpapers. */
private val Swatches = listOf(
    0xFFFFB74D, 0xFFFF8A65, 0xFFF06292, 0xFFBA68C8, 0xFF9575CD, 0xFF7986CB,
    0xFF64B5F6, 0xFF4FC3F7, 0xFF4DD0E1, 0xFF4DB6AC, 0xFF81C784, 0xFFAED581,
    0xFFDCE775, 0xFFFFF176, 0xFFFFFFFF, 0xFFE0E0E0, 0xFF9E9E9E, 0xFF212121,
).map { it.toInt() }

/** Everything about the List home, with a live preview at the top. */
@Composable
fun ListHomeSettings(s: LauncherSettings) {
    ListPreview(s)

    Section("Size & spacing") {
        PercentSlider("Overall size", s.listScale, 0.6f..1.8f)
        Note("You can also pinch the list on your home screen.")
        DpSlider("Space between apps", s.listRowGap, 0..48)
        DpSlider("Space around widgets", s.listWidgetGap, 0..48)
        DpSlider("Side margin", s.listMargin, 0..72)
    }

    Section("Layout") {
        Sub("Line up the list")
        PrefChips(s.listAlign, listOf("START" to "Left", "CENTER" to "Centre", "END" to "Right"))
        Sub("Place favourites")
        PrefChips(s.listVPos, listOf("TOP" to "Top", "CENTER" to "Middle", "BOTTOM" to "Bottom (thumb reach)"))
    }

    Section("Icons") {
        Toggle("Show app icons", null, s.listIcons)
        val icons by s.listIcons.state.collectAsStateWithLifecycle()
        if (icons) {
            PercentSlider("Icon size", s.listIconScale, 0.6f..1.6f)
            Sub("Icon position")
            PrefChips(s.listIconSide, listOf("START" to "Before the name", "END" to "After the name"))
        }
    }

    Section("Text") {
        Sub("Weight")
        PrefChips(s.listWeight, listOf("LIGHT" to "Light", "REGULAR" to "Regular", "MEDIUM" to "Medium", "BOLD" to "Bold"))
        Sub("Typeface")
        PrefChips(s.listFont, listOf("DEFAULT" to "System", "ROUNDED" to "Sans", "SERIF" to "Serif", "MONO" to "Mono"))
        Sub("Capitals")
        PrefChips(s.listCase, listOf("NONE" to "As named", "UPPER" to "UPPERCASE", "LOWER" to "lowercase"))
        Sub("Colour")
        PrefChips(
            s.listTextColor,
            listOf("AUTO" to "From wallpaper", "LIGHT" to "Light", "DARK" to "Dark", "ACCENT" to "Accent", "CUSTOM" to "Custom"),
        )
        val mode by s.listTextColor.state.collectAsStateWithLifecycle()
        if (mode == "CUSTOM") SwatchPicker(s.listTextCustom)
        if (mode == "AUTO") Note("One colour is picked for each wallpaper, tinted to match it.")
    }

    Section("Accent") {
        Note("Used for the letter you're on, the A–Z headings and accent-coloured text.")
        PrefChips(s.listAccent, listOf("WALLPAPER" to "From wallpaper", "SYSTEM" to "Material You", "CUSTOM" to "Custom"))
        val mode by s.listAccent.state.collectAsStateWithLifecycle()
        if (mode == "CUSTOM") SwatchPicker(s.listAccentCustom)
    }

    Section("Readability") {
        Sub("Backdrop")
        PrefChips(s.listScrim, listOf("AUTO" to "Automatic", "ON" to "Always", "OFF" to "Off"))
        val scrim by s.listScrim.state.collectAsStateWithLifecycle()
        Note(
            when (scrim) {
                "AUTO" -> "A soft shade fades in behind the list on busy photos (rock, leaves, crowds) and stays off on calm ones."
                "ON" -> "A soft shade behind the list on every wallpaper."
                else -> "No shade. Text relies on its colour and shadow alone."
            },
        )
    }

    Section("Clock") {
        Toggle("Show the clock", "Tap it to open your alarms", s.listClock)
        val clock by s.listClock.state.collectAsStateWithLifecycle()
        if (clock) {
            Sub("Clock size")
            PrefChips(s.listClockSize, listOf("S" to "Small", "M" to "Medium", "L" to "Large"))
            Toggle("Show the date", null, s.listClockDate)
        }
    }

    Section("Now playing") {
        val context = LocalContext.current
        Toggle("Show what's playing", "Under the clock, with play/pause and skip. Tap it to open the player.", s.listNowPlaying)
        val npOn by s.listNowPlaying.state.collectAsStateWithLifecycle()
        var access by remember { mutableStateOf(com.pridgey.homeslice.media.NowPlaying.hasAccess(context)) }
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
        androidx.compose.runtime.DisposableEffect(lifecycle) {
            val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
                if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) access = com.pridgey.homeslice.media.NowPlaying.hasAccess(context)
            }
            lifecycle.lifecycle.addObserver(o)
            onDispose { lifecycle.lifecycle.removeObserver(o) }
        }
        if (npOn && !access) {
            Note("Android only tells apps what's playing if they have notification access. Homeslice uses it for this alone and doesn't read your notifications.")
            androidx.compose.material3.FilledTonalButton(onClick = {
                runCatching { context.startActivity(com.pridgey.homeslice.media.NowPlaying.accessIntent(context)) }
                    .onFailure {
                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
            }) { Text("Allow notification access") }
        }
    }

    Section("Pages") {
        Sub("Page indicator")
        PrefChips(s.listPageIndicator, listOf("NAMES" to "Names", "MINIMAL" to "Minimal", "HIDDEN" to "Hidden"))
        val ind by s.listPageIndicator.state.collectAsStateWithLifecycle()
        Note(
            when (ind) {
                "MINIMAL" -> "Small marks that brighten, with the page's name, while you swipe. Tap for the next page; long-press to rename or schedule it."
                "HIDDEN" -> "Nothing on screen; the page's name appears for a moment as you swipe. Switch back to rename or schedule pages."
                else -> "Page names slide with your finger. Tap one to go there; long-press to rename or schedule it."
            },
        )
    }

    Section("Letter strip") {
        Sub("Side")
        PrefChips(s.listRailSide, listOf("END" to "Right", "START" to "Left"))
        Toggle("Browse from the other edge too", "Slide up or down along the opposite edge to jump through A–Z. The letters appear under your thumb.", s.listEdgeBrowse)
        Toggle("Move away from app windows", "With an app open beside the home, the strip goes to the outer edge", s.listRailAuto)
        Toggle("Fade until touched", "Keeps the strip quiet until you reach for it", s.listRailFaint)
        Toggle("Tick as you slide", "A light haptic on each letter", s.listHaptics)
    }

    var confirm by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        OutlinedButton(onClick = {
            if (confirm) {
                s.resetListHome()
                confirm = false
            } else {
                confirm = true
            }
        }) { Text(if (confirm) "Tap again to reset everything" else "Reset List home") }
    }
}

/** A small mock of the list over the wallpaper's tone, updating as you change things. */
@Composable
private fun ListPreview(s: LauncherSettings) {
    val tone by WallpaperTone.tone.collectAsStateWithLifecycle()
    val scale by s.listScale.state.collectAsStateWithLifecycle()
    val rowGap by s.listRowGap.state.collectAsStateWithLifecycle()
    val align by s.listAlign.state.collectAsStateWithLifecycle()
    val icons by s.listIcons.state.collectAsStateWithLifecycle()
    val iconScale by s.listIconScale.state.collectAsStateWithLifecycle()
    val iconSide by s.listIconSide.state.collectAsStateWithLifecycle()
    val weight by s.listWeight.state.collectAsStateWithLifecycle()
    val font by s.listFont.state.collectAsStateWithLifecycle()
    val caseMode by s.listCase.state.collectAsStateWithLifecycle()
    val colorMode by s.listTextColor.state.collectAsStateWithLifecycle()
    val customText by s.listTextCustom.state.collectAsStateWithLifecycle()
    val accentMode by s.listAccent.state.collectAsStateWithLifecycle()
    val customAccent by s.listAccentCustom.state.collectAsStateWithLifecycle()
    val railSide by s.listRailSide.state.collectAsStateWithLifecycle()
    val accent = when (accentMode) {
        "SYSTEM" -> MaterialTheme.colorScheme.primary
        "CUSTOM" -> Color(customAccent)
        else -> tone.accent
    }
    val text = when (colorMode) {
        "LIGHT" -> Color(0xFFF7F7F9)
        "DARK" -> Color(0xFF17181C)
        "ACCENT" -> accent
        "CUSTOM" -> Color(customText)
        else -> tone.text
    }
    val bg = if (tone.dark) listOf(Color(0xFFE9E4DA), Color(0xFFC9C2B4)) else listOf(Color(0xFF2B2F3A), Color(0xFF14161C))
    val animText by animateColorAsState(text, label = "pv-text")
    val animAccent by animateColorAsState(accent, label = "pv-accent")
    val base = MaterialTheme.typography.titleLarge
    val k = (scale * 0.8f).coerceIn(0.6f, 1.4f)
    val style = base.copy(
        fontSize = base.fontSize * k,
        fontWeight = when (weight) { "LIGHT" -> FontWeight.Light; "REGULAR" -> FontWeight.Normal; "BOLD" -> FontWeight.Bold; else -> FontWeight.Medium },
        fontFamily = when (font) { "SERIF" -> FontFamily.Serif; "MONO" -> FontFamily.Monospace; "ROUNDED" -> FontFamily.SansSerif; else -> null },
        shadow = if (colorMode == "AUTO") tone.shadow else shadowFor(animText),
    )
    fun cased(t: String) = when (caseMode) { "UPPER" -> t.uppercase(); "LOWER" -> t.lowercase(); else -> t }
    val rowAlign = when (align) { "CENTER" -> Arrangement.Center; "END" -> Arrangement.End; else -> Arrangement.Start }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.verticalGradient(bg))
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (railSide == "START") PreviewRail(animText, animAccent)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                listOf("Camera", "Messages", "Music", "Maps").forEach { name ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = (rowGap / 2f * k).dp),
                        horizontalArrangement = rowAlign,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val dot = @Composable {
                            Box(Modifier.size((26 * k * iconScale).dp).clip(CircleShape).background(animAccent.copy(alpha = 0.85f)))
                        }
                        if (icons && iconSide != "END") { dot(); Spacer(Modifier.width(12.dp)) }
                        Text(cased(name), style = style, color = animText, maxLines = 1)
                        if (icons && iconSide == "END") { Spacer(Modifier.width(12.dp)); dot() }
                    }
                }
            }
            if (railSide != "START") PreviewRail(animText, animAccent)
        }
    }
}

@Composable
private fun PreviewRail(text: Color, accent: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        "ABCDEFG".forEach { c ->
            Text(
                c.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (c == 'C') accent else text.copy(alpha = 0.8f),
                fontWeight = if (c == 'C') FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

// ---- small building blocks, styled like the rest of settings ----

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Kit.Group(title, content)

@Composable
private fun Sub(text: String) = Kit.Label(text)

@Composable
private fun Note(text: String) = Kit.Hint(text)

@Composable
private fun PrefChips(pref: LauncherSettings.Pref<String>, options: List<Pair<String, String>>) {
    val value by pref.state.collectAsStateWithLifecycle()
    Kit.Chips(options, value) { pref.set(it) }
}

@Composable
private fun Toggle(title: String, subtitle: String?, pref: LauncherSettings.Pref<Boolean>) {
    val on by pref.state.collectAsStateWithLifecycle()
    Kit.Switch(title, subtitle, on) { pref.set(it) }
}

@Composable
private fun PercentSlider(title: String, pref: LauncherSettings.Pref<Float>, range: ClosedFloatingPointRange<Float>) {
    val v by pref.state.collectAsStateWithLifecycle()
    ValueHeader(title, "${(v * 100).roundToInt()}%")
    Slider(value = v.coerceIn(range), onValueChange = { pref.set((it * 20).roundToInt() / 20f) }, valueRange = range)
}

@Composable
private fun DpSlider(title: String, pref: LauncherSettings.Pref<Int>, range: IntRange) {
    val v by pref.state.collectAsStateWithLifecycle()
    ValueHeader(title, if (v == 0) "None" else "$v dp")
    Slider(
        value = v.toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()),
        onValueChange = { pref.set(((it / 2f).roundToInt() * 2).coerceIn(range)) },
        valueRange = range.first.toFloat()..range.last.toFloat(),
    )
}

@Composable
private fun ValueHeader(title: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A grid of colour dots plus a hue slider for anything in between. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchPicker(pref: LauncherSettings.Pref<Int>) {
    val v by pref.state.collectAsStateWithLifecycle()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
        Swatches.forEach { c ->
            val selected = c == v
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .clickable { pref.set(c) },
            )
        }
    }
    // Fine-tune: hue around the wheel at a readable saturation and lightness.
    val hsl = remember(v) { FloatArray(3).also { androidx.core.graphics.ColorUtils.colorToHSL(v, it) } }
    var hue by remember(v) { mutableStateOf(hsl[0]) }
    Sub("Hue")
    Box(
        Modifier
            .fillMaxWidth()
            .height(12.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Brush.horizontalGradient((0..6).map { Color.hsl(it * 60f % 360f, 0.7f, 0.65f) })),
    )
    Slider(
        value = hue,
        onValueChange = {
            hue = it
            val sat = hsl[1].coerceAtLeast(0.5f)
            val light = hsl[2].coerceIn(0.25f, 0.8f)
            pref.set(Color.hsl(it.coerceIn(0f, 359.9f), sat, light).toArgb())
        },
        valueRange = 0f..360f,
    )
    TextButton(onClick = { pref.set(0xFFFFFFFF.toInt()) }) { Text("Back to white") }
}
