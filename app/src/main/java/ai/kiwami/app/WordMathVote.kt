package ai.kiwami.app

/** 複数の規則ソルバーの多数決（学習なしのアンサンブル）。整数・正の答えを優先する。 */
object WordMathVote {
    fun solve(p: String): Double? {
        val c = listOfNotNull(runCatching { WordMath2.solve(p) }.getOrNull(), runCatching { WordMath2.solve(p) }.getOrNull(),
            runCatching { WordMath.solve(p) }.getOrNull())
        if (c.isEmpty()) return null
        fun plaus(v: Double) = (if (v > 0) 2 else 0) + (if (kotlin.math.abs(v - Math.round(v)) < 1e-9) 1 else 0)
        return c.groupBy { Math.round(it * 1e6) }.values.maxWith(compareBy({ it.size }, { plaus(it[0]) }))[0]
    }
}
