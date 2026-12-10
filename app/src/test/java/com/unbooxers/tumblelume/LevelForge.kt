package com.unbooxers.tumblelume

import com.unbooxers.tumblelume.engine.*
import com.unbooxers.tumblelume.level.*
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.IntStream

/**
 * Designs the 700 campaign levels and writes assets/levels/chapter_N.json. Run it deliberately:
 *   TUMBLELUME_FORGE=1 ./gradlew :app:testDebugUnitTest --tests '*LevelForge*' --rerun
 * Same input, same output. Move limits are not guessed: the bot plays every draft, and the limit is
 * set from how many moves it really needed, so no level depends on boosters.
 */
class LevelForge {
    private val words = listOf(
        "Dewy Clover Sunny Mossy Merry Hazel Dappled Breezy Poppy Gentle" to "Glade Hollow Bend Orchard Patch Brook Stile Thicket Garden Knoll",
        "Amber Salty Golden Drifting Nectar Coral Bobbing Copper Balmy Tidal" to "Pier Cove Comb Jetty Buoy Lagoon Skiff Wharf Reef Anchor",
        "Spotted Velvet Tipsy Plum Puffy Crimson Curly Nutty Cozy Speckled" to "Stall Cap Lane Cellar Awning Basket Spore Alley Lantern Arcade",
        "Frosted Silver Petal Icy Hushed Glassy Pale Snowy Crisp Winter" to "Cascade Pool Ledge Grotto Veil Bloom Ford Icicle Bridge Mist",
        "Lofty Cotton Feather Whirling Airy Lilac Floating Skyward Woolly Silken" to "Spindle Perch Drift Loom Summit Kite Aerie Balcony Current Ridge",
        "Ember Dusky Saffron Glowing Sandy Rosy Smoky Scarlet Warm Mellow" to "Dune Oasis Canyon Camp Mesa Arch Trail Well Caravan Hearth",
        "Starlit Cosmic Midnight Twinkling Orbit Lunar Astral Radiant Velvet Dreaming" to "Dome Lens Comet Tower Nebula Vault Dial Zenith Stair Halo",
    )

    private class Draft(val rows: List<String>, val goals: List<Goal>, val exits: List<Int>)

    private val shapes: List<(Int, Int, Int, Int) -> Boolean> = listOf(
        { _, _, _, _ -> true },
        { r, c, w, h -> !((r == 0 || r == h - 1) && (c == 0 || c == w - 1)) },
        { r, c, w, h -> minOf(r, h - 1 - r) + minOf(c, w - 1 - c) >= 2 },
        { r, c, w, h -> !(r in (h - 1) / 2..h / 2 && c in (w - 1) / 2..w / 2) },
        { r, c, w, h -> !((r == (h - 1) / 2 || r == h / 2) && (c == 0 || c == w - 1)) },
        { r, c, w, _ -> !(r < 2 && c in (w - 1) / 2..w / 2) },
        { r, c, w, h -> !(r >= h - 2 && c in (w - 1) / 2..w / 2) },
        { r, c, w, h -> !((r == 2 || r == h - 3) && (c == 2 || c == w - 3)) },
        { r, c, w, h -> !((r < 2 || r > h - 3) && (c == 0 || c == w - 1)) },
        { r, c, w, _ -> !(r == 0 && c % 2 == 0 && c < w / 2 || r == 0 && (w - 1 - c) % 2 == 0 && c >= w / 2) },
        { r, c, w, h -> r < h / 2 || minOf(c, w - 1 - c) >= r - h / 2 - 1 },
        { r, c, w, h -> !(r in 2..h - 3 && (c == (w - 1) / 2 || c == w / 2) && (r + c) % 2 == 0) },
        { r, c, w, h -> r >= h / 2 || minOf(c, w - 1 - c) >= h / 2 - 1 - r - 1 },
        { r, c, w, h -> !((c == 1 || c == w - 2) && r in 3..h - 4) },
    )

    /** Cell-selecting patterns, all mirror-symmetric so boards read as designed rather than noisy. */
    private val patterns: List<(Int, Int, Int, Int, Int) -> Boolean> = listOf(
        { r, _, _, h, _ -> r >= h - 2 },
        { r, c, w, h, _ -> r in h / 2 - 2..h / 2 + 1 && c in w / 2 - 2..(w - 1) / 2 + 2 },
        { r, c, _, _, _ -> r > 1 && (r + c) % 2 == 0 },
        { r, c, w, h, _ -> r == h - 1 || (c == 0 || c == w - 1) && r > 2 },
        { r, c, w, h, _ -> r > 1 && minOf(r, h - 1 - r) < 3 && minOf(c, w - 1 - c) < 2 },
        { r, c, w, h, _ -> r == h / 2 || (c == w / 2 || c == (w - 1) / 2) && r > 1 },
        { r, c, w, h, _ -> r > 0 && (kotlin.math.abs(r - h / 2) == kotlin.math.abs(2 * c - (w - 1)) / 2) },
        { r, c, w, _, _ -> r > 1 && minOf(c, w - 1 - c) == 1 },
        { r, _, _, h, _ -> r == h / 2 || r == h / 2 + 2 },
        { r, c, w, _, k -> r > 1 && ((minOf(c, w - 1 - c) * 7 + r * 13 + k) * 31 % 97) % 3 == 0 },
        { r, c, w, h, _ -> r >= h - 1 - minOf(c, w - 1 - c) },
        { r, c, w, _, k -> r > 1 && ((minOf(c, w - 1 - c) * 11 + r * 5 + k) * 17 % 89) % 4 == 0 },
    )

    private fun difficulty(id: Int): Difficulty {
        val n = (id - 1) % 100 + 1
        return when {
            n == 100 -> Difficulty.EXPERT
            id < 16 -> Difficulty.EASY
            n % 10 == 0 && n % 30 == 0 && id > 100 -> Difficulty.EXPERT
            n % 10 == 0 -> Difficulty.HARD
            n % 10 == 5 && id > 60 -> Difficulty.HARD
            n % 10 == 1 || n % 10 == 6 -> Difficulty.EASY
            else -> Difficulty.NORMAL
        }
    }

    /** First level of each mechanic. The next few levels all feature it, so it is learned alone. */
    private val intros = linkedMapOf(GoalType.FROST to 16, GoalType.CRATE to 41, GoalType.BRAMBLE to 101, GoalType.LANTERN to 201, GoalType.GLOOM to 401, GoalType.POT to 501)

    private fun draft(id: Int, diff: Difficulty, colors: List<Int>, r: Rng, scale: Double): Draft? {
        val n = (id - 1) % 100 + 1
        val intro = intros.entries.firstOrNull { id in it.value until it.value + 5 }?.key
        val w: Int; val h: Int
        if (id <= 10 || intro != null && id == intros[intro]) { w = 8; h = 8 } else { w = listOf(8, 8, 8, 7, 8, 7)[r.int(6)]; h = listOf(8, 8, 9, 8, 7, 9)[r.int(6)] }
        val shape = if (id <= 5 || intro != null && id == intros[intro]) shapes[0] else shapes[r.int(shapes.size)]
        val g = Array(h) { y -> CharArray(w) { x -> if (shape(y, x, w, h)) '.' else '#' } }

        // Which mechanics appear.
        val known = intros.filterValues { it <= id }.keys.toMutableList()
        val mech = LinkedHashSet<GoalType>()
        if (intro != null) mech += intro
        else if (known.isNotEmpty()) {
            val featured = listOf(GoalType.FROST, GoalType.BRAMBLE, GoalType.LANTERN, GoalType.FROST, GoalType.GLOOM, GoalType.POT, known.last())[(id - 1) / 100]
            val want = when { n == 100 -> 3; diff == Difficulty.EASY -> r.int(2); diff == Difficulty.NORMAL -> 1; diff == Difficulty.HARD -> 1 + r.int(2); else -> 2 }
            if (want > 0 && featured in known && (n == 100 || r.chance(45))) mech += featured
            while (mech.size < want.coerceAtMost(known.size)) mech += known[r.int(known.size)]
        }
        val size = scale * when (diff) { Difficulty.EASY -> 0.7; Difficulty.NORMAL -> 1.0; Difficulty.HARD -> 1.15; Difficulty.EXPERT -> 1.3 }

        /** Takes up to [want] free cells from one pattern, in mirrored pairs. */
        fun pick(want: Int, minRow: Int = 1): List<Pair<Int, Int>> {
            repeat(8) {
                val p = patterns[r.int(patterns.size)]; val k = r.int(97)
                val out = ArrayList<Pair<Int, Int>>()
                for (y in h - 1 downTo minRow) for (x in 0 until (w + 1) / 2) {
                    if (out.size >= want || !p(y, x, w, h, k)) continue
                    val m = w - 1 - x
                    if (g[y][x] == '.' && g[y][m] == '.') { out += y to x; if (m != x) out += y to m }
                }
                if (out.size >= minOf(4, want)) return out
            }
            return emptyList()
        }
        val goals = ArrayList<Goal>()
        // Fixed blockers first, then layers, so nothing overlaps by accident.
        for (m in listOf(GoalType.CRATE, GoalType.POT, GoalType.GLOOM, GoalType.BRAMBLE, GoalType.FROST)) {
            if (m !in mech) continue
            val fresh = intro == m
            val want = (size * when (m) { GoalType.CRATE -> 9 + r.int(5); GoalType.POT -> 5 + r.int(4); GoalType.GLOOM -> 3 + r.int(3); GoalType.BRAMBLE -> 7 + r.int(6); else -> 13 + r.int(10) } * if (fresh) 0.6 else 1.0).toInt().coerceAtLeast(2)
            val cells = pick(want, if (m == GoalType.FROST) 0 else 2)
            if (cells.isEmpty()) return null
            for ((idx, yx) in cells.withIndex()) g[yx.first][yx.second] = when (m) {
                GoalType.CRATE -> if (id >= 141 && idx / 2 % 3 == 0 && diff != Difficulty.EASY) 'C' else 'c'
                GoalType.POT -> '0' + colors[(idx / 4) % colors.size]
                GoalType.GLOOM -> 'g'
                GoalType.BRAMBLE -> 'b'
                else -> if (id >= 301 && idx / 2 % 3 == 0 && diff != Difficulty.EASY) 'F' else 'f'
            }
            goals += Goal(m, cells.size)
        }
        var exits = emptyList<Int>()
        if (GoalType.LANTERN in mech) {
            exits = (0 until w).filter { x -> (0 until h).any { g[it][x] != '#' } }
            if (diff >= Difficulty.HARD && r.chance(50)) exits = exits.filter { it in 1 until w - 1 }
            val total = (size * (2 + r.int(2))).toInt().coerceIn(1, 5)
            val start = exits.filter { x -> g[0][x] == '.' }
            if (start.isEmpty()) return null
            g[0][start[r.int(start.size)]] = 'l'
            goals += Goal(GoalType.LANTERN, total)
        }
        // Piece collection rounds out most levels and is the whole goal of many.
        if (goals.isEmpty() || (goals.size < 3 && r.chance(if (goals.size == 1) 55 else 20))) {
            val kinds = if (goals.isNotEmpty()) 1 else when (diff) { Difficulty.EASY -> 1 + r.int(2); Difficulty.NORMAL -> 2; else -> 2 + r.int(2) }
            val base = if (goals.isEmpty()) 44.0 else 18.0
            val pool = colors.toMutableList()
            repeat(kinds) {
                val c = pool.removeAt(r.int(pool.size))
                goals += Goal(GoalType.COLLECT, (size * (base / kinds + r.int(7))).toInt().coerceAtLeast(6), c)
            }
        }
        if (id <= 2) { goals.clear(); goals += Goal(GoalType.COLLECT, if (id == 1) 15 else 20, id - 1) }
        val rows = g.map { String(it) }
        if (rows.joinToString("").count { it in ".fFl" } < 26) return null
        return Draft(rows, goals, exits)
    }

    private fun forge(id: Int): LevelDef {
        val ch = (id - 1) / 100; val n = (id - 1) % 100
        val diff = difficulty(id)
        val (adj, noun) = words[ch].let { it.first.split(' ') to it.second.split(' ') }
        val name = if (n == 99) "The ${adj[9]} ${noun[9]}" else adj[(n * 7 + n / 10) % 10] + " " + noun[n % 10]
        for (salt in 0 until 400) {
            val r = Rng(id * 7919L + salt * 104729L)
            val count = when { id <= 30 || diff == Difficulty.EASY -> 5; diff == Difficulty.NORMAL -> if (r.chance(45)) 6 else 5; else -> if (r.chance(70)) 6 else 5 }
            val pool = (0..5).toMutableList()
            val colors = if (id == 1) listOf(0, 1, 2, 3, 4) else List(count) { pool.removeAt(r.int(pool.size)) }.sorted()
            val weights = colors.map { if (id > 30 && r.chance(25)) 8 + r.int(5) else 10 }
            val d = draft(id, diff, colors, r, 1.0 - (salt % 5) * 0.12) ?: continue
            val probe = LevelDef(id, name, diff, 60, colors, weights, d.rows, d.goals, d.exits, 2, 4, id * 1_000_003L, 0.0)
            if (LevelValidator.problems(probe).isNotEmpty()) continue
            val quick = (0 until 6).map { Bot.play(probe, 5000L * id + it) }
            if (quick.count { it.status == Status.WON } < 5) continue
            val needed = (0 until 40).map { val s = Bot.play(probe, 9000L * id + it); if (s.status == Status.WON) 60 - s.movesLeft else 61 }.sorted()
            fun pct(p: Int) = needed[(needed.size * p / 100).coerceAtMost(needed.size - 1)]
            val lo = if (id <= 10 || intros.values.any { id in it until it + 5 }) 3 else if (diff == Difficulty.EASY) 8 else 11
            if (pct(50) < lo || pct(50) > 34) continue
            val moves = when (diff) { Difficulty.EASY -> pct(95) + 3; Difficulty.NORMAL -> pct(85) + 1; Difficulty.HARD -> pct(70) + 1; Difficulty.EXPERT -> pct(60) }.coerceAtLeast(12)
            if (moves > 45) continue
            val star2 = (moves - pct(60)).coerceIn(2, moves - 4)
            val star3 = (moves - pct(30)).coerceIn(star2 + 2, moves - 1)
            val draft = probe.copy(moves = moves, star2 = star2, star3 = star3)
            // Fresh seeds, so the published win rate is not the one the limit was fitted to.
            val wins = (0 until 60).count { Bot.play(draft, 1_000_000L + id * 991L + it).status == Status.WON }
            val floor = when (diff) { Difficulty.EASY -> 48; Difficulty.NORMAL -> 42; Difficulty.HARD -> 33; Difficulty.EXPERT -> 27 }
            if (wins < floor) continue
            return draft.copy(botWinRate = Math.round(wins / 60.0 * 100) / 100.0)
        }
        error("No acceptable draft for level $id")
    }

    @Test fun forgeAllLevels() {
        Assume.assumeTrue(System.getenv("TUMBLELUME_FORGE") == "1")
        val done = AtomicInteger()
        val t0 = System.currentTimeMillis()
        val levels = IntStream.rangeClosed(1, 700).parallel().mapToObj { id ->
            forge(id).also { if (done.incrementAndGet() % 50 == 0) println("forged $done in ${(System.currentTimeMillis() - t0) / 1000}s") }
        }.toList().sortedBy { it.id }
        val dir = listOf(File("src/main/assets/levels"), File("app/src/main/assets/levels")).first { it.parentFile!!.exists() }.apply { mkdirs() }
        for (ch in 0 until 7) File(dir, "chapter_${ch + 1}.json").writeText(
            "{\"chapter\":${ch + 1},\"levels\":[\n" + levels.filter { it.chapter == ch }.joinToString(",\n") { LevelCodec.write(it) } + "\n]}\n")
        levels.groupBy { it.difficulty }.forEach { (d, l) -> println("$d n=${l.size} avg win=${l.map { it.botWinRate }.average()} moves ${l.minOf { it.moves }}..${l.maxOf { it.moves }}") }
    }
}
