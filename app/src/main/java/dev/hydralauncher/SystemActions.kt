package dev.hydralauncher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

class AppShortcut(val info: ShortcutInfo, val label: String, val icon: AppIcon?)

/** Everything that hands control to another app. Failures are reported, never thrown. */
class SystemActions(private val context: Context, private val onMessage: (Int) -> Unit) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)

    /** [from] is the icon's place in the window; the app opens out of it where Android allows (17 plays its own animation). */
    fun launch(app: AppEntry, from: Rect? = null) = attempt(R.string.error_launch) {
        val opening = from?.let(::openingFrom)
        if (app.shortcut != null) {
            launcherApps.startShortcut(app.shortcut, from, opening)
        } else {
            launcherApps.startMainActivity(app.component, app.user, from, opening)
        }
    }

    private fun openingFrom(place: Rect): Bundle? {
        val window = (context as? Activity)?.window?.decorView ?: return null
        return ActivityOptions.makeClipRevealAnimation(window, place.left, place.top, place.width(), place.height()).toBundle()
    }

    fun showAppInfo(app: AppEntry) = attempt(R.string.error_launch) {
        launcherApps.startAppDetailsActivity(app.component, app.user, null, null)
    }

    fun uninstall(app: AppEntry) = open(
        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.packageName, null))
            .putExtra(Intent.EXTRA_USER, app.user),
    )

    /** Android only reveals shortcuts to the default home app. */
    fun shortcuts(app: AppEntry): List<AppShortcut> {
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val query = ShortcutQuery()
            .setActivity(app.component)
            .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC or ShortcutQuery.FLAG_MATCH_MANIFEST)
        val found = try {
            launcherApps.getShortcuts(query, app.user).orEmpty()
        } catch (_: IllegalStateException) {
            emptyList() // The profile is locked or paused.
        }
        return found.filter(ShortcutInfo::isEnabled)
            .sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
            .map { shortcut ->
                AppShortcut(
                    info = shortcut,
                    label = (shortcut.shortLabel ?: shortcut.longLabel ?: shortcut.id).toString(),
                    icon = shortcutIcon(shortcut),
                )
            }
    }

    fun launch(shortcut: AppShortcut) = attempt(R.string.error_launch) {
        launcherApps.startShortcut(shortcut.info, null, null)
    }

    /** The shortcut or widget another app asks to put on the home screen, if [intent] carries one. */
    fun pinRequest(intent: Intent): LauncherApps.PinItemRequest? {
        if (intent.action != LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT &&
            intent.action != LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET
        ) return null
        return launcherApps.getPinItemRequest(intent)?.takeIf {
            it.isValid && (it.shortcutInfo != null || it.getAppWidgetProviderInfo(context) != null)
        }
    }

    fun shortcutIcon(shortcut: ShortcutInfo): AppIcon? {
        val metrics = context.resources.displayMetrics
        val size = (32 * metrics.density).toInt()
        return try {
            launcherApps.getShortcutIconDrawable(shortcut, metrics.densityDpi)?.let { AppIcon(it.toBitmap(size, size).asImageBitmap()) }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    fun accept(request: LauncherApps.PinItemRequest) = attempt(R.string.error_shortcut) {
        if (!request.accept()) onMessage(R.string.error_shortcut)
    }

    fun openNotificationAccess() = open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    /** Android offers no public way to do this, but has kept this one working for home apps. */
    @SuppressLint("PrivateApi", "WrongConstant")
    fun openNotifications() {
        try {
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel")
                .invoke(context.getSystemService("statusbar"))
        } catch (_: ReflectiveOperationException) {
            onMessage(R.string.error_notifications)
        }
    }

    fun openAlarms() = open(Intent(AlarmClock.ACTION_SHOW_ALARMS))

    fun openBattery() = open(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))

    fun openCalendar() = open(
        Intent(
            Intent.ACTION_VIEW,
            CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
                .appendPath(System.currentTimeMillis().toString()).build(),
        ),
    )

    fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
        // Newer versions confirm this themselves.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) onMessage(R.string.copied)
    }

    fun searchWeb(query: String) = open(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query))

    fun openHomeSettings() = open(Intent(Settings.ACTION_HOME_SETTINGS))

    fun isDefaultHome(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.let { ComponentName(it.packageName, it.name) } ==
            ComponentName(context, MainActivity::class.java)
    }

    private fun open(intent: Intent) = attempt(R.string.error_no_handler) {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Returns whether [action] went through. */
    private fun attempt(error: Int, action: () -> Unit): Boolean {
        try {
            action()
            return true
        } catch (_: ActivityNotFoundException) {
            onMessage(error)
        } catch (_: SecurityException) {
            onMessage(error)
        } catch (_: IllegalStateException) {
            onMessage(error)
        }
        return false
    }
}
