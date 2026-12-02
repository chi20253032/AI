package ai.kiwami.app

/**
 * 極AI 中枢。学習済みモデルは一切使わない。
 * 1) 記号エンジン（計算・方程式・単位・日付）で厳密に解けるものはそこで解く
 * 2) それ以外は Wikipedia で調べ、抽出型要約で回答を組み立てる
 */
class Engine {
    suspend fun answer(q: String): String {
        Symbolic.answer(q)?.let { return it }
        return runCatching { Research.answer(q) }
            .getOrElse { "調べられませんでした（通信エラー: ${it.message}）。インターネット接続を確認してください。" }
    }
}
