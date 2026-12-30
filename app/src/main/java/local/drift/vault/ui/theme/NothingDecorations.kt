package local.drift.vault.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Draws a subtle authentic Nothing OS dot-matrix background grid when Nothing OS mode is active.
 * Complete no-op in One UI mode.
 */
@Composable
fun Modifier.nothingDotGrid(
    spacing: Dp = 18.dp,
    dotRadius: Dp = 1.dp,
    dotColor: Color = Color(0xFF1F1F24)
): Modifier {
    val active = DriftColors.isNothing
    return if (!active) {
        this
    } else {
        this.drawBehind {
            val stepPx = spacing.toPx()
            val radiusPx = dotRadius.toPx()
            var y = stepPx / 2f
            while (y < size.height) {
                var x = stepPx / 2f
                while (x < size.width) {
                    drawCircle(color = dotColor, radius = radiusPx, center = Offset(x, y))
                    x += stepPx
                }
                y += stepPx
            }
        }
    }
}

/**
 * Renders a crisp dotted divider line in Nothing OS mode, or a clean hairline in One UI mode.
 */
@Composable
fun AdaptiveDivider(
    modifier: Modifier = Modifier,
    startPadding: Dp = 0.dp,
    endPadding: Dp = 0.dp
) {
    val isNothing = DriftColors.isNothing
    val borderColor = DriftColors.Border
    if (isNothing) {
        Canvas(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding)
                .height(1.dp)
        ) {
            drawLine(
                color = borderColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 8f), 0f)
            )
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding)
                .height(0.8.dp)
                .background(borderColor)
        )
    }
}

/**
 * Expressive heading that switches automatically between One UI bold sans
 * and Nothing OS ALL-CAPS dotted matrix (`Doto`) with the signature red dot indicator.
 */
@Composable
fun BrandHeading(
    text: String,
    fontSize: TextUnit = 26.sp,
    showRedDot: Boolean = true,
    color: Color? = null
) {
    val colors = DriftColors
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (colors.isNothing && showRedDot) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(colors.Accent)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = if (colors.isNothing) text.uppercase() else text,
            color = color ?: colors.Ink,
            fontFamily = colors.DisplayFont,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = if (colors.isNothing) 1.4.sp else (-0.5).sp
        )
    }
}
