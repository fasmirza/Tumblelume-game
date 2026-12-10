package com.unbooxers.tumblelume.engine

/**
 * One attempt at one level: rules only, no Android types. Every public action finishes resolving
 * before it returns, so state is always safe to save; the returned [Step]s are only for animation.
 */
class GameSession private constructor(
    val level: LevelDef, val board: Board, val rng: Rng, var movesLeft: Int, private val record: Boolean,
) {
    var score = 0; private set
    var extraMoves = 0; private set
    var lanternsHome = 0; private set
    var continued = false; private set
    val collected = IntArray(PieceType.entries.size)
    private var lanternsSpawned = 0
    private var nextId = 1
    /** True while gloom was damaged during the current move, which stops it spreading. */
    private var gloomHit = false
    private var steps = ArrayList<Step>()

    // ---------- Public state ----------

    fun remaining(g: Goal): Int = when (g.type) {
        GoalType.COLLECT -> g.count - collected[g.piece]
        GoalType.FROST -> board.frost.count { it > 0 }
        GoalType.CRATE -> board.blocks.count { it?.kind == BlockKind.CRATE }
        GoalType.POT -> board.blocks.count { it?.kind == BlockKind.POT }
        GoalType.GLOOM -> board.blocks.count { it?.kind == BlockKind.GLOOM }
        GoalType.BRAMBLE -> board.bramble.count { it }
        GoalType.LANTERN -> g.count - lanternsHome
        GoalType.SCORE -> g.count - score
    }.coerceAtLeast(0)

    val status: Status
        get() = when {
            level.goals.all { remaining(it) == 0 } -> Status.WON
            movesLeft <= 0 -> Status.LOST
            else -> Status.PLAYING
        }

    /** Stars come from unused moves; moves added by boosters or a continue never count toward them. */
    fun stars(): Int {
        val left = movesLeft - extraMoves
        return if (left >= level.star3) 3 else if (left >= level.star2) 2 else 1
    }

    /** Upgrades one loose piece near the middle, used to show a special in context and for tutorials. */
    fun gift(special: Special) {
        val mid = board.h / 2 * board.w + board.w / 2
        val cell = (0 until board.size).filter { board.movable(it) && board.colorAt(it) >= 0 && board.pieces[it]!!.special == Special.NONE }
            .minByOrNull { kotlin.math.abs(board.row(it) - board.row(mid)) + kotlin.math.abs(board.col(it) - board.col(mid)) } ?: return
        val p = board.pieces[cell]!!
        board.pieces[cell] = p.copy(special = special, color = if (special == Special.PRISM) Piece.NO_COLOR else p.color)
    }

    fun hud() = Hud(score, movesLeft, level.goals.map { remaining(it) })

    // ---------- Actions ----------

    fun swap(a: Int, b: Int): List<Step> = act {
        if (!board.adjacent(a, b) || !board.movable(a) || !board.movable(b)) {
            emit { Step.Swap(a, b, false) }; return@act
        }
        if (!isValidSwap(a, b)) { emit { Step.Swap(a, b, false) }; return@act }
        swapPieces(a, b)
        emit { Step.Swap(a, b, true) }
        movesLeft--
        resolve(comboWave(a, b), intArrayOf(b, a))
        endMove()
    }

    /** Tapping a special sets it off where it stands, for one move. */
    fun fire(cell: Int): List<Step> = act {
        if (!canFire(cell)) return@act
        movesLeft--
        resolve({ w -> w.hit(cell, 0) }, IntArray(0))
        endMove()
    }
    fun canFire(cell: Int) = cell in 0 until board.size && board.movable(cell) && board.pieces[cell]!!.special != Special.NONE

    /** Victory lap: spare moves become breezes and go off together. Score only; stars are decided before this. */
    fun finale(): List<Step> {
        steps = ArrayList()
        val pool = (0 until board.size).filter { board.movable(it) && board.pieces[it]!!.let { p -> p.special == Special.NONE && p.color >= 0 } }.toMutableList()
        val picks = ArrayList<Int>()
        repeat(movesLeft.coerceAtMost(8)) { if (pool.isNotEmpty()) picks += pool.removeAt(rng.int(pool.size)) }
        if (picks.isEmpty()) return steps
        picks.forEachIndexed { k, i -> board.pieces[i] = board.pieces[i]!!.copy(special = if (k % 2 == 0) Special.ROW else Special.COL) }
        movesLeft = 0
        emit { Step.Clear(emptyList(), emptyList(), picks.map { Created(it, board.pieces[it]!!) }, 1, board.copy(), hud()) }
        resolve({ w -> picks.forEachIndexed { k, i -> w.hit(i, k * 2) } }, IntArray(0))
        return steps
    }

    fun mallet(cell: Int): List<Step> = act {
        resolve({ w -> w.hit(cell, 0) }, IntArray(0)); endBooster()
    }
    fun canMallet(cell: Int) = cell in 0 until board.size && board.mask[cell] &&
        (board.blocks[cell] != null || board.pieces[cell]?.isLantern == false)

    fun colorBurst(cell: Int): List<Step> = act {
        val color = board.colorAt(cell)
        resolve({ w ->
            val t = cellsOf(color)
            w.fx += Fx(FxKind.PRISM, cell, 0, t)
            t.forEach { w.hit(it, 1) }
        }, IntArray(0)); endBooster()
    }
    fun canColorBurst(cell: Int) = cell in 0 until board.size && board.colorAt(cell) >= 0

    fun shuffleBooster(): List<Step> = act { shuffle(false) }

    fun addMoves(n: Int, isContinue: Boolean = false) {
        movesLeft += n; extraMoves += n
        if (isContinue) continued = true
    }

    /** A swap that would do something, for the idle hint; null when none exists. */
    fun findMove(): Pair<Int, Int>? { forEachMove { a, b -> return a to b }; return null }

    inline fun forEachMove(f: (Int, Int) -> Unit) {
        for (i in 0 until board.size) {
            if (!board.movable(i)) continue
            if (board.col(i) < board.w - 1 && board.movable(i + 1) && isValidSwap(i, i + 1)) f(i, i + 1)
            if (i + board.w < board.size && board.movable(i + board.w) && isValidSwap(i, i + board.w)) f(i, i + board.w)
        }
    }

    fun isValidSwap(a: Int, b: Int): Boolean {
        val pa = board.pieces[a] ?: return false
        val pb = board.pieces[b] ?: return false
        if (pa.isPrism || pb.isPrism) return !pa.isLantern && !pb.isLantern
        if (pa.special != Special.NONE && pb.special != Special.NONE) return true
        swapPieces(a, b)
        val ok = runAt(a) || runAt(b)
        swapPieces(a, b)
        return ok
    }

    // ---------- Match resolution ----------

    private inline fun act(body: () -> Unit): List<Step> {
        steps = ArrayList()
        if (status == Status.PLAYING) body()
        return steps
    }
    private inline fun emit(s: () -> Step) { if (record) steps.add(s()) }
    private fun swapPieces(a: Int, b: Int) { val t = board.pieces[a]; board.pieces[a] = board.pieces[b]; board.pieces[b] = t }
    private fun cellsOf(color: Int) = (0 until board.size).filter { color >= 0 && board.colorAt(it) == color }

    private fun runAt(i: Int): Boolean {
        val col = board.colorAt(i); if (col < 0) return false
        val w = board.w; val c = i % w; val r = i / w
        var n = 1; var k = c - 1
        while (k >= 0 && board.colorAt(r * w + k) == col) { n++; k-- }
        k = c + 1; while (k < w && board.colorAt(r * w + k) == col) { n++; k++ }
        if (n >= 3) return true
        n = 1; k = r - 1
        while (k >= 0 && board.colorAt(k * w + c) == col) { n++; k-- }
        k = r + 1; while (k < board.h && board.colorAt(k * w + c) == col) { n++; k++ }
        return n >= 3 || inSquare(i, col)
    }

    private fun inSquare(i: Int, col: Int): Boolean {
        val w = board.w; val r = i / w; val c = i % w
        for (dr in -1..0) for (dc in -1..0) {
            val a = r + dr; val b = c + dc
            if (a < 0 || b < 0 || a + 1 >= board.h || b + 1 >= w) continue
            val t = a * w + b
            if (board.colorAt(t) == col && board.colorAt(t + 1) == col && board.colorAt(t + w) == col && board.colorAt(t + w + 1) == col) return true
        }
        return false
    }

    private class Group(val cells: List<Int>, val make: Special, val color: Int, val cross: Int)

    /** Finds connected same-colour runs of 3+ and decides which special (if any) each earns. */
    private fun findGroups(): List<Group> {
        val w = board.w; val h = board.h; val n = board.size
        val col = IntArray(n) { board.colorAt(it) }
        val rh = IntArray(n); val rv = IntArray(n)
        for (r in 0 until h) { var c = 0; while (c < w) {
            var e = c + 1; while (e < w && col[r * w + c] >= 0 && col[r * w + e] == col[r * w + c]) e++
            if (e - c >= 3) for (k in c until e) rh[r * w + k] = e - c
            c = e } }
        for (c in 0 until w) { var r = 0; while (r < h) {
            var e = r + 1; while (e < h && col[r * w + c] >= 0 && col[e * w + c] == col[r * w + c]) e++
            if (e - r >= 3) for (k in r until e) rv[k * w + c] = e - r
            r = e } }
        // 2x2 squares also match, and earn a Firefly unless the group earns something bigger.
        val sq = BooleanArray(n)
        for (r in 0 until h - 1) for (c in 0 until w - 1) {
            val t = r * w + c; val k = col[t]
            if (k >= 0 && col[t + 1] == k && col[t + w] == k && col[t + w + 1] == k) { sq[t] = true; sq[t + 1] = true; sq[t + w] = true; sq[t + w + 1] = true }
        }
        val seen = BooleanArray(n); val out = ArrayList<Group>()
        for (s in 0 until n) {
            if (seen[s] || (rh[s] == 0 && rv[s] == 0 && !sq[s])) continue
            val cells = ArrayList<Int>(); val q = ArrayDeque<Int>(); q.add(s); seen[s] = true
            while (q.isNotEmpty()) {
                val i = q.removeFirst(); cells.add(i)
                board.neighbors(i) { j ->
                    val linked = col[j] == col[i] && ((sq[i] && sq[j]) || if (i / w == j / w) rh[i] > 0 && rh[j] > 0 else rv[i] > 0 && rv[j] > 0)
                    if (linked && !seen[j]) { seen[j] = true; q.add(j) }
                }
            }
            val cross = cells.firstOrNull { rh[it] > 0 && rv[it] > 0 } ?: -1
            val mh = cells.maxOf { rh[it] }; val mv = cells.maxOf { rv[it] }
            val make = when {
                mh >= 5 || mv >= 5 -> Special.PRISM
                cross >= 0 -> Special.BURST
                mh == 4 -> Special.ROW
                mv == 4 -> Special.COL
                cells.any { sq[it] } -> Special.FLY
                else -> Special.NONE
            }
            out.add(Group(cells, make, col[s], cross))
        }
        return out
    }

    /** One simultaneous clear. A cell is hit at most once per wave, so a crate loses at most one hit point. */
    private inner class Wave(val combo: Int) {
        val seen = BooleanArray(board.size)
        val hits = ArrayList<Hit>(); val fx = ArrayList<Fx>(); val created = ArrayList<Created>()
        private val queue = ArrayDeque<Triple<Int, Piece, Int>>()

        fun hit(i: Int, delay: Int) {
            if (i !in seen.indices || seen[i] || !board.mask[i]) return
            seen[i] = true
            if (board.blocks[i] != null) { damage(i, delay); return }
            val p = board.pieces[i]
            if (board.bramble[i]) { board.bramble[i] = false; score += 20; hits.add(Hit(i, null, delay)); return }
            if (p != null && p.isLantern) return
            if (board.frost[i] > 0) { board.frost[i]--; score += 20; if (p == null) hits.add(Hit(i, null, delay)) }
            if (p == null) return
            board.pieces[i] = null
            if (p.color >= 0) collected[p.color]++
            score += 10 * combo.coerceAtMost(10)
            hits.add(Hit(i, p, delay))
            if (p.special != Special.NONE) queue.add(Triple(i, p, delay))
        }
        fun damage(i: Int, delay: Int) {
            val b = board.blocks[i] ?: return
            seen[i] = true
            if (b.kind == BlockKind.GLOOM) gloomHit = true
            board.blocks[i] = if (b.hp > 1) b.copy(hp = b.hp - 1) else null
            score += 20; hits.add(Hit(i, null, delay))
        }
        /** Blockers beside a match take one hit; pots only open for their own colour. */
        fun splash(i: Int, color: Int) = board.neighbors(i) { j ->
            val b = board.blocks[j]
            if (b != null && !seen[j] && (b.kind != BlockKind.POT || b.color == color)) damage(j, 1)
        }
        fun line(i: Int, horizontal: Boolean, delay: Int) {
            fx.add(Fx(if (horizontal) FxKind.ROW else FxKind.COL, i, delay))
            val r = board.row(i); val c = board.col(i)
            if (horizontal) for (k in 0 until board.w) hit(r * board.w + k, delay + kotlin.math.abs(k - c))
            else for (k in 0 until board.h) hit(k * board.w + c, delay + kotlin.math.abs(k - r))
        }
        fun area(i: Int, big: Boolean, delay: Int) {
            fx.add(Fx(if (big) FxKind.BIG_BURST else FxKind.BURST, i, delay))
            val r = board.row(i); val c = board.col(i)
            for (dr in -2..2) for (dc in -2..2) {
                val m = kotlin.math.abs(dr) + kotlin.math.abs(dc)
                if ((big || m <= 2) && board.inside(r + dr, c + dc)) hit((r + dr) * board.w + c + dc, delay + m / 2)
            }
        }
        fun prism(i: Int, color: Int, delay: Int) {
            val t = cellsOf(color); fx.add(Fx(FxKind.PRISM, i, delay, t)); t.forEach { hit(it, delay + 2) }
        }
        /** Takes off (clearing its neighbours), then lands on whatever helps the goals most, optionally delivering [cargo]. */
        fun fly(i: Int, cargo: Special, delay: Int) {
            board.neighbors(i) { hit(it, delay) }
            val t = flyTarget(seen)
            fx.add(Fx(FxKind.FLY, i, delay, listOfNotNull(t)))
            if (t == null) return
            when (cargo) {
                Special.ROW -> line(t, true, delay + 6)
                Special.COL -> line(t, false, delay + 6)
                Special.BURST -> area(t, false, delay + 6)
                else -> hit(t, delay + 6)
            }
        }
        fun drain() {
            while (queue.isNotEmpty()) {
                val (i, p, d) = queue.removeFirst()
                when (p.special) {
                    Special.ROW -> line(i, true, d + 1)
                    Special.COL -> line(i, false, d + 1)
                    Special.BURST -> area(i, false, d + 1)
                    Special.PRISM -> {
                        val best = (0 until 6).maxByOrNull { k -> (0 until board.size).count { board.colorAt(it) == k } } ?: 0
                        prism(i, best, d + 1)
                    }
                    Special.FLY -> fly(i, Special.NONE, d)
                    Special.NONE -> Unit
                }
            }
        }
        fun group(g: Group, prefer: IntArray) {
            val spots = g.cells.filter { !board.bramble[it] }
            var at = -1
            if (g.make != Special.NONE && spots.isNotEmpty())
                at = prefer.firstOrNull { it in spots } ?: g.cross.takeIf { it in spots } ?: spots[spots.size / 2]
            for (i in g.cells) { hit(i, 0); splash(i, g.color) }
            if (at >= 0) {
                val p = Piece(nextId++, if (g.make == Special.PRISM) Piece.NO_COLOR else g.color, g.make)
                created.add(Created(at, p)); score += 50
            }
        }
    }

    private fun flyTarget(taken: BooleanArray): Int? {
        val open = (0 until board.size).filter { !taken[it] && board.mask[it] }
        for (g in level.goals) {
            if (remaining(g) == 0) continue
            val c = open.filter { i ->
                val k = board.blocks[i]?.kind
                when (g.type) {
                    GoalType.FROST -> board.frost[i] > 0
                    GoalType.CRATE -> k == BlockKind.CRATE
                    GoalType.POT -> k == BlockKind.POT
                    GoalType.GLOOM -> k == BlockKind.GLOOM
                    GoalType.BRAMBLE -> board.bramble[i]
                    GoalType.COLLECT -> board.colorAt(i) == g.piece
                    GoalType.LANTERN -> i >= board.w && board.pieces[i - board.w]?.isLantern == true && board.pieces[i]?.isLantern != true
                    GoalType.SCORE -> false
                }
            }
            if (c.isNotEmpty()) return c[rng.int(c.size)]
        }
        val any = open.filter { board.blocks[it] != null || board.colorAt(it) >= 0 }
        return if (any.isEmpty()) null else any[rng.int(any.size)]
    }

    /** Returns the opening wave for a special-piece swap, or null for an ordinary match. */
    private fun comboWave(a: Int, b: Int): ((Wave) -> Unit)? {
        val pa = board.pieces[a]!!; val pb = board.pieces[b]!!
        val sa = pa.special; val sb = pb.special
        if (!pa.isPrism && !pb.isPrism && (sa == Special.NONE || sb == Special.NONE)) return null
        fun plain(i: Int) { board.pieces[i] = board.pieces[i]!!.copy(special = Special.NONE) }
        return { w ->
            plain(a); plain(b)
            fun isLine(s: Special) = s == Special.ROW || s == Special.COL
            when {
                pa.isPrism && pb.isPrism -> {
                    w.fx += Fx(FxKind.ALL, b, 0)
                    for (i in 0 until board.size) w.hit(i, kotlin.math.abs(board.row(i) - board.row(b)) + kotlin.math.abs(board.col(i) - board.col(b)))
                }
                pa.isPrism || pb.isPrism -> {
                    val prismAt = if (pa.isPrism) a else b
                    val other = if (pa.isPrism) pb else pa
                    w.hit(prismAt, 0)
                    if (other.special != Special.NONE) {
                        // Every piece of that colour becomes the partner special, then all of them go off.
                        var flip = false
                        for (i in cellsOf(other.color)) {
                            val p = board.pieces[i]!!
                            if (p.special == Special.NONE && !board.bramble[i]) {
                                val s = if (isLine(other.special)) { flip = !flip; if (flip) Special.ROW else Special.COL } else other.special
                                board.pieces[i] = p.copy(special = s)
                            }
                        }
                    }
                    w.prism(prismAt, other.color, 0)
                }
                sa == Special.FLY && sb == Special.FLY -> { w.hit(a, 0); w.hit(b, 0); repeat(3) { w.fly(b, Special.NONE, 0) } }
                sa == Special.FLY || sb == Special.FLY -> { w.hit(a, 0); w.hit(b, 0); w.fly(b, if (sa == Special.FLY) sb else sa, 0) }
                isLine(sa) && isLine(sb) -> { w.hit(a, 0); w.line(b, true, 0); w.line(b, false, 0) }
                sa == Special.BURST && sb == Special.BURST -> { w.hit(a, 0); w.area(b, true, 0) }
                else -> { // line + burst: three rows and three columns
                    w.hit(a, 0)
                    val r = board.row(b); val c = board.col(b)
                    for (d in -1..1) {
                        if (board.inside(r + d, c)) w.line((r + d) * board.w + c, true, 0)
                        if (board.inside(r, c + d)) w.line(r * board.w + c + d, false, 0)
                    }
                }
            }
        }
    }

    /** Clear -> fall -> re-match until the board is quiet. */
    private fun resolve(opening: ((Wave) -> Unit)?, prefer: IntArray) {
        var first = opening; var pref = prefer; var combo = 0
        while (combo < 60) {
            val wave = Wave(++combo)
            if (first != null) { first(wave); first = null }
            else {
                val groups = findGroups(); if (groups.isEmpty()) break
                groups.forEach { wave.group(it, pref) }
            }
            wave.drain()
            for (c in wave.created) if (board.blocks[c.cell] == null && board.pieces[c.cell] == null) board.pieces[c.cell] = c.piece
            pref = IntArray(0)
            emit { Step.Clear(wave.hits, wave.fx, wave.created.filter { board.pieces[it.cell]?.id == it.piece.id }, combo, board.copy(), hud()) }
            settle()
        }
    }

    // ---------- Gravity ----------

    private fun settle() {
        do {
            val paths = fall()
            if (paths.isNotEmpty()) emit { Step.Fall(paths.values.map { p -> FallPath(p.piece, p.ticks.toIntArray(), p.cells.toIntArray()) }, board.copy()) }
            val home = level.exits.map { board.bottomOf(it) }.filter { it >= 0 && board.pieces[it]?.isLantern == true && !board.bramble[it] }
            for (i in home) { board.pieces[i] = null; lanternsHome++; score += 200 }
            if (home.isNotEmpty()) emit { Step.LanternHome(home, board.copy(), hud()) }
        } while (home.isNotEmpty())
    }

    private class Path(val piece: Piece) { val ticks = ArrayList<Int>(); val cells = ArrayList<Int>() }

    /**
     * Moves pieces one cell per tick. Pieces fall straight through holes; a cell sheltered by a
     * blocker can never be filled from above, so it is fed diagonally instead.
     */
    private fun fall(): Map<Int, Path> {
        val w = board.w; val n = board.size
        val paths = LinkedHashMap<Int, Path>()
        val above = IntArray(n) { i -> var j = i - w; while (j >= 0 && !board.mask[j]) j -= w; if (j < 0) -1 else j }
        val below = IntArray(n) { i -> var j = i + w; while (j < n && !board.mask[j]) j += w; if (j >= n) -1 else j }
        fun fixed(i: Int) = board.blocks[i] != null || board.bramble[i]
        val fed = BooleanArray(n)
        for (i in 0 until n) if (board.mask[i]) fed[i] = above[i] < 0 || (!fixed(above[i]) && fed[above[i]])
        var tick = 0
        while (tick < 200) {
            val fresh = BooleanArray(n); var any = false
            fun move(from: Int, to: Int) {
                val p = board.pieces[from]!!; board.pieces[from] = null; board.pieces[to] = p
                val path = paths.getOrPut(p.id) { Path(p) }
                if (path.cells.lastOrNull() != from || path.ticks.last() != tick) { path.ticks.add(tick); path.cells.add(from) }
                path.ticks.add(tick + 1); path.cells.add(to); fresh[to] = true; any = true
            }
            for (i in n - 1 downTo 0) {
                if (!board.mask[i] || board.blocks[i] != null || board.pieces[i] != null) continue
                val up = above[i]
                if (up < 0) {
                    val p = spawn(i % w); board.pieces[i] = p; fresh[i] = true; any = true
                    paths[p.id] = Path(p).apply { ticks.add(tick); cells.add(-1); ticks.add(tick + 1); cells.add(i) }
                } else if (!fixed(up) && board.pieces[up] != null) {
                    if (!fresh[up]) move(up, i)
                } else if (fixed(up) || !fed[up]) {
                    val side = if ((tick + i) % 2 == 0) 1 else -1
                    for (dc in intArrayOf(side, -side)) {
                        val c = i % w + dc; val j = i - w + dc
                        if (c !in 0 until w || j < 0 || !board.movable(j) || fresh[j]) continue
                        val b = below[j]
                        if (b >= 0 && board.blocks[b] == null && board.pieces[b] == null) continue
                        move(j, i); break
                    }
                }
            }
            if (!any) break
            tick++
        }
        return paths
    }

    private fun randomColor(): Int {
        var k = rng.int(level.weights.sum())
        for (i in level.colors.indices) { k -= level.weights[i]; if (k < 0) return level.colors[i] }
        return level.colors.last()
    }

    private fun spawn(col: Int): Piece {
        val total = level.lanternTotal
        if (lanternsSpawned < total && col in level.exits) {
            val onBoard = board.pieces.count { it?.isLantern == true }
            if (onBoard == 0 || (onBoard < 3 && rng.chance(8))) { lanternsSpawned++; return Piece(nextId++, Piece.LANTERN) }
        }
        return Piece(nextId++, randomColor())
    }

    // ---------- End of move ----------

    private fun endMove() {
        if (!gloomHit && status == Status.PLAYING) spreadGloom()
        gloomHit = false
        endBooster()
    }
    private fun endBooster() {
        gloomHit = false
        // Also after a losing move, since the player may take extra moves on this board.
        if (status != Status.WON && findMove() == null) shuffle(true)
    }

    /** Gloom creeps one cell after any move that did not touch it, up to a third of the board. */
    private fun spreadGloom() {
        val gloom = (0 until board.size).filter { board.blocks[it]?.kind == BlockKind.GLOOM }
        if (gloom.isEmpty() || gloom.size * 3 >= board.mask.count { it }) return
        val targets = ArrayList<Int>()
        for (g in gloom) board.neighbors(g) { j ->
            val p = board.pieces[j]
            if (board.movable(j) && p != null && p.special == Special.NONE && !p.isLantern) targets.add(j)
        }
        if (targets.isEmpty()) return
        val t = targets[rng.int(targets.size)]
        board.pieces[t] = null; board.blocks[t] = Block(BlockKind.GLOOM, 1)
        emit { Step.Spread(t, board.copy(), hud()) }
    }

    /** Rearranges loose pieces until there is no ready-made match and at least one legal move. */
    private fun shuffle(automatic: Boolean) {
        val cells = (0 until board.size).filter { board.movable(it) && !board.pieces[it]!!.isLantern }
        if (cells.isEmpty()) return
        for (attempt in 0 until 300) {
            for (k in cells.size - 1 downTo 1) swapPieces(cells[k], cells[rng.int(k + 1)])
            if (attempt > 100) for (c in cells) if (board.pieces[c]!!.special == Special.NONE) board.pieces[c] = board.pieces[c]!!.copy(color = randomColor())
            if (cells.none { runAt(it) } && findMove() != null) break
            // Last resort on a tiny board: a Prism Orb always has a legal swap beside a loose piece.
            if (attempt == 299) cells.firstOrNull { c -> var ok = false; board.neighbors(c) { if (it in cells) ok = true }; ok }
                ?.let { board.pieces[it] = Piece(nextId++, Piece.NO_COLOR, Special.PRISM) }
        }
        emit { Step.Shuffle(board.copy(), automatic) }
        resolve(null, IntArray(0))
    }

    // ---------- Copy and save ----------

    /** Independent copy with its own random stream, used by the balancing bot so it cannot foresee drops. */
    fun fork(seed: Long): GameSession = GameSession(level, board.copy(), Rng(seed), movesLeft, false).also {
        it.score = score; it.extraMoves = extraMoves; it.lanternsHome = lanternsHome
        it.lanternsSpawned = lanternsSpawned; it.nextId = nextId; collected.copyInto(it.collected)
    }

    fun encode(): String = buildString {
        append(listOf(level.id, movesLeft, extraMoves, score, lanternsHome, lanternsSpawned, nextId, rng.state, if (continued) 1 else 0).joinToString(",")).append('|')
        append(collected.joinToString(",")).append('|')
        append((0 until board.size).joinToString(";") { i ->
            val p = board.pieces[i]; val b = board.blocks[i]
            listOf(p?.id ?: 0, p?.color ?: 0, p?.special?.ordinal ?: 0, board.frost[i], if (board.bramble[i]) 1 else 0,
                b?.kind?.ordinal ?: -1, b?.hp ?: 0, b?.color ?: -1).joinToString(",")
        })
    }

    companion object {
        fun start(level: LevelDef, seed: Long, record: Boolean = true): GameSession {
            val s = GameSession(level, emptyBoard(level), Rng(seed), level.moves, record)
            s.deal()
            return s
        }

        /** Rebuilds a saved attempt; null if the data does not fit the level (for example after a level edit). */
        fun decode(level: LevelDef, text: String): GameSession? = runCatching {
            val (head, coll, cells) = text.split('|')
            val h = head.split(',')
            require(h[0].toInt() == level.id)
            val s = GameSession(level, emptyBoard(level), Rng(h[7].toLong()), h[1].toInt(), true)
            s.extraMoves = h[2].toInt(); s.score = h[3].toInt(); s.lanternsHome = h[4].toInt()
            s.lanternsSpawned = h[5].toInt(); s.nextId = h[6].toInt(); s.continued = h[8] == "1"
            coll.split(',').forEachIndexed { i, v -> s.collected[i] = v.toInt() }
            val list = cells.split(';'); require(list.size == s.board.size)
            list.forEachIndexed { i, t ->
                val v = t.split(',').map { it.toInt() }
                s.board.pieces[i] = if (v[0] == 0) null else Piece(v[0], v[1], Special.entries[v[2]])
                s.board.frost[i] = v[3]; s.board.bramble[i] = v[4] == 1
                s.board.blocks[i] = if (v[5] < 0) null else Block(BlockKind.entries[v[5]], v[6], v[7])
            }
            s
        }.getOrNull()

        private fun emptyBoard(level: LevelDef): Board {
            val b = Board(level.w, level.h)
            for (r in 0 until level.h) for (c in 0 until level.w) {
                val i = r * level.w + c
                when (val ch = level.rows[r][c]) {
                    '#' -> continue
                    'f' -> b.frost[i] = 1
                    'F' -> b.frost[i] = 2
                    'c' -> b.blocks[i] = Block(BlockKind.CRATE, 1)
                    'C' -> b.blocks[i] = Block(BlockKind.CRATE, 2)
                    'b' -> b.bramble[i] = true
                    'd' -> { b.bramble[i] = true; b.frost[i] = 1 }
                    'g' -> b.blocks[i] = Block(BlockKind.GLOOM, 1)
                    in '0'..'5' -> b.blocks[i] = Block(BlockKind.POT, 1, ch - '0')
                }
                b.mask[i] = true
            }
            return b
        }
    }

    /** Deals a board with no ready-made match and at least two legal moves. */
    private fun deal() {
        val lanterns = (0 until board.size).filter { level.rows[it / board.w][it % board.w] == 'l' }
        lanternsSpawned = lanterns.size
        for (attempt in 0 until 400) {
            for (i in 0 until board.size) {
                if (!board.mask[i] || board.blocks[i] != null) continue
                board.pieces[i] = null
                if (i in lanterns) { board.pieces[i] = Piece(nextId++, Piece.LANTERN); continue }
                var tries = 0
                do board.pieces[i] = Piece(nextId++, randomColor()) while (runAt(i) && ++tries < 30)
            }
            var moves = 0
            forEachMove { _, _ -> moves++ }
            if (moves >= 2 && findGroups().isEmpty()) return
        }
        shuffle(false); steps.clear()
    }
}
