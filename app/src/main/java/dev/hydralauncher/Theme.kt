package dev.hydralauncher

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Printed-manual greys with a single signal yellow. [accent] only marks what is current or needs a look,
 * always as a fill under [onAccent]: as text or a thin line it would vanish on the light page.
 */
@Immutable
class Palette(
    val page: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    val line: Color,
    val soft: Color,
    /** The slab under pinned apps, titles and main actions. It is dark in both themes, so use [DarkPalette] on it. */
    val dock: Color,
    val accent: Color = Color(0xFFFFFA00),
    val onAccent: Color = Color(0xFF191919),
)

val LightPalette = Palette(
    page = Color(0xFFF2F2F2),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF191919),
    muted = Color(0xFF5C5C5C),
    line = Color(0xFFCCCCCC),
    soft = Color(0xFFDEDEDE),
    dock = Color(0xFF191919),
)

val DarkPalette = Palette(
    page = Color(0xFF191919),
    surface = Color(0xFF232427),
    text = Color(0xFFF2F2F2),
    muted = Color(0xFFABABAB),
    line = Color(0xFF45474C),
    soft = Color(0xFF3A3C41),
    dock = Color(0xFF2B2D31),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

val ControlShape = RoundedCornerShape(2.dp)
val SheetShape = CutCornerShape(bottomEnd = 18.dp)
val BarShape = CutCornerShape(bottomEnd = 12.dp)
val TagShape = CutCornerShape(bottomEnd = 3.dp)
val DiamondShape = CutCornerShape(50)

/** For numbers and short technical labels. It only covers ASCII; other characters fall back to the system font. */
val TechFont = FontFamily(
    Font(R.font.saira_medium, FontWeight.Medium),
    Font(R.font.saira_bold, FontWeight.Bold),
)
/**
 * Compose normally widens small targets to 48dp, which makes neighbours overlap in a layout this dense:
 * a screen reader would then announce the app or letter next to the one being touched.
 */
private class ExactTargets(base: ViewConfiguration) : ViewConfiguration by base {
    override val minimumTouchTargetSize = DpSize.Zero
}

@Composable
fun HydraTheme(palette: Palette, content: @Composable () -> Unit) {
    val base = LocalViewConfiguration.current
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalTextSelectionColors provides remember(palette) {
            TextSelectionColors(handleColor = palette.text, backgroundColor = palette.muted.copy(alpha = 0.35f))
        },
        LocalViewConfiguration provides remember(base) { ExactTargets(base) },
        content = content,
    )
}

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 13.sp,
    color: Color = LocalPalette.current.text,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = 1,
    font: FontFamily? = null,
) = BasicText(
    text = text,
    modifier = modifier,
    style = TextStyle(
        color = color,
        fontSize = size,
        fontWeight = weight,
        fontFamily = font,
        textAlign = align,
        fontFeatureSettings = "tnum",
    ),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun LineIcon(
    @DrawableRes icon: Int,
    description: String?,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.text,
) = Image(
    painter = painterResource(icon),
    contentDescription = description,
    modifier = modifier.size(20.dp),
    colorFilter = ColorFilter.tint(color),
)

/** Press and hover tint the surface; keyboard focus adds an outline. */
@Composable
fun Modifier.interactive(source: MutableInteractionSource, shape: Shape = ControlShape): Modifier {
    val palette = LocalPalette.current
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    return this
        .background(if (pressed || hovered) palette.soft else Color.Transparent, shape)
        .border(1.dp, if (focused) palette.text else Color.Transparent, shape)
}

/** Puts [content] on a [Palette.dock] slab with the colors that belong there. */
@Composable
fun OnDock(content: @Composable () -> Unit) = CompositionLocalProvider(LocalPalette provides DarkPalette, content = content)

/** Corner marks that frame something without boxing it in. */
fun Modifier.brackets(color: Color, length: Dp = 7.dp, thickness: Dp = 1.5.dp) = drawBehind {
    val arm = length.toPx().coerceAtMost(size.minDimension / 2)
    val line = thickness.toPx()
    for (right in listOf(false, true)) for (bottom in listOf(false, true)) {
        val y = if (bottom) size.height - line else 0f
        drawRect(color, Offset(if (right) size.width - arm else 0f, y), Size(arm, line))
        drawRect(color, Offset(if (right) size.width - line else 0f, if (bottom) size.height - arm else 0f), Size(line, arm))
    }
}

/** Diagonal printing marks. */
fun Modifier.hatch(color: Color, gap: Dp = 5.dp) = drawBehind {
    clipRect {
        var x = -size.height
        while (x < size.width) {
            drawLine(color, Offset(x, size.height), Offset(x + size.height, 0f), 1.5.dp.toPx())
            x += gap.toPx()
        }
    }
}

/** The "//" in front of a title. It is decoration, so screen readers skip it. */
@Composable
fun TitleMark(size: TextUnit = 13.sp, color: Color = LocalPalette.current.muted) =
    Label("//", Modifier.clearAndSetSemantics { }, size = size, color = color, weight = FontWeight.Bold, font = TechFont)
