package com.unbooxers.tumblelume.engine

/** The six base pieces. Each has its own silhouette, so colour is never the only cue. */
enum class PieceType(val label: String, val key: String) {
    BERRY("Berry", "berry"), STAR("Sunstar", "star"), LEAF("Leaf", "leaf"),
    DROP("Dewdrop", "drop"), CRYSTAL("Crystal", "crystal"), BLOSSOM("Blossom", "blossom");
}

enum class Special(val label: String) {
    NONE(""), ROW("Row Breeze"), COL("Column Breeze"), BURST("Bloomburst"), PRISM("Prism Orb"), FLY("Firefly")
}

/** [id] is unique within a session and lets the UI follow one piece across animations. */
data class Piece(val id: Int, val color: Int, val special: Special = Special.NONE) {
    val isLantern get() = color == LANTERN
    val isPrism get() = special == Special.PRISM
    companion object { const val NO_COLOR = -1; const val LANTERN = -2 }
}

enum class BlockKind { CRATE, GLOOM, POT }

/** A blocker that fills a cell. [color] is only meaningful for POT. */
data class Block(val kind: BlockKind, val hp: Int, val color: Int = -1)

/** Small deterministic generator (SplitMix64). Its state is saved with the session, so a resumed game continues identically. */
class Rng(var state: Long) {
    fun nextLong(): Long {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
    fun int(n: Int): Int = ((nextLong() ushr 33) % n).toInt()
    fun chance(percent: Int) = int(100) < percent
}

/** Grid state only: no rules. Cells are addressed as `row * w + col`. */
class Board(val w: Int, val h: Int) {
    val size = w * h
    val mask = BooleanArray(size)
    val pieces = arrayOfNulls<Piece>(size)
    val frost = IntArray(size)
    val bramble = BooleanArray(size)
    val blocks = arrayOfNulls<Block>(size)

    fun copy() = Board(w, h).also {
        mask.copyInto(it.mask); pieces.copyInto(it.pieces); frost.copyInto(it.frost)
        bramble.copyInto(it.bramble); blocks.copyInto(it.blocks)
    }
    fun row(i: Int) = i / w
    fun col(i: Int) = i % w
    fun inside(r: Int, c: Int) = r in 0 until h && c in 0 until w
    /** Piece here can be swapped or fall. */
    fun movable(i: Int) = mask[i] && blocks[i] == null && pieces[i] != null && !bramble[i]
    fun colorAt(i: Int): Int = if (!mask[i] || blocks[i] != null) -1 else pieces[i]?.color?.coerceAtLeast(-1) ?: -1
    fun adjacent(a: Int, b: Int): Boolean =
        kotlin.math.abs(row(a) - row(b)) + kotlin.math.abs(col(a) - col(b)) == 1
    fun bottomOf(c: Int): Int { for (r in h - 1 downTo 0) if (mask[r * w + c]) return r * w + c; return -1 }
    inline fun neighbors(i: Int, f: (Int) -> Unit) {
        if (i >= w) f(i - w)
        if (i + w < size) f(i + w)
        if (i % w > 0) f(i - 1)
        if (i % w < w - 1) f(i + 1)
    }
}

enum class GoalType(val label: String) {
    COLLECT("Collect"), FROST("Melt frost"), CRATE("Break crates"), BRAMBLE("Free pieces"),
    LANTERN("Guide lanterns"), GLOOM("Clear gloom"), POT("Open pots"), SCORE("Score")
}
data class Goal(val type: GoalType, val count: Int, val piece: Int = -1)

enum class Difficulty(val label: String) { EASY("Easy"), NORMAL("Normal"), HARD("Hard"), EXPERT("Expert") }

/**
 * One campaign level, loaded from assets/levels. Board characters:
 * `.` piece  `#` hole  `f`/`F` 1/2 frost layers  `c`/`C` 1/2-hit crate  `b` bramble-trapped piece
 * `d` bramble over frost  `l` lantern  `g` gloom  `0`-`5` colour pot (opened by matches of that piece)
 */
data class LevelDef(
    val id: Int, val name: String, val difficulty: Difficulty, val moves: Int,
    val colors: List<Int>, val weights: List<Int>, val rows: List<String>, val goals: List<Goal>,
    val exits: List<Int>, val star2: Int, val star3: Int, val seed: Long, val botWinRate: Double,
) {
    val w get() = rows[0].length
    val h get() = rows.size
    val chapter get() = (id - 1) / 100
    val numberInChapter get() = (id - 1) % 100 + 1
    val isFinale get() = numberInChapter == 100
    val lanternTotal get() = goals.firstOrNull { it.type == GoalType.LANTERN }?.count ?: 0
}

// ---- Events the UI replays. Game state is already final when these are emitted. ----

class Hud(val score: Int, val moves: Int, val remaining: List<Int>)
class Hit(val cell: Int, val piece: Piece?, val delay: Int)
enum class FxKind { ROW, COL, BURST, BIG_BURST, PRISM, ALL, FLY }
class Fx(val kind: FxKind, val cell: Int, val delay: Int, val targets: List<Int> = emptyList())
class Created(val cell: Int, val piece: Piece)
/** [ticks] and [cells] are parallel; cell -1 means "entering from above the first real cell". */
class FallPath(val piece: Piece, val ticks: IntArray, val cells: IntArray)

sealed interface Step {
    class Swap(val a: Int, val b: Int, val valid: Boolean) : Step
    class Clear(val hits: List<Hit>, val fx: List<Fx>, val created: List<Created>, val combo: Int, val after: Board, val hud: Hud) : Step
    class Fall(val paths: List<FallPath>, val after: Board) : Step
    class LanternHome(val cells: List<Int>, val after: Board, val hud: Hud) : Step
    class Spread(val cell: Int, val after: Board, val hud: Hud) : Step
    class Shuffle(val after: Board, val automatic: Boolean) : Step
}
enum class Status { PLAYING, WON, LOST }
