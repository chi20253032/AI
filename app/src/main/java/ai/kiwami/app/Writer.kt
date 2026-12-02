package ai.kiwami.app

/**
 * 学習なしの文章生成エンジン。
 * 検索結果の文から「事実」を抽出し、文法規則で書き換え・結合して新しい文章を組み立てる。
 *  1) 事実抽出: 定義 / 年代の出来事 / 理由 / 場所 / 一般の記述 に分類
 *  2) 文変換: 括弧除去・冗長句の圧縮・常体→敬体の活用変換
 *  3) 構成: 質問の種類に応じて段落構成と接続詞を選んで再構成
 */
object Writer {
    enum class Kind { DEF, TIME, REASON, PLACE, OTHER }
    data class Fact(val kind: Kind, val text: String, val year: String? = null, val pos: Int)

    // ---------- 1) 事実抽出 ----------
    fun extract(title: String, sents: List<String>): List<Fact> = sents.mapIndexed { i, raw ->
        val s = clean(raw)
        val year = Regex("(\\d{3,4}年)").find(s)?.value
        val kind = when {
            i < 2 && Regex("^(${Regex.escape(title)}|これ|それ)?.{0,20}(は|とは)、?").containsMatchIn(s) &&
                Regex("(である|です|だ|のこと|をいう|を指す|の一つ|の総称)。$").containsMatchIn(s) -> Kind.DEF
            Regex("ため|理由|原因|によって|により").containsMatchIn(s) -> Kind.REASON
            year != null -> Kind.TIME
            Regex("位置|所在|にある|に位置").containsMatchIn(s) -> Kind.PLACE
            else -> Kind.OTHER
        }
        Fact(kind, s, year, i)
    }.filter { it.text.length >= 8 }

    // ---------- 2) 文変換 ----------
    fun clean(s: String): String {
        var t = s
        repeat(2) { t = t.replace(Regex("（[^（）]*）|\\([^()]*\\)|\\[[^\\]]*\\]"), "") }
        t = t.replace(Regex("^(なお|また|さらに|ただし|一方)、"), "")
        t = t.replace(Regex("\\s+"), "").replace("、、", "、").replace("、。", "。")
        return t
    }

    /** 主語を省略して述部だけにする（「光合成は、〇〇である。」→「〇〇である。」） */
    fun dropSubject(s: String, title: String): String =
        s.replace(Regex("^(${Regex.escape(title)}|これ|それ)(とは|は|が)、?"), "")

    private val politeRules = listOf(
        "ではない。" to "ではありません。", "でない。" to "ではありません。", "である。" to "です。", "であった。" to "でした。",
        "だった。" to "でした。", "だ。" to "です。", "のことをいう。" to "のことです。", "をいう。" to "をいいます。",
        "を指す。" to "を指します。", "ている。" to "ています。", "ていた。" to "ていました。", "てきた。" to "てきました。",
        "される。" to "されます。", "された。" to "されました。", "られる。" to "られます。", "られた。" to "られました。",
        "せる。" to "せます。", "させた。" to "させました。", "できる。" to "できます。", "できた。" to "できました。",
        "ある。" to "あります。", "あった。" to "ありました。", "いる。" to "います。", "いた。" to "いました。",
        "なる。" to "なります。", "なった。" to "なりました。", "する。" to "します。", "した。" to "しました。",
        "ない。" to "ないです。", "った。" to "いました。", "た。" to "ました。",
    )
    // 五段動詞の終止形 → ます形
    private val godan = mapOf('う' to "います", 'く' to "きます", 'ぐ' to "ぎます", 'す' to "します", 'つ' to "ちます",
        'ぬ' to "にます", 'ぶ' to "びます", 'む' to "みます", 'る' to "ります")

    /** 文法ガード: 規則変換が不自然な形を生んだら原文に戻す */
    private val bad = Regex("ないです。|てい、|ますです|ですです|ましたです|でです|。です。|[、を]です。$")
    fun polite(s: String): String = politeRaw(s).let { if (bad.containsMatchIn(it)) s else it }

    private fun politeRaw(s: String): String {
        if (Regex("(です|ます|でした|ました|ません)。$").containsMatchIn(s)) return s
        for ((a, b) in politeRules) if (s.endsWith(a)) {
            // 「った。」は 買った/行った 等の五段過去: 「〜いました」は不自然なので「〜ったそうです」に逃がす
            if (a == "った。") return s.dropLast(1) + "とされています。"
            if (a == "た。") return s.dropLast(2) + "ました。"
            return s.dropLast(a.length) + b
        }
        val body = s.removeSuffix("。")
        val last = body.lastOrNull() ?: return s
        if (last in godan && body.length > 2) return body.dropLast(1) + godan[last] + "。"
        if (Regex("[\\p{IsHan}ア-ンー]$").matches(last.toString())) return "$body です。".replace(" ", "")
        return "${body}とされています。"
    }

    /** 2つの短い事実を接続詞でつないで1文にする */
    fun join(a: String, b: String): String {
        val x = a.removeSuffix("。")
        val stem = when {
            x.endsWith("です") -> x.dropLast(2) + "で"
            else -> return "$a$b"
        }
        return stem + (if (stem.endsWith("、")) "" else "、") + b
    }

    // ---------- 3) 構成 ----------
    fun write(question: String, title: String, sents: List<String>, extra: List<Pair<String, String>> = emptyList()): String {
        val facts = extract(title, sents)
        if (facts.isEmpty()) return "「$title」について、まとまった情報が見つかりませんでした。"
        val want = when {
            Regex("いつ|何年|歴史|起源|年代").containsMatchIn(question) -> Kind.TIME
            Regex("なぜ|どうして|理由|原因").containsMatchIn(question) -> Kind.REASON
            Regex("どこ|場所|位置").containsMatchIn(question) -> Kind.PLACE
            else -> Kind.DEF
        }
        val def = facts.firstOrNull { it.kind == Kind.DEF } ?: facts.first()
        val used = mutableSetOf(def.pos)
        val out = StringBuilder()

        // 導入: 定義を主語付きで言い直す
        val defBody = polite(dropSubject(def.text, title))
        out.append(
            when (want) {
                Kind.TIME -> "「$title」の歴史について調べました。まず、${title}は${defBody}"
                Kind.REASON -> "「$title」について、理由に注目して調べました。${title}は${defBody}"
                Kind.PLACE -> "「$title」の場所について調べました。${title}は${defBody}"
                else -> "ひとことで言うと、${title}は${defBody}"
            }
        )

        // 本論: 質問に合う種類の事実を優先し、年代順に並べる
        val main = facts.filter { it.pos !in used && it.kind == want }
            .let { if (want == Kind.TIME) it.sortedBy { f -> f.year?.dropLast(1)?.toIntOrNull() ?: 9999 } else it }.take(3)
        val rest = facts.filter { it.pos !in used && it !in main }.take(maxOf(0, 3 - main.size))
        main.forEach { used += it.pos }; rest.forEach { used += it.pos }

        if (main.isNotEmpty()) {
            out.append("\n\n")
            val lead = when (want) { Kind.TIME -> "時代を追って見ると、"; Kind.REASON -> "その理由として、"; Kind.PLACE -> "位置については、"; else -> "" }
            main.forEachIndexed { i, f ->
                val conn = if (i == 0) lead else listOf("続いて、", "その後、", "さらに、")[minOf(i - 1, 2)].takeIf { want == Kind.TIME } ?: listOf("また、", "加えて、", "さらに、")[minOf(i - 1, 2)]
                out.append(conn + polite(f.text))
            }
        }
        if (rest.isNotEmpty()) {
            out.append("\n\n")
            val ps = rest.map { polite(dropSubject(it.text, title)) }
            // 短い文同士は結合して読みやすくする
            val merged = mutableListOf<String>()
            for (p in ps) {
                val last = merged.lastOrNull()
                if (last != null && last.length + p.length < 90) merged[merged.lastIndex] = join(last, p) else merged += p
            }
            merged.forEachIndexed { i, p -> out.append((if (i == 0) "特徴としては、" else "ほかにも、") + p) }
        }
        if (extra.isNotEmpty()) {
            out.append("\n\n関連する話題として、")
            out.append(extra.joinToString("また、") { (t, d) -> "「$t」は${polite(dropSubject(clean(d), t))}" })
        }

        // 結び: 定義を短く圧縮して要約
        val short = shortDef(def.text, title)
        if (short != null) out.append("\n\nまとめると、${title}は${short}だと言えます。")
        return out.toString()
    }

    /** 定義文の最後の名詞句だけを取り出す（「…を化学エネルギーに変換する生化学反応である。」→「生化学反応」） */
    fun shortDef(s: String, title: String): String? {
        val body = dropSubject(s, title).removeSuffix("。").replace(Regex("(である|です|だ|のこと|をいう|を指す)$"), "")
        val np = Regex("([^、。のをにがはで]{2,15})$").find(body)?.value ?: return null
        val mod = Regex("([^、。]{2,20}?(する|な|の|た))(?=$np$)").find(body)?.value ?: ""
        return (mod + np).takeIf { it.length in 3..40 }?.let { "「$it」" }
    }

    /** 比較文の生成 */
    fun compare(ta: String, sa: List<String>, tb: String, sb: List<String>): String {
        val fa = extract(ta, sa); val fb = extract(tb, sb)
        val da = (fa.firstOrNull { it.kind == Kind.DEF } ?: fa.firstOrNull())?.let { polite(dropSubject(it.text, ta)) } ?: "情報が見つかりませんでした。"
        val db = (fb.firstOrNull { it.kind == Kind.DEF } ?: fb.firstOrNull())?.let { polite(dropSubject(it.text, tb)) } ?: "情報が見つかりませんでした。"
        val na = shortDef(fa.firstOrNull()?.text ?: "", ta); val nb = shortDef(fb.firstOrNull()?.text ?: "", tb)
        val sb2 = StringBuilder("「$ta」と「$tb」を比べました。\n\n${ta}は$da\n\n一方、${tb}は$db")
        val ga = Regex("[\\p{IsHan}ァ-ヶー]{2,}").findAll(sa.joinToString()).map { it.value }.toSet()
        val gb = Regex("[\\p{IsHan}ァ-ヶー]{2,}").findAll(sb.joinToString()).map { it.value }.toSet()
        val common = (ga intersect gb) - setOf(ta, tb)
        if (common.isNotEmpty()) sb2.append("\n\n共通点としては、どちらも「${common.take(3).joinToString("」「")}」に関係しています。")
        if (na != null && nb != null) sb2.append("\n\nつまり、${ta}は$na、${tb}は$nb という違いがあります。")
        return sb2.toString()
    }
}
