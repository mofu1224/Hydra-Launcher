package dev.hydralauncher

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.view.WindowInsets
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.lang.reflect.Proxy
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLauncherApps

/**
 * Draws the real home screen at several sizes and checks that the pinned apps fit on it and that the index leads to
 * every other app. Sizes leave out the system bars, which don't exist here. Pictures land in build/ui-screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30])
class HomeScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<MainActivity>
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val names = listOf(
        "Alarm", "Books", "Camera", "Drive", "Earth", "Files", "Gmail", "Home", "Instagram", "Journal", "Keep", "LINE",
        "Maps", "Notes", "Outlook", "Photos", "Radio", "Slack", "Tasks", "Uber", "Voice", "Weather", "YouTube", "Zoom",
        "カメラ", "さくら", "タイマー", "ノート", "はなび", "まんが", "やさい", "ラジオ", "天気", "銀行",
    )

    /** AndroidX keeps the first test's Application in a static field, and with it that test's preferences. */
    @Before
    fun forgetPreviousApplication() {
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance")
            .apply { isAccessible = true }.set(null, null)
    }

    private fun key(index: Int) = "test.app/test.app.A$index#0"

    private fun open(apps: Int, pins: Int, widgets: Int, height: WidgetHeight = WidgetHeight.LARGE, dark: Boolean = false) {
        // androidx.core declares this for the app; a real install grants it.
        shadowOf(app).grantPermissions("${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val launcherApps = shadowOf(app.getSystemService(LauncherApps::class.java))
        val create = LauncherActivityInfo::class.java
            .getDeclaredConstructor(Context::class.java, ActivityInfo::class.java, UserHandle::class.java)
            .apply { isAccessible = true }
        repeat(apps) { index ->
            val info = ActivityInfo().apply {
                packageName = "test.app"
                name = "test.app.A$index"
                nonLocalizedLabel = names[index % names.size] + if (index < names.size) "" else " ${index / names.size}"
                applicationInfo = ApplicationInfo().apply { packageName = "test.app" }
            }
            launcherApps.addActivity(Process.myUserHandle(), create.newInstance(app, info, Process.myUserHandle()))
        }
        app.getSharedPreferences("home", Context.MODE_PRIVATE).edit()
            .putString("pinned", (0 until pins).joinToString("\n", transform = ::key))
            .putString("widgets", (1..widgets).joinToString("\n"))
            .putString("widgetHeight", height.name)
            .putBoolean("dark", dark)
            .commit()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(20_000) { withViewModel { model -> model.visible.size >= apps } }
        compose.waitUntil(20_000) { withViewModel { model -> model.visible.none { it.icon == null } } }
        compose.waitForIdle()
        scenario.onActivity {
            val viewModel = ViewModelProvider(it)[LauncherViewModel::class.java]
            assertEquals(pins, viewModel.pinned.size)
            assertEquals(widgets, viewModel.preferences.widgets.size)
            assertEquals(dark, viewModel.preferences.dark)
        }
        assertEquals(widgets, compose.onAllNodesWithText(app.getString(R.string.unavailable_widget)).fetchSemanticsNodes().size)
    }

    private fun appCells(): List<SemanticsNode> =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)).fetchSemanticsNodes()
            .filter { SemanticsActions.SetText !in it.config }

    private fun save(name: String, more: (Canvas) -> Unit = {}) {
        val file = File("build/ui-screenshots/$name.png").apply { parentFile!!.mkdirs() }
        lateinit var image: Bitmap
        lateinit var canvas: Canvas
        scenario.onActivity {
            val view = it.window.decorView
            image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image).also { canvas = it })
            more(canvas)
        }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A sheet is a window of its own, drawn over the screen here. */
    private fun saveWithSheet(name: String) {
        val dialog = ShadowDialog.getLatestDialog().window!!.decorView
        save(name) { canvas -> dialog.draw(canvas) }
    }

    private fun screen() = compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot

    /** Everything on the home screen is drawn, whole, and nothing can scroll. */
    private fun assertHomeFits(pins: Int) {
        val cells = appCells()
        assertEquals(pins, cells.size)
        val others = listOf("Open alarms", "アラームを開く").flatMap { label ->
            compose.onAllNodes(SemanticsMatcher("opens with $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label })
                .fetchSemanticsNodes()
        }
        assertEquals("The clock is there", 1, others.size)
        val parts = cells + others
        parts.forEach { part ->
            val whole = part.size
            val seen = part.boundsInRoot
            assertTrue("${part.config.getOrNull(SemanticsProperties.Text)} is cut off at $seen", seen.height >= whole.height - 1 && seen.width >= whole.width - 1)
            assertTrue(seen.top >= 0f && seen.bottom <= screen().bottom && seen.right <= screen().right)
        }
        parts.forEachIndexed { i, a ->
            parts.drop(i + 1).forEach { b -> assertTrue("Parts overlap", a.boundsInRoot.deflate(1f).overlaps(b.boundsInRoot.deflate(1f)).not()) }
        }
        val smallest = 44 * app.resources.displayMetrics.density - 1
        assertTrue("Easy to hit", cells.all { it.size.height >= smallest })
        val scrolling = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)).fetchSemanticsNodes()
            .filter { node ->
                val range = node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                range != null && range.maxValue() > 0f
            }
        assertTrue("Something scrolls", scrolling.isEmpty())
    }

    private fun SemanticsNode.name() = config.getOrNull(SemanticsProperties.Text)?.first()?.text

    private fun goTo(letter: String) {
        compose.onNodeWithContentDescription(letter).performTouchInput { click() }
        compose.waitForIdle()
    }

    /** Goes through the index and checks that it leads to every app. */
    private fun assertTheIndexLeadsEverywhere() {
        val expected = withViewModel { model -> model.visible.map(AppEntry::label).toSet() }
        val seen = HashSet<String?>()
        for (section in withViewModel { it.sections }) {
            goTo(section)
            val members = withViewModel { model -> model.visible.filter { it.section == section }.map(AppEntry::label) }
            fun shown() = appCells().filter { it.boundsInRoot.height >= it.size.height - 1 }.mapTo(HashSet()) { it.name() }
            assertTrue("${members.first()} shows after picking $section: ${shown()}", members.first() in shown())
            seen += shown()
            // A long section on a low screen needs some scrolling.
            repeat(5) {
                if (seen.containsAll(members)) return@repeat
                val row = appCells().first().boundsInRoot
                val from = Offset(row.center.x, screen().height * 0.7f)
                compose.onRoot().performTouchInput { swipe(from, from - Offset(0f, screen().height * 0.4f), 500) }
                compose.waitForIdle()
                seen += shown()
            }
        }
        assertEquals(expected, seen)
        withViewModel { it.reset() }
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun ordinaryPhone() {
        open(apps = 90, pins = 5, widgets = 1, height = WidgetHeight.MEDIUM)
        save("phone-light")
        assertHomeFits(5)
        goTo("M")
        save("phone-list")
        withViewModel { it.reset() }
        assertTheIndexLeadsEverywhere()
        assertHomeFits(5)
    }

    @Test
    @Config(qualifiers = "ja-w411dp-h850dp-xhdpi")
    fun ordinaryPhoneDark() {
        open(apps = 34, pins = 5, widgets = 0, dark = true)
        save("phone-dark-few")
        assertHomeFits(5)
        goTo("か")
        save("phone-dark-list")
        withViewModel { it.reset() }
        assertTheIndexLeadsEverywhere()
    }

    @Test
    @Config(qualifiers = "w360dp-h592dp-xhdpi")
    fun smallPhoneWithEverything() {
        open(apps = 90, pins = 10, widgets = 2)
        save("small-full")
        assertHomeFits(10)
        assertTheIndexLeadsEverywhere()
    }

    @Test
    @Config(qualifiers = "w850dp-h363dp-land-xhdpi")
    fun landscapeWithEverything() {
        open(apps = 120, pins = 10, widgets = 2)
        save("landscape-full")
        assertHomeFits(10)
        goTo("G")
        save("landscape-list")
        withViewModel { it.reset() }
        assertTheIndexLeadsEverywhere()
    }

    @Test
    @Config(qualifiers = "w592dp-h336dp-land-xhdpi")
    fun smallLandscape() {
        open(apps = 90, pins = 10, widgets = 0)
        save("landscape-small")
        assertHomeFits(10)
        assertTheIndexLeadsEverywhere()
    }

    @Test
    @Config(qualifiers = "w800dp-h1232dp-xhdpi")
    fun tablet() {
        open(apps = 150, pins = 10, widgets = 2)
        save("tablet")
        assertHomeFits(10)
        goTo("M")
        save("tablet-list")
        withViewModel { it.reset() }
        assertTheIndexLeadsEverywhere()
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi", fontScale = 2f)
    fun hugeText() {
        open(apps = 90, pins = 10, widgets = 1, height = WidgetHeight.MEDIUM)
        save("huge-text")
        assertHomeFits(10)
        goTo("M")
        save("huge-text-list")
        withViewModel { it.reset() }
        assertTheIndexLeadsEverywhere()
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w411dp-h850dp-xhdpi")
    fun rightToLeftLanguagesGetTheIndexOnTheLeft() {
        open(apps = 90, pins = 5, widgets = 0)
        save("rtl")
        assertHomeFits(5)
        val index = compose.onNodeWithContentDescription("M").fetchSemanticsNode().boundsInRoot
        assertTrue(index.center.x < screen().width / 4)
        assertTheIndexLeadsEverywhere()
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun slidingAlongTheIndexBringsEachSectionToTheFinger() {
        open(apps = 90, pins = 5, widgets = 0)
        fun letter(name: String) = compose.onNodeWithContentDescription(name).fetchSemanticsNode().boundsInRoot.center
        fun row(name: String) = compose.onNodeWithText(name).fetchSemanticsNode().boundsInRoot
        val k = letter("K")
        val p = letter("P")
        compose.onRoot().performTouchInput { down(k) }
        compose.waitForIdle()
        assertTrue("The list opens under the finger, before it lifts", withViewModel { it.listing })
        assertTrue("${row("Keep")} is beside $k", k.y in row("Keep").top..row("Keep").bottom)
        compose.onRoot().performTouchInput { moveTo(p) }
        compose.waitForIdle()
        save("sliding")
        assertEquals("P", withViewModel { it.section })
        assertTrue("${row("Photos")} is beside $p", p.y in row("Photos").top..row("Photos").bottom)
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        compose.onNodeWithText("Photos").assertExists()

        goTo("P")
        assertFalse("The same letter again goes back", withViewModel { it.listing })
        assertHomeFits(5)

        val pins = letter("Back to pinned apps")
        compose.onRoot().performTouchInput { down(k); moveTo(pins) }
        compose.waitForIdle()
        assertFalse("So does the top of the index", withViewModel { it.listing })
        compose.onRoot().performTouchInput { up() }
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun theListOpensWithoutTheIndexAndClosesWhenPulledDown() {
        open(apps = 90, pins = 5, widgets = 0)
        compose.onNodeWithText("All apps").performClick()
        compose.waitForIdle()
        save("list-top")
        compose.onNodeWithText("Alarm").assertExists()
        goTo("M")
        val middle = screen().center
        compose.onRoot().performTouchInput { swipe(middle, middle - Offset(0f, 200f), 400) }
        compose.waitForIdle()
        assertTrue("Scrolling stays in the list", withViewModel { it.listing })
        assertEquals("but leaves the letter", null, withViewModel { it.section })
        repeat(12) {
            if (!withViewModel { it.listing }) return@repeat
            compose.onRoot().performTouchInput { swipe(middle - Offset(0f, 400f), middle + Offset(0f, 500f), 300) }
            compose.waitForIdle()
        }
        assertFalse("Past the top, it closes", withViewModel { it.listing })
        assertHomeFits(5)
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun searchFindsAnAppTypedOnAJapaneseKeyboard() {
        open(apps = 90, pins = 5, widgets = 0)
        compose.onNode(hasSetTextAction()).performTextInput("ぃね")
        compose.waitForIdle()
        save("search")
        compose.onAllNodes(hasText("LINE")).onFirst().assertExists()
        compose.onNodeWithText("Maps").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextReplacement("a")
        compose.waitForIdle()
        save("search-many")
        val best = withViewModel { it.results.first().label }
        val lowest = appCells().maxBy { it.boundsInRoot.bottom }
        assertEquals("The best match is closest to the search box", best, lowest.name())
        compose.onNodeWithText("Search the web for “a”").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("qqqq")
        compose.waitForIdle()
        save("search-none")
        compose.onNodeWithText("No matching apps").assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun notificationsShowAsDots() {
        val dotted = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Has notifications")
        open(apps = 90, pins = 5, widgets = 0)
        compose.onAllNodes(dotted).assertCountEquals(0)
        NotificationDots.apps = setOf("test.app" to Process.myUserHandle())
        compose.waitForIdle()
        save("dots")
        compose.onAllNodes(dotted).assertCountEquals(5)
        goTo("M")
        save("dots-list")
        assertTrue(appCells().isNotEmpty() && appCells().all { it.config.getOrNull(SemanticsProperties.StateDescription) == "Has notifications" })
        NotificationDots.apps = emptySet()
        compose.waitForIdle()
        compose.onAllNodes(dotted).assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi", shadows = [PinnedShortcuts::class])
    fun pinnedShortcutsLiveAmongTheApps() {
        shadowOf(app.getSystemService(LauncherApps::class.java)).setHasShortcutHostPermission(true)
        PinnedShortcuts.pinned =
            listOf(ShortcutInfo.Builder(app, "note\n1").setShortLabel("Zebra note").setIntent(Intent("x")).build())
        open(apps = 20, pins = 5, widgets = 0)
        goTo("Z")
        compose.onNodeWithText("Zebra note").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Remove shortcut").assertExists()
        compose.onNodeWithText("Uninstall").assertDoesNotExist()
        compose.onNodeWithText("Pin").performClick()
        compose.waitForIdle()
        scenario.onActivity { assertEquals(6, ViewModelProvider(it)[LauncherViewModel::class.java].pinned.size) }
        withViewModel { it.reset() }
        compose.waitForIdle()
        assertHomeFits(6)

        scenario.onActivity {
            val viewModel = ViewModelProvider(it)[LauncherViewModel::class.java]
            viewModel.removeShortcut(viewModel.pinned.last())
        }
        compose.waitUntil(20_000) { withViewModel { it.visible.size } == 20 }
        compose.waitForIdle()
        assertHomeFits(5)
    }

    @Test
    fun onlyDismissibleNotificationsCount() {
        val service = Robolectric.setupService(NotificationDots::class.java)
        val shadow = shadowOf(service)
        shadow.addActiveNotification("test.app", 1, Notification())
        shadow.addActiveNotification("music.app", 2, Notification().apply { flags = Notification.FLAG_ONGOING_EVENT })
        service.onListenerConnected()
        assertEquals(setOf("test.app"), NotificationDots.apps.map { it.first }.toSet())
        service.onListenerDisconnected()
        assertTrue(NotificationDots.apps.isEmpty())
    }

    /** What Android hands over when an app calls requestPinShortcut or requestPinAppWidget. */
    private fun pinRequest(type: Int, content: Pair<String, Any>, onAccept: () -> Unit): LauncherApps.PinItemRequest {
        val remote = Class.forName("android.content.pm.IPinItemRequest")
        val inner = Proxy.newProxyInstance(remote.classLoader, arrayOf(remote)) { _, method, _ ->
            when (method.name) {
                "isValid" -> true
                content.first -> content.second
                "accept" -> { onAccept(); true }
                else -> null
            }
        }
        return LauncherApps.PinItemRequest::class.java.getDeclaredConstructor(remote, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }.newInstance(inner, type)
    }

    private fun deliver(action: String, request: LauncherApps.PinItemRequest) {
        scenario.onActivity {
            val intent = Intent(action).putExtra(LauncherApps.EXTRA_PIN_ITEM_REQUEST, request)
            Activity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }.invoke(it, intent)
        }
        compose.waitForIdle()
    }

    private fun <T> withViewModel(read: (LauncherViewModel) -> T): T {
        var result: Result<T>? = null
        scenario.onActivity { result = runCatching { read(ViewModelProvider(it)[LauncherViewModel::class.java]) } }
        return result!!.getOrThrow()
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun anAppCanAddItsWidgetWhileThereIsRoom() {
        var accepted = 0
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName("test.app", "test.app.Widget")
            label = "Test widget"
            javaClass.getField("providerInfo").set(this, ActivityInfo().apply {
                packageName = "test.app"
                nonLocalizedLabel = "Test widget"
                applicationInfo = ApplicationInfo().apply { packageName = "test.app" }
            })
        }
        val request = pinRequest(LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET, "getAppWidgetProviderInfo" to info) { accepted++ }
        open(apps = 20, pins = 5, widgets = 1)
        deliver(LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET, request)
        compose.onNodeWithText("Add widget").performClick()
        compose.waitForIdle()
        assertEquals(0, accepted)
        scenario.onActivity {
            // Android asks for permission first; allowing it binds the widget.
            val ask = shadowOf(it).nextStartedActivityForResult.intent
            assertEquals(AppWidgetManager.ACTION_APPWIDGET_BIND, ask.action)
            val id = ask.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
            shadowOf(AppWidgetManager.getInstance(app)).addBoundWidget(id, info)
            shadowOf(it).receiveResult(ask, Activity.RESULT_OK, null)
        }
        compose.waitForIdle()
        assertEquals(1, accepted)
        assertEquals(2, withViewModel { it.preferences.widgets.size })

        deliver(LauncherApps.ACTION_CONFIRM_PIN_APPWIDGET, request)
        compose.onNodeWithText("Add widget").assertDoesNotExist()
        compose.onNodeWithText("Remove one in settings", substring = true).assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun draggingReordersPins() {
        open(apps = 30, pins = 7, widgets = 0)
        val names = { withViewModel { model -> model.pinned.map(AppEntry::label) } }
        assertEquals(listOf("Alarm", "Books", "Camera", "Drive", "Earth", "Files", "Gmail"), names())
        val from = compose.onNodeWithText("Alarm").fetchSemanticsNode().boundsInRoot.center
        val to = compose.onNodeWithText("Gmail").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { down(from) }
        compose.mainClock.advanceTimeBy(1_000)
        assertTrue("A long press opens the menu", withViewModel { it.sheet } is Sheet.AppMenu)
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { moveTo(from + (to - from) / 2f) }
        compose.waitForIdle()
        assertEquals("Dragging closes it", null, withViewModel { it.sheet })
        compose.onRoot().performTouchInput { moveTo(to) }
        compose.waitForIdle()
        save("dragging")
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(listOf("Books", "Camera", "Drive", "Earth", "Files", "Gmail", "Alarm"), names())
        assertEquals(null, shadowOf(app).nextStartedActivity)
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun renamedAppsMoveAndStayFindable() {
        open(apps = 24, pins = 0, widgets = 0)
        save("no-pins")
        compose.onNodeWithText("Apps you pin appear here", substring = true).assertExists()
        goTo("M")
        compose.onNodeWithText("Maps").performTouchInput { longClick() }
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Rename").performTextReplacement("Atlas\tnew")
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertEquals("Atlas new", withViewModel { it.visible[1].label })
        for (query in listOf("atlas", "maps")) {
            assertEquals("Atlas new", withViewModel { it.search(query); it.results.first().label })
        }
        assertEquals("Atlas new", PreferenceStore(app).current.names.values.single())
        withViewModel { it.reset(); it.rename(it.visible[1].key, " ") }
        assertEquals("Books", withViewModel { it.visible[1].label })
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun oftenOpenedAppsComeFirstAmongEqualMatches() {
        open(apps = 60, pins = 0, widgets = 0)
        assertEquals("Camera", withViewModel { it.search("ca"); it.results.first().label })
        withViewModel { model ->
            val second = model.visible.first { it.label == "Camera 1" }
            model.recordLaunch(second)
            assertEquals("Results hold still during a search", "Camera", model.results.first().label)
            model.reset()
            model.search("ca")
            assertEquals("Camera 1", model.results.first().label)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun theMostOpenedAppsAreOfferedBeforeTyping() {
        open(apps = 60, pins = 5, widgets = 0)
        assertEquals(emptyList<String>(), withViewModel { it.frequent.map(AppEntry::label) })
        withViewModel { model ->
            fun launch(name: String) = model.recordLaunch(model.visible.first { it.label == name })
            repeat(2) { launch("Zoom") }
            launch("Alarm")
            launch("Maps")
            model.hide(model.visible.first { it.label == "Maps" }.key)
            assertEquals("Nothing moves until the next time home", 0, model.frequent.size)
            model.reset()
        }
        assertEquals(listOf("Zoom", "Alarm"), withViewModel { it.frequent.map(AppEntry::label) })
        showKeyboard(true)
        save("frequent")
        assertEquals(listOf("Alarm", "Zoom"), appCells().sortedBy { it.boundsInRoot.top }.map { it.name() })
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun choosingAnIconStyleRedrawsEveryApp() {
        open(apps = 20, pins = 5, widgets = 0)
        val icons = { withViewModel { model -> model.visible.map { it.icon } } }
        compose.waitUntil(20_000) { icons().none { it == null } }
        val before = icons()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Icons").performClick()
        compose.onNodeWithText("Monochrome").performClick()
        compose.waitUntil(20_000) { icons().zip(before).none { (now, then) -> now === then } }
        assertTrue("The old icons stay until the new ones are ready", icons().none { it == null })
        assertEquals(IconStyle.Monochrome, PreferenceStore(app).current.icons)
        assertHomeFits(5)
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun swipingUpSearchesDownGoesBackAndSidewaysOpensTheMenu() {
        open(apps = 60, pins = 5, widgets = 0)
        val center = compose.onNodeWithText("Camera").fetchSemanticsNode().boundsInRoot.center
        fun swipe(by: Offset) {
            compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipe(center, center + by, 200) }
            compose.waitForIdle()
        }
        swipe(Offset(30f, -10f))
        assertEquals("Too short to mean anything", null, withViewModel { it.sheet })
        for (direction in listOf(1, -1)) {
            swipe(Offset(300f * direction, -60f))
            compose.onNode(hasSetTextAction()).assertIsNotFocused()
            assertEquals("Camera", withViewModel { model -> (model.sheet as Sheet.AppMenu).let { model.app(it.key)!!.label } })
            withViewModel { it.sheet = null }
            compose.waitForIdle()
        }
        swipe(Offset(20f, -300f))
        compose.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals("The app under the finger stays closed", null, shadowOf(app).nextStartedActivity)

        withViewModel { it.search("ma") }
        compose.waitForIdle()
        swipe(Offset(0f, 300f))
        assertEquals("", withViewModel { it.query })
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        assertHomeFits(5)
    }

    @Test
    @Config(qualifiers = "ja-w411dp-h850dp-xhdpi")
    fun hidingAndUnpinningCanBeUndone() {
        open(apps = 30, pins = 5, widgets = 0)
        val pins = { withViewModel { model -> model.pinned.map(AppEntry::label) } }
        val before = pins()
        compose.onNodeWithText("Camera").performTouchInput { longClick() }
        compose.onNodeWithText("ピン留めを外す").performClick()
        compose.waitForIdle()
        assertEquals(before - "Camera", pins())
        compose.onNodeWithText("元に戻す").performClick()
        compose.waitForIdle()
        assertEquals("It returns to its old place", before, pins())

        goTo("M")
        compose.onNodeWithText("Maps").performTouchInput { longClick() }
        compose.waitForIdle()
        saveWithSheet("app-menu")
        compose.onNodeWithText("隠す").performClick()
        compose.waitForIdle()
        save("undo")
        compose.onNodeWithText("Maps").assertDoesNotExist()
        assertEquals(29, withViewModel { it.visible.size })
        compose.onNodeWithText("元に戻す").performClick()
        compose.waitForIdle()
        assertEquals(30, withViewModel { it.visible.size })

        withViewModel { it.hide(it.visible.first().key) }
        compose.onNodeWithText("元に戻す").assertExists()
        compose.mainClock.advanceTimeBy(7_000)
        compose.waitForIdle()
        compose.onNodeWithText("元に戻す").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun aNewAppIsMarkedUntilItIsOpened() {
        val marked = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "New")
        // All test apps share a package; Hydra itself was installed at the dawn of time.
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = "test.app"
                firstInstallTime = System.currentTimeMillis() - 60_000
                applicationInfo = ApplicationInfo().apply { packageName = "test.app" }
            },
        )
        open(apps = 90, pins = 5, widgets = 0)
        compose.onAllNodes(marked).assertCountEquals(5)
        assertHomeFits(5)
        goTo("M")
        save("new-apps")
        assertEquals(appCells().size, compose.onAllNodes(marked).fetchSemanticsNodes().size)
        withViewModel { model ->
            model.recordLaunch(model.visible.first { it.label == "Camera" })
            model.reset()
        }
        compose.waitForIdle()
        compose.onAllNodes(marked).assertCountEquals(4)
    }

    @Test
    fun onlyAppsInstalledLatelyAreNew() {
        val day = 24 * 60 * 60 * 1000L
        assertTrue(isNew(installed = 10 * day, since = day, now = 11 * day))
        assertFalse("Old", isNew(installed = 10 * day, since = day, now = 14 * day))
        assertFalse("Older than Hydra", isNew(installed = day, since = day, now = 2 * day))
        assertFalse("The clock was set back", isNew(installed = 10 * day, since = day, now = 9 * day))
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi")
    fun iconsOfTheSameAppAllComeOutTheSame() {
        open(apps = 200, pins = 0, widgets = 0)
        val icons = { withViewModel { model -> model.visible.map { it.icon?.image?.asAndroidBitmap() } } }
        compose.waitUntil(20_000) { null !in icons() }
        // Drawing happens on several threads, so a clash only shows now and then.
        repeat(10) { round ->
            val before = icons()
            withViewModel { it.setIcons(if (round % 2 == 0) IconStyle.Monochrome else IconStyle.Original) }
            compose.waitUntil(20_000) { icons().zip(before).none { (now, then) -> now === then } }
            assertEquals("Round $round", 0, icons().count { !it!!.sameAs(icons().first()) })
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi", shadows = [Launches::class])
    fun anAppOpensOutOfItsIcon() {
        open(apps = 30, pins = 5, widgets = 0)
        for (name in listOf("Camera", "Maps")) {
            if (name == "Maps") goTo("M")
            val cell = compose.onNodeWithText(name).fetchSemanticsNode().boundsInWindow
            compose.onNodeWithText(name).performClick()
            val from = Launches.from!!
            assertTrue("$name: $from in $cell", from.left >= cell.left && from.right <= cell.right && from.top >= cell.top && from.bottom < cell.bottom)
            assertTrue("$name is square", from.width() > 0 && abs(from.width() - from.height()) <= 1)
            assertTrue(Launches.options != null)
        }
    }

    @Test
    @Config(qualifiers = "ja-w411dp-h850dp-xhdpi")
    fun aSumInTheSearchBoxIsWorkedOut() {
        open(apps = 60, pins = 5, widgets = 0, dark = true)
        compose.onNode(hasSetTextAction()).performTextInput("2980*3-10%")
        compose.waitForIdle()
        save("sum")
        compose.onNodeWithText("8046").performClick()
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        assertEquals("8046", clipboard.primaryClip!!.getItemAt(0).text)
        compose.onNodeWithText("該当するアプリはありません").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextReplacement("1+1")
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals("The search key copies too", "2", clipboard.primaryClip!!.getItemAt(0).text)
        assertEquals(null, shadowOf(app).nextStartedActivity)
    }

    private fun showKeyboard(shown: Boolean) {
        dispatchKeyboard(shown)
        compose.waitForIdle()
    }

    private fun dispatchKeyboard(shown: Boolean) {
        scenario.onActivity {
            val ime = WindowInsets.Type.ime()
            val insets = WindowInsets.Builder().setInsets(ime, Insets.of(0, 0, 0, if (shown) 600 else 0)).setVisible(ime, shown).build()
            it.window.decorView.dispatchApplyWindowInsets(insets)
        }
    }

    /** The field changes size several times on the way back from a search; no cell may keep a size from in between. */
    @Test
    @Config(qualifiers = "w448dp-h950dp-xhdpi")
    fun everyCellFitsAgainAfterASearch() {
        open(apps = 21, pins = 4, widgets = 0)
        val places = { appCells().associate { it.id to it.boundsInRoot } }
        val before = places().values.toList()
        for (query in listOf("", "1+2", "ma")) for (keyboardFirst in listOf(true, false)) for (frames in 0..4) {
            showKeyboard(true)
            withViewModel { it.search(query) }
            compose.waitForIdle()
            // On a phone these two are only frames apart.
            compose.mainClock.autoAdvance = false
            if (keyboardFirst) dispatchKeyboard(false) else withViewModel { it.reset() }
            repeat(frames) { compose.mainClock.advanceTimeByFrame() }
            if (keyboardFirst) withViewModel { it.reset() } else dispatchKeyboard(false)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals("After \"$query\", keyboard first: $keyboardFirst, $frames frames", before, places().values.toList())
        }
    }

    /** Delivers the request the way Android does when an app calls requestPinShortcut. */
    @Test
    @Config(qualifiers = "w411dp-h850dp-xhdpi", shadows = [PinnedShortcuts::class])
    fun anAppCanAddAShortcut() {
        shadowOf(app.getSystemService(LauncherApps::class.java)).setHasShortcutHostPermission(true)
        PinnedShortcuts.pinned = emptyList()
        val shortcut = ShortcutInfo.Builder(app, "z").setShortLabel("Zebra note").setIntent(Intent("x")).build()
        val request = pinRequest(LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT, "getShortcutInfo" to shortcut) {
            PinnedShortcuts.pinned = listOf(shortcut)
        }
        open(apps = 20, pins = 5, widgets = 0)
        deliver(LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT, request)
        assertEquals(20, withViewModel { it.visible.size })
        compose.onNodeWithText("Add to home").performClick()
        compose.waitUntil(20_000) { withViewModel { it.visible.size } == 21 }
        goTo("Z")
        compose.onNodeWithText("Zebra note").assertExists()
    }

    @Test
    @Config(qualifiers = "ja-w411dp-h850dp-xhdpi")
    fun settingsPanel() {
        open(apps = 90, pins = 5, widgets = 1)
        compose.onNodeWithContentDescription("設定").performClick()
        compose.waitForIdle()
        saveWithSheet("settings")
        compose.onNodeWithText("端末と同じ").performClick()
        compose.waitForIdle()
        assertEquals(false, app.getSharedPreferences("home", Context.MODE_PRIVATE).contains("dark"))
    }
}

/** Remembers how the last app was opened. */
@Implements(LauncherApps::class)
class Launches : ShadowLauncherApps() {
    @Implementation
    fun startMainActivity(component: ComponentName, user: UserHandle, sourceBounds: Rect?, opts: Bundle?) {
        from = sourceBounds
        options = opts
    }

    companion object {
        var from: Rect? = null
        var options: Bundle? = null
    }
}

/** Robolectric's own version rejects queries for pinned shortcuts. */
@Implements(LauncherApps::class)
class PinnedShortcuts : ShadowLauncherApps() {
    @Implementation
    override fun getShortcuts(query: LauncherApps.ShortcutQuery, user: UserHandle): List<ShortcutInfo> = pinned

    @Implementation
    override fun pinShortcuts(packageName: String, ids: List<String>, user: UserHandle) {
        pinned = pinned.filter { it.id in ids }
    }

    companion object {
        var pinned = emptyList<ShortcutInfo>()
    }
}
