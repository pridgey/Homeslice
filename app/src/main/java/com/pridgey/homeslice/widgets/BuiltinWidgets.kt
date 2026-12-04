package com.pridgey.homeslice.widgets

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.pridgey.homeslice.home.Builtin
import com.pridgey.homeslice.home.HomeItem
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.ui.OnWallpaperText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Option keys for built-in widgets and stacks. */
object Opt {
    const val COLOR = "color"     // WHITE | ACCENT | DARK
    const val ALIGN = "align"     // START | CENTER | END
    const val WEIGHT = "weight"   // LIGHT | REGULAR | BOLD
    const val STYLE = "style"     // per widget, see each one
    const val DATE = "date"       // "true" | "false"
    const val UNIT = "unit"       // F | C
    const val PLACE = "place"
    const val LAT = "lat"
    const val LON = "lon"
    const val DAYS = "days"
    const val URI = "uri"
    const val FIT = "fit"         // CROP | FIT
    const val TEXT = "text"
    const val SIZE = "size"       // S | M | L
    const val ROTATE = "rotate"   // stack auto-rotate seconds, "0" = off
}

/** Default temperature unit for this phone's region. */
fun defaultUnit(): String = if (Locale.getDefault().country in setOf("US", "LR", "MM")) "F" else "C"

/**
 * A built-in widget. [onOptions] updates its settings (photo chosen, note edited).
 * [onConfigure] opens its customization panel; [onSearch] opens app search.
 */
@Composable
fun BuiltinWidget(
    item: HomeItem,
    onOptions: ((Map<String, String>) -> Map<String, String>) -> Unit,
    onConfigure: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val o = item.options
    when (item.builtin) {
        Builtin.CLOCK -> ClockWidget(o, modifier)
        Builtin.WEATHER -> WeatherWidget(o, onConfigure, modifier)
        Builtin.AGENDA -> AgendaWidget(o, modifier)
        Builtin.PHOTO -> PhotoWidget(o, onOptions, modifier)
        Builtin.NOTE -> NoteWidget(o, onOptions, modifier)
        Builtin.BATTERY -> BatteryWidget(o, modifier)
        Builtin.SEARCH -> SearchWidget(onSearch, modifier)
        null -> Unit
    }
}

// ---- Shared text styling ----

@Composable
private fun textBase(o: Map<String, String>): TextStyle {
    val weight = when (o[Opt.WEIGHT]) {
        "BOLD" -> FontWeight.SemiBold
        "REGULAR" -> FontWeight.Normal
        else -> FontWeight.Light
    }
    return when (o[Opt.COLOR]) {
        "ACCENT" -> TextStyle(color = MaterialTheme.colorScheme.primary, fontWeight = weight)
        "DARK" -> TextStyle(color = Color(0xFF1B1B1F), fontWeight = weight)
        else -> OnWallpaperText.copy(fontWeight = weight)
    }
}

private fun align(o: Map<String, String>) = when (o[Opt.ALIGN]) {
    "CENTER" -> Alignment.CenterHorizontally
    "END" -> Alignment.End
    else -> Alignment.Start
}

private fun textAlign(o: Map<String, String>) = when (o[Opt.ALIGN]) {
    "CENTER" -> TextAlign.Center
    "END" -> TextAlign.End
    else -> TextAlign.Start
}

@Composable
private fun rememberMinute() = produceState(LocalDateTime.now()) {
    while (true) {
        value = LocalDateTime.now()
        delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
    }
}

private fun Context.startSafely(intent: Intent) {
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { EventLog.log(EventLog.Tag.ERR, "widget action failed: $it") }
}

private fun Modifier.tap(onTap: () -> Unit) = this.clickable(
    interactionSource = MutableInteractionSource(),
    indication = null,
    onClick = onTap,
)

// ---- Clock ----

@Composable
private fun ClockWidget(o: Map<String, String>, modifier: Modifier) {
    val context = LocalContext.current
    val now by rememberMinute()
    val is24 = remember(context) { DateFormat.is24HourFormat(context) }
    val base = textBase(o)
    val showDate = o[Opt.DATE] != "false"
    BoxWithConstraints(
        modifier.fillMaxSize().tap { context.startSafely(Intent(AlarmClock.ACTION_SHOW_ALARMS)) },
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val w = maxWidth
        val h = maxHeight
        when (o[Opt.STYLE] ?: "DIGITAL") {
            "ANALOG" -> AnalogClock(now, base.color, Modifier.size(minOf(w, h) * 0.92f))
            "STACKED" -> {
                val hours = now.format(DateTimeFormatter.ofPattern(if (is24) "HH" else "hh"))
                val minutes = now.format(DateTimeFormatter.ofPattern("mm"))
                val size = with(density) { minOf(h.toPx() * 0.42f, w.toPx() * 0.55f).toSp() }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = align(o)) {
                    Text(hours, style = base.copy(fontSize = size, lineHeight = size), maxLines = 1)
                    Text(minutes, style = base.copy(fontSize = size, lineHeight = size, color = base.color.copy(alpha = 0.7f)), maxLines = 1)
                }
            }
            "DATE" -> {
                val size = with(density) { minOf(h.toPx() * 0.55f, w.toPx() * 0.5f).toSp() }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = align(o)) {
                    Text(now.format(DateTimeFormatter.ofPattern("EEEE")), style = base.copy(fontSize = (size.value * 0.28f).sp), maxLines = 1)
                    Text(now.format(DateTimeFormatter.ofPattern("d")), style = base.copy(fontSize = size, lineHeight = size), maxLines = 1)
                    Text(now.format(DateTimeFormatter.ofPattern("MMMM")), style = base.copy(fontSize = (size.value * 0.24f).sp), maxLines = 1)
                }
            }
            else -> {
                val minimal = o[Opt.STYLE] == "MINIMAL"
                val time = now.format(DateTimeFormatter.ofPattern(if (is24) "H:mm" else "h:mm"))
                val timeSize = with(density) { minOf(h.toPx() * (if (minimal) 0.45f else 0.58f), w.toPx() * 0.3f).toSp() }
                val dateSize = (timeSize.value * 0.24f).coerceIn(12f, 26f).sp
                Column(Modifier.fillMaxWidth(), horizontalAlignment = align(o), verticalArrangement = Arrangement.Center) {
                    Text(time, style = base.copy(fontSize = timeSize, lineHeight = timeSize, letterSpacing = (-1).sp), maxLines = 1)
                    if (showDate && !minimal && h > 64.dp) {
                        Text(
                            now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")),
                            style = base.copy(fontSize = dateSize, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalogClock(now: LocalDateTime, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(color.copy(alpha = 0.18f), r)
        for (i in 0 until 12) {
            val a = i * PI / 6
            drawCircle(color.copy(alpha = 0.7f), r * 0.03f, Offset(c.x + r * 0.88f * sin(a).toFloat(), c.y - r * 0.88f * cos(a).toFloat()))
        }
        fun hand(fraction: Double, length: Float, width: Float) {
            val a = fraction * 2 * PI
            drawLine(color, c, Offset(c.x + length * sin(a).toFloat(), c.y - length * cos(a).toFloat()), width, StrokeCap.Round)
        }
        hand((now.hour % 12 + now.minute / 60.0) / 12.0, r * 0.5f, r * 0.08f)
        hand(now.minute / 60.0, r * 0.75f, r * 0.05f)
        drawCircle(color, r * 0.06f, c)
    }
}

// ---- Weather ----

@Composable
private fun WeatherWidget(o: Map<String, String>, onConfigure: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val lat = o[Opt.LAT]?.toDoubleOrNull()
    val lon = o[Opt.LON]?.toDoubleOrNull()
    val fahrenheit = (o[Opt.UNIT] ?: defaultUnit()) == "F"
    val base = textBase(o)
    if (lat == null || lon == null) {
        Box(modifier.fillMaxSize().tap(onConfigure), contentAlignment = Alignment.Center) {
            Text("Tap to set a location", style = base.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center)
        }
        return
    }
    var refreshes by remember { mutableIntStateOf(0) }
    val report by produceState(Weather.cached(context, lat, lon, fahrenheit), lat, lon, fahrenheit, refreshes) {
        while (true) {
            if (!Weather.isFresh(value) || refreshes > 0) Weather.fetch(context, lat, lon, fahrenheit)?.let { value = it }
            delay(30 * 60 * 1000L)
        }
    }
    val r = report
    BoxWithConstraints(modifier.fillMaxSize().tap { refreshes++ }) {
        if (r == null) {
            Text("Loading weather…", style = base.copy(fontSize = 14.sp), modifier = Modifier.align(Alignment.Center))
            return@BoxWithConstraints
        }
        val days = (o[Opt.DAYS] ?: "4").toIntOrNull()?.coerceIn(0, 5) ?: 4
        val showForecast = days > 0 && maxHeight > 110.dp
        val density = LocalDensity.current
        val tempSize = with(density) { minOf(maxHeight.toPx() * (if (showForecast) 0.3f else 0.45f), maxWidth.toPx() * 0.22f).toSp() }
        val glyph = with(density) { tempSize.toDp() } * 1.1f
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WeatherGlyph(r.code, base.color, Modifier.size(glyph))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("${r.temperature.roundToInt()}°", style = base.copy(fontSize = tempSize, lineHeight = tempSize), maxLines = 1)
                    val today = r.days.firstOrNull()
                    Text(
                        Weather.describe(r.code) + (today?.let { "  ${it.max.roundToInt()}° / ${it.min.roundToInt()}°" } ?: ""),
                        style = base.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    o[Opt.PLACE]?.let {
                        Text(it, style = base.copy(fontSize = 11.sp, color = base.color.copy(alpha = 0.75f)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (showForecast) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    r.days.drop(1).take(days).forEach { d ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(d.date.format(DateTimeFormatter.ofPattern("EEE")), style = base.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium))
                            WeatherGlyph(d.code, base.color, Modifier.size(22.dp))
                            Text("${d.max.roundToInt()}°", style = base.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium))
                        }
                    }
                }
            }
        }
    }
}

/** Line-drawn weather symbols, so no icon font or images are needed. */
@Composable
private fun WeatherGlyph(code: Int, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val width = s * 0.07f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(s * x1, s * y1), Offset(s * x2, s * y2), width, StrokeCap.Round)
        fun sun(cx: Float, cy: Float, r: Float) {
            drawCircle(color, s * r, Offset(s * cx, s * cy), style = Stroke(width))
            for (i in 0 until 8) {
                val a = i * PI / 4
                line(
                    cx + r * 1.45f * cos(a).toFloat(), cy + r * 1.45f * sin(a).toFloat(),
                    cx + r * 1.85f * cos(a).toFloat(), cy + r * 1.85f * sin(a).toFloat(),
                )
            }
        }
        fun cloud(dy: Float = 0f) {
            drawCircle(color, s * 0.17f, Offset(s * 0.36f, s * (0.5f + dy)), style = Stroke(width))
            drawCircle(color, s * 0.22f, Offset(s * 0.58f, s * (0.42f + dy)), style = Stroke(width))
            line(0.2f, 0.67f + dy, 0.8f, 0.67f + dy)
        }
        when (code) {
            0, 1 -> sun(0.5f, 0.5f, 0.2f)
            2 -> {
                sun(0.35f, 0.35f, 0.13f)
                cloud(0.08f)
            }
            45, 48 -> for (i in 0..2) line(0.15f, 0.35f + i * 0.15f, 0.85f, 0.35f + i * 0.15f)
            in 51..67, in 80..82 -> {
                cloud(-0.1f)
                for (i in 0..2) line(0.32f + i * 0.16f, 0.7f, 0.28f + i * 0.16f, 0.85f)
            }
            in 71..77, 85, 86 -> {
                cloud(-0.1f)
                for (i in 0..2) drawCircle(color, s * 0.035f, Offset(s * (0.32f + i * 0.16f), s * 0.8f))
            }
            in 95..99 -> {
                cloud(-0.1f)
                line(0.52f, 0.62f, 0.44f, 0.78f)
                line(0.44f, 0.78f, 0.56f, 0.78f)
                line(0.56f, 0.78f, 0.48f, 0.94f)
            }
            else -> cloud()
        }
    }
}

// ---- Agenda ----

private data class Event(val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean, val color: Int)

@Composable
private fun AgendaWidget(o: Map<String, String>, modifier: Modifier) {
    val context = LocalContext.current
    val base = textBase(o)
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (!granted) {
        Box(modifier.fillMaxSize().tap { ask.launch(Manifest.permission.READ_CALENDAR) }, contentAlignment = Alignment.Center) {
            Text("Tap to show your calendar", style = base.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center)
        }
        return
    }
    val days = o[Opt.DAYS]?.toIntOrNull() ?: 3
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                changes++
            }
        }
        context.contentResolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val now by rememberMinute()
    val events by produceState(emptyList<Event>(), days, changes, now.minute / 15) {
        value = withContext(Dispatchers.IO) { queryEvents(context, days) }
    }
    val timeFormat = remember(context) { DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a") }
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d")), style = base.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
        if (events.isEmpty()) {
            Text(
                "Nothing in the next $days day${if (days == 1) "" else "s"}",
                style = base.copy(fontSize = 13.sp, color = base.color.copy(alpha = 0.8f)),
            )
        }
        events.forEach { e ->
            Row(
                Modifier.fillMaxWidth().tap {
                    context.startSafely(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.id)))
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(4.dp).height(30.dp).clip(CircleShape).background(Color(e.color or 0xFF000000.toInt())))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(e.title, style = base.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val start = LocalDateTime.ofInstant(Instant.ofEpochMilli(e.begin), ZoneId.systemDefault())
                    val dayLabel = when (start.toLocalDate()) {
                        LocalDate.now() -> "Today"
                        LocalDate.now().plusDays(1) -> "Tomorrow"
                        else -> start.format(DateTimeFormatter.ofPattern("EEE"))
                    }
                    Text(
                        if (e.allDay) "$dayLabel · all day" else "$dayLabel · ${start.format(timeFormat)}",
                        style = base.copy(fontSize = 11.sp, color = base.color.copy(alpha = 0.8f)),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun queryEvents(context: Context, days: Int): List<Event> = runCatching {
    val now = System.currentTimeMillis()
    val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
    ContentUris.appendId(builder, now)
    ContentUris.appendId(builder, now + days * 24L * 60 * 60 * 1000)
    val projection = arrayOf(
        CalendarContract.Instances.EVENT_ID,
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.END,
        CalendarContract.Instances.ALL_DAY,
        CalendarContract.Instances.DISPLAY_COLOR,
    )
    context.contentResolver.query(builder.build(), projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
        val list = ArrayList<Event>()
        while (c.moveToNext() && list.size < 8) {
            if (c.getLong(3) < now) continue
            list += Event(c.getLong(0), c.getString(1) ?: "(No title)", c.getLong(2), c.getLong(3), c.getInt(4) == 1, c.getInt(5))
        }
        list
    }.orEmpty()
}.getOrDefault(emptyList())

// ---- Photo ----

@Composable
private fun PhotoWidget(o: Map<String, String>, onOptions: ((Map<String, String>) -> Map<String, String>) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val pick = rememberPhotoPicker(onOptions)
    val uri = o[Opt.URI]
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val px = with(LocalDensity.current) { maxOf(maxWidth, maxHeight).toPx().roundToInt().coerceIn(64, 1600) }
        val bitmap by produceState<ImageBitmap?>(null, uri, px) {
            value = uri?.let { loadImage(context, Uri.parse(it), px) }
        }
        val b = bitmap
        if (b != null) {
            Image(
                b, contentDescription = null,
                contentScale = if (o[Opt.FIT] == "FIT") ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize().tap(pick), contentAlignment = Alignment.Center) {
                Text("Tap to choose a photo", style = OnWallpaperText.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center)
            }
        }
    }
}

/** Opens the system photo picker and saves the choice (with lasting read access) to options. */
@Composable
fun rememberPhotoPicker(onOptions: ((Map<String, String>) -> Map<String, String>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val update by rememberUpdatedState(onOptions)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            update { it + (Opt.URI to uri.toString()) }
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

private suspend fun loadImage(context: Context, uri: Uri, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = maxPx.toFloat() / maxOf(w, h)
            if (scale < 1f) decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        }.asImageBitmap()
    }.onFailure { EventLog.log(EventLog.Tag.ERR, "photo widget couldn't load $uri: $it") }.getOrNull()
}

// ---- Note ----

@Composable
private fun NoteWidget(o: Map<String, String>, onOptions: ((Map<String, String>) -> Map<String, String>) -> Unit, modifier: Modifier) {
    var text by remember { mutableStateOf(o[Opt.TEXT] ?: "") }
    val update by rememberUpdatedState(onOptions)
    LaunchedEffect(text) {
        if (text == (o[Opt.TEXT] ?: "")) return@LaunchedEffect
        delay(600) // save once typing pauses
        update { it + (Opt.TEXT to text) }
    }
    val size = when (o[Opt.SIZE]) {
        "S" -> 13.sp
        "L" -> 22.sp
        else -> 16.sp
    }
    val base = textBase(o).copy(fontSize = size, lineHeight = size * 1.3f, fontWeight = FontWeight.Normal, textAlign = textAlign(o))
    BasicTextField(
        value = text,
        onValueChange = { text = it },
        textStyle = base,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier.fillMaxSize(),
        decorationBox = { inner ->
            if (text.isEmpty()) Text("Write a note…", style = base.copy(color = base.color.copy(alpha = 0.6f)))
            inner()
        },
    )
}

// ---- Battery ----

@Composable
private fun BatteryWidget(o: Map<String, String>, modifier: Modifier) {
    val context = LocalContext.current
    var level by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                level = if (raw >= 0 && scale > 0) raw * 100 / scale else -1
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            }
        }
        // Sticky broadcast: delivers the current level straight away.
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val base = textBase(o).copy(fontWeight = FontWeight.Medium)
    val fill = if (charging) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
    BoxWithConstraints(
        modifier.fillMaxSize().tap { context.startSafely(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) },
        contentAlignment = Alignment.Center,
    ) {
        val label = if (level >= 0) "$level%" else "–"
        when (o[Opt.STYLE] ?: "RING") {
            "BAR" -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(label, style = base.copy(fontSize = 22.sp))
                    if (charging) Text("  Charging", style = base.copy(fontSize = 12.sp))
                }
                Spacer(Modifier.height(6.dp))
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
                    if (level > 0) drawRoundRect(fill, size = Size(size.width * level / 100f, size.height), cornerRadius = CornerRadius(size.height / 2))
                }
            }
            "TEXT" -> {
                val sp = with(LocalDensity.current) { minOf(maxHeight.toPx() * 0.5f, maxWidth.toPx() * 0.35f).toSp() }
                Column(horizontalAlignment = align(o)) {
                    Text(label, style = base.copy(fontSize = sp, fontWeight = FontWeight.Light))
                    if (charging) Text("Charging", style = base.copy(fontSize = 12.sp))
                }
            }
            else -> {
                val ring: Dp = minOf(maxWidth, maxHeight) * 0.85f
                Box(Modifier.size(ring), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = size.minDimension * 0.1f
                        val inset = stroke / 2
                        val arc = Size(size.width - stroke, size.height - stroke)
                        drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                        if (level >= 0) drawArc(fill, -90f, 360f * level / 100f, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, style = base.copy(fontSize = 18.sp))
                        if (charging) Text("Charging", style = base.copy(fontSize = 10.sp))
                    }
                }
            }
        }
    }
}

// ---- Search ----

@Composable
private fun SearchWidget(onSearch: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f))
            .clickable(onClick = onSearch)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text("Search apps", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
