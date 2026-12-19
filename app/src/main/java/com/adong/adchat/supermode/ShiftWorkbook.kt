package com.adong.adchat.supermode

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.adong.adchat.data.DocumentFiles
import com.adong.adchat.data.DocumentImport
import org.xmlpull.v1.XmlPullParser
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

/** Static cells only. Recognize Excel date/time styles, never evaluate formulas or follow links. */
internal object ShiftWorkbook {
    fun read(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        if (resolver.getType(uri) != DocumentFiles.XLSX && name?.endsWith(".xlsx", true) != true)
            return DocumentImport.readContent(context, uri).second
        return extract(requireNotNull(resolver.openInputStream(uri)).use {
            DocumentImport.boundedBytes(it, DocumentFiles.MAX_BYTES)
        })
    }

    private fun parse(part: ByteArray?, visit: (XmlPullParser) -> Unit) {
        if (part == null) return
        val xml = Xml.newPullParser()
        xml.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        xml.setInput(part.inputStream(), "UTF-8")
        while (xml.nextToken() != XmlPullParser.END_DOCUMENT) {
            require(xml.eventType != XmlPullParser.DOCDECL && xml.depth <= 64)
            if (xml.eventType == XmlPullParser.START_TAG || xml.eventType == XmlPullParser.END_TAG) visit(xml)
        }
    }

    fun extract(bytes: ByteArray): String {
        val parts = mutableMapOf<String, ByteArray>()
        val sheet = "xl/worksheets/sheet1.xml"
        val required = setOf(sheet, "xl/workbook.xml", "xl/styles.xml", "xl/sharedStrings.xml")
        var remaining = DocumentFiles.MAX_BYTES
        var entries = 0
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= 256)
                val data = DocumentImport.boundedBytes(zip, remaining)
                remaining -= data.size
                if (entry.name in required) parts[entry.name] = data
            }
        }
        var epoch = LocalDate.of(1899, 12, 30)
        parse(parts["xl/workbook.xml"]) { p ->
            if (p.eventType == XmlPullParser.START_TAG && p.name == "workbookPr" &&
                p.getAttributeValue(null, "date1904") in listOf("1", "true")) epoch = LocalDate.of(1904, 1, 1)
        }
        val strings = mutableListOf<String>()
        val cell = StringBuilder()
        parse(parts["xl/sharedStrings.xml"]) { p ->
            when {
                p.eventType == XmlPullParser.END_TAG && p.name == "si" -> {
                    require(strings.size < 20_000)
                    strings.add(cell.toString())
                    cell.clear()
                }
                p.eventType == XmlPullParser.START_TAG && p.name == "t" -> cell.append(p.nextText())
            }
        }
        val formats = mutableMapOf<Int, String>()
        val styles = mutableListOf<Int>()
        var inStyles = false
        parse(parts["xl/styles.xml"]) { p ->
            val open = p.eventType == XmlPullParser.START_TAG
            if (p.name == "cellXfs") inStyles = open
            if (open && p.name in listOf("numFmt", "xf")) {
                val id = p.getAttributeValue(null, "numFmtId")?.toIntOrNull() ?: 0
                if (p.name == "numFmt") formats[id] = p.getAttributeValue(null, "formatCode").orEmpty().lowercase()
                else if (inStyles) styles.add(id)
            }
        }
        fun number(raw: String, style: Int): String {
            val id = styles.getOrNull(style) ?: return raw
            val format = formats[id].orEmpty()
            val date = id in 14..17 || id == 22 || ("y" in format && "d" in format)
            val time = id in 18..22 || id in 45..47 || ("h" in format && "m" in format)
            val n = raw.toDoubleOrNull()?.takeIf { it in 0.0..80_000.0 } ?: return raw
            val stamp = epoch.plusDays(n.toLong()).atTime(LocalTime.MIDNIGHT).plusMinutes(((n % 1) * 1440).roundToInt().toLong())
            return when {
                date && time -> stamp.format(shiftFormat)
                date -> stamp.toLocalDate().toString()
                time -> stamp.format(DateTimeFormatter.ofPattern("HH:mm"))
                else -> raw
            }
        }
        val output = StringBuilder()
        var type = ""
        var style = 0
        var formula = false
        var skip = false
        val row = StringBuilder()
        parse(requireNotNull(parts[sheet])) { p ->
            if (p.eventType == XmlPullParser.START_TAG) when (p.name) {
                "row" -> {
                    row.clear()
                    skip = p.getAttributeValue(null, "hidden") in listOf("1", "true")
                }
                "c" -> {
                    type = p.getAttributeValue(null, "t").orEmpty()
                    style = p.getAttributeValue(null, "s")?.toIntOrNull() ?: 0
                    cell.clear()
                    formula = false
                }
                "v", "t" -> cell.append(p.nextText())
                "f" -> formula = true
            } else when (p.name) {
                "c" -> {
                    val raw = cell.toString()
                    val text = when {
                        formula -> "（公式）"
                        type == "s" -> strings[raw.toInt()]
                        type == "n" || type.isEmpty() -> number(raw, style)
                        type == "d" -> raw.replace('T', ' ')
                        else -> raw
                    }
                    row.append(text.replace('\n', ' ')).append('\t')
                    require(row.length <= DocumentImport.MAX_CHARS)
                }
                "row" -> if (!skip) {
                    output.appendLine(row.toString().trim())
                    require(output.length <= DocumentImport.MAX_CHARS)
                }
            }
        }
        return output.toString().trim().also { require(it.isNotBlank()) }
    }
}
