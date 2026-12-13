package com.zardov.pricer.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Прайс-листы поставщиков: поиск ссылок на xlsx, xls и csv, скачивание и разбор строки с нужной позицией. */
object PriceList {
    private val fileRe = Regex("\\.(xlsx|xls|csv)(?:[?#].*)?$", RegexOption.IGNORE_CASE)
    private val priceWord = Regex("прайс|price", RegexOption.IGNORE_CASE)

    fun isFile(url: String): Boolean = fileRe.containsMatchIn(url)

    /** Ссылки на файлы на странице; сначала те, где в тексте или адресе есть «прайс». */
    fun fileLinks(doc: Document): List<String> {
        val links = doc.select("a[href]").mapNotNull { a ->
            val h = a.attr("abs:href")
            if (h.isNotBlank() && fileRe.containsMatchIn(h)) (a.text() + " " + h) to h else null
        }
        return links.sortedByDescending { if (priceWord.containsMatchIn(it.first)) 1 else 0 }.map { it.second }.distinct().take(3)
    }

    /** Ссылка на страницу «Прайс-лист» своего сайта, если файлов на странице нет. */
    fun priceLink(doc: Document, domain: String): String? =
        doc.select("a[href]").firstOrNull { a ->
            val h = a.attr("abs:href")
            Search.domainOf(h) == domain && !fileRe.containsMatchIn(h) && priceWord.containsMatchIn(a.text() + " " + h)
        }?.attr("abs:href")

    fun decode(bytes: ByteArray): String {
        val utf = String(bytes, Charsets.UTF_8)
        return if (utf.contains('�')) String(bytes, charset("windows-1251")) else utf
    }

    fun parseCsv(text: String): List<List<String>> {
        val head = text.take(3000)
        val delim = if (head.count { it == ';' } >= head.count { it == ',' }) ';' else ','
        return text.lineSequence().filter { it.isNotBlank() }.map { line ->
            val cells = ArrayList<String>()
            val sb = StringBuilder()
            var q = false
            for (ch in line) {
                when {
                    ch == '"' -> q = !q
                    ch == delim && !q -> { cells.add(sb.toString().trim()); sb.setLength(0) }
                    else -> sb.append(ch)
                }
            }
            cells.add(sb.toString().trim())
            cells as List<String>
        }.toList()
    }

    fun rowsOf(bytes: ByteArray, url: String): List<List<String>>? = try {
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        when {
            isZip -> Xlsx.read(bytes)
            XlsRead.isXls(bytes) -> XlsRead.read(bytes)
            url.lowercase().substringBefore('?').endsWith(".csv") -> parseCsv(decode(bytes))
            else -> null
        }
    } catch (e: Exception) { null }

    fun fromBytes(bytes: ByteArray, url: String, key: String): PriceHit? {
        val rows = rowsOf(bytes, url) ?: return null
        val hit = PriceParse.scanRows(rows, PriceParse.strictKey(key), "прайс-лист") ?: return null
        val file = url.substringBefore('?').substringAfterLast('/').take(40)
        return hit.copy(note = (file + (if (hit.note.isNotBlank()) ": " + hit.note else "")))
    }

    fun fromUrl(url: String, key: String): PriceHit? {
        val bytes = Search.fetchBytes(url) ?: return null
        return fromBytes(bytes, url, key)
    }

    /** Ищет прайс-лист на странице (и на странице «Прайс-лист» сайта) и берёт цену позиции. */
    fun find(doc: Document, domain: String, key: String): PriceHit? {
        var links = fileLinks(doc)
        if (links.isEmpty()) {
            val pl = priceLink(doc, domain) ?: return null
            val page = Search.pageText(pl) ?: return null
            links = fileLinks(Jsoup.parse(page.first, pl))
        }
        val hits = links.take(2).mapNotNull { fromUrl(it, key) }
        return hits.filter { it.sure }.minByOrNull { it.perM } ?: hits.minByOrNull { it.perM }
    }
}
