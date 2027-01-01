package dev.hydralauncher

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import android.text.format.DateFormat
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.Calendar
import java.util.Locale
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject

/** Draws the pictures for the README, with made-up apps. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "ja-w400dp-h860dp-xhdpi", shadows = [SampleIcons::class, JapaneseDates::class])
class PicturesTest {
    @get:Rule
    val compose = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val names = listOf(
        "電話", "メッセージ", "ブラウザ", "カメラ", "マップ", "Books", "Calendar", "Cloud", "Drive", "Files", "Fitness", "Mail",
        "Meet", "Memo", "Music", "News", "Notes", "Pay", "Photos", "Podcast", "Radio", "Recorder", "Shop", "Store", "Tasks", "Travel",
        "TV", "Wallet", "Weather", "カレンダー", "ギャラリー", "ゲーム", "スキャナー", "タイマー", "辞書", "時計", "設定", "電卓", "天気",
        "ニュース", "バス時刻", "ファイル", "ヘルスケア", "ライト", "レシピ", "ラジオ",
    )

    @Before
    fun forgetPreviousApplication() {
        Locale.setDefault(Locale.JAPAN)
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance")
            .apply { isAccessible = true }.set(null, null)
    }

    private fun open(dark: Boolean) {
        shadowOf(app).grantPermissions("${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val launcherApps = shadowOf(app.getSystemService(LauncherApps::class.java))
        val create = LauncherActivityInfo::class.java
            .getDeclaredConstructor(Context::class.java, ActivityInfo::class.java, UserHandle::class.java)
            .apply { isAccessible = true }
        names.forEachIndexed { index, label ->
            val info = ActivityInfo().apply {
                packageName = "test.app$index"
                name = "test.app.A"
                nonLocalizedLabel = label
                applicationInfo = ApplicationInfo().apply { packageName = "test.app$index" }
            }
            launcherApps.addActivity(Process.myUserHandle(), create.newInstance(app, info, Process.myUserHandle()))
        }
        app.getSharedPreferences("home", Context.MODE_PRIVATE).edit()
            .putString("pinned", (0 until 6).joinToString("\n") { "test.app$it/test.app.A#0" }).putBoolean("dark", dark).commit()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(20_000) { withModel { model -> model.visible.size == names.size && model.visible.none { it.icon == null } } }
        // As on a phone where Hydra is the home app.
        scenario.onActivity {
            it.javaClass.getDeclaredMethod("setDefaultHome", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(it, true)
        }
        NotificationDots.apps = setOf("test.app1" to Process.myUserHandle())
        compose.waitForIdle()
    }

    private fun <T> withModel(read: (LauncherViewModel) -> T): T {
        var result: T? = null
        scenario.onActivity { result = read(ViewModelProvider(it)[LauncherViewModel::class.java]) }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun save(name: String) {
        compose.waitForIdle()
        scenario.onActivity {
            val view = it.window.decorView
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(image))
            File("build/ui-screenshots/readme-$name.png").apply { parentFile!!.mkdirs() }.outputStream()
                .use { out -> image.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
        NotificationDots.apps = emptySet()
    }

    @Test
    fun light() {
        open(dark = false)
        save("home-light")
    }

    @Test
    fun dark() {
        open(dark = true)
        save("home-dark")
    }

    @Test
    fun list() {
        open(dark = false)
        val from = compose.onNodeWithContentDescription("T").fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput { down(from) }
        save("list")
    }

    @Test
    fun search() {
        open(dark = false)
        compose.onNode(hasSetTextAction()).performTextInput("ra")
        save("search")
    }
}

@Implements(LauncherActivityInfo::class)
class SampleIcons {
    @RealObject
    lateinit var real: LauncherActivityInfo

    @Implementation
    fun getIcon(density: Int): Drawable = draw(real.label.toString())

    @Implementation
    fun getBadgedIcon(density: Int): Drawable = draw(real.label.toString())

    private fun draw(label: String): Drawable {
        val size = 192
        val image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val hue = (label.hashCode() and 0xffff) % 360f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.92f)), Color.HSVToColor(floatArrayOf((hue + 24) % 360, 0.75f, 0.72f)),
                Shader.TileMode.CLAMP,
            )
        }
        val canvas = Canvas(image)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 2, paint)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 92f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(label.take(1), size / 2f, size / 2f - (text.ascent() + text.descent()) / 2, text)
        return BitmapDrawable(null, image)
    }
}

/** Robolectric has no locale data to build these from. */
@Implements(DateFormat::class)
class JapaneseDates {
    companion object {
        @JvmStatic
        @Implementation
        fun getBestDateTimePattern(locale: Locale, skeleton: String): String = if ("MMM" in skeleton) "M月d日('${"日月火水木金土"[Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1]}')" else "EEE H:mm"
    }
}
