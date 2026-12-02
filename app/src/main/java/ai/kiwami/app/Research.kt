package ai.kiwami.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 学習なしの「調べて書く」エンジン。
 * Wikipedia を検索し、質問との関連度で文を採点して選び、回答文を組み立てる（抽出型要約）。
 */
object Research {
    private const val API = "https://ja.wikipedia.org/w/api.php"

    // 質問から取り除く語（疑問詞・助詞・依頼表現）
    private val stop = listOf(
        "について", "とは", "って何", "ってなに", "って", "教えて", "ください", "下さい", "知りたい", "調べて",
        "何ですか", "なんですか", "ですか", "でしょうか", "とは何", "どんな", "どういう", "なぜ", "なに", "何",
        "誰", "だれ", "いつ", "どこ", "どう", "の", "は", "が", "を", "に", "で", "と", "か", "?", "？", "。", "、"
    )

    fun keywords(q: String): String {
        var t = java.text.Normalizer.normalize(q, java.text.Normalizer.Form.NFKC)
        for (w in stop.sortedByDescending { it.length }.filter { it.length > 1 }) t = t.replace(w, " ")
        return t.split(Regex("[\\s?。、]+")).filter { it.isNotBlank() }.joinToString(" ").trim().ifEmpty { q }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "KiwamiAI/2.0 (Android; non-commercial)")
        c.connectTimeout = 10000; c.readTimeout = 15000
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    data class Doc(val title: String, val text: String, val extra: List<Pair<String, String>>, val wikidata: String?)

    /** 検索語の拡張: 見つからなければ語を分けて、さらに末尾を削って再検索する */
    private fun search(kw: String): List<String> {
        val tries = listOf(kw) + kw.split(" ").filter { it.length > 1 } + listOf(kw.take(maxOf(2, kw.length - 2)))
        for (t in tries.distinct()) {
            val hits = JSONObject(get("$API?action=query&list=search&format=json&srlimit=3&srsearch=" + URLEncoder.encode(t, "UTF-8")))
                .getJSONObject("query").getJSONArray("search")
            if (hits.length() > 0) return (0 until hits.length()).map { hits.getJSONObject(it).getString("title") }
        }
        return emptyList()
    }

    /** Wikidata の短い説明文（第2の情報源として相互検証に使う） */
    private fun wikidata(term: String): String? = runCatching {
        val a = JSONObject(get("https://www.wikidata.org/w/api.php?action=wbsearchentities&format=json&language=ja&uselang=ja&limit=1&search=" +
            URLEncoder.encode(term, "UTF-8"))).getJSONArray("search")
        if (a.length() == 0) null else a.getJSONObject(0).optString("description").ifBlank { null }
    }.getOrNull()

    fun fetch(kw: String): Doc? {
        val titles = search(kw); if (titles.isEmpty()) return null
        val title = titles[0]
        val extra = titles.drop(1).mapNotNull { t ->
            runCatching { extract(t, intro = true) }.getOrNull()
                ?.split(Regex("(?<=。)"))?.firstOrNull { it.length > 10 }?.let { t to it.trim() }
        }
        return Doc(title, extract(title, intro = false), extra, wikidata(title))
    }

    fun source(d: Doc) = "Wikipedia「${d.title}」 https://ja.wikipedia.org/wiki/" + URLEncoder.encode(d.title.replace(' ', '_'), "UTF-8")

    /** 相互検証: Wikidata の説明と Wikipedia の定義文が語を共有していれば信頼度を上げる */
    fun confidence(d: Doc, defSentence: String): String {
        val w = d.wikidata ?: return "信頼度: 中（情報源1件）"
        val overlap = bigrams(w).count { it in bigrams(defSentence) }.toDouble() / (bigrams(w).size + 1)
        return if (overlap > 0.25) "信頼度: 高（Wikipedia と Wikidata の説明が一致）" else "信頼度: 中（Wikidata の説明:「$w」）"
    }

    suspend fun answer(question: String): String = withContext(Dispatchers.IO) {
        // 比較質問: 「AとBの違い」→ 両方を調べて対比文を書く
        Regex("(.+?)と(.+?)の(違い|差|比較)").find(question)?.let { m ->
            val a = fetch(keywords(m.groupValues[1])); val b = fetch(keywords(m.groupValues[2]))
            if (a != null && b != null) {
                val sa = select(question, a.title, a.title, a.text, 4); val sb = select(question, b.title, b.title, b.text, 4)
                return@withContext Writer.compare(a.title, sa, b.title, sb) + "\n\n出典: ${source(a)}\n　　　${source(b)}"
            }
        }
        val kw = keywords(question)
        val d = fetch(kw) ?: return@withContext "「$kw」について、Wikipedia を語を変えて検索しましたが見つかりませんでした。"
        val sel = select(question, kw, d.title, d.text)
        val body = Writer.write(question, d.title, sel, d.extra)
        body + "\n\n" + confidence(d, sel.firstOrNull() ?: "") + "\n出典: ${source(d)}" +
            d.extra.joinToString("") { "\n　　　Wikipedia「${it.first}」" }
    }

    private fun extract(title: String, intro: Boolean): String {
        val pages = JSONObject(get("$API?action=query&prop=extracts&explaintext=1&format=json&redirects=1" +
            (if (intro) "&exintro=1" else "") + "&titles=" + URLEncoder.encode(title, "UTF-8")))
            .getJSONObject("query").getJSONObject("pages")
        return pages.getJSONObject(pages.keys().next()).optString("extract")
    }

    /** 抽出型要約: 文ごとに関連度スコアを付け、上位の文を元の順序で並べて回答にする */
    fun select(question: String, kw: String, title: String, text: String, maxSent: Int = 8): List<String> {
        val sents = text.split("\n").filter { !it.startsWith("==") }.joinToString("")
            .split(Regex("(?<=。)")).map { it.trim() }.filter { it.length in 8..300 }
        if (sents.isEmpty()) return emptyList()
        val grams = bigrams(kw)
        val wantTime = Regex("いつ|何年|年代").containsMatchIn(question)
        val wantPlace = Regex("どこ|場所|位置").containsMatchIn(question)
        val wantWhy = Regex("なぜ|どうして|理由").containsMatchIn(question)
        val scored = sents.mapIndexed { i, s ->
            val g = bigrams(s)
            var score = grams.count { it in g }.toDouble() / (grams.size + 1)
            score += 1.5 / (i + 1)                       // 冒頭（定義文）を優遇
            if (s.contains(title)) score += 0.3
            if (wantTime && Regex("\\d{3,4}年").containsMatchIn(s)) score += 0.8
            if (wantPlace && Regex("位置|所在|にある|県|市|州|国").containsMatchIn(s)) score += 0.8
            if (wantWhy && Regex("ため|理由|原因|よって").containsMatchIn(s)) score += 0.8
            Triple(i, s, score)
        }
        val picked = scored.sortedByDescending { it.third }.take(maxSent).sortedBy { it.first }
        return picked.map { it.second }
    }

    fun bigrams(s: String): Set<String> {
        val t = s.replace(Regex("\\s"), "")
        return (0 until t.length - 1).map { t.substring(it, it + 2) }.toSet()
    }
}
