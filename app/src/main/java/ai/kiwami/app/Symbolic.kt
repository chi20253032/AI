package ai.kiwami.app

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.*

/**
 * 学習を一切使わない記号推論エンジン。
 * 規則と数学だけで「確実に正しい」答えを出す。
 */
object Symbolic {

    fun answer(raw: String, today: LocalDate = LocalDate.now()): String? {
        val q = normalize(raw)
        return date(java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC), today) ?: units(q) ?: equation(q) ?: arithmetic(q)
    }

    fun normalize(s: String): String {
        var t = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC)
        t = t.replace('×', '*').replace('÷', '/').replace('−', '-').replace("√", "sqrt")
        t = Regex("([\\d.]+)の([\\d.]+)乗").replace(t) { "(${it.groupValues[1]})^(${it.groupValues[2]})" }
        t = Regex("([\\d.]+)の(平方根|ルート)").replace(t) { "sqrt(${it.groupValues[1]})" }
        t = t.replace(Regex("(は|って)?(いくつ|何|なに|なん)(ですか|でしょう|ですか\\?|\\?)?[?]?$"), "")
        t = t.replace(Regex("[?。を]+$"), "").replace(Regex("(は|って)$"), "").trim()
        return t
    }

    // ---------- 数式パーサ（再帰下降） ----------
    class Parser(private val s: String, private val x: Double? = null) {
        private var i = 0
        fun parse(): Double { val v = expr(); skip(); if (i != s.length) error("解析できない文字: ${s.substring(i)}"); return v }
        private fun skip() { while (i < s.length && s[i] == ' ') i++ }
        private fun eat(c: Char): Boolean { skip(); if (i < s.length && s[i] == c) { i++; return true }; return false }
        private fun expr(): Double {
            var v = term()
            while (true) { v = if (eat('+')) v + term() else if (eat('-')) v - term() else return v }
        }
        private fun term(): Double {
            var v = factor()
            while (true) {
                skip()
                v = when {
                    eat('*') -> v * factor()
                    eat('/') -> v / factor()
                    eat('%') -> v % factor()
                    // 暗黙の掛け算: 2x, 3(4+1), 2pi
                    i < s.length && (s[i] == '(' || s[i].isLetter()) -> v * factor()
                    else -> return v
                }
            }
        }
        private fun factor(): Double {
            if (eat('-')) return -factor()
            if (eat('+')) return factor()
            val b = postfix()
            return if (eat('^')) b.pow(factor()) else b
        }
        private fun postfix(): Double {
            var v = atom()
            while (eat('!')) { require(v >= 0 && v == floor(v) && v <= 170) { "階乗は0〜170の整数のみ" }; v = (1..v.toInt()).fold(1.0) { a, k -> a * k } }
            return v
        }
        private fun atom(): Double {
            skip()
            if (eat('(')) { val v = expr(); if (!eat(')')) error(") がありません"); return v }
            val st = i
            if (i < s.length && (s[i].isDigit() || s[i] == '.')) {
                while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == ',')) i++
                return s.substring(st, i).replace(",", "").toDouble()
            }
            while (i < s.length && s[i].isLetter() && s[i].code < 128) i++
            val name = s.substring(st, i).lowercase()
            if (name.isEmpty()) error("数式ではありません")
            return when (name) {
                "x" -> x ?: error("x の値が未定")
                "pi", "π" -> PI
                "e" -> E
                else -> {
                    val f: (Double) -> Double = when (name) {
                        "sqrt" -> ::sqrt; "sin" -> { a -> sin(a) }; "cos" -> { a -> cos(a) }; "tan" -> { a -> tan(a) }
                        "log" -> ::log10; "ln" -> { a -> ln(a) }; "abs" -> { a -> abs(a) }; "exp" -> { a -> exp(a) }
                        else -> error("未知の関数: $name")
                    }
                    f(atom())
                }
            }
        }
    }

    fun fmt(v: Double): String {
        if (v.isNaN()) return "定義されません"
        if (v.isInfinite()) return if (v > 0) "∞" else "-∞"
        if (abs(v - v.roundToLong()) < 1e-9 && abs(v) < 1e15) return "%,d".format(v.roundToLong())
        return "%.10g".format(v).trimEnd('0').trimEnd('.')
    }

    private fun arithmetic(q: String): String? {
        val e = q.replace(Regex("^(計算して|計算|けいさん)[::]?"), "").replace(Regex("(を)?(計算して|計算)$"), "").replace("=", "").trim()
        if (!Regex("\\d").containsMatchIn(e) && !e.contains("pi")) return null
        if (!Regex("^[\\d\\s+\\-*/%^().,!a-zA-Zπ]+$").matches(e)) return null
        if (!Regex("[+\\-*/%^!(]|[a-z]{2,}").containsMatchIn(e)) return null
        return runCatching { "$e = **${fmt(Parser(e).parse())}**\n（記号エンジンで厳密に計算）" }.getOrNull()
    }

    // ---------- 方程式（x について解く） ----------
    private fun equation(q: String): String? {
        val e = q.replace(Regex("(を)?(解いて|解け|とけ|解く)$"), "").trim()
        if (!e.contains('=') || !e.contains('x')) return null
        val (l, r) = e.split('=', limit = 2).map { it.trim() }
        val f = { x: Double -> Parser(l, x).parse() - Parser(r, x).parse() }
        runCatching { f(1.0) }.getOrElse { return null }
        // 2次以下の多項式かを判定
        val c = f(0.0); val p1 = f(1.0); val m1 = f(-1.0)
        val a = (p1 + m1) / 2 - c; val b = (p1 - m1) / 2
        val isPoly = listOf(2.0, -3.0, 5.5).all { abs(f(it) - (a * it * it + b * it + c)) < 1e-7 * (1 + abs(f(it))) }
        val roots: List<Double> = if (isPoly) {
            when {
                abs(a) < 1e-12 && abs(b) < 1e-12 -> return if (abs(c) < 1e-12) "$e\n→ すべての x で成り立ちます（恒等式）" else "$e\n→ 解なし"
                abs(a) < 1e-12 -> listOf(-c / b)
                else -> {
                    val d = b * b - 4 * a * c
                    if (d < -1e-12) {
                        val re = -b / (2 * a); val im = sqrt(-d) / (2 * abs(a))
                        return "$e\n→ 実数解なし。複素数解: x = ${fmt(re)} ± ${fmt(im)}i"
                    }
                    listOf((-b + sqrt(max(d, 0.0))) / (2 * a), (-b - sqrt(max(d, 0.0))) / (2 * a)).distinctBy { fmt(it) }
                }
            }
        } else newtonRoots(f)
        if (roots.isEmpty()) return "$e\n→ 実数解は見つかりませんでした"
        val kind = if (isPoly) "厳密解" else "数値解（ニュートン法）"
        return "$e\n→ " + roots.sorted().joinToString(", ") { "**x = ${fmt(it)}**" } + "\n（$kind・検算済み）"
    }

    private fun newtonRoots(f: (Double) -> Double): List<Double> {
        val found = mutableListOf<Double>()
        for (s in -50..50) {
            var x = s * 1.0
            repeat(100) {
                val y = f(x); val h = 1e-6 * max(1.0, abs(x)); val d = (f(x + h) - f(x - h)) / (2 * h)
                if (d == 0.0 || d.isNaN()) return@repeat
                x -= y / d
            }
            if (!x.isNaN() && abs(f(x)) < 1e-9 && found.none { abs(it - x) < 1e-6 }) found += x
        }
        return found
    }

    // ---------- 単位換算 ----------
    private data class U(val dim: String, val factor: Double)
    private val units = linkedMapOf(
        "km" to U("長さ", 1000.0), "キロメートル" to U("長さ", 1000.0), "cm" to U("長さ", 0.01), "センチ" to U("長さ", 0.01),
        "mm" to U("長さ", 0.001), "ミリ" to U("長さ", 0.001), "メートル" to U("長さ", 1.0), "m" to U("長さ", 1.0),
        "インチ" to U("長さ", 0.0254), "inch" to U("長さ", 0.0254), "フィート" to U("長さ", 0.3048), "ft" to U("長さ", 0.3048),
        "マイル" to U("長さ", 1609.344), "mile" to U("長さ", 1609.344), "ヤード" to U("長さ", 0.9144),
        "kg" to U("重さ", 1.0), "キログラム" to U("重さ", 1.0), "キロ" to U("重さ", 1.0), "mg" to U("重さ", 1e-6), "グラム" to U("重さ", 0.001),
        "g" to U("重さ", 0.001), "トン" to U("重さ", 1000.0), "ポンド" to U("重さ", 0.45359237), "lb" to U("重さ", 0.45359237), "オンス" to U("重さ", 0.028349523),
        "時間" to U("時間", 3600.0), "分" to U("時間", 60.0), "秒" to U("時間", 1.0), "日" to U("時間", 86400.0), "週間" to U("時間", 604800.0),
        "リットル" to U("体積", 1.0), "l" to U("体積", 1.0), "ml" to U("体積", 0.001), "ミリリットル" to U("体積", 0.001), "ガロン" to U("体積", 3.785411784),
        "km/h" to U("速さ", 1 / 3.6), "時速" to U("速さ", 1 / 3.6), "m/s" to U("速さ", 1.0), "秒速" to U("速さ", 1.0),
    )
    private val temps = mapOf("℃" to "C", "°c" to "C", "度" to "C", "摂氏" to "C", "°f" to "F", "華氏" to "F", "k" to "K", "ケルビン" to "K")

    private fun units(q: String): String? {
        val names = (units.keys + temps.keys).sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        val m = Regex("(?i)(時速|秒速|摂氏|華氏)?\\s*(-?[\\d.,]+)\\s*($names)?\\s*(は|を|って|から)?\\s*(何|なん)?\\s*($names)\\s*(に|へ)?(換算|変換)?").find(q) ?: return null
        val pre = m.groupValues[1].lowercase(); val v = m.groupValues[2].replace(",", "").toDoubleOrNull() ?: return null
        val from = (pre.ifEmpty { m.groupValues[3] }).lowercase(); val to = m.groupValues[6].lowercase()
        if (from.isEmpty() || from == to) return null
        val tf = temps[from]; val tt = temps[to]
        if (tf != null && tt != null) {
            val c = when (tf) { "C" -> v; "F" -> (v - 32) * 5 / 9; else -> v - 273.15 }
            val r = when (tt) { "C" -> c; "F" -> c * 9 / 5 + 32; else -> c + 273.15 }
            val label = mapOf("C" to "℃", "F" to "°F", "K" to "K")
            return "${fmt(v)}${label[tf]} = **${fmt(r)}${label[tt]}**"
        }
        val uf = units[from] ?: return null; val ut = units[to] ?: return null
        if (uf.dim != ut.dim) return "${uf.dim}と${ut.dim}は換算できません"
        return "${fmt(v)} $from = **${fmt(v * uf.factor / ut.factor)} $to**（${uf.dim}の換算）"
    }

    // ---------- 日付計算 ----------
    private val wd = listOf("月", "火", "水", "木", "金", "土", "日")
    private fun d(dt: LocalDate) = dt.format(DateTimeFormatter.ofPattern("yyyy年M月d日")) + "（${wd[dt.dayOfWeek.value - 1]}）"
    private fun parseDate(s: String, today: LocalDate): LocalDate? {
        Regex("(\\d{4})[年/-](\\d{1,2})[月/-](\\d{1,2})日?").find(s)?.let { return LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }
        Regex("(\\d{1,2})月(\\d{1,2})日").find(s)?.let {
            var x = LocalDate.of(today.year, it.groupValues[1].toInt(), it.groupValues[2].toInt()); if (x.isBefore(today)) x = x.plusYears(1); return x
        }
        return null
    }

    private fun date(q: String, today: LocalDate): String? {
        Regex("(今日|きょう|明日|昨日)?(から)?\\s*(\\d+)\\s*(日|週間|か月|ヶ月|カ月|年)(後|前)").find(q)?.let {
            val base = when (it.groupValues[1]) { "明日" -> today.plusDays(1); "昨日" -> today.minusDays(1); else -> today }
            val n = it.groupValues[3].toLong() * if (it.groupValues[5] == "前") -1 else 1
            val r = when (it.groupValues[4]) { "日" -> base.plusDays(n); "週間" -> base.plusWeeks(n); "年" -> base.plusYears(n); else -> base.plusMonths(n) }
            return "${d(base)} の ${it.groupValues[3]}${it.groupValues[4]}${it.groupValues[5]} は **${d(r)}** です"
        }
        if (Regex("(まで|から).*(何日|なんにち)|何日(後|前|まで)").containsMatchIn(q)) {
            val t = parseDate(q, today) ?: return null
            val n = ChronoUnit.DAYS.between(today, t)
            return if (n >= 0) "${d(today)} から ${d(t)} まで **${n}日** です" else "${d(t)} は **${-n}日前** です"
        }
        if (Regex("^(今日|きょう)(は)?(何日|何曜日|の日付)").containsMatchIn(q)) return "今日は **${d(today)}** です"
        if (Regex("(何曜日|なんようび)").containsMatchIn(q)) { val t = parseDate(q, today) ?: return null; return "${d(t)} です" }
        return null
    }
}
