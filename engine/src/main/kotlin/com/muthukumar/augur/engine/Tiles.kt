package com.muthukumar.augur.engine

/**
 * Tile prediction (launcher step 4): which built-in action (flashlight, lock, DND, …) to offer in
 * the actions strip above the row.
 *
 * The candidates are the tiles plus one [APP] candidate that stands for "opens an app from home".
 * Every home app launch counts for [APP] and every tile use for its tile, through the same L0–L2
 * machinery as apps. So a tile's `p` reads as "the chance the next thing you do from home is this
 * tile", and τ means the same for the strip as for the row. With no tile uses a tile's p stays near
 * 0 and the strip stays empty.
 *
 * Its counts are its own: tile uses never enter the app count tables, L1's prev, replay or the
 * hit-rate metrics, so the app row ranks exactly as before.
 */
class TileModel(halfLifeMs: Long = Counts.DEFAULT_HALF_LIFE_MS) {
    val engine = Engine(Counts(halfLifeMs))

    /** A home app launch. [ctx]'s prevPkg is the previous app launched in this screen session. */
    fun onApp(ctx: Ctx) = engine.onLaunch(ctx, APP_CAND)

    fun onTile(tile: String, ctx: Ctx) = engine.onLaunch(ctx, cand(tile))

    /** Every tile in [tiles], ranked, with [APP] taken out. `p` is still over tiles + APP. */
    fun rank(ctx: Ctx, tiles: List<String>): List<Ranked> {
        if (tiles.isEmpty()) return emptyList()
        val cands = tiles.map(::cand) + APP_CAND
        return engine.rank(ctx, cands, RUNGS, POOLED).filter { it.cand.key != APP }
    }

    /** What the strip shows: the best [max] tiles whose p clears [tau], best first. */
    fun strip(ctx: Ctx, tiles: List<String>, tau: Double, max: Int = STRIP_MAX): List<Ranked> =
        rank(ctx, tiles).filter { it.p >= tau }.take(max)

    companion object {
        const val APP = "__app__"
        const val PKG = "tile"
        const val STRIP_MAX = 2
        /** L0–L2; L3, L4 and the boost are app-row policies. */
        val RUNGS = setOf(Rung.L0, Rung.L1, Rung.L2)

        /**
         * The default weights divided by their sum, so the blend is a geometric mean of the rungs'
         * distributions rather than their product. Same order; but a product of three distributions
         * that agree is far sharper than any of them (a tile used once per 4 home actions came out at
         * p ≈ 0.03), and the strip's τ needs a p that means what it says.
         */
        val POOLED: Weights = RUNGS.sumOf { Weights.DEFAULT[it] }.let { total -> Weights(RUNGS.associateWith { Weights.DEFAULT[it] / total }) }
        private val APP_CAND = Cand(APP)

        fun cand(tile: String) = Cand(PKG, tile)
        fun key(tile: String) = "$PKG/$tile"
        /** The tile id in a `tile/<id>` key, or null for any other key. */
        fun tileOf(key: String): String? = key.takeIf { it.startsWith("$PKG/") }?.removePrefix("$PKG/")
    }
}
