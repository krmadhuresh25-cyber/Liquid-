
package com.example.liquidglass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val GLASS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float2 light;
uniform float radius;
uniform float refraction;
uniform float tint;
uniform float press;
uniform float dp;

float sdf(float2 p) {
    float2 q = abs(p) - size * 0.5 + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

half4 main(float2 xy) {
    float2 p = xy - size * 0.5;
    float d = sdf(p);
    float2 e = float2(1.0, 0.0);
    float2 n = float2(sdf(p + e.xy) - sdf(p - e.xy), sdf(p + e.yx) - sdf(p - e.yx));
    n /= max(length(n), 0.001);

    // Circular bevel: displacement rises steeply toward the rim
    float bevel = max(min(radius, 30.0 * dp), 1.0);
    float edge = clamp(1.0 + d / bevel, 0.0, 1.0);
    float2 shift = -n * refraction * (1.0 - sqrt(max(1.0 - edge * edge, 0.0)));

    // Chromatic aberration: each channel bends by a different amount
    float2 lo = float2(0.5);
    float2 hi = size - 0.5;
    half r = content.eval(clamp(xy + shift * 1.18, lo, hi)).r;
    half g = content.eval(clamp(xy + shift, lo, hi)).g;
    half b = content.eval(clamp(xy + shift * 0.82, lo, hi)).b;
    half3 c = mix(half3(r, g, b), half3(1.0), half(tint));

    // Specular rim facing the light, plus a soft touch sheen
    float2 l = light - size * 0.5;
    l /= max(length(l), 0.001);
    float rim = smoothstep(-2.5 * dp, 0.0, d);
    float spec = rim * (0.18 + 0.82 * pow(abs(dot(n, l)), 6.0));
    float dist = length(xy - light) / (140.0 * dp);
    float sheen = exp(-dist * dist) * (0.05 + 0.17 * press);
    c += half(spec * 0.75 + sheen);
    return half4(clamp(c, 0.0, 1.0), 1.0);
}
"""

enum class Wallpaper(val title: String, val base: Color, val blobs: List<Color>) {
    Aurora("Aurora", Color(0xFF04121F), listOf(Color(0xFF00E5A8), Color(0xFF2979FF), Color(0xFF9C4DFF))),
    Sunset("Sunset Prism", Color(0xFF2B0A3D), listOf(Color(0xFFFF6D3A), Color(0xFFFF2E93), Color(0xFFFFC53D))),
    Dark("Minimal Dark", Color(0xFF09090C), listOf(Color(0xFF343A48), Color(0xFF1E222C), Color(0xFF4A5060)))
}

class GlassState {
    var wallpaper by mutableStateOf(Wallpaper.Aurora)
    var blur by mutableFloatStateOf(5f)
    var refraction by mutableFloatStateOf(30f)
    var tint by mutableFloatStateOf(0.1f)
    var time by mutableFloatStateOf(0f)
    var screen by mutableStateOf(Size.Zero)
    var light by mutableStateOf(Offset.Zero)
    var press by mutableFloatStateOf(0f)
    var target = Offset.Zero
    var pressed = false
}

fun DrawScope.wallpaper(w: Wallpaper, t: Float, s: Size) {
    if (s.width <= 0f) return
    drawRect(w.base, size = s)
    w.blobs.forEachIndexed { i, color ->
        val a = t * (0.25f + i * 0.09f) + i * 2.1f
        val center = Offset(s.width * (0.5f + 0.4f * cos(a)), s.height * (0.2f + 0.3f * i + 0.12f * sin(a * 1.3f)))
        val r = s.width * 0.8f
        drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), center, r), r, center)
    }
    // Hard-edged stripes make the refraction visible
    val step = s.width / 7f
    var x = -s.height + (t * 18f) % step
    while (x < s.width) {
        drawLine(Color.White.copy(alpha = 0.15f), Offset(x, 0f), Offset(x + s.height, s.height), 2.dp.toPx())
        x += step
    }
}

@Composable
fun LiquidGlass(
    state: GlassState,
    modifier: Modifier = Modifier,
    corner: Dp = 28.dp,
    magnify: Float = 1f,
    blurScale: Float = 1f,
    under: DrawScope.() -> Unit = {},
    content: @Composable BoxScope.() -> Unit = {}
) {
    val shader = remember { RuntimeShader(GLASS_AGSL) }
    var pos by remember { mutableStateOf(Offset.Zero) }
    val outline = RoundedCornerShape(corner)

    Box(modifier.onGloballyPositioned { pos = it.positionInRoot() }) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val local = state.light - pos
                    shader.setFloatUniform("size", size.width, size.height)
                    shader.setFloatUniform("light", local.x, local.y)
                    shader.setFloatUniform("radius", min(corner.toPx(), size.minDimension / 2f))
                    shader.setFloatUniform("refraction", min(state.refraction.dp.toPx(), size.minDimension * 0.4f))
                    shader.setFloatUniform("tint", state.tint)
                    shader.setFloatUniform("press", state.press)
                    shader.setFloatUniform("dp", 1.dp.toPx())
                    val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
                    val blur = state.blur.dp.toPx() * blurScale
                    renderEffect = (if (blur > 0.5f) RenderEffect.createChainEffect(
                        lens, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
                    ) else lens).asComposeRenderEffect()
                    shape = outline
                    clip = true
                }
                .drawBehind {
                    scale(magnify) {
                        translate(-pos.x, -pos.y) { wallpaper(state.wallpaper, state.time, state.screen) }
                        under()
                    }
                }
        )
        content()
    }
}
