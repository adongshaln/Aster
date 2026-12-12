package com.adong.adchat.ui.workspace

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.data.DocumentFiles
import com.adong.adchat.data.DocumentImport
import com.adong.adchat.data.artworkFormat
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.Writer
import java.util.zip.ZipInputStream

/** Library browsing must never fetch an image URL or grant access to arbitrary local paths. */
internal fun localArtwork(context: Context, source: String): File? {
    if (!source.startsWith("file://")) return null
    val candidate = File(source.removePrefix("file://")).canonicalFile
    val parent = candidate.parentFile ?: return null
    return candidate.takeIf {
        it.isFile && parent in listOf("artworks", "chat-illustrations").map { dir ->
            File(context.filesDir, dir).canonicalFile
        } && it.length() > 0L
    }
}

internal class WorkExport private constructor(
    val name: String,
    val mime: String,
    private val attachment: ChatFileAttachment? = null,
    private val source: String? = null
) {
    fun write(context: Context, uri: Uri) {
        val resolver = context.contentResolver
        requireNotNull(resolver.openOutputStream(uri, "w")) { "无法打开导出位置" }.use { output ->
            if (attachment != null) output.write(attachment.bytes())
            else requireNotNull(localArtwork(context, source.orEmpty())) { "图片已不可用" }
                .inputStream().use { it.copyTo(output) }
        }
    }

    companion object {
        fun file(file: ChatFileAttachment): WorkExport {
            val name = file.name.substringAfterLast('/').substringAfterLast('\\')
                .filter { it >= ' ' }.ifBlank { "Aster" }
            return WorkExport(name, file.mimeType.substringBefore(';'), attachment = file)
        }

        fun image(file: File): WorkExport {
            val source = "file://${file.absolutePath}"
            val header = ByteArray(12)
            file.inputStream().use { it.read(header) }
            val (ext, type) = artworkFormat(header, source)
            return WorkExport("Aster-${System.currentTimeMillis()}.$ext", type, source = source)
        }
    }
}

private const val MAX_PREVIEW = 400_000

/** Extract a text companion from documents made by Aster. Preserve the original export unchanged. */
internal fun workspacePreview(context: Context, file: ChatFileAttachment): String {
    if (file.encoding == "utf-8") return file.content
    require(file.sizeBytes in 1..DocumentFiles.MAX_BYTES)
    val bytes = file.bytes()
    return when (file.mimeType.substringBefore(';')) {
        DocumentFiles.PDF -> {
            PDFBoxResourceLoader.init(context.applicationContext)
            PDDocument.load(bytes).use { pdf ->
                require(!pdf.isEncrypted && pdf.currentAccessPermission.canExtractContent() && pdf.numberOfPages <= 200)
                val text = StringBuilder()
                PDFTextStripper().writeText(pdf, object : Writer() {
                    override fun write(buf: CharArray, off: Int, len: Int) {
                        require(text.length + len <= MAX_PREVIEW)
                        text.append(buf, off, len)
                    }
                    override fun close() = Unit
                    override fun flush() = Unit
                })
                text.toString().trim()
            }
        }
        DocumentFiles.DOCX, DocumentFiles.PPTX, DocumentFiles.XLSX -> officePreview(bytes)
        else -> error("仅支持导出此格式")
    }
}

private val previewPart = Regex("""(word/document|ppt/slides/slide[0-9]+|xl/worksheets/sheet[0-9]+)\.xml""")

private fun officePreview(bytes: ByteArray): String {
    val output = StringBuilder()
    ZipInputStream(bytes.inputStream()).use { zip ->
        var entries = 0
        var remaining = 20 * 1024 * 1024
        while (true) {
            val entry = zip.nextEntry ?: break
            require(++entries <= 256)
            val data = DocumentImport.boundedBytes(zip, remaining)
            remaining -= data.size
            if (!previewPart.matches(entry.name)) continue
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
                setInput(data.inputStream(), "UTF-8")
            }
            if (output.isNotEmpty()) output.append('\n')
            var reading = false
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                when (parser.eventType) {
                    XmlPullParser.DOCDECL -> error("不支持含实体声明的文档")
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "t", "v" -> reading = true
                        "f" -> { reading = true; output.append('=') }
                        "tab" -> output.append('\t')
                        "br" -> output.append('\n')
                    }
                    XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (reading) output.append(parser.text)
                    XmlPullParser.END_TAG -> when (parser.name) {
                        "t", "v", "f" -> reading = false
                        "p", "row" -> output.append('\n')
                        "c" -> output.append('\t')
                    }
                }
                require(output.length <= MAX_PREVIEW)
                parser.nextToken()
            }
        }
    }
    return output.toString().trim()
}
