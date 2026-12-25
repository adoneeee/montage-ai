package com.montagai.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Liquid Glass for the functional layer (bars, floating controls, sheets).
 * Apple's guidance: backdrop blur 20–40 px, 60–80% translucent fill, hairline highlight border,
 * used sparingly and never inside the content layer.
 *
 * Android has no system backdrop blur that is cheap and consistent, so this approximates the
 * material with a translucent fill, a top specular sheen and a hairline light border — the
 * regular variant, which keeps text legible over dark content.
 */
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(22.dp),
    tint: Color = Color.Transparent,
    strong: Boolean = false,
    elevated: Boolean = true,
): Modifier {
    val fill = if (strong) Ios.GlassFillStrong else Ios.GlassFill
    val sheen = Color.White.copy(alpha = if (strong) 0.10f else 0.16f)
    val top = sheen.compositeOver(fill)
    return this
        .then(
            if (elevated) {
                Modifier.shadow(
                    elevation = 18.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.55f),
                    spotColor = Color.Black.copy(alpha = 0.50f),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .background(
            Brush.verticalGradient(
                0f to top,
                0.42f to fill,
                1f to fill,
            ),
        )
        .then(if (tint != Color.Transparent) Modifier.background(tint.copy(alpha = 0.18f)) else Modifier)
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.30f),
                    Color.White.copy(alpha = 0.10f),
                    Color.White.copy(alpha = 0.04f),
                ),
            ),
            shape = shape,
        )
}

/** Floating glass capsule/card container. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    strong: Boolean = false,
    tint: Color = Color.Transparent,
    elevated: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.liquidGlass(shape, tint, strong, elevated), content = content)
}

/** Circular glass button for navigation bars and toolbars (44 pt hit target). */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Ios.Label,
    size: Dp = 44.dp,
    iconSize: Dp = 21.dp,
) {
    Box(
        modifier
            .size(size)
            .liquidGlass(CircleShape, elevated = enabled)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Ambient wallpaper for the content layer (behind the glass): a very dark base with two soft
 * indigo/teal glows. Apple: brand colour belongs in the content layer, where the glass picks it up.
 */
@Composable
fun IosBackdrop(modifier: Modifier = Modifier, showGlow: Boolean = true) {
    androidx.compose.foundation.Canvas(modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color(0xFF0B0B18),
                0.55f to Color(0xFF000000),
                1f to Color(0xFF000000),
            ),
        )
        if (showGlow) {
            val r1 = size.width * 0.95f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x3D6D7CFF), Color(0x146D7CFF), Color.Transparent),
                    center = Offset(size.width * 0.12f, -size.height * 0.02f),
                    radius = r1,
                ),
                radius = r1,
                center = Offset(size.width * 0.12f, -size.height * 0.02f),
            )
            val r2 = size.width * 0.85f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x2600C8E8), Color(0x0D00C8E8), Color.Transparent),
                    center = Offset(size.width * 0.95f, size.height * 0.10f),
                    radius = r2,
                ),
                radius = r2,
                center = Offset(size.width * 0.95f, size.height * 0.10f),
            )
        }
    }
}

/** Compact floating glass pill button with a label (e.g. the timeline "+"). */
@Composable
fun GlassPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Ios.Accent,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .liquidGlass(CircleShape, tint = tint, elevated = true)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Text(
            text = text,
            color = if (enabled) Ios.Label else Ios.Label3,
            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/**
 * Scroll edge effect (HIG › Layout › Visual hierarchy): a soft fade where scrolling content
 * meets a floating bar, instead of painting a solid bar background behind it.
 */
@Composable
fun ScrollEdgeFade(modifier: Modifier = Modifier, height: Dp = 84.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.verticalGradient(
                    0f to Color(0xF2000000),
                    0.55f to Color(0xA6000000),
                    1f to Color.Transparent,
                ),
            ),
    )
}
