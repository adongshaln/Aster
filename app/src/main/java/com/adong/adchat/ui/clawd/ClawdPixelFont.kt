package com.adong.adchat.ui.clawd

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 12px 像素点阵字体与复古像素气泡渲染器。
 *
 * 点阵资产 `assets/clawd/pixel_font_12.apx.gz` 由 TakWolf 的开源字体
 * Fusion Pixel 12px Proportional zh_Hans（SIL Open Font License 1.1）裁剪编译而来，
 * 覆盖 ASCII、全角标点、GB2312 全部 6,763 个常用简体汉字与星芒/音符符号（共 7,551 字形，~105 KB）。
 *
 * 纯 JVM 解析 + 1-bit 像素精确绘制，通过 `FilterQuality.None` 以整格像素呈现，
 * 与大 Clawd 的像素美术风格完全统一，同时避免引入数 MB 的完整中文字体 TTF。
 */
internal class ClawdPixelFont(
    val ascent: Int,
    val descent: Int,
    private val codepoints: IntArray,
    private val advances: ByteArray,
    private val widths: ByteArray,
    private val heights: ByteArray,
    private val xOffsets: ByteArray,
    private val yOffsets: ByteArray,
    private val blobOffsets: IntArray,
    private val blob: ByteArray,
) {
    data class Glyph(
        val codepoint: Int,
        val advance: Int,
        val width: Int,
        val height: Int,
        val xOffset: Int,
        val yOffset: Int,
        val blobOffset: Int,
        val rowBytes: Int,
    )

    data class WrappedLine(
        val text: String,
        val widthPx: Int,
    )

    val glyphCount: Int get() = codepoints.size
    val lineHeight: Int get() = (ascent + descent - 1).coerceAtLeast(14)

    fun glyphOf(codepoint: Int): Glyph? {
        val idx = codepoints.binarySearch(codepoint)
        if (idx < 0) return null
        val w = widths[idx].toInt() and 0xFF
        val h = heights[idx].toInt() and 0xFF
        return Glyph(
            codepoint = codepoint,
            advance = advances[idx].toInt() and 0xFF,
            width = w,
            height = h,
            xOffset = xOffsets[idx].toInt(),
            yOffset = yOffsets[idx].toInt(),
            blobOffset = blobOffsets[idx],
            rowBytes = (w + 7) / 8,
        )
    }

    fun isPixelSet(glyph: Glyph, rx: Int, ry: Int): Boolean {
        if (rx !in 0 until glyph.width || ry !in 0 until glyph.height) return false
        val byte = blob[glyph.blobOffset + ry * glyph.rowBytes + (rx ushr 3)].toInt() and 0xFF
        return (byte and (0x80 ushr (rx and 7))) != 0
    }

    fun advanceOf(ch: Char): Int {
        val cp = ch.code
        glyphOf(cp)?.let { return it.advance }
        return if (cp < 0x80) 7 else 12
    }

    fun measureWidth(text: String): Int {
        var total = 0
        for (ch in text) total += advanceOf(ch)
        return total
    }

    /**
     * 中文标点感知的紧凑换行：
     * - 单行放得下直接单行；
     * - 需要换行时优先在逗号/句号/省略号/空格后断开，并避免第二行出现孤零零的 1–2 个标点尾字。
     */
    fun wrapLines(text: String, maxWidthPx: Int): List<WrappedLine> {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()
        val limit = maxWidthPx.coerceAtLeast(48)
        val fullWidth = measureWidth(cleaned)
        if (fullWidth <= limit) {
            return listOf(WrappedLine(cleaned, fullWidth))
        }

        // 如果刚好可以舒服地分成 2 行，优先找最均衡的中文标点断点
        if (fullWidth <= limit * 2) {
            var bestIdx = -1
            var bestScore = Int.MAX_VALUE
            var prefixW = 0
            for (i in cleaned.indices) {
                prefixW += advanceOf(cleaned[i])
                if (i == cleaned.lastIndex) break
                val ch = cleaned[i]
                if (ch in PREFERRED_BREAK_AFTER) {
                    val leftW = prefixW
                    val rightW = fullWidth - prefixW
                    if (leftW <= limit && rightW <= limit && rightW >= 20) {
                        val balance = kotlin.math.abs(leftW - rightW)
                        if (balance < bestScore) {
                            bestScore = balance
                            bestIdx = i + 1
                        }
                    }
                }
            }
            if (bestIdx in 1 until cleaned.length) {
                val first = cleaned.substring(0, bestIdx).trimEnd()
                val second = cleaned.substring(bestIdx).trimStart()
                if (first.isNotEmpty() && second.isNotEmpty()) {
                    return listOf(
                        WrappedLine(first, measureWidth(first)),
                        WrappedLine(second, measureWidth(second)),
                    )
                }
            }
        }

        // 通用贪心换行（避免行首落单标点）
        val lines = ArrayList<WrappedLine>(3)
        val sb = StringBuilder()
        var lineW = 0
        for (ch in cleaned) {
            val adv = advanceOf(ch)
            if (lineW + adv > limit && sb.isNotEmpty()) {
                if (ch in FORBID_LINE_START && sb.length > 1) {
                    val carried = sb.last()
                    sb.deleteCharAt(sb.lastIndex)
                    val flushed = sb.toString().trimEnd()
                    lines.add(WrappedLine(flushed, measureWidth(flushed)))
                    sb.setLength(0)
                    sb.append(carried).append(ch)
                    lineW = advanceOf(carried) + adv
                } else {
                    val flushed = sb.toString().trimEnd()
                    lines.add(WrappedLine(flushed, measureWidth(flushed)))
                    sb.setLength(0)
                    if (ch != ' ') {
                        sb.append(ch)
                        lineW = adv
                    } else {
                        lineW = 0
                    }
                }
            } else {
                sb.append(ch)
                lineW += adv
            }
        }
        if (sb.isNotEmpty()) {
            val tail = sb.toString().trim()
            if (tail.isNotEmpty()) lines.add(WrappedLine(tail, measureWidth(tail)))
        }
        return lines
    }

    companion object {
        private val PREFERRED_BREAK_AFTER = setOf('，', '。', '！', '？', '…', '·', '、', ',', '!', '?', ' ')
        private val FORBID_LINE_START = setOf('，', '。', '！', '？', '…', '～', '、', ',', '.', '!', '?', '♪', '✦')

        fun parse(rawStream: InputStream): ClawdPixelFont {
            val pb = PushbackInputStream(BufferedInputStream(rawStream), 2)
            val b0 = pb.read()
            val b1 = pb.read()
            if (b1 != -1) pb.unread(b1)
            if (b0 != -1) pb.unread(b0)
            val decoded = if (b0 == 0x1F && b1 == 0x8B) GZIPInputStream(pb) else pb
            decoded.use { stream ->
                val data = DataInputStream(BufferedInputStream(stream))
                val m0 = data.readByte().toInt()
                val m1 = data.readByte().toInt()
                val m2 = data.readByte().toInt()
                val m3 = data.readByte().toInt()
                check(m0 == 'A'.code && m1 == 'P'.code && m2 == 'X'.code && m3 == '1'.code) {
                    "无效的像素字体文件头"
                }
                val ascent = data.readUnsignedByte()
                val descent = data.readUnsignedByte()
                val count = data.readUnsignedShort()

                val cps = IntArray(count)
                val advs = ByteArray(count)
                val ws = ByteArray(count)
                val hs = ByteArray(count)
                val xOffs = ByteArray(count)
                val yOffs = ByteArray(count)
                val offsets = IntArray(count)
                var blobBuf = ByteArray(count * 20)
                var blobPos = 0

                for (i in 0 until count) {
                    cps[i] = data.readUnsignedShort()
                    advs[i] = data.readByte()
                    val w = data.readUnsignedByte()
                    val h = data.readUnsignedByte()
                    ws[i] = w.toByte()
                    hs[i] = h.toByte()
                    xOffs[i] = data.readByte()
                    yOffs[i] = data.readByte()
                    offsets[i] = blobPos
                    val byteLen = ((w + 7) / 8) * h
                    if (blobPos + byteLen > blobBuf.size) {
                        blobBuf = blobBuf.copyOf(maxOf(blobBuf.size * 2, blobPos + byteLen))
                    }
                    if (byteLen > 0) {
                        data.readFully(blobBuf, blobPos, byteLen)
                        blobPos += byteLen
                    }
                }
                return ClawdPixelFont(
                    ascent = ascent,
                    descent = descent,
                    codepoints = cps,
                    advances = advs,
                    widths = ws,
                    heights = hs,
                    xOffsets = xOffs,
                    yOffsets = yOffs,
                    blobOffsets = offsets,
                    blob = blobBuf.copyOf(blobPos),
                )
            }
        }
    }
}

/** 进程级像素字体懒加载缓存（Dispatchers.IO 单次加载 ~2ms，零主线程 I/O）。 */
internal object ClawdPixelFontCache {
    @Volatile
    var cached: ClawdPixelFont? = null
        private set
    private val mutex = Mutex()

    suspend fun load(context: Context): ClawdPixelFont? = withContext(Dispatchers.IO) {
        cached ?: mutex.withLock {
            cached ?: runCatching {
                context.assets.open(ASSET_PATH).use { ClawdPixelFont.parse(it) }
            }.getOrNull()?.also { cached = it }
        }
    }

    internal const val ASSET_PATH = "clawd/pixel_font_12.apx"
}

/** 渲染完成的像素风格气泡位图及其逻辑网格尺寸（font-pixel 单位）。 */
internal data class RenderedPixelBubble(
    val bitmap: ImageBitmap,
    val gridWidth: Int,
    val gridHeight: Int,
)

/** 像素气泡调色板（浅纸与暗黑主题各有精致复古质感）。 */
internal data class PixelBubblePalette(
    val fillArgb: Int,
    val borderArgb: Int,
    val shadowArgb: Int,
    val highlightArgb: Int,
    val inkArgb: Int,
)

/**
 * 把文本与复古像素气泡整张渲染为一张紧凑逻辑网格 `ImageBitmap`（每个像素 = 1 字体像素）。
 * Compose 侧只需一次 `drawImage(..., filterQuality = FilterQuality.None)` 即可获得
 * 100% 锐利零锯齿模糊的像素气泡 + 像素字体，且渲染开销几乎为零。
 */
internal fun renderPixelSpeechBubble(
    font: ClawdPixelFont,
    text: String,
    maxTextWidthPx: Int,
    palette: PixelBubblePalette,
): RenderedPixelBubble? {
    val lines = font.wrapLines(text, maxTextWidthPx).take(3)
    if (lines.isEmpty()) return null

    val textW = lines.maxOf { it.widthPx }.coerceAtLeast(16)
    val lineH = font.lineHeight
    val textH = lines.size * lineH - 2
    val padX = 7
    val padY = 5

    val tailW = 5
    val shadowPad = 2
    val bodyW = textW + padX * 2
    val bodyH = textH + padY * 2
    val totalW = tailW + bodyW + shadowPad
    val totalH = bodyH + shadowPad

    val pixels = IntArray(totalW * totalH)

    fun setPx(x: Int, y: Int, argb: Int) {
        if (x in 0 until totalW && y in 0 until totalH) {
            pixels[y * totalW + x] = argb
        }
    }

    fun fillRect(x: Int, y: Int, w: Int, h: Int, argb: Int) {
        val x0 = x.coerceAtLeast(0)
        val y0 = y.coerceAtLeast(0)
        val x1 = (x + w).coerceAtMost(totalW)
        val y1 = (y + h).coerceAtMost(totalH)
        for (py in y0 until y1) {
            val rowOff = py * totalW
            for (px in x0 until x1) {
                pixels[rowOff + px] = argb
            }
        }
    }

    val bx = tailW
    // 1. 复古阶梯像素投影（右下 +2, +2）
    fillRect(bx + 2, 2, bodyW - 2, bodyH, palette.shadowArgb)
    fillRect(bx + 1, 3, bodyW, bodyH - 2, palette.shadowArgb)

    // 2. 切角阶梯像素外框（经典 RPG 对话框切 2px 角）
    fillRect(bx + 2, 0, bodyW - 4, bodyH, palette.borderArgb)
    fillRect(bx + 1, 1, bodyW - 2, bodyH - 2, palette.borderArgb)
    fillRect(bx + 0, 2, bodyW, bodyH - 4, palette.borderArgb)

    // 3. 气泡内部填充（保留 1px 阶梯像素外描边）
    fillRect(bx + 2, 1, bodyW - 4, bodyH - 2, palette.fillArgb)
    fillRect(bx + 1, 2, bodyW - 2, bodyH - 4, palette.fillArgb)

    // 4. 顶部 1px 暖纸内高光边，增加手绘纸片层次感
    fillRect(bx + 2, 1, bodyW - 4, 1, palette.highlightArgb)

    // 5. 左下角指向大 Clawd 的复古阶梯像素尾巴
    val ty = (bodyH - 8).coerceAtLeast(3)
    fillRect(bx - 1, ty, 2, 1, palette.borderArgb)
    fillRect(bx - 2, ty + 1, 3, 1, palette.borderArgb)
    fillRect(bx - 3, ty + 2, 4, 1, palette.borderArgb)
    fillRect(bx - 4, ty + 3, 5, 1, palette.borderArgb)
    fillRect(bx - 5, ty + 4, 6, 1, palette.borderArgb)
    fillRect(bx - 3, ty + 5, 4, 1, palette.borderArgb)
    fillRect(bx - 1, ty + 6, 2, 1, palette.borderArgb)
    // 尾巴内部打通填充色（无缝融入气泡本体）
    fillRect(bx - 1, ty + 1, 2, 1, palette.fillArgb)
    fillRect(bx - 2, ty + 2, 3, 1, palette.fillArgb)
    fillRect(bx - 3, ty + 3, 4, 1, palette.fillArgb)
    fillRect(bx - 2, ty + 4, 3, 1, palette.fillArgb)
    fillRect(bx - 1, ty + 5, 2, 1, palette.fillArgb)

    // 6. 逐字绘制 1-bit 锐利像素字形（极少数生僻字自动 12px 阈值点阵兜底）
    for (li in lines.indices) {
        var gx = bx + padX
        val baseY = padY + li * lineH + font.ascent - 2
        for (ch in lines[li].text) {
            val glyph = font.glyphOf(ch.code)
            if (glyph != null) {
                val topY = baseY - glyph.yOffset - glyph.height
                for (ry in 0 until glyph.height) {
                    for (rx in 0 until glyph.width) {
                        if (font.isPixelSet(glyph, rx, ry)) {
                            setPx(gx + glyph.xOffset + rx, topY + ry, palette.inkArgb)
                        }
                    }
                }
                gx += glyph.advance
            } else {
                gx += drawFallbackPixelChar(ch, gx, baseY, palette.inkArgb, ::setPx)
            }
        }
    }

    val bmp = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, totalW, 0, 0, totalW, totalH)
    return RenderedPixelBubble(
        bitmap = bmp.asImageBitmap(),
        gridWidth = totalW,
        gridHeight = totalH,
    )
}

/** 极少数不在 GB2312 内的生僻字（如特殊用户昵称）在 12×12 无抗锯齿画布上阈值点阵化，保持统一像素风。 */
private fun drawFallbackPixelChar(
    ch: Char,
    originX: Int,
    baseY: Int,
    inkArgb: Int,
    setPx: (Int, Int, Int) -> Unit,
): Int {
    val adv = if (ch.code < 0x80) 7 else 12
    if (ch.isWhitespace()) return adv
    runCatching {
        val size = 14
        val scratch = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            val canvas = AndroidCanvas(scratch)
            val paint = Paint().apply {
                isAntiAlias = false
                isFilterBitmap = false
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                color = 0xFFFFFFFF.toInt()
            }
            canvas.drawText(ch.toString(), 0f, 11f, paint)
            val topY = baseY - 11
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val alpha = (scratch.getPixel(x, y) ushr 24) and 0xFF
                    if (alpha >= 110) {
                        setPx(originX + x, topY + y, inkArgb)
                    }
                }
            }
        } finally {
            scratch.recycle()
        }
    }
    return adv
}
