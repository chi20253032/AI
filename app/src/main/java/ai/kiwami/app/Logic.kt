package ai.kiwami.app

/**
 * 学習なしの論理推論エンジン（前向き連鎖）。
 * 例: 「ソクラテスは人間である。人間ならば死ぬ。ソクラテスは死ぬ？」
 *     「すべての鳥は動物。ペンギンは鳥。ペンギンは動物？」
 * 推論の過程（証明）も出力する。
 */
object Logic {
    data class Rule(val from: String, val to: String, val neg: Boolean = false)

    private fun strip(s: String) = s.trim().replace(Regex("(である|です|だ|になる|となる)$"), "").trim()

    fun answer(raw: String): String? {
        val t = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC)
        val parts = t.split(Regex("[。\\n]")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        val q = parts.last().removeSuffix("?").removeSuffix("か").removeSuffix("ですか").trim()
        val premises = parts.dropLast(1)
        val facts = mutableMapOf<String, MutableSet<String>>() // 個体 -> 属性
        val rules = mutableListOf<Rule>()
        for (p in premises) {
            val all = Regex("^(?:すべての|全ての|あらゆる)(.+?)は(.+?)(ではない|でない)?$").find(p)
            val cond = Regex("^(.+?)ならば(.+?)(ではない|でない)?$").find(p)
            val fact = Regex("^(.+?)は(.+)$").find(p)
            when {
                all != null -> rules += Rule(strip(all.groupValues[1]), strip(all.groupValues[2]), all.groupValues[3].isNotEmpty())
                cond != null -> rules += Rule(strip(cond.groupValues[1]), strip(cond.groupValues[2]), cond.groupValues[3].isNotEmpty())
                fact != null -> facts.getOrPut(strip(fact.groupValues[1])) { mutableSetOf() } += strip(fact.groupValues[2])
                else -> return null
            }
        }
        if (rules.isEmpty()) return null
        val qm = Regex("^(.+?)は(.+?)(ではない|でない)?$").find(q) ?: return null
        val subj = strip(qm.groupValues[1]); val target = strip(qm.groupValues[2]); val qneg = qm.groupValues[3].isNotEmpty()

        // 前向き連鎖で導出し、各属性の根拠を記録
        val known = facts[subj]?.toMutableSet() ?: return "前提に「$subj」についての情報がありません。"
        val why = known.associateWith { "前提より $subj は $it" }.toMutableMap()
        val negs = mutableMapOf<String, String>()
        var changed = true
        while (changed) {
            changed = false
            for (r in rules) if (r.from in known) {
                if (r.neg) { if (r.to !in negs) { negs[r.to] = "${why[r.from]} →「${r.from}ならば${r.to}ではない」より $subj は ${r.to} ではない"; changed = true } }
                else if (r.to !in known) { known += r.to; why[r.to] = "${why[r.from]} →「${r.from}ならば${r.to}」より $subj は ${r.to}"; changed = true }
            }
        }
        val yes = target in known; val no = target in negs
        return when {
            yes && no -> "前提が矛盾しています（$subj は $target であり、かつ $target ではない）。"
            yes -> (if (qneg) "**いいえ**" else "**はい**") + "。${subj}は「$target」に当てはまります。\n証明: ${why[target]}"
            no -> (if (qneg) "**はい**" else "**いいえ**") + "。${subj}は「$target」に当てはまりません。\n証明: ${negs[target]}"
            else -> "前提からは「$subj は $target」かどうか**決められません**（導出できた性質: ${known.joinToString("、")}）。"
        }
    }
}
