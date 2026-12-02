package ai.kiwami.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SymbolicTest {
    private val today = LocalDate.of(2026, 12, 2)
    private fun a(q: String) = (Symbolic.answer(q, today) ?: "null").also { println("$q → $it") }
    private fun has(q: String, vararg want: String) { val r = a(q); want.forEach { assertTrue("$q → $r", r.contains(it)) } }

    @Test fun all() {
        has("(3+4)*12^2", "1,008")
        has("2の10乗は？", "1,024")
        has("sqrt(2)", "1.414213562")
        has("10!", "3,628,800")
        has("x^2-5x+6=0", "x = 2", "x = 3")
        has("2x+3=11", "x = 4")
        has("x^2+1=0", "複素数解")
        has("x^3=27", "x = 3")
        has("100マイルは何km", "160.9344 km")
        has("30℃は何華氏", "86")
        has("5kgは何ポンド", "11.023")
        has("今日から100日後", "2027年3月12日")
        has("2027年1月1日まで何日", "30日")
        has("今日は何曜日", "水")
        assertTrue(Symbolic.answer("光合成とは", today) == null)
        assertTrue(Symbolic.answer("東京タワーの高さは何m", today) == null)
    }

    @Test fun research() {
        assertTrue(Research.keywords("光合成とは何ですか？") == "光合成")
        val txt = "光合成は、光エネルギーを化学エネルギーに変換する生化学反応である。\n== 歴史 ==\n1779年にインゲンホウスが発見した。植物は二酸化炭素を吸収する。猫は動物である。"
        val r = Research.compose("光合成はいつ発見された？", "光合成 発見", "光合成", txt, 2)
        println(r)
        assertTrue(r.contains("1779年"))
    }
}
