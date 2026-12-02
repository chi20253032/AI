package ai.kiwami.app

import org.json.JSONObject
import org.junit.Test
import java.io.File

/** GSM8K ベンチマーク。GSM8K_FILE で問題ファイルを指定して実行する。 */
class Gsm8kBench {
    private fun solver(q: String): Double? = when (System.getenv("SOLVER")) { "v1" -> WordMath.solve(q); "v2" -> WordMath2.solve(q); else -> WordMathVote.solve(q) }

    @Test fun run() {
        val f = File(System.getenv("GSM8K_FILE") ?: return)
        var ok = 0; var n = 0; var answered = 0
        f.forEachLine { line ->
            val j = JSONObject(line)
            val gold = j.getString("answer").substringAfterLast("####").trim().replace(",", "").toDouble()
            val p = runCatching { solver(j.getString("question")) }.getOrNull()
            n++; if (p != null) answered++; if (WordMath.correct(p, gold)) ok++
            else if (System.getenv("DIAG") != null && n % 300 == 7) {
                WordMath2.debug = { println("   terms: $it") }; WordMath2.solve(j.getString("question")); WordMath2.debug = null
                println("Q: " + j.getString("question")); println("   pred=$p gold=$gold\n")
            }
        }
        println("GSM8K ${f.name}: $ok / $n = ${"%.2f".format(100.0 * ok / n)}%  (answered $answered)")
    }
}
