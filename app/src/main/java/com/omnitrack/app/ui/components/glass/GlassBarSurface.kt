package com.omnitrack.app.ui.components.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.omnitrack.app.data.preferences.FloatingBarGlassStyle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

// Matches GlassBarShader's half3(24, 24, 26)/255 base tint so frosted, paused, and liquid-glass
// states crossfade seamlessly with zero color shift or brightness step.
private val GlassSurfaceColor = Color(0xFF18181A)

private const val PAUSED_SURFACE_ALPHA = 0.86f
private const val ACTIVE_SURFACE_ALPHA = 0.55f
private const val MAX_BLUR_RADIUS_DP = 24f

/**
 * Floating navigation bar backdrop supporting three explicit modes with smooth, gradual morphing:
 * - [FloatingBarGlassStyle.OFF]: solid translucent fill, zero live blur, zero shader.
 * - [FloatingBarGlassStyle.FROSTED_BLUR] (default): clean minimal Haze live blur + translucent fill,
 *   never allocating or running the AGSL liquid-refraction shader.
 * - [FloatingBarGlassStyle.LIQUID_GLASS]: neutral AGSL liquid-glass edge refraction on Android 13+
 *   (clean frosted blur + smooth neutral specular rim fallback on API < 33).
 *
 * When [pauseLiveBlur] toggles during scrolling or when switching modes, blur radius, surface tint
 * opacity, and optical edge refraction morph smoothly instead of snapping in a single frame, while
 * still detaching live blur and shader passes once settled at 0 so 120Hz scrolling stays light.
 */
@Composable
fun GlassBarSurface(
    hazeState: HazeState?,
    modifier: Modifier = Modifier,
    glassStyle: FloatingBarGlassStyle = FloatingBarGlassStyle.FROSTED_BLUR,
    pauseLiveBlur: Boolean = false
) {
    val wantLiveBlur = hazeState != null &&
        glassStyle != FloatingBarGlassStyle.OFF &&
        !pauseLiveBlur
    val wantLiquidRefraction = wantLiveBlur && glassStyle == FloatingBarGlassStyle.LIQUID_GLASS

    val blurProgress by animateFloatAsState(
        targetValue = if (wantLiveBlur) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (wantLiveBlur) 320 else 180,
            easing = FastOutSlowInEasing
        ),
        label = "glassBarBlurProgress"
    )
    val refractionProgress by animateFloatAsState(
        targetValue = if (wantLiquidRefraction) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (wantLiquidRefraction) 380 else 200,
            easing = FastOutSlowInEasing
        ),
        label = "glassBarRefractionProgress"
    )
    val surfaceMix = PAUSED_SURFACE_ALPHA + (ACTIVE_SURFACE_ALPHA - PAUSED_SURFACE_ALPHA) * blurProgress
    val blurRadiusDp = (MAX_BLUR_RADIUS_DP * blurProgress).dp
    val blurActive = hazeState != null && blurProgress > 0.01f

    val canUseAgslLiquidGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        (glassStyle == FloatingBarGlassStyle.LIQUID_GLASS || refractionProgress > 0.005f)

    if (canUseAgslLiquidGlass && hazeState != null) {
        SmoothRefractedGlassBar(
            hazeState = hazeState,
            blurActive = blurActive,
            blurRadius = blurRadiusDp,
            surfaceMix = surfaceMix,
            refractionStrength = refractionProgress,
            modifier = modifier
        )
    } else {
        val showFallbackRim = glassStyle == FloatingBarGlassStyle.LIQUID_GLASS
        val rimTopAlpha by animateFloatAsState(
            targetValue = when {
                !showFallbackRim -> 0f
                wantLiquidRefraction -> 0.24f
                else -> 0.10f
            },
            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
            label = "glassBarFallbackRimAlpha"
        )
        Box(
            modifier
                .then(if (blurActive) Modifier.barBackdrop(hazeState!!, blurRadiusDp) else Modifier)
                .drawWithCache {
                    val fill = GlassSurfaceColor.copy(alpha = surfaceMix)
                    val edge = if (rimTopAlpha > 0.005f) {
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = rimTopAlpha),
                                Color.White.copy(alpha = rimTopAlpha * 0.18f)
                            )
                        )
                    } else null
                    val strokeW = 1.dp.toPx()
                    onDrawBehind {
                        drawRect(fill)
                        if (edge != null) {
                            drawRoundRect(
                                brush = edge,
                                topLeft = Offset(strokeW / 2, strokeW / 2),
                                size = Size(size.width - strokeW, size.height - strokeW),
                                cornerRadius = CornerRadius((size.height - strokeW) / 2),
                                style = Stroke(strokeW)
                            )
                        }
                    }
                }
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun SmoothRefractedGlassBar(
    hazeState: HazeState,
    blurActive: Boolean,
    blurRadius: Dp,
    surfaceMix: Float,
    refractionStrength: Float,
    modifier: Modifier
) {
    val shader = remember { RuntimeShader(GlassBarShader) }
    val shaderActive = blurActive && refractionStrength > 0.005f

    Box(modifier) {
        if (shaderActive) {
            Box(
                Modifier
                    .matchParentSize()
                    .layout { measurable, constraints ->
                        val outset = 24.dp.roundToPx()
                        val placeable = measurable.measure(constraints.offset(outset * 2, outset * 2))
                        layout(placeable.width - outset * 2, placeable.height - outset * 2) {
                            placeable.place(-outset, -outset)
                        }
                    }
                    .graphicsLayer {
                        shader.setFloatUniform("resolution", size.width, size.height)
                        shader.setFloatUniform("density", density)
                        shader.setFloatUniform("outset", 24.dp.roundToPx().toFloat())
                        shader.setFloatUniform("refractionStrength", refractionStrength)
                        shader.setFloatUniform("surfaceMix", surfaceMix)
                        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "backdrop").asComposeRenderEffect()
                    }
                    .barBackdrop(hazeState, blurRadius)
            )
        } else {
            // Identical surfaceMix formula as the shader at refractionStrength == 0
            // (with zero extra rim jump so optical refraction & specular highlight bloom from 0 -> 1).
            Box(
                Modifier
                    .matchParentSize()
                    .then(if (blurActive) Modifier.barBackdrop(hazeState, blurRadius) else Modifier)
                    .drawWithCache {
                        val fill = GlassSurfaceColor.copy(alpha = surfaceMix)
                        onDrawBehind {
                            drawRect(fill)
                        }
                    }
            )
        }
    }
}

private fun Modifier.barBackdrop(hazeState: HazeState, blurRadius: Dp): Modifier = hazeEffect(state = hazeState) {
    this.blurRadius = blurRadius.coerceAtLeast(0.5.dp)
    backgroundColor = GlassSurfaceColor
    tints = listOf(HazeTint(Color.Transparent))
    noiseFactor = 0f
}
