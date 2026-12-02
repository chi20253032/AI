package ai.kiwami.app

/**
 * 極AI 中枢。学習済みモデルは一切使わない。
 * 1) 論理推論エンジン（前提からの証明）
 * 2) 記号エンジン（計算・方程式・単位・日付）
 * 3) 調査＋文章生成（Wikipedia / Wikidata の相互検証、比較文生成）
 * 文脈: 「それ」「これ」などの指示語を直前の話題で置き換える
 */
class Engine {
    private var topic: String? = null

    fun resolve(q: String): String {
        val t = topic ?: return q
        return q.replace(Regex("^(それ|これ|あれ|そいつ)(は|って|の|が|を)?")) { t + it.groupValues[2] }
            .replace(Regex("(その|この|あの)(?=[\\p{IsHan}ァ-ヶ])"), "${t}の")
    }

    suspend fun answer(raw: String): String {
        val q = resolve(raw)
        Logic.answer(q)?.let { return it }
        Symbolic.answer(q)?.let { return it }
        if (Regex("^[\\x00-\\x7F]+$").matches(q) && q.contains("?") && Regex("\\d").containsMatchIn(q))
            WordMathVote.solve(q)?.let { return "答え（推定）: **${Symbolic.fmt(it)}**\n（規則ベースの文章題ソルバー。GSM8K正答率は約3%なので参考程度に）" }
        val ans = runCatching { Research.answer(q) }
            .getOrElse { return "調べられませんでした（通信エラー: ${it.message}）。インターネット接続を確認してください。" }
        Regex("「(.+?)」").find(ans)?.let { topic = it.groupValues[1] }
        return if (q != raw) "（「$raw」を「$q」と解釈しました）\n\n$ans" else ans
    }
}
