package dev.hydralauncher

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

private const val HOST_ID = 1
private const val CONFIGURE_REQUEST = 1

/**
 * Owns widget ids from allocation to deletion. Adding one takes up to two system screens
 * (permission, then the widget's own setup); cancelling either releases the id.
 */
class WidgetController(private val activity: ComponentActivity, private val viewModel: LauncherViewModel) {
    private val manager = AppWidgetManager.getInstance(activity)
    private val host = AppWidgetHost(activity.applicationContext, HOST_ID)
    private var pendingId: Int? = null

    /** Set while adding a widget another app asked for; that app is told once it is in place. */
    private var pendingRequest: LauncherApps.PinItemRequest? = null

    private val bindRequest = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        pendingId?.let { id -> if (it.resultCode == Activity.RESULT_OK) configure(id) else discard(id) }
    }

    init {
        // An id can be orphaned if the process dies while one of the system screens is open.
        (host.appWidgetIds.toSet() - viewModel.preferences.widgets.toSet()).forEach(host::deleteAppWidgetId)
    }

    fun start() = host.startListening()

    fun stop() = host.stopListening()

    fun providers(): List<AppWidgetProviderInfo> = manager.installedProviders
        .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
        .sortedWith(compareBy({ foldText(appName(it)) }, { foldText(it.loadLabel(activity.packageManager)) }))

    fun info(id: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(id)

    fun name(info: AppWidgetProviderInfo): String = info.loadLabel(activity.packageManager)

    fun appName(info: AppWidgetProviderInfo): String = with(activity.packageManager) {
        runCatching { getApplicationLabel(getApplicationInfo(info.provider.packageName, 0)).toString() }
            .getOrDefault(info.provider.packageName)
    }

    fun createView(id: Int): AppWidgetHostView = host.createView(activity, id, info(id))

    fun add(provider: AppWidgetProviderInfo, request: LauncherApps.PinItemRequest? = null) {
        val id = host.allocateAppWidgetId()
        pendingId = id
        pendingRequest = request
        if (manager.bindAppWidgetIdIfAllowed(id, provider.profile, provider.provider, null)) {
            configure(id)
            return
        }
        bindRequest.launch(
            Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, provider.profile),
        )
    }

    fun remove(id: Int) {
        if (viewModel.removeWidget(id)) host.deleteAppWidgetId(id)
    }

    fun onActivityResult(requestCode: Int, resultCode: Int) {
        if (requestCode != CONFIGURE_REQUEST) return
        pendingId?.let { id -> if (resultCode == Activity.RESULT_OK) finish(id) else discard(id) }
    }

    private fun configure(id: Int) {
        val info = info(id)
        if (info == null) {
            fail(id)
        } else if (info.configure == null || info.setupIsOptional() || pendingRequest != null) {
            // An app that asks for its own widget takes care of the setup.
            finish(id)
        } else {
            try {
                host.startAppWidgetConfigureActivityForResult(activity, id, 0, CONFIGURE_REQUEST, null)
            } catch (_: ActivityNotFoundException) {
                fail(id)
            } catch (_: SecurityException) {
                fail(id)
            }
        }
    }

    private fun AppWidgetProviderInfo.setupIsOptional(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val optional = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or
            AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        return widgetFeatures and optional == optional
    }

    private fun finish(id: Int) {
        val request = pendingRequest
        pendingId = null
        pendingRequest = null
        if (!viewModel.addWidget(id)) {
            host.deleteAppWidgetId(id)
            return
        }
        try {
            request?.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) })
        } catch (_: IllegalStateException) {
            // The app stopped waiting. The widget works without it knowing.
        }
    }

    private fun fail(id: Int) {
        viewModel.toast(R.string.error_widget)
        discard(id)
    }

    private fun discard(id: Int) {
        pendingId = null
        pendingRequest = null
        host.deleteAppWidgetId(id)
    }
}
