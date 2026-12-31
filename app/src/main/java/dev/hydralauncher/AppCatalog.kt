package dev.hydralauncher

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.LauncherApps.ShortcutQuery
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

data class AppEntry(
    val key: String,
    val label: String,
    val section: String,
    val terms: SearchTerms,
    val component: ComponentName,
    val user: UserHandle,
    val icon: AppIcon?,
    /** Set for something another app added to the home screen; null for an app itself. */
    val shortcut: ShortcutInfo? = null,
    /** When the app first arrived on this device, or 0 if unknown. */
    val installed: Long = 0,
) {
    fun named(name: String) = copy(
        label = name,
        section = sectionOf(name),
        terms = SearchTerms(name, component.packageName, originalName = label),
    )
}

/** The order apps are listed in, for the current language. */
fun appOrder(): Comparator<AppEntry> = compareBy<AppEntry, String>(sectionOrder) { it.section }
    .thenBy(Collator.getInstance()) { it.label }
    .thenBy { it.key }

private const val ICON_DP = 56
private const val SHORTCUT_MARK = "shortcut:"

class AppCatalog(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val icons = ConcurrentHashMap<String, AppIcon>()

    /** What [icons] was drawn with. Only [load] changes these. */
    @Volatile
    private var style: IconStyle? = null
    private var pack: IconPack? = null

    /** Set when the icon pack itself was installed, updated or removed. */
    @Volatile
    private var packChanged = false

    @Volatile
    private var shortcutPackages = emptySet<String>()

    /** Emits whenever the installed apps or profiles change. */
    fun changes(): Flow<Unit> = callbackFlow {
        fun changed(vararg packages: String) {
            packages.forEach { name -> icons.keys.removeIf { it.startsWith("$name/") } }
            if ((style as? IconStyle.Pack)?.packageName in packages) packChanged = true
            trySend(Unit)
        }
        val callback = object : LauncherApps.Callback() {
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = changed(*names)
            override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = changed(*names)
            override fun onPackagesSuspended(names: Array<out String>, user: UserHandle) = changed(*names)
            override fun onPackagesUnsuspended(names: Array<out String>, user: UserHandle) = changed(*names)
            override fun onShortcutsChanged(name: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
                // Apps update shortcuts all the time; only the pinned ones are on this screen.
                if (name !in shortcutPackages && shortcuts.none(ShortcutInfo::isPinned)) return
                icons.keys.removeIf { it.startsWith("$name/$SHORTCUT_MARK") }
                trySend(Unit)
            }
        }
        val profileReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = changed()
        }
        val profileEvents = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
        }
        launcherApps.registerCallback(callback, android.os.Handler(android.os.Looper.getMainLooper()))
        ContextCompat.registerReceiver(context, profileReceiver, profileEvents, ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitClose {
            launcherApps.unregisterCallback(callback)
            context.unregisterReceiver(profileReceiver)
        }
    }.conflate()

    /**
     * Reports the list as soon as labels are known, then again once every icon is loaded.
     * After a change of [iconStyle] it reports only once, so the old icons stay up until the new ones are ready.
     */
    suspend fun load(iconStyle: IconStyle, onResult: (List<AppEntry>) -> Unit) {
        val restyled = style != null && (style != iconStyle || packChanged)
        val found = withContext(Dispatchers.IO) {
            if (style != iconStyle || packChanged) {
                packChanged = false
                style = iconStyle
                pack = (iconStyle as? IconStyle.Pack)?.let { IconPack.open(context, it.packageName) }
                icons.clear()
            }
            val apps = launcherApps.profiles
                .flatMap { user -> launcherApps.getActivityList(null, user) }
                .filter { it.componentName.packageName != context.packageName }
                .map { info -> Found(info.toEntry()) { size, density -> info.styledIcon(size, density) } }
            val shortcuts = launcherApps.profiles.flatMap { pinnedShortcuts(it) }
                .map { info ->
                    Found(info.toEntry()) { size, density ->
                        plainIcon(launcherApps.getShortcutBadgedIconDrawable(info, density), size)
                    }
                }
            shortcutPackages = shortcuts.mapTo(HashSet()) { it.entry.component.packageName }
            (apps + shortcuts).sortedWith(compareBy(appOrder(), Found::entry))
        }
        if (!restyled) onResult(found.map { it.entry })
        val complete = coroutineScope {
            // Icons of one app can share what they are drawn from, and drawing that on two threads at once garbles it.
            found.groupBy { it.entry.component.packageName }.values.map { sameApp ->
                async(Dispatchers.IO) {
                    sameApp.map { (entry, icon) -> entry.key to (entry.icon ?: loadIcon(entry.key, icon)) }
                }
            }.awaitAll().flatten().toMap()
        }
        onResult(found.map { (entry, _) -> entry.copy(icon = complete[entry.key]) })
    }

    private data class Found(val entry: AppEntry, val icon: (size: Int, density: Int) -> AppIcon)

    /** Android keeps the list of pinned shortcuts, and only shows it to the default home app. */
    private fun pinnedShortcuts(user: UserHandle, packageName: String? = null): List<ShortcutInfo> {
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val query = ShortcutQuery().setQueryFlags(ShortcutQuery.FLAG_MATCH_PINNED).setPackage(packageName)
        return try {
            launcherApps.getShortcuts(query, user).orEmpty()
        } catch (_: IllegalStateException) {
            emptyList() // The profile is locked or paused.
        } catch (_: SecurityException) {
            emptyList() // Another home app took over in the meantime.
        }
    }

    /** Returns false if Android refused. */
    fun removeShortcut(shortcut: ShortcutInfo): Boolean = try {
        val kept = pinnedShortcuts(shortcut.userHandle, shortcut.`package`).map(ShortcutInfo::getId) - shortcut.id
        launcherApps.pinShortcuts(shortcut.`package`, kept, shortcut.userHandle)
        true
    } catch (_: IllegalStateException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** The phone, messaging, browser and camera apps, as far as they exist. */
    fun suggestedPins(apps: List<AppEntry>): List<String> = listOf(
        Intent(Intent.ACTION_DIAL),
        Intent(Intent.ACTION_SENDTO, "smsto:".toUri()),
        Intent(Intent.ACTION_VIEW, "https://example.com".toUri()),
        Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
    ).mapNotNull { intent ->
        val packageName = context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
        apps.firstOrNull { it.shortcut == null && it.component.packageName == packageName }?.key
    }.distinct()

    private fun LauncherActivityInfo.toEntry(): AppEntry {
        val name = label.toString().ifBlank { componentName.packageName }
        val key = "${componentName.flattenToString()}#${userManager.getSerialNumberForUser(user)}"
        return AppEntry(
            key = key,
            label = name,
            section = sectionOf(name),
            terms = SearchTerms(name, componentName.packageName),
            component = componentName,
            user = user,
            icon = icons[key],
            installed = firstInstallTime,
        )
    }

    private fun ShortcutInfo.toEntry(): AppEntry {
        val name = (shortLabel ?: longLabel ?: id).toString()
        // Ids are free text; encoding keeps them safe in the line-based preferences.
        val key = "$`package`/$SHORTCUT_MARK${Uri.encode(id)}#${userManager.getSerialNumberForUser(userHandle)}"
        return AppEntry(
            key = key,
            label = name,
            section = sectionOf(name),
            terms = SearchTerms(name, `package`),
            component = activity ?: ComponentName(`package`, ""),
            user = userHandle,
            icon = icons[key],
            shortcut = this,
        )
    }

    private fun loadIcon(key: String, icon: (size: Int, density: Int) -> AppIcon): AppIcon {
        val metrics = context.resources.displayMetrics
        return icon((ICON_DP * metrics.density).toInt(), metrics.densityDpi).also { icons[key] = it }
    }

    private fun LauncherActivityInfo.styledIcon(size: Int, density: Int): AppIcon {
        pack?.icon(componentName, density)?.let {
            return plainIcon(context.packageManager.getUserBadgedIcon(it, user), size)
        }
        // A tint would turn the badge of a work app into a blob, so those only lose their color.
        if (style == IconStyle.Monochrome && user == Process.myUserHandle()) {
            symbolIcon(getIcon(density), size)?.let { return it }
        }
        return plainIcon(getBadgedIcon(density), size)
    }

    private fun plainIcon(drawable: Drawable?, size: Int): AppIcon {
        val source = drawable ?: Color.GRAY.toDrawable()
        if (style == IconStyle.Monochrome) return grayIcon(source, size)
        return AppIcon(source.toBitmap(size, size, Bitmap.Config.ARGB_8888).asImageBitmap())
    }
}
