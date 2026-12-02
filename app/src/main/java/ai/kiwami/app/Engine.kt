package ai.kiwami.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 極AI 自作エンジン。
 * model/train.py でゼロから学習した文字単位 Transformer を、
 * 外部ライブラリなしの純 Kotlin で推論する（KVキャッシュ付き）。
 */
class Engine(vocabJson: String, weightBytes: ByteArray) {
    constructor(ctx: Context) : this(
        ctx.assets.open("vocab.json").bufferedReader().readText(),
        ctx.assets.open("weights.bin").readBytes()
    )

    private val chars: List<String>
    private val stoi: Map<String, Int>
    private val D: Int; private val L: Int; private val H: Int; private val FF: Int; private val CTX: Int
    private val HD: Int; private val V: Int

    private val emb: FloatArray
    private val n1 = ArrayList<FloatArray>(); private val qkv = ArrayList<FloatArray>(); private val wo = ArrayList<FloatArray>()
    private val n2 = ArrayList<FloatArray>(); private val wg = ArrayList<FloatArray>(); private val wu = ArrayList<FloatArray>()
    private val wd = ArrayList<FloatArray>()
    private val nf: FloatArray
    private val cosT: FloatArray; private val sinT: FloatArray

    private val kc: Array<FloatArray>; private val vc: Array<FloatArray>
    private var pos = 0

    init {
        val j = JSONObject(vocabJson)
        val arr = j.getJSONArray("chars")
        chars = List(arr.length()) { arr.getString(it) }
        stoi = chars.withIndex().associate { it.value to it.index }
        D = j.getInt("D"); L = j.getInt("L"); H = j.getInt("H"); FF = j.getInt("FF"); CTX = j.getInt("CTX")
        HD = D / H; V = chars.size

        val sb = ByteBuffer.wrap(weightBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        fun take(n: Int) = FloatArray(n) { half(sb.get()) }
        emb = take(V * D)
        repeat(L) {
            n1 += take(D); qkv += take(3 * D * D); wo += take(D * D)
            n2 += take(D); wg += take(FF * D); wu += take(FF * D); wd += take(D * FF)
        }
        nf = take(D)

        val half = HD / 2
        cosT = FloatArray(CTX * half); sinT = FloatArray(CTX * half)
        for (p in 0 until CTX) for (i in 0 until half) {
            val f = p / Math.pow(10000.0, (2.0 * i) / HD)
            cosT[p * half + i] = Math.cos(f).toFloat(); sinT[p * half + i] = Math.sin(f).toFloat()
        }
        kc = Array(L) { FloatArray(CTX * D) }; vc = Array(L) { FloatArray(CTX * D) }
    }

    private fun half(h: Short): Float {
        val b = h.toInt() and 0xffff
        val s = b ushr 15; val e = (b ushr 10) and 0x1f; val m = b and 0x3ff
        val v = when (e) {
            0 -> m / 1024f * Math.pow(2.0, -14.0).toFloat()
            31 -> if (m == 0) Float.POSITIVE_INFINITY else Float.NaN
            else -> (1 + m / 1024f) * Math.pow(2.0, (e - 15).toDouble()).toFloat()
        }
        return if (s == 1) -v else v
    }

    /** y = W x  （W: out×in 行優先、PyTorch Linear と同じ） */
    private fun mv(w: FloatArray, x: FloatArray, out: Int, inn: Int): FloatArray {
        val y = FloatArray(out)
        for (o in 0 until out) {
            var s = 0f; val base = o * inn
            for (i in 0 until inn) s += w[base + i] * x[i]
            y[o] = s
        }
        return y
    }

    private fun rms(x: FloatArray, w: FloatArray): FloatArray {
        var s = 0f; for (v in x) s += v * v
        val r = 1f / sqrt(s / x.size + 1e-5f)
        return FloatArray(x.size) { x[it] * r * w[it] }
    }

    private fun rope(v: FloatArray, off: Int, p: Int) {
        val half = HD / 2
        for (i in 0 until half) {
            val c = cosT[p * half + i]; val s = sinT[p * half + i]
            val a = v[off + i]; val b = v[off + half + i]
            v[off + i] = a * c - b * s; v[off + half + i] = a * s + b * c
        }
    }

    /** 1トークン分の順伝播。次文字のロジットを返す。 */
    internal fun reset() { pos = 0 }
    internal fun step(tok: Int): FloatArray {
        val p = pos
        val x = FloatArray(D) { emb[tok * D + it] }
        val scale = 1f / sqrt(HD.toFloat())
        for (l in 0 until L) {
            val h = rms(x, n1[l])
            val qkvOut = mv(qkv[l], h, 3 * D, D)
            // qkv の並びは [3][H][HD]
            for (hh in 0 until H) { rope(qkvOut, hh * HD, p); rope(qkvOut, D + hh * HD, p) }
            System.arraycopy(qkvOut, D, kc[l], p * D, D)
            System.arraycopy(qkvOut, 2 * D, vc[l], p * D, D)
            val att = FloatArray(D)
            val sc = FloatArray(p + 1)
            for (hh in 0 until H) {
                val qo = hh * HD
                var mx = Float.NEGATIVE_INFINITY
                for (t in 0..p) {
                    var s = 0f; val ko = t * D + qo
                    for (i in 0 until HD) s += qkvOut[qo + i] * kc[l][ko + i]
                    s *= scale; sc[t] = s; if (s > mx) mx = s
                }
                var sum = 0f
                for (t in 0..p) { sc[t] = exp(sc[t] - mx); sum += sc[t] }
                for (t in 0..p) {
                    val w = sc[t] / sum; val vo = t * D + qo
                    for (i in 0 until HD) att[qo + i] += w * vc[l][vo + i]
                }
            }
            val o = mv(wo[l], att, D, D)
            for (i in 0 until D) x[i] += o[i]
            val h2 = rms(x, n2[l])
            val g = mv(wg[l], h2, FF, D); val u = mv(wu[l], h2, FF, D)
            for (i in 0 until FF) { val a = g[i]; g[i] = a / (1f + exp(-a)) * u[i] }
            val d = mv(wd[l], g, D, FF)
            for (i in 0 until D) x[i] += d[i]
        }
        pos++
        return mv(emb, rms(x, nf), V, D)
    }

    internal fun encode(s: String) = s.codePoints().toArray().map { stoi[String(Character.toChars(it))] ?: 0 }

    /** プロンプトの続きを生成（ストリーミング） */
    suspend fun generate(
        prompt: String, maxNew: Int = 200, temp: Float = 0.8f, topK: Int = 40,
        onPartial: (String) -> Unit
    ): String = withContext(Dispatchers.Default) {
        var ids = encode(java.text.Normalizer.normalize(prompt, java.text.Normalizer.Form.NFKC)).takeLast(CTX / 2)
        if (ids.isEmpty()) ids = listOf(stoi["\n"] ?: 0)
        pos = 0
        var logits = FloatArray(0)
        for (t in ids) logits = step(t)
        val outSb = StringBuilder(); val ctxIds = ids.toMutableList()
        for (n in 0 until maxNew) {
            if (!isActive) break
            val next = sample(logits, temp, topK)
            val ch = chars[next]
            ctxIds += next
            if (ch == "\n") { if (outSb.endsWith("。") && outSb.length > 40) break }
            else { outSb.append(ch); onPartial(outSb.toString()) }
            if (pos >= CTX) { // コンテキストが一杯になったら後半で詰め直す
                pos = 0; for (t in ctxIds.takeLast(CTX / 2)) logits = step(t)
            } else logits = step(next)
        }
        outSb.toString()
    }

    private fun sample(logits: FloatArray, temp: Float, k: Int): Int {
        val idx = logits.indices.sortedByDescending { logits[it] }.take(k)
        val mx = logits[idx[0]]
        val ps = idx.map { exp((logits[it] - mx) / temp) }
        var r = Random.nextFloat() * ps.sum()
        for (i in idx.indices) { r -= ps[i]; if (r <= 0) return idx[i] }
        return idx.last()
    }
}
