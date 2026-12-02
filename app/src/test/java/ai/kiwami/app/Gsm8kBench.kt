package ai.kiwami.app

import org.json.JSONObject
import org.junit.Test
import java.io.File

/** GSM8K ベンチマーク。GSM8K_FILE で問題ファイルを指定して実行する。 */
class Gsm8kBench {
    @Test fun run() {
        val f = File(System.getenv("GSM8K_FILE") ?: return)
        var ok = 0; var n = 0; var answered = 0
        f.forEachLine { line ->
            val j = JSONObject(line)
            val gold = j.getString("answer").substringAfterLast("####").trim().replace(",", "").toDouble()
            val p = runCatching { WordMath.solve(j.getString("question")) }.getOrNull()
            n++; if (p != null) answered++; if (WordMath.correct(p, gold)) ok++
        }
        println("GSM8K ${f.name}: $ok / $n = ${"%.2f".format(100.0 * ok / n)}%  (answered $answered)")
    }
}
