package com.zardov.pricer.core

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Лёгкая работа с xlsx без Apache POI: запись таблицы запроса и чтение таблицы ответа. */
object Xlsx {

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun colName(i: Int): String {
        var n = i
        val sb = StringBuilder()
        do {
            sb.insert(0, ('A' + n % 26))
            n = n / 26 - 1
        } while (n >= 0)
        return sb.toString()
    }

    /** rows: первая строка — заголовок. Все значения пишутся как текст, числа — как числа. */
    fun write(rows: List<List<Any?>>): ByteArray {
        val sheet = StringBuilder()
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        val widths = listOf(18, 14, 16, 44, 18, 28)
        widths.forEachIndexed { i, w -> sheet.append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
        sheet.append("</cols><sheetData>")
        rows.forEachIndexed { r, row ->
            sheet.append("""<row r="${r + 1}">""")
            row.forEachIndexed { c, v ->
                val ref = colName(c) + (r + 1)
                when (v) {
                    null -> {}
                    is Number -> sheet.append("""<c r="$ref"><v>$v</v></c>""")
                    else -> sheet.append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${esc(v.toString())}</t></is></c>""")
                }
            }
            sheet.append("</row>")
        }
        sheet.append("</sheetData></worksheet>")

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>"""
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
            )
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Запрос цен" sheetId="1" r:id="rId1"/></sheets></workbook>"""
            )
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>"""
            )
            put("xl/worksheets/sheet1.xml", sheet.toString())
        }
        return out.toByteArray()
    }

    private fun parseDoc(bytes: ByteArray): org.w3c.dom.Document {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = false
        try {
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (e: Exception) {
            // на Android этот флаг может не поддерживаться
        }
        return f.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun textOf(n: Node): String {
        val sb = StringBuilder()
        val ts = (n as Element).getElementsByTagName("t")
        for (i in 0 until ts.length) sb.append(ts.item(i).textContent)
        return sb.toString()
    }

    private fun colIndex(ref: String): Int {
        var n = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') n = n * 26 + (ch - 'A' + 1) else break
        }
        return n - 1
    }

    /** Возвращает строки всех листов; колонки по позиции, пропуски — пустые строки. */
    fun read(bytes: ByteArray): List<List<String>> {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name.startsWith("xl/") && e.name.endsWith(".xml")) files[e.name] = z.readBytes()
                e = z.nextEntry
            }
        }
        val shared = ArrayList<String>()
        files["xl/sharedStrings.xml"]?.let { b ->
            val si = parseDoc(b).getElementsByTagName("si")
            for (i in 0 until si.length) shared.add(textOf(si.item(i)))
        }
        val rows = ArrayList<List<String>>()
        for (name in files.keys.filter { it.startsWith("xl/worksheets/sheet") }.sorted()) {
            val doc = parseDoc(files.getValue(name))
            val rowNodes = doc.getElementsByTagName("row")
            for (i in 0 until rowNodes.length) {
                val cells = (rowNodes.item(i) as Element).getElementsByTagName("c")
                val row = ArrayList<String>()
                for (j in 0 until cells.length) {
                    val c = cells.item(j) as Element
                    val idx = colIndex(c.getAttribute("r")).let { if (it < 0) row.size else it }
                    while (row.size <= idx) row.add("")
                    val type = c.getAttribute("t")
                    val v = c.getElementsByTagName("v")
                    val value = when (type) {
                        "s" -> if (v.length > 0) shared.getOrNull(v.item(0).textContent.trim().toIntOrNull() ?: -1) ?: "" else ""
                        "inlineStr" -> textOf(c)
                        else -> if (v.length > 0) v.item(0).textContent else ""
                    }
                    row[idx] = value
                }
                rows.add(row)
            }
        }
        return rows
    }

    /** Разбор таблицы ответа. Колонки как в нашем запросе: позиция, количество, цена, за что цена, срок, примечание. */
    fun parseQuotes(rows: List<List<String>>): List<ParsedQuote> {
        val out = ArrayList<ParsedQuote>()
        var header = ""
        for (row in rows) {
            if (row.isEmpty()) continue
            if (header.isEmpty() && row.any { it.lowercase().contains("цен") }) {
                header = row.filter { it.isNotBlank() }.joinToString(" ")
                continue
            }
            val key = row.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { Keys.norm(it) } ?: continue
            val priceCell = row.getOrNull(2)?.takeIf { it.isNotBlank() } ?: continue
            val unit = row.getOrNull(3) ?: ""
            val qty = row.getOrNull(1)?.toDoubleOrNull()
            val pm = Units.toPerMeter(priceCell, unit, header, qty)
            val perM = pm.perM ?: continue
            val lead = row.getOrNull(4) ?: ""
            val note = row.getOrNull(5) ?: ""
            val vat = Vat.detect("$note $priceCell $unit").let {
                if (it.status != VatStatus.UNKNOWN) it else Vat.detect(header)
            }
            out.add(ParsedQuote(key, perM, pm.confident, pm.raw, vat, lead, note))
        }
        return out
    }
}
