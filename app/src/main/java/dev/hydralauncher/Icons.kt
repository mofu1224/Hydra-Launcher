package dev.hydralauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import java.io.IOException
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

/** How app icons are drawn. [id] is what the preferences store. */
sealed interface IconStyle {
    val id: String

    data object Original : IconStyle {
        override val id = "original"
    }

    data object Monochrome : IconStyle {
        override val id = "monochrome"
    }

    data class Pack(val packageName: String) : IconStyle {
        override val id = "$PACK_MARK$packageName"
    }

    companion object {
        private const val PACK_MARK = "pack:"

        fun of(id: String?): IconStyle = when {
            id == Monochrome.id -> Monochrome
            id != null && id.startsWith(PACK_MARK) -> Pack(id.removePrefix(PACK_MARK))
            else -> Original
        }
    }
}

/** With [tinted], only the image's opacity counts and the theme's text color fills it. */
class AppIcon(val image: ImageBitmap, val tinted: Boolean = false)

@Composable
fun AppImage(icon: AppIcon, modifier: Modifier = Modifier) = Image(
    icon.image,
    contentDescription = null,
    modifier,
    colorFilter = if (icon.tinted) ColorFilter.tint(LocalPalette.current.text) else null,
)

private const val PLATE_ALPHA = 36
private const val PLATE_CUT = 0.24f
private const val LOOSE_ICON = 0.72f

/** Single-color icons all sit on the same square with one corner cut off, whatever shape the device prefers. */
private fun plate(size: Int) = Path().apply {
    val cut = size * PLATE_CUT
    val end = size.toFloat()
    moveTo(0f, 0f)
    lineTo(end, 0f)
    lineTo(end, end - cut)
    lineTo(end - cut, end)
    lineTo(0f, end)
    close()
}

/** An adaptive icon's layer is 108 units wide, of which the middle 72 show. */
private fun Canvas.drawLayer(layer: Drawable, size: Int) {
    val bleed = size / 4
    layer.setBounds(-bleed, -bleed, size + bleed, size + bleed)
    layer.draw(this)
}

/**
 * The app's own single-color symbol on a faint plate, or null if it has none. Both share one image whose
 * opacity tells them apart, so changing the theme doesn't need new icons.
 */
fun symbolIcon(drawable: Drawable?, size: Int): AppIcon? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || drawable !is AdaptiveIconDrawable) return null
    val symbol = drawable.monochrome ?: return null
    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    val plate = plate(size)
    canvas.drawPath(plate, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(PLATE_ALPHA, 255, 255, 255) })
    canvas.clipPath(plate)
    canvas.drawLayer(symbol, size)
    return AppIcon(bitmap.asImageBitmap(), tinted = true)
}

/** For apps without a symbol: the usual icon without its color, on the same plate as the others. */
fun grayIcon(drawable: Drawable, size: Int): AppIcon {
    val colored = createBitmap(size, size)
    Canvas(colored).apply {
        clipPath(plate(size))
        if (drawable is AdaptiveIconDrawable) {
            drawable.background?.let { drawLayer(it, size) }
            drawable.foreground?.let { drawLayer(it, size) }
        } else {
            drawColor(Color.argb(PLATE_ALPHA * 2, 128, 128, 128))
            val inner = (size * LOOSE_ICON).toInt()
            val offset = (size - inner) / 2f
            drawBitmap(drawable.toBitmap(inner, inner, Bitmap.Config.ARGB_8888), offset, offset, null)
        }
    }
    val gray = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
    val bitmap = createBitmap(size, size)
    val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 128, 128, 128)
        style = Paint.Style.STROKE
        strokeWidth = size / 28f
    }
    Canvas(bitmap).apply {
        drawBitmap(colored, 0f, 0f, gray)
        // Without an edge, a black icon would lose its plate on the dark page, and a white one on the light page.
        clipPath(plate(size))
        drawPath(plate(size), outline)
    }
    return AppIcon(bitmap.asImageBitmap())
}
/** An installed icon pack: an app whose appfilter.xml names a drawable for each app it covers. */
class IconPack private constructor(private val resources: Resources, private val packageName: String, private val names: Map<ComponentName, String>) {
    fun icon(component: ComponentName, density: Int): Drawable? {
        val name = names[component] ?: return null
        @Suppress("DiscouragedApi") // Packs refer to their drawables by name.
        val id = resources.getIdentifier(name, "drawable", packageName)
        if (id == 0) return null
        return try {
            ResourcesCompat.getDrawableForDensity(resources, id, density, null)
        } catch (_: Resources.NotFoundException) {
            null // The pack ships a broken image.
        }
    }

    data class Info(val packageName: String, val label: String)

    companion object {
        /** Launchers never agreed on one marker; between them, these cover the packs in use. */
        private val MARKERS = listOf(
            Intent("org.adw.launcher.THEMES"),
            Intent("com.gau.go.launcherex.theme"),
            Intent(Intent.ACTION_MAIN).addCategory("com.novalauncher.THEME"),
            Intent(Intent.ACTION_MAIN).addCategory("com.anddoes.launcher.THEME"),
        )

        fun installed(context: Context): List<Info> = MARKERS
            .flatMap { context.packageManager.queryIntentActivities(it, 0) }
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .map { Info(it.packageName, it.loadLabel(context.packageManager).toString()) }
            .sortedBy { foldText(it.label) }

        fun label(context: Context, packageName: String): String? = try {
            with(context.packageManager) { getApplicationInfo(packageName, 0).loadLabel(this).toString() }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

        /** Null if the pack is gone or unreadable. */
        fun open(context: Context, packageName: String): IconPack? = try {
            val resources = context.packageManager.getResourcesForApplication(packageName)
            IconPack(resources, packageName, readAppFilter(resources, packageName))
        } catch (_: PackageManager.NameNotFoundException) {
            null
        } catch (_: XmlPullParserException) {
            null
        } catch (_: IOException) {
            null
        }

        private fun readAppFilter(resources: Resources, packageName: String): Map<ComponentName, String> {
            @Suppress("DiscouragedApi")
            val id = resources.getIdentifier("appfilter", "xml", packageName)
            if (id != 0) return resources.getXml(id).use(::readAppFilter)
            return resources.assets.open("appfilter.xml").use { file ->
                readAppFilter(XmlPullParserFactory.newInstance().newPullParser().apply { setInput(file, null) })
            }
        }
    }
}

/** Reads the `<item component="ComponentInfo{package/activity}" drawable="name"/>` entries. */
fun readAppFilter(xml: XmlPullParser): Map<ComponentName, String> {
    val names = HashMap<ComponentName, String>()
    while (xml.next() != XmlPullParser.END_DOCUMENT) {
        if (xml.eventType != XmlPullParser.START_TAG || xml.name != "item") continue
        val component = xml.getAttributeValue(null, "component").orEmpty().substringAfter('{', "").substringBefore('}')
        val drawable = xml.getAttributeValue(null, "drawable")
        if (drawable.isNullOrEmpty()) continue
        ComponentName.unflattenFromString(component)?.let { names.putIfAbsent(it, drawable) }
    }
    return names
}