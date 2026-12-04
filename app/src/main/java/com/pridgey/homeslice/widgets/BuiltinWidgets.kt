package com.pridgey.homeslice.widgets

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pridgey.homeslice.home.Builtin
import com.pridgey.homeslice.ui.OnWallpaperText
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
fun BuiltinWidget(builtin: Builtin, modifier: Modifier = Modifier) {
    when (builtin) {
        Builtin.CLOCK -> ClockWidget(modifier)
        Builtin.BATTERY -> BatteryWidget(modifier)
    }
}

/** Time and date that scale to whatever space the widget is given. */
@Composable
private fun ClockWidget(modifier: Modifier) {
    val context = LocalContext.current
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
        }
    }
    val timeFormat = remember(context) {
        DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm")
    }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEEE, MMMM d") }
    BoxWithConstraints(modifier.fillMaxSize().padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
        val density = LocalDensity.current
        // Size the time from both dimensions so it fits a 2x1 as well as a 6x3.
        val timePx = with(density) { minOf(maxHeight.toPx() * 0.6f, maxWidth.toPx() * 0.3f) }
        val timeSp = with(density) { timePx.toSp() }
        val dateSp = with(density) { (timePx * 0.24f).coerceIn(12.dp.toPx(), 24.dp.toPx()).toSp() }
        val showDate = maxHeight > 72.dp
        Column(verticalArrangement = Arrangement.Center) {
            Text(
                now.format(timeFormat),
                style = MaterialTheme.typography.displayLarge.merge(OnWallpaperText)
                    .copy(fontSize = timeSp, lineHeight = timeSp, fontWeight = FontWeight.Light),
                maxLines = 1,
            )
            if (showDate) {
                Text(
                    now.format(dateFormat),
                    style = MaterialTheme.typography.titleMedium.merge(OnWallpaperText)
                        .copy(fontSize = dateSp, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Battery level as a ring, with the percentage inside. Updates from the system broadcast. */
@Composable
private fun BatteryWidget(modifier: Modifier) {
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
        // The battery broadcast is sticky, so this also delivers the current level right away.
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val track = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
    val fill = if (charging) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val ring = minOf(maxWidth, maxHeight) * 0.8f
        Box(Modifier.size(ring), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = size.minDimension * 0.1f
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                if (level >= 0) {
                    drawArc(
                        fill, -90f, 360f * level / 100f, false, Offset(inset, inset), arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (level >= 0) "$level%" else "–",
                    style = MaterialTheme.typography.titleLarge.merge(OnWallpaperText).copy(fontWeight = FontWeight.Medium),
                )
                if (charging) {
                    Text("Charging", style = MaterialTheme.typography.labelSmall.merge(OnWallpaperText).copy(color = Color.White.copy(alpha = 0.85f)))
                }
            }
        }
    }
}
