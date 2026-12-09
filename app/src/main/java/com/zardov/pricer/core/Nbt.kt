package com.zardov.pricer.core

import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

data class NbtResult(val usdTjs: Double, val rubTjs: Double)

/** Курсы Национального банка Таджикистана: сомони за 1 USD и за 1 RUB. */
object Nbt {
    const val URL = "https://nbt.tj/en/kurs/"

    private fun toNum(s: String): Double? = s.trim().replace(" ", "").replace(" ", "").replace(",", ".").toDoubleOrNull()

    /**
     * Ищет строки таблицы с кодом валюты (USD, RUB) и берёт номинал и курс.
     * Структура страницы не проверялась на живых данных, поэтому разбор терпимый к порядку колонок:
     * номинал — целое число, курс — последнее дробное число в строке.
     */
    fun parse(html: String): NbtResult? {
        val doc = Jsoup.parse(html)
        fun pick(code: String, numeric: String): Double? {
            for (tr in doc.select("tr")) {
                val cells = tr.select("td,th").map { it.text().trim() }
                if (cells.none { it.equals(code, true) || it == numeric }) continue
                val ints = cells.filter { it.matches(Regex("\\d{1,4}")) && it != numeric }
                val decimals = cells.mapNotNull { c -> if (c.contains(Regex("\\d[.,]\\d"))) toNum(c) else null }
                if (decimals.isEmpty()) continue
                val nominal = ints.firstOrNull()?.toDoubleOrNull() ?: 1.0
                return decimals.last() / nominal
            }
            return null
        }
        val usd = pick("USD", "840")
        val rub = pick("RUB", "810")
        if (usd == null || rub == null) return null
        if (usd !in 5.0..20.0 || rub !in 0.03..0.5) return null
        return NbtResult(usd, rub)
    }

    /** Загрузка с сайта НБТ. Бросает исключение при сетевой ошибке. */
    fun fetch(client: OkHttpClient = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()): NbtResult? {
        val req = Request.Builder().url(URL).header("User-Agent", "Mozilla/5.0").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            return parse(resp.body?.string() ?: return null)
        }
    }
}
