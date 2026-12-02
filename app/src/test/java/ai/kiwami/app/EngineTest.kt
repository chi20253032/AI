package ai.kiwami.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Kotlin推論が PyTorch の出力と一致するか検証する（model/ref.py が ref.txt を出力） */
class EngineTest {
    @Test fun matchesPyTorch() {
        val dir = File(System.getenv("MODEL_DIR") ?: return)
        val e = Engine(File(dir, "vocab.json").readText(), File(dir, "weights.bin").readBytes())
        val ref = File(dir, "ref.txt").readLines()
        val ids = e.encode(ref[0]); e.reset()
        var logits = FloatArray(0)
        for (t in ids) logits = e.step(t)
        val expected = ref[1].split(" ").map { it.toFloat() }
        var maxDiff = 0f
        for (i in expected.indices) maxDiff = maxOf(maxDiff, kotlin.math.abs(expected[i] - logits[i]))
        println("max diff = $maxDiff")
        assertTrue("max diff $maxDiff", maxDiff < 1e-2f)
    }
}
