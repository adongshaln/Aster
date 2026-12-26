package com.adong.adchat.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Build
import android.widget.FrameLayout

/** One evolving outline owns the pen stroke, paper fill and content clipping. */
internal class IslandSurfaceView(context: Context) : FrameLayout(context) {
    private val sheet = IslandSurfacePainter(resources.displayMetrics.density)
    val body get() = sheet.body
    internal val currentPalette get() = sheet.palette
    var active = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var borderClayMix: Float
        get() = sheet.borderClayMix
        set(value) {
            sheet.borderClayMix = value
            invalidate()
        }
    var borderAlphaDrop: Float
        get() = sheet.borderAlphaDrop
        set(value) {
            sheet.borderAlphaDrop = value
            invalidate()
        }

    init {
        setWillNotDraw(false)
        clipChildren = false
        clipToPadding = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setPalette(palette: IslandPalette) {
        sheet.applyPalette(palette)
        invalidate()
    }

    fun setInkState(weight: Float, bounce: Float, alpha: Float) {
        if (sheet.setInkState(weight, bounce, alpha)) invalidate()
    }

    fun render(now: Double) {
        sheet.render(now)
        invalidate()
    }

    fun containsPoint(x: Float, y: Float) = active && sheet.containsPoint(x, y)

    override fun onDraw(canvas: Canvas) {
        if (active) sheet.drawPaper(canvas)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (!active) return
        val save = sheet.beginClip(canvas)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(save)
        sheet.drawInk(canvas)
    }
}

/** The settings rehearsal and the overlay draw the same shape, at their own physical scale. */
internal class IslandSurfacePainter(private val density: Float) {
    val body = IslandJellyBody()
    private val contour = IslandInkContour()
    private val clip = Path()
    private val inkPath = Path()
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassTintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glassStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    var palette = IslandPalette.Light
        private set
    private val caustic = LinearGradient(
        0f, 0f, 0f, 1f, intArrayOf(0x00FFAB75, 0xFFFF9557.toInt(), 0xFFFFF3DA.toInt(), 0x00FFBC8F),
        floatArrayOf(0f, 0.35f, 0.64f, 1f), Shader.TileMode.CLAMP
    )
    private val lightMatrix = Matrix()
    private val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = caustic }
    private var shadowStep = -1
    private var shapeDirty = true
    private var inkWeight = 1f
    private var inkBounce = 1f
    private var inkAlpha = 1f
    var borderClayMix = 0.58f
        set(value) {
            val bounded = value.coerceIn(0f, 1f)
            if (field != bounded) {
                field = bounded
                shapeDirty = true
            }
        }
    var borderAlphaDrop = 0.16f
        set(value) {
            val bounded = value.coerceIn(0f, 1f)
            if (field != bounded) {
                field = bounded
                shapeDirty = true
            }
        }

    init {
        applyPalette(IslandPalette.Light)
    }

    fun applyPalette(palette: IslandPalette) {
        this.palette = palette
        paperPaint.color = palette.paper
        glassTintPaint.color = palette.glassTint
        glassStrokePaint.color = palette.glassStroke
        glassStrokePaint.strokeWidth = if (density >= 1f) density else 1f
        highlightPaint.color = palette.highlight
        highlightPaint.strokeWidth = 2f * density
        shadowStep = -1
        shapeDirty = true
    }

    fun setInkState(weight: Float, bounce: Float, alpha: Float): Boolean {
        if (inkWeight == weight && inkBounce == bounce && inkAlpha == alpha) return false
        inkWeight = weight
        inkBounce = bounce
        inkAlpha = alpha
        shapeDirty = true
        return true
    }

    /** Geometry changes, never the measured card. All paths and arrays are reused. */
    fun render(now: Double) {
        body.update(now)
        shapeDirty = true
    }

    private fun updateShape() {
        if (!shapeDirty) return
        shapeDirty = false
        contour.update(body, density, inkWeight, inkBounce)
        clip.rewind()
        inkPath.rewind()
        for (i in 0..IslandInkRing.SAMPLES) {
            val x = contour.outerX[i]
            val y = contour.outerY[i]
            if (i == 0) {
                clip.moveTo(x, y)
                inkPath.moveTo(x, y)
            } else {
                clip.lineTo(x, y)
                inkPath.lineTo(x, y)
            }
        }
        clip.close()
        for (i in IslandInkRing.SAMPLES downTo 0) inkPath.lineTo(contour.innerX[i], contour.innerY[i])
        inkPath.close()
        paperPaint.alpha = (body.paperAlpha * 255f).toInt().coerceIn(0, 255)
        inkPaint.color = mixColor(palette.clay, palette.edge, body.inkTransfer * borderClayMix)
        inkPaint.alpha = (inkAlpha * (1f - body.inkTransfer * borderAlphaDrop) * 255f).toInt().coerceIn(0, 255)
        if (palette.glass) {
            // Glass must arrive with the paper, even on the first nearly transparent frame.
            glassTintPaint.alpha = ((palette.glassTint ushr 24) * body.paperAlpha).toInt()
            glassStrokePaint.alpha = ((palette.glassStroke ushr 24) * body.paperAlpha).toInt()
            highlightPaint.alpha = ((palette.highlight ushr 24) * body.paperAlpha).toInt()
        }
        val p = body.edgeTravel
        lightPaint.alpha = (4f * p * (1f - p) * inkAlpha * 222f).toInt().coerceIn(0, 255)
        if (lightPaint.alpha > 0) {
            // A pair of glints follows the growing sides. One shader and matrix per surface.
            val span = (body.bottom - body.top) * 0.42f + 14f * density
            lightMatrix.setScale(1f, span)
            lightMatrix.postTranslate(0f, body.top + (body.bottom - body.top) * p - span * 0.55f)
            caustic.setLocalMatrix(lightMatrix)
        }
        applyShadow()
    }

    private fun applyShadow() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val step = (body.paperAlpha * 32f).toInt()
        if (step == shadowStep) return
        shadowStep = step
        if (step == 0) {
            paperPaint.clearShadowLayer()
        } else {
            val alpha = (((palette.shadow ushr 24) and 0xFF) * step / 32f).toInt()
            paperPaint.setShadowLayer(12f * density, 0f, 4f * density,
                (palette.shadow and 0x00FFFFFF) or (alpha shl 24))
        }
    }

    /** Match the winding fill, including the pen's small overlap at the upper-right shoulder. */
    fun containsPoint(x: Float, y: Float): Boolean {
        updateShape()
        var winding = 0
        var previous = IslandInkRing.SAMPLES
        for (i in 0..IslandInkRing.SAMPLES) {
            val x0 = contour.outerX[previous]
            val y0 = contour.outerY[previous]
            val x1 = contour.outerX[i]
            val y1 = contour.outerY[i]
            val side = (x1 - x0) * (y - y0) - (x - x0) * (y1 - y0)
            if (y0 <= y && y1 > y && side > 0f) winding++
            else if (y0 > y && y1 <= y && side < 0f) winding--
            previous = i
        }
        return winding != 0
    }

    fun drawPaper(canvas: Canvas) {
        updateShape()
        if (paperPaint.alpha > 0) {
            canvas.drawPath(clip, paperPaint)
            if (palette.glass) {
                // 玻璃家族：纸面之上叠半透明白、细描边与内侧高光；真实背景模糊由窗口级能力负责。
                canvas.drawPath(clip, glassTintPaint)
                canvas.drawPath(clip, glassStrokePaint)
                val save = canvas.save()
                canvas.clipPath(clip)
                canvas.drawPath(clip, highlightPaint)
                canvas.restoreToCount(save)
            }
        }
    }

    fun beginClip(canvas: Canvas): Int {
        updateShape()
        val save = canvas.save()
        canvas.clipPath(clip)
        return save
    }

    fun drawInk(canvas: Canvas) {
        updateShape()
        canvas.drawPath(inkPath, inkPaint)
        if (lightPaint.alpha > 0) canvas.drawPath(inkPath, lightPaint)
    }

    private fun mixColor(from: Int, to: Int, amount: Float): Int {
        fun channel(shift: Int): Int {
            val start = (from ushr shift) and 0xff
            return (start + (((to ushr shift) and 0xff) - start) * amount).toInt()
        }
        return (0xff shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
