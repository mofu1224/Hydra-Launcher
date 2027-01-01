package dev.hydralauncher

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.Date
import java.util.Locale

private data class DeviceStatus(
    val time: String,
    val date: String,
    val nextAlarm: String?,
    val battery: Int?,
    val charging: Boolean,
)

private fun readStatus(context: Context, battery: Intent?): DeviceStatus {
    val now = Date()
    fun pattern(skeleton: String) = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
    val alarm = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime
    val alarmPattern = pattern(if (DateFormat.is24HourFormat(context)) "EEEHm" else "EEEhm")
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    return DeviceStatus(
        time = DateFormat.getTimeFormat(context).format(now),
        date = DateFormat.format(pattern("MMMdEEE"), now).toString(),
        nextAlarm = alarm?.let { DateFormat.format(alarmPattern, it).toString() },
        battery = if (level >= 0 && scale > 0) level * 100 / scale else null,
        charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
    )
}

@Composable
private fun rememberDeviceStatus(): DeviceStatus {
    val context = LocalContext.current
    var battery by remember { mutableStateOf<Intent?>(null) }
    var status by remember { mutableStateOf(readStatus(context, null)) }
    LifecycleStartEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_BATTERY_CHANGED) battery = intent
                status = readStatus(context, battery)
            }
        }
        val events = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
        }
        // Battery status is sticky, so registering also delivers a first reading.
        context.registerReceiver(receiver, events)
        status = readStatus(context, battery)
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }
    return status
}

/** The digits carry the clock; an AM or PM marker only accompanies them. */
private fun clockText(time: String) = buildAnnotatedString {
    val digits = Regex("[0-9].*[0-9]").find(time)?.range ?: time.indices
    val small = SpanStyle(fontSize = 0.36.em)
    withStyle(small) { append(time.substring(0, digits.first)) }
    append(time.substring(digits))
    withStyle(small) { append(time.substring(digits.last + 1)) }
}

/** The clock and what goes with it. Everything here only informs; tapping a part opens the app behind it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatusHeader(
    compact: Boolean,
    onOpenAlarms: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenBattery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = rememberDeviceStatus()
    val palette = LocalPalette.current
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Spacer(
                Modifier.padding(vertical = 7.dp).width(7.dp).fillMaxHeight()
                    .background(palette.accent).border(1.dp, if (palette === DarkPalette) palette.accent else palette.onAccent),
            )
            val clockPress = remember { MutableInteractionSource() }
            // Past this size the clock would take room from the apps without becoming any easier to read.
            val clockSize = with(LocalDensity.current) {
                (if (compact) 36.sp else 60.sp).toDp().coerceAtMost(if (compact) 44.dp else 76.dp).toSp()
            }
            BasicText(
                text = remember(status.time) { clockText(status.time) },
                style = TextStyle(
                    color = palette.text,
                    fontSize = clockSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = TechFont,
                    fontFeatureSettings = "tnum",
                    lineHeight = 1.em,
                ),
                maxLines = 1,
                modifier = Modifier.interactive(clockPress).clickable(
                    clockPress, null, onClickLabel = stringResource(R.string.open_clock), onClick = onOpenAlarms,
                ).padding(horizontal = 9.dp),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Detail(status.date, stringResource(R.string.open_calendar), onClick = onOpenCalendar)
            status.battery?.let { level ->
                val charging = if (status.charging) " ${stringResource(R.string.charging)}" else ""
                Detail("$level%$charging", stringResource(R.string.open_battery), onClick = onOpenBattery) { BatteryGauge(level) }
            }
            status.nextAlarm?.let {
                Detail(it, stringResource(R.string.open_clock), stringResource(R.string.alarm_at, it), onOpenAlarms) {
                    LineIcon(R.drawable.ic_alarm, null, Modifier.size(14.dp), palette.muted)
                }
            }
        }
    }
}

@Composable
private fun Detail(
    text: String,
    action: String,
    description: String = text,
    onClick: () -> Unit,
    mark: (@Composable () -> Unit)? = null,
) {
    val press = remember { MutableInteractionSource() }
    Row(
        Modifier.interactive(press).clickable(press, null, onClickLabel = action, onClick = onClick)
            .semantics { contentDescription = description }.padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        mark?.invoke()
        Label(text, Modifier.clearAndSetSemantics { }, color = LocalPalette.current.muted, size = 14.sp, weight = FontWeight.Medium, font = TechFont)
    }
}

private const val GAUGE_STEPS = 10

@Composable
private fun BatteryGauge(level: Int) {
    val palette = LocalPalette.current
    val dock = DarkPalette
    Spacer(
        Modifier.size(width = 45.dp, height = 12.dp).background(palette.dock).drawBehind {
            val inset = 2.dp.toPx()
            val step = (size.width - inset) / GAUGE_STEPS
            repeat(GAUGE_STEPS) { index ->
                drawRect(
                    // Rounding up keeps one step lit until the battery is truly empty.
                    if (index * 100 < level * GAUGE_STEPS) palette.accent else dock.soft,
                    Offset(inset + index * step, inset),
                    Size(step - 1.5.dp.toPx(), size.height - 2 * inset),
                )
            }
        },
    )
}

@Composable
fun IconButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(42.dp).interactive(press).clickable(press, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LineIcon(icon, description) }
}
