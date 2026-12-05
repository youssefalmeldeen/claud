package com.cardsense.core.export

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A cell is text or a number (numbers stay numeric in Excel so they can be summed). */
sealed interface Cell {
    data class Text(val value: String) : Cell
    data class Number(val value: Double) : Cell
    data object Empty : Cell
}

/** Builders for the two export formats. No libraries: CSV is text, XLSX is a small OOXML zip. */
object TableExport {

    /**
     * UTF-8 CSV with a byte-order mark, so Excel opens Arabic text correctly,
     * and RFC 4180 quoting.
     */
    fun csv(header: List<String>, rows: List<List<Cell>>): ByteArray {
        val sb = StringBuilder("﻿")
        sb.append(header.joinToString(",") { quote(it) }).append("\r\n")
        rows.forEach { row ->
            sb.append(
                row.joinToString(",") { cell ->
                    when (cell) {
                        is Cell.Text -> quote(cell.value)
                        is Cell.Number -> plain(cell.value)
                        Cell.Empty -> ""
                    }
                }
            ).append("\r\n")
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    /** Single-sheet .xlsx with inline strings, a bold frozen header row and an RTL flag for Arabic. */
    fun xlsx(sheetName: String, header: List<String>, rows: List<List<Cell>>, rightToLeft: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/workbook.xml", workbook(sheetName))
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheet(header, rows, rightToLeft))
        }
        return out.toByteArray()
    }

    private fun sheet(header: List<String>, rows: List<List<Cell>>, rtl: Boolean): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<sheetViews><sheetView workbookViewId=\"0\"")
        if (rtl) sb.append(" rightToLeft=\"1\"")
        sb.append("><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
        sb.append("<cols>")
        header.indices.forEach { i -> sb.append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"${if (i == 2) 32 else 16}\" customWidth=\"1\"/>") }
        sb.append("</cols><sheetData>")
        sb.append("<row r=\"1\">")
        header.forEachIndexed { c, h -> sb.append(textCell(ref(c, 1), h, style = 1)) }
        sb.append("</row>")
        rows.forEachIndexed { r, row ->
            val rowNum = r + 2
            sb.append("<row r=\"$rowNum\">")
            row.forEachIndexed { c, cell ->
                when (cell) {
                    is Cell.Text -> sb.append(textCell(ref(c, rowNum), cell.value, style = 0))
                    is Cell.Number -> sb.append("<c r=\"${ref(c, rowNum)}\" s=\"2\"><v>${plain(cell.value)}</v></c>")
                    Cell.Empty -> Unit
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData>")
        if (rows.isNotEmpty()) sb.append("<autoFilter ref=\"A1:${ref(header.size - 1, rows.size + 1)}\"/>")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun textCell(ref: String, value: String, style: Int) =
        "<c r=\"$ref\" t=\"inlineStr\"${if (style != 0) " s=\"$style\"" else ""}><is><t xml:space=\"preserve\">${xml(value)}</t></is></c>"

    /** 0-based column, 1-based row -> "A1". */
    fun ref(col: Int, row: Int): String {
        var n = col + 1
        val letters = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            letters.insert(0, ('A' + rem))
            n = (n - 1) / 26
        }
        return "$letters$row"
    }

    fun xml(s: String): String = buildString(s.length) {
        s.forEach { ch ->
            when {
                ch == '&' -> append("&amp;")
                ch == '<' -> append("&lt;")
                ch == '>' -> append("&gt;")
                ch == '"' -> append("&quot;")
                // Control characters are illegal in XML 1.0 (except tab/newline/CR).
                ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r' -> Unit
                else -> append(ch)
            }
        }
    }

    private fun quote(s: String): String {
        // Guard against CSV formula injection when the file is opened in Excel.
        val safe = if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }

    private fun plain(d: Double): String =
        if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) d.toLong().toString() else d.toBigDecimal().stripTrailingZeros().toPlainString()

    private fun workbook(name: String) =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${xml(name.take(31))}" sheetId="1" r:id="rId1"/></sheets></workbook>"""

    private const val CONTENT_TYPES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>"""

    private const val ROOT_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    private const val WORKBOOK_RELS =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""

    /** Styles: 0 default, 1 bold header with fill, 2 number with 2 decimals and thousands separator. */
    private const val STYLES =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFDCE6FF"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/><xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""
}
