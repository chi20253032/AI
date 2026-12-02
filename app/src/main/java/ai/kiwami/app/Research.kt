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

    suspend fun answer(question: String): String = withContext(Dispatchers.IO) {
        val kw = keywords(question)
        val enc = URLEncoder.encode(kw, "UTF-8")
        val hits = JSONObject(get("$API?action=query&list=search&format=json&srlimit=3&srsearch=$enc"))
            .getJSONObject("query").getJSONArray("search")
        if (hits.length() == 0) return@withContext "「$kw」について調べましたが、情報が見つかりませんでした。"
        val titles = (0 until hits.length()).map { hits.getJSONObject(it).getString("title") }
        val title = titles[0]
        val text = extract(title, intro = false)
        val extra = titles.drop(1).mapNotNull { t ->
            runCatching { extract(t, intro = true) }.getOrNull()
                ?.split(Regex("(?<=。)"))?.firstOrNull { it.length > 10 }?.let { t to it.trim() }
        }
        val body = Writer.write(question, title, select(question, kw, title, text), extra)
        body + "\n\n出典: Wikipedia「$title」 https://ja.wikipedia.org/wiki/" + URLEncoder.encode(title.replace(' ', '_'), "UTF-8") +
            extra.joinToString("") { "\n　　　Wikipedia「${it.first}」" }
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

    private fun bigrams(s: String): Set<String> {
        val t = s.replace(Regex("\\s"), "")
        return (0 until t.length - 1).map { t.substring(it, it + 2) }.toSet()
    }
}
