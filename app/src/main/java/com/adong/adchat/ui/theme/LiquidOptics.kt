package com.adong.adchat.ui.theme

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.asComposeRenderEffect
import kotlin.math.min

/** Corners are in physical order. This matters for the drawer and for RTL sheets. */
internal fun lensCorners(rect: RoundRect?): FloatArray = rect?.run {
    floatArrayOf(topLeftCornerRadius.x, topRightCornerRadius.x, bottomRightCornerRadius.x, bottomLeftCornerRadius.x)
} ?: FloatArray(4)

internal fun lensDepth(size: Size, density: Float): Float =
    min(size.minDimension * .22f, 10f * density).coerceAtLeast(0f)

// No Android RenderEffect / RuntimeShader references in the modifier's generated remember lambdas.
// The shader samples a cropped and blurred display list. It never sees the pane's own children.
@RequiresApi(31)
internal object LiquidOptics {
    fun effect(
        size: Size, corners: FloatArray, density: Float, blur: Float, saturation: Float, strength: Float
    ): androidx.compose.ui.graphics.RenderEffect {
        val diffuse = RenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(saturation) }),
            RenderEffect.createBlurEffect(blur.coerceAtLeast(.5f), blur.coerceAtLeast(.5f), Shader.TileMode.CLAMP)
        )
        val glass = if (Build.VERSION.SDK_INT >= 33) {
            Lens33.refract(diffuse, size, corners, lensDepth(size, density), strength)
        } else diffuse
        return glass.asComposeRenderEffect()
    }
}

@RequiresApi(33)
internal object Lens33 {
    // Distance to a rounded rectangle and its outward normal. The crown is flat in the centre.
    // Near the rim, a convex cross section pulls the sampled image inwards. The outermost
    // fraction of the bevel separates the red and blue rays by less than a dp.
    private const val SOURCE = """
        uniform shader scene;
        uniform float2 extent;
        uniform float4 corners;
        uniform float depth;
        uniform float power;

        half4 main(float2 pixel) {
            float2 box = extent * 0.5;
            float2 p = pixel - box;
            float radius = p.y < 0.0 ? (p.x < 0.0 ? corners.x : corners.y)
                                     : (p.x < 0.0 ? corners.w : corners.z);
            float2 q = abs(p) - box + min(radius, min(box.x, box.y));
            float2 outer = max(q, 0.0);
            float len = length(outer);
            float d = len + min(max(q.x, q.y), 0.0) - radius;
            float2 n = sign(p) * (len > 0.001 ? outer / max(len, 0.001) :
                                  (q.x > q.y ? float2(1, 0) : float2(0, 1)));
            float rim = clamp(1.0 + d / max(0.01, depth), 0.0, 1.0);
            float curvature = 1.0 - sqrt(max(0.0, 1.0 - rim * rim));
            float2 ray = pixel - n * (depth * power * (0.48 * rim * rim + 1.12 * curvature));
            float2 uv = clamp(ray, float2(0.5), extent - 0.5);
            half4 c = scene.eval(uv);
            if (rim > 0.07) {
                float2 dispersion = n * (depth * 0.049 * rim);
                c.r = scene.eval(uv - dispersion).r;
                c.b = scene.eval(uv + dispersion).b;
                float spec = dot(n, float2(-0.57, -0.82164));
                float fresnel = rim * rim * rim;
                float caustic = max(0.0, 1.0 - abs(rim - 0.68) * 4.0);
                c.rgb = c.rgb * half(1.0 - rim * (1.0 - rim) * 0.38);
                c.rgb += half3(0.84,0.94,1.0) * half(
                    fresnel * (0.023 + 0.235 * spec * spec) + caustic * caustic * max(-spec,0.0) * 0.115);
            }
            return half4(min(c.rgb, half3(1.0)), 1.0);
        }
    """

    // RenderEffect snapshots the uniforms at creation. Reuse the compiled program on the UI thread.
    private val program by lazy {
        try {
            RuntimeShader(SOURCE)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    internal val available: Boolean get() = program != null

    @Synchronized
    fun refract(
        diffuse: RenderEffect, size: Size, corners: FloatArray, depth: Float, strength: Float
    ): RenderEffect {
        val shader = program ?: return diffuse
        shader.setFloatUniform("extent", size.width, size.height)
        shader.setFloatUniform("corners", corners)
        shader.setFloatUniform("depth", depth)
        shader.setFloatUniform("power", strength)
        return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "scene"), diffuse)
    }
}
