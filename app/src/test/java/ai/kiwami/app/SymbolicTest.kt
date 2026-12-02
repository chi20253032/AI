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
        val txt = "光合成は、光エネルギーを化学エネルギーに変換する生化学反応である。\n== 歴史 ==\n1779年にインゲンホウスが植物の光合成を発見した。光合成は葉緑体で行われている。植物は二酸化炭素を吸収する。1771年にプリーストリーが植物が空気を浄化することを示した。"
        val sel = Research.select("光合成の歴史は？", "光合成 歴史", "光合成", txt)
        val r = Writer.write("光合成の歴史は？", "光合成", sel, listOf("葉緑体" to "葉緑体（ようりょくたい）は、植物細胞に含まれる細胞小器官である。"))
        println(r)
        assertTrue(r.contains("1771年") && r.indexOf("1771年") < r.indexOf("1779年"))
        assertTrue(r.contains("生化学反応です"))
        val r2 = Writer.write("光合成とは", "光合成", sel); println(r2)
        assertTrue(r2.contains("まとめると"))
    }

    @Test fun polite() {
        for ((a, b) in listOf("反応である。" to "反応です。", "発見した。" to "発見しました。", "行われている。" to "行われています。",
                "吸収する。" to "吸収します。", "示された。" to "示されました。", "水を飲む。" to "水を飲みます。")) {
            val r = Writer.polite(a); println("$a → $r"); assertTrue("$a → $r", r == b)
        }
    }
}

class LogicTest {
    @Test fun syllogism() {
        val r1 = Logic.answer("ソクラテスは人間である。人間ならば死ぬ。ソクラテスは死ぬ？")!!; println(r1); assertTrue(r1.contains("はい"))
        val r2 = Logic.answer("すべての鳥は動物である。すべての動物は生物である。ペンギンは鳥。ペンギンは生物？")!!; println(r2); assertTrue(r2.contains("はい"))
        val r3 = Logic.answer("すべての魚は哺乳類ではない。サケは魚。サケは哺乳類？")!!; println(r3); assertTrue(r3.contains("いいえ"))
        val r4 = Logic.answer("猫は動物。動物ならば呼吸する。猫は植物？")!!; println(r4); assertTrue(r4.contains("決められません"))
        assertTrue(Logic.answer("光合成とは") == null)
    }

    @Test fun context() {
        val e = Engine()
        val f = Engine::class.java.getDeclaredField("topic"); f.isAccessible = true; f.set(e, "光合成")
        println(e.resolve("それはいつ発見された？")); assertTrue(e.resolve("それはいつ発見された？") == "光合成はいつ発見された？")
    }

    @Test fun compare() {
        val r = Writer.compare("ウイルス", listOf("ウイルスは、他の生物の細胞を利用して増殖する微小な構造体である。", "ウイルスは感染症の原因となる。"),
            "細菌", listOf("細菌は、単細胞の微生物である。", "細菌の一部は感染症の原因となる。"))
        println(r); assertTrue(r.contains("一方") && r.contains("感染症"))
    }

    @Test fun guard() { val r = Writer.polite("それは良くない。"); println(r); assertTrue(!r.contains("ないです")) }
}
