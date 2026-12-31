package dev.hydralauncher

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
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

@Composable
fun StatusHeader(
    dark: Boolean,
    onThemeChange: (Boolean) -> Unit,
    onOpenAlarms: () -> Unit,
    onOpenCalendar: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val status = rememberDeviceStatus()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            val clockPress = remember { MutableInteractionSource() }
            Label(
                text = status.time,
                size = 36.sp,
                modifier = Modifier.interactive(clockPress).clickable(
                    clockPress, null, onClickLabel = stringResource(R.string.open_clock), onClick = onOpenAlarms,
                ),
            )
            val datePress = remember { MutableInteractionSource() }
            val details = listOfNotNull(
                status.date,
                status.battery?.let { if (status.charging) "$it% ${stringResource(R.string.charging)}" else "$it%" },
                status.nextAlarm?.let { stringResource(R.string.alarm_at, it) },
            )
            Label(
                text = details.joinToString("  ·  "),
                color = LocalPalette.current.muted,
                modifier = Modifier.interactive(datePress).clickable(
                    datePress, null, onClickLabel = stringResource(R.string.open_calendar), onClick = onOpenCalendar,
                ).padding(vertical = 4.dp),
            )
        }
        val themePress = remember { MutableInteractionSource() }
        val themeState = stringResource(if (dark) R.string.state_dark else R.string.state_light)
        Box(
            Modifier.size(42.dp).interactive(themePress)
                .toggleable(dark, themePress, null, role = Role.Switch, onValueChange = onThemeChange)
                .semantics { stateDescription = themeState },
            contentAlignment = Alignment.Center,
        ) {
            LineIcon(
                if (dark) R.drawable.ic_sun else R.drawable.ic_moon,
                stringResource(if (dark) R.string.theme_to_light else R.string.theme_to_dark),
            )
        }
        IconButton(R.drawable.ic_tune, stringResource(R.string.settings), onOpenSettings)
    }
}

@Composable
fun IconButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(42.dp).interactive(press).clickable(press, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { LineIcon(icon, description) }
}
