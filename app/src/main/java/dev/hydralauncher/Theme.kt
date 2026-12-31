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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
class Palette(
    val page: Color,
    val surface: Color,
    val text: Color,
    val muted: Color,
    val line: Color,
    val soft: Color,
)

val LightPalette = Palette(
    page = Color(0xFFFAFAFA),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF1A1A1A),
    muted = Color(0xFF666666),
    line = Color(0xFFE5E5E5),
    soft = Color(0xFFEDEDED),
)

val DarkPalette = Palette(
    page = Color(0xFF181818),
    surface = Color(0xFF222222),
    text = Color(0xFFEEEEEE),
    muted = Color(0xFFAAAAAA),
    line = Color(0xFF404040),
    soft = Color(0xFF303030),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

val ControlShape = RoundedCornerShape(2.dp)
val SheetShape = RoundedCornerShape(4.dp)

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
) = BasicText(
    text = text,
    modifier = modifier,
    style = TextStyle(color = color, fontSize = size, fontWeight = weight, textAlign = align, fontFeatureSettings = "tnum"),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun LineIcon(@DrawableRes icon: Int, description: String?, modifier: Modifier = Modifier) = Image(
    painter = painterResource(icon),
    contentDescription = description,
    modifier = modifier.size(20.dp),
    colorFilter = ColorFilter.tint(LocalPalette.current.text),
)

/** Press and hover tint the surface; keyboard focus adds an outline. */
@Composable
fun Modifier.interactive(source: MutableInteractionSource): Modifier {
    val palette = LocalPalette.current
    val pressed by source.collectIsPressedAsState()
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    return this
        .background(if (pressed || hovered) palette.soft else Color.Transparent, ControlShape)
        .border(1.dp, if (focused) palette.text else Color.Transparent, ControlShape)
}
