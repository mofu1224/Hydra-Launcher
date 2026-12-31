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

private const val PLATE_ALPHA = 28

/**
 * The app's own single-color symbol on a faint plate, or null if it has none. Both share one image whose
 * opacity tells them apart, so changing the theme doesn't need new icons.
 */
fun symbolIcon(drawable: Drawable?, size: Int): AppIcon? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || drawable !is AdaptiveIconDrawable) return null
    val symbol = drawable.monochrome ?: return null
    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, size, size)
    val plate = drawable.iconMask
    canvas.drawPath(plate, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(PLATE_ALPHA, 255, 255, 255) })
    canvas.clipPath(plate)
    // A layer is 108 units wide, of which the middle 72 show.
    val bleed = size / 4
    symbol.setBounds(-bleed, -bleed, size + bleed, size + bleed)
    symbol.draw(canvas)
    return AppIcon(bitmap.asImageBitmap(), tinted = true)
}

fun grayIcon(drawable: Drawable, size: Int): AppIcon {
    val bitmap = createBitmap(size, size)
    val gray = Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
    Canvas(bitmap).drawBitmap(drawable.toBitmap(size, size, Bitmap.Config.ARGB_8888), 0f, 0f, gray)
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