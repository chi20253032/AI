package ai.kiwami.app

import kotlin.math.abs

/**
 * 学習なしの英語算数文章題ソルバー（GSM8K 形式）。
 * 文を順に読み、数量を「名前付きの値」として記録し、動詞・語句の規則で演算を決める。
 */
object WordMath {
    private val words = mapOf(
        "zero" to 0.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0,
        "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "eleven" to 11.0, "twelve" to 12.0,
        "thirteen" to 13.0, "fourteen" to 14.0, "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0,
        "forty" to 40.0, "fifty" to 50.0, "hundred" to 100.0, "dozen" to 12.0, "a dozen" to 12.0,
    )
    private val sub = Regex("\\b(eats?|ate|gives?|gave|sells?|sold|loses?|lost|spends?|spent|uses?|used|pays?|paid|breaks?|broke|donates?|donated|takes? away|removes?|left|less|fewer|minus|off|discount|returns?|returned|drinks?|drank)\\b")
    private val add = Regex("\\b(more|buys?|bought|gets?|got|finds?|found|adds?|added|receives?|received|earns?|earned|plus|another|gains?|gained|collects?|picks?|picked|increase[sd]?|extra|additional)\\b")
    private val mul = Regex("\\b(each|every|per|times|a piece|apiece)\\b")

    data class Num(val v: Double, val pos: Int, val ctx: String)

    fun numbers(s: String): List<Num> {
        val out = mutableListOf<Num>()
        val taken = mutableListOf<IntRange>()
        // 分数: 1/4, 5/8, two-fifths, seven-tenths, a third, a quarter
        Regex("(\\d+)\\s*/\\s*(\\d+)").findAll(s).forEach {
            out += Num(it.groupValues[1].toDouble() / it.groupValues[2].toDouble(), it.range.first, ctx(s, it.range)); taken += it.range
        }
        val den = mapOf("half" to 2.0, "halves" to 2.0, "third" to 3.0, "thirds" to 3.0, "quarter" to 4.0, "quarters" to 4.0, "fourth" to 4.0, "fourths" to 4.0,
            "fifth" to 5.0, "fifths" to 5.0, "sixth" to 6.0, "sixths" to 6.0, "eighth" to 8.0, "eighths" to 8.0, "tenth" to 10.0, "tenths" to 10.0)
        Regex("\\b(a|one|two|three|four|five|six|seven|nine)[- ](third|thirds|quarter|quarters|fourth|fourths|fifth|fifths|sixth|sixths|eighth|eighths|tenth|tenths)\\b", RegexOption.IGNORE_CASE).findAll(s).forEach {
            val n = if (it.groupValues[1].lowercase() == "a") 1.0 else words[it.groupValues[1].lowercase()]!!
            out += Num(n / den[it.groupValues[2].lowercase()]!!, it.range.first, ctx(s, it.range)); taken += it.range
        }
        Regex("\\$?(\\d[\\d,]*\\.?\\d*)\\s*(%|percent)?").findAll(s).forEach {
            if (taken.any { r -> it.range.first in r }) return@forEach
            var v = it.groupValues[1].replace(",", "").trimEnd('.').toDoubleOrNull() ?: return@forEach
            if (it.groupValues[2].isNotEmpty()) v /= 100
            out += Num(v, it.range.first, s.substring(maxOf(0, it.range.first - 30), minOf(s.length, it.range.last + 30)).lowercase())
        }
        Regex("\\b(a dozen|zero|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|twenty|thirty|forty|fifty|hundred|dozen)\\b", RegexOption.IGNORE_CASE)
            .findAll(s).forEach { m ->
                if (taken.any { r -> m.range.first in r }) return@forEach
                if (m.value.lowercase() == "one" && Regex("one (of|day|more|another)").containsMatchIn(s.lowercase().substring(m.range.first))) return@forEach
                out += Num(words[m.value.lowercase()]!!, m.range.first, s.substring(maxOf(0, m.range.first - 30), minOf(s.length, m.range.last + 30)).lowercase())
            }
        return out.sortedBy { it.pos }
    }

    private fun ctx(s: String, r: IntRange) = s.substring(maxOf(0, r.first - 30), minOf(s.length, r.last + 30)).lowercase()

    fun solve(problem: String): Double? {
        val sents = problem.replace("$", " $").split(Regex("(?<=[.?!])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        val question = sents.lastOrNull { it.endsWith("?") } ?: sents.last()
        val body = sents.filter { it != question }
        var acc: Double? = null
        val all = mutableListOf<Double>()
        for (s in body + listOf(question)) {
            val l = s.lowercase()
            val ns = numbers(s).let { if (s == question && acc != null && !Regex("\\b(if|after|each|per|more|less|times)\\b").containsMatchIn(l)) emptyList() else it }
            for ((i, n) in ns.withIndex()) {
                all += n.v
                val c = n.ctx
                acc = when {
                    acc == null -> n.v
                    Regex("\\b(twice|double)\\b").containsMatchIn(l) && i == 0 && n.v == 2.0 -> acc
                    n.v < 1 && n.v > 0 && Regex("%|percent").containsMatchIn(c) ->
                        if (sub.containsMatchIn(c)) acc * (1 - n.v) else if (add.containsMatchIn(c)) acc * (1 + n.v) else acc * n.v
                    Regex("\\b${fmt(n.v)} times\\b").containsMatchIn(c) || (mul.containsMatchIn(c) && !add.containsMatchIn(c) && !sub.containsMatchIn(c)) -> acc * n.v
                    Regex("\\b(divid|split|shared? equally|among|average)").containsMatchIn(c) -> acc / n.v
                    sub.containsMatchIn(c) -> acc - n.v
                    add.containsMatchIn(c) -> acc + n.v
                    else -> acc + n.v
                }
            }
            if (Regex("\\b(twice|double)\\b").containsMatchIn(l) && acc != null) acc *= 2
            if (Regex("\\btriple\\b").containsMatchIn(l) && acc != null) acc *= 3
            if (Regex("\\bhalf\\b").containsMatchIn(l) && acc != null && Regex("\\b(half of|half as|half the|half)\\b").containsMatchIn(l)) acc /= 2
        }
        return acc
    }

    private fun fmt(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    fun correct(pred: Double?, gold: Double) = pred != null && abs(pred - gold) < 1e-4
}
