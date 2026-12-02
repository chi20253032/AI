package ai.kiwami.app

/**
 * 文章題ソルバー v2（学習なし）: 「項」単位の解析。
 * 1) 文を節に分け、節内で「〜ずつ / 1つあたり / 時給」など掛け算の手がかりがあれば数をまとめて1つの項にする
 * 2) 節の動詞から項の符号（増える / 減る）を決める
 * 3) 「〜倍 / 半分 / 〜より多い」は直前の項を基準に計算
 * 4) 質問の形（残り / 合計 / あといくら必要 / 差）で最終式を決める
 */
object WordMath2 {
    data class Term(val v: Double, val sign: Int, val clause: String)

    private val subV = Regex("\\b(got off|get off|off|eats?|ate|gives?|gave|sells?|sold|loses?|lost|spends?|spent|uses?|used|pays?|paid|breaks?|broke|broken|donates?|donated|removes?|drinks?|drank|buys?|bought|costs?|throws?|threw|cuts?|took|takes?)\\b")
    private val addV = Regex("\\b(got on|get on|gets?|got|finds?|found|adds?|added|receives?|received|earns?|earned|makes?|made|gains?|collects?|collected|picks?|picked|saves?|saved|wins?|won|allowance|extra|bonus|plus)\\b")
    private val mulCue = Regex("\\b(each|per|every|an hour|a day|a week|a month|apiece|times as|times|a piece|for \\$?\\d)|/")

    fun clauses(p: String): List<String> =
        p.replace(Regex("\\s+"), " ").split(Regex("(?<=[.?!])\\s+|,\\s*(?:and |but |then )?|\\s+(?:and|then|but)\\s+(?=[A-Za-z ]*\\d)"))
            .map { it.trim() }.filter { it.isNotEmpty() }

    var debug: ((String) -> Unit)? = null
    fun solve(problem: String): Double? {
        val sents = problem.split(Regex("(?<=[.?!])\\s+"))
        val qIdx = sents.indexOfLast { it.contains("?") }.takeIf { it >= 0 } ?: return null
        val question = sents.drop(qIdx).joinToString(" ").lowercase()
        val ctx = (sents.take(qIdx) + sents[qIdx].substringBefore("?").let { q ->
            // 質問文に条件（if ...）が含まれる場合は本文として扱う
            Regex("\\b(if|after|when)\\b.*", RegexOption.IGNORE_CASE).find(q)?.value ?: ""
        }).joinToString(" ")
        val terms = mutableListOf<Term>()
        for (c in clauses(ctx)) {
            val l = c.lowercase()
            val ns = WordMath.numbers(c).map { it.v }.filter { it != 0.0 }
            if (ns.isEmpty()) {
                // 数がなくても「twice / half」で直前の項を変換
                if (terms.isNotEmpty()) {
                    val last = terms.last()
                    when {
                        Regex("\\b(twice|double) as\\b").containsMatchIn(l) -> terms += Term(last.v * 2, 1, c)
                        Regex("\\bhalf as\\b").containsMatchIn(l) -> terms += Term(last.v / 2, 1, c)
                        Regex("\\bhalf\\b").containsMatchIn(l) && subV.containsMatchIn(l) -> terms += Term(running(terms) / 2, -1, c)
                    }
                }
                continue
            }
            val pct = Regex("(\\d+(?:\\.\\d+)?)\\s*(%|percent)").find(l)
            when {
                pct != null && terms.isNotEmpty() -> {
                    val base = running(terms)
                    val r = pct.groupValues[1].toDouble() / 100
                    terms += Term(base * r, if (Regex("\\b(off|discount|less|decrease|lost|spent|uses?|gave)").containsMatchIn(l)) -1 else if (Regex("\\b(more|increase|raise|tip|tax|interest)").containsMatchIn(l)) 1 else 0, c)
                }
                Regex("\\btimes (as many|as much|more|the)").containsMatchIn(l) && terms.isNotEmpty() ->
                    terms += Term(terms.last().v * ns[0], 1, c)
                Regex("\\b(more|fewer|less) than\\b").containsMatchIn(l) && terms.isNotEmpty() && ns.size == 1 ->
                    terms += Term(terms.last().v + if (Regex("more than").containsMatchIn(l)) ns[0] else -ns[0], 1, c)
                Regex("\\b(twice|double) as\\b").containsMatchIn(l) && terms.isNotEmpty() -> terms += Term(terms.last().v * 2, 1, c)
                ns.size >= 2 && mulCue.containsMatchIn(l) -> terms += Term(ns.fold(1.0) { a, b -> a * b }, sign(l, terms.isEmpty()), c)
                ns.size == 1 && mulCue.containsMatchIn(l) && terms.isNotEmpty() && Regex("\\b(each|per|every|apiece)\\b").containsMatchIn(l) &&
                    !Regex("\\b(has|had|have|there are)\\b").containsMatchIn(l) -> {
                    // 「each costs $3」: 直前の項（個数）× 単価 に置き換える
                    val last = terms.removeAt(terms.lastIndex)
                    terms += Term(last.v * ns[0], last.sign.takeIf { it != 0 } ?: sign(l, terms.isEmpty()), c)
                }
                else -> ns.forEach { terms += Term(it, sign(l, terms.isEmpty()), c) }
            }
        }
        if (terms.isEmpty()) return null
        // 割合の連鎖: 数を含む節がすべて「〜あたり」なら全部掛ける（例: 毎分4回×1回10分×1日2回×5日）
        val numClauses = clauses(ctx).filter { WordMath.numbers(it).isNotEmpty() }
        val qNums = WordMath.numbers(sents.drop(qIdx).joinToString(" ")).map { it.v }
        if (numClauses.size >= 2 && numClauses.all { mulCue.containsMatchIn(it.lowercase()) } && !Regex("\\b(left|remain|more|less|fewer|difference)\\b").containsMatchIn(question)) {
            val all = numClauses.flatMap { WordMath.numbers(it).map { n -> n.v } } + if (Regex("\\b(if|after|when)\\b").containsMatchIn(question)) emptyList() else qNums
            return convert(all.fold(1.0) { a, b -> a * b }, ctx.lowercase(), question)
        }
        debug?.invoke(terms.joinToString(" ") { "${if (it.sign < 0) "-" else if (it.sign > 0) "+" else "?"}${it.v}" })
        return convert(finalize(terms, question, problem) ?: return null, ctx.lowercase(), question)
    }

    /** 単位換算: 本文の単位と質問の単位が違えば変換 */
    private fun convert(v: Double, body: String, q: String): Double = when {
        Regex("how many hours").containsMatchIn(q) && Regex("minutes?").containsMatchIn(body) && !Regex("hours?").containsMatchIn(body) -> v / 60
        Regex("how many minutes").containsMatchIn(q) && Regex("hours?").containsMatchIn(body) && !Regex("minutes?").containsMatchIn(body) -> v * 60
        Regex("how many months").containsMatchIn(q) && Regex("years?").containsMatchIn(body) && !Regex("months?").containsMatchIn(body) -> v * 12
        Regex("how many (inches)").containsMatchIn(q) && Regex("feet|foot").containsMatchIn(body) && !Regex("inch").containsMatchIn(body) -> v * 12
        Regex("how many (cents)").containsMatchIn(q) && Regex("\\$|dollar").containsMatchIn(body) -> v * 100
        Regex("how many dozens?").containsMatchIn(q) -> v / 12
        else -> v
    }

    private fun finalize(terms: List<Term>, question: String, problem: String): Double? {
        val first = terms.first().v
        val rest = terms.drop(1)
        return when {
            Regex("how (much|many) more .*(need|have to|must)|still need|left to (pay|save|earn)").containsMatchIn(question) ->
                first - rest.sumOf { it.v }
            Regex("\\b(left|remain|remaining|still have|now|does .* have)\\b").containsMatchIn(question) ->
                first + rest.sumOf { it.v * (if (it.sign == 0) 1 else it.sign) }
            Regex("how (much|many) (more|less|fewer)|difference").containsMatchIn(question) && terms.size >= 2 ->
                kotlin.math.abs(terms[terms.size - 1].v - terms[terms.size - 2].v)
            Regex("\\b(each|per)\\b").containsMatchIn(question) && terms.size >= 2 && Regex("\\b(split|share|divid|equally)").containsMatchIn(problem.lowercase()) ->
                terms.dropLast(1).sumOf { it.v } / terms.last().v
            Regex("\\b(total|altogether|in all|combined|together|spend|spent|cost|pay|earn|make)\\b").containsMatchIn(question) ->
                if (terms.any { it.clause.contains("%") }) running(terms) else terms.sumOf { kotlin.math.abs(it.v) }
            else -> running(terms)
        }
    }

    private fun sign(l: String, first: Boolean): Int = when {
        first -> 1
        subV.containsMatchIn(l) -> -1
        addV.containsMatchIn(l) -> 1
        else -> 0
    }

    private fun running(t: List<Term>): Double = t.first().v + t.drop(1).sumOf { it.v * (if (it.sign == 0) 1 else it.sign) }
}
