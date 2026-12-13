package com.zardov.pricer.core

import java.io.ByteArrayOutputStream

/**
 * Чтение старых файлов Excel (.xls, BIFF8): контейнер OLE2, общие строки, числа, формулы-числа.
 * Нужны только значения ячеек. Книги, сохранённые в Excel 5/95 или с потоком меньше 4096 байт, не читаются (вернётся null).
 */
object XlsRead {
    private const val END = 0xFFFFFFFAL

    private fun u16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, o: Int): Long = u16(b, o).toLong() or (u16(b, o + 2).toLong() shl 16)
    private fun f64(b: ByteArray, o: Int): Double = java.lang.Double.longBitsToDouble(u32(b, o) or (u32(b, o + 4) shl 32))

    fun isXls(b: ByteArray): Boolean =
        b.size > 512 && b[0] == 0xD0.toByte() && b[1] == 0xCF.toByte() && b[2] == 0x11.toByte() && b[3] == 0xE0.toByte()

    private fun workbookStream(data: ByteArray): ByteArray? {
        val ss = 1 shl u16(data, 0x1E)
        if (ss != 512 && ss != 4096) return null
        val nfat = u32(data, 0x2C).toInt()
        val dir0 = u32(data, 0x30)
        val cutoff = u32(data, 0x38)
        val difat0 = u32(data, 0x44)
        val ndifat = u32(data, 0x48).toInt()

        fun sec(n: Long): ByteArray? {
            val o = (n + 1) * ss
            if (o < 0 || o >= data.size) return null
            return data.copyOfRange(o.toInt(), minOf(o + ss, data.size.toLong()).toInt())
        }

        val ids = ArrayList<Long>()
        for (i in 0 until 109) ids.add(u32(data, 0x4C + 4 * i))
        var d = difat0
        for (k in 0 until ndifat) {
            if (d >= END) break
            val s = sec(d) ?: break
            if (s.size < ss) break
            for (i in 0 until ss / 4 - 1) ids.add(u32(s, 4 * i))
            d = u32(s, ss - 4)
        }
        val fat = ArrayList<Long>()
        for (sid in ids.take(nfat)) {
            if (sid >= END) continue
            val s = sec(sid) ?: continue
            if (s.size < ss) continue
            for (i in 0 until ss / 4) fat.add(u32(s, 4 * i))
        }

        fun chain(start: Long): ByteArray {
            val out = ByteArrayOutputStream()
            var n = start
            var guard = 0
            while (n < END && n < fat.size && guard < fat.size) {
                out.write(sec(n) ?: break)
                n = fat[n.toInt()]
                guard++
            }
            return out.toByteArray()
        }

        val dirs = chain(dir0)
        var i = 0
        while (i + 128 <= dirs.size) {
            val nl = u16(dirs, i + 0x40)
            val name = String(dirs, i, maxOf(0, nl - 2), Charsets.UTF_16LE)
            val type = dirs[i + 0x42].toInt()
            if (type == 2 && (name == "Workbook" || name == "Book")) {
                val start = u32(dirs, i + 0x74)
                val size = u32(dirs, i + 0x78)
                if (size < cutoff) return null
                val all = chain(start)
                return if (all.size > size) all.copyOf(size.toInt()) else all
            }
            i += 128
        }
        return null
    }

    /** Строка общих строк может продолжаться в записях CONTINUE: тогда в начале продолжения стоит байт флагов. */
    private class Chunks(val c: List<ByteArray>) {
        var i = 0
        var p = 0
        fun left(): Int = c[i].size - p
        fun u8(): Int { val v = c[i][p].toInt() and 0xFF; p += 1; return v }
        fun u16(): Int { val v = (c[i][p].toInt() and 0xFF) or ((c[i][p + 1].toInt() and 0xFF) shl 8); p += 2; return v }
        fun u32(): Long { val v = XlsRead.u32(c[i], p); p += 4; return v }
        fun next() { i += 1; p = 0 }
        fun exhausted(): Boolean = i >= c.size - 1 && left() <= 0
        fun skip(n0: Int) {
            var n = n0
            while (n > 0) {
                if (left() <= 0) { if (i + 1 >= c.size) return; next(); continue }
                val t = minOf(n, left())
                p += t
                n -= t
            }
        }

        fun string(cchGiven: Int = -1): String {
            val cch = if (cchGiven >= 0) cchGiven else u16()
            val flags = u8()
            var wide = (flags and 1) != 0
            val ext = (flags and 4) != 0
            val rich = (flags and 8) != 0
            val runs = if (rich) u16() else 0
            val extLen = if (ext) u32().toInt() else 0
            val sb = StringBuilder()
            var rem = cch
            while (rem > 0) {
                if (left() <= 0) {
                    if (i + 1 >= c.size) break
                    next(); wide = (u8() and 1) != 0; continue
                }
                val n = minOf(rem, left() / (if (wide) 2 else 1))
                if (n == 0) {
                    if (i + 1 >= c.size) break
                    next(); wide = (u8() and 1) != 0; continue
                }
                val bytes = n * (if (wide) 2 else 1)
                sb.append(String(c[i], p, bytes, if (wide) Charsets.UTF_16LE else Charsets.ISO_8859_1))
                p += bytes
                rem -= n
            }
            skip(runs * 4 + extLen)
            return sb.toString()
        }
    }

    private fun rk(v: Long): Double {
        var x: Double
        if ((v and 2L) != 0L) {
            var n = (v shr 2).toInt()
            if ((n and 0x20000000) != 0) n -= 0x40000000
            x = n.toDouble()
        } else {
            x = java.lang.Double.longBitsToDouble((v and 0xFFFFFFFCL) shl 32)
        }
        if ((v and 1L) != 0L) x /= 100.0
        return x
    }

    private fun numStr(d: Double): String {
        if (d.isNaN() || d.isInfinite()) return ""
        if (d == Math.floor(d) && Math.abs(d) < 1e15) return d.toLong().toString()
        return java.math.BigDecimal(d.toString()).stripTrailingZeros().toPlainString()
    }

    private class Rec(val id: Int, val data: ByteArray)

    /** Строки всех листов; колонки по позиции, пропуски — пустые строки. null — формат не поддержан. */
    fun read(bytes: ByteArray): List<List<String>>? {
        if (!isXls(bytes)) return null
        val wb = workbookStream(bytes) ?: return null
        val recs = ArrayList<Rec>()
        var o = 0
        while (o + 4 <= wb.size) {
            val id = u16(wb, o)
            val len = u16(wb, o + 2)
            val end = minOf(o + 4 + len, wb.size)
            recs.add(Rec(id, wb.copyOfRange(o + 4, end)))
            o = end
        }
        val sst = ArrayList<String>()
        val sheets = ArrayList<HashMap<Long, String>>()
        var cur: HashMap<Long, String>? = null
        var pending: Long = -1
        fun key(r: Int, c: Int): Long = (r.toLong() shl 20) or c.toLong()
        var i = 0
        while (i < recs.size) {
            val rec = recs[i]
            val d = rec.data
            try {
                when {
                    rec.id == 0x0809 -> {
                        if (d.size >= 4 && u16(d, 2) == 0x0010) { cur = HashMap(); sheets.add(cur) } else cur = null
                    }
                    rec.id == 0x000A -> cur = null
                    rec.id == 0x00FC -> {
                        val chunks = ArrayList<ByteArray>()
                        chunks.add(d.copyOfRange(8, d.size))
                        var j = i + 1
                        while (j < recs.size && recs[j].id == 0x003C) { chunks.add(recs[j].data); j++ }
                        val total = u32(d, 4).toInt()
                        val r = Chunks(chunks)
                        try {
                            for (k in 0 until total) {
                                if (r.exhausted()) break
                                sst.add(r.string())
                            }
                        } catch (e: Exception) { }
                        i = j
                        continue
                    }
                    cur != null -> {
                        val c = cur!!
                        when (rec.id) {
                            0x00FD -> { val idx = u32(d, 6).toInt(); c[key(u16(d, 0), u16(d, 2))] = sst.getOrNull(idx) ?: "" }
                            0x0203 -> c[key(u16(d, 0), u16(d, 2))] = numStr(f64(d, 6))
                            0x027E -> c[key(u16(d, 0), u16(d, 2))] = numStr(rk(u32(d, 6)))
                            0x00BD -> {
                                val row = u16(d, 0)
                                val c0 = u16(d, 2)
                                val last = u16(d, d.size - 2)
                                for (k in 0..(last - c0)) c[key(row, c0 + k)] = numStr(rk(u32(d, 4 + 6 * k + 2)))
                            }
                            0x0204 -> {
                                val cch = u16(d, 6)
                                c[key(u16(d, 0), u16(d, 2))] = Chunks(listOf(d.copyOfRange(8, d.size))).string(cch)
                            }
                            0x0006 -> {
                                val row = u16(d, 0)
                                val col = u16(d, 2)
                                if ((d[12].toInt() and 0xFF) == 0xFF && (d[13].toInt() and 0xFF) == 0xFF) {
                                    if (d[6].toInt() == 0) pending = key(row, col)
                                } else c[key(row, col)] = numStr(f64(d, 6))
                            }
                            0x0207 -> if (pending >= 0) {
                                val cch = u16(d, 0)
                                c[pending] = Chunks(listOf(d.copyOfRange(2, d.size))).string(cch)
                                pending = -1
                            }
                        }
                    }
                }
            } catch (e: Exception) { }
            i++
        }
        val out = ArrayList<List<String>>()
        for (sh in sheets) {
            val byRow = java.util.TreeMap<Int, HashMap<Int, String>>()
            for ((k, v) in sh) byRow.getOrPut((k shr 20).toInt()) { HashMap() }[(k and 0xFFFFF).toInt()] = v
            for ((_, cols) in byRow) {
                val m = (cols.keys.maxOrNull() ?: -1) + 1
                out.add(List(m) { cols[it] ?: "" })
            }
        }
        return out
    }
}
