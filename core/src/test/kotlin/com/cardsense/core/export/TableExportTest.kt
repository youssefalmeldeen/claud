package com.cardsense.core.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

class TableExportTest {
    private val header = listOf("Date", "Merchant", "Amount")
    private val rows = listOf(
        listOf(Cell.Text("2026-12-01"), Cell.Text("كارفور \"المعادي\" & co <x>"), Cell.Number(2365.5)),
        listOf(Cell.Text("2026-12-02"), Cell.Text("=HYPERLINK(evil)"), Cell.Number(-100.0)),
    )

    @Test fun `csv has BOM, quotes text and keeps Arabic`() {
        val text = String(TableExport.csv(header, rows), Charsets.UTF_8)
        assertTrue(text.startsWith("﻿\"Date\",\"Merchant\",\"Amount\"\r\n"))
        assertTrue(text.contains("\"كارفور \"\"المعادي\"\" & co <x>\",2365.5\r\n"))
        assertTrue("formula is neutralised", text.contains("\"'=HYPERLINK(evil)\",-100\r\n"))
    }

    @Test fun `xlsx is a zip with the required parts and escaped inline strings`() {
        val bytes = TableExport.xlsx("Transactions", header, rows, rightToLeft = true)
        val parts = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                parts[e.name] = String(z.readBytes(), Charsets.UTF_8)
            }
        }
        assertEquals(
            setOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml", "xl/worksheets/sheet1.xml"),
            parts.keys,
        )
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("كارفور &quot;المعادي&quot; &amp; co &lt;x&gt;"))
        assertTrue(sheet.contains("<c r=\"C2\" s=\"2\"><v>2365.5</v></c>"))
        assertTrue(sheet.contains("rightToLeft=\"1\""))
        assertTrue(sheet.contains("<autoFilter ref=\"A1:C3\"/>"))
    }

    @Test fun `cell references`() {
        assertEquals("A1", TableExport.ref(0, 1))
        assertEquals("Z9", TableExport.ref(25, 9))
        assertEquals("AA2", TableExport.ref(26, 2))
    }
}
