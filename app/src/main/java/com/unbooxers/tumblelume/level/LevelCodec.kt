package com.unbooxers.tumblelume.level

import com.unbooxers.tumblelume.engine.*
import org.json.JSONArray
import org.json.JSONObject

/** Reads the level files in assets/levels. Editing those files retunes the game without touching code. */
object LevelCodec {
    fun parseChapter(text: String): List<LevelDef> {
        val arr = JSONObject(text).getJSONArray("levels")
        return (0 until arr.length()).map { parse(arr.getJSONObject(it)) }
    }

    private fun JSONArray.ints() = (0 until length()).map { getInt(it) }

    private fun parse(o: JSONObject): LevelDef {
        val rows = o.getJSONArray("board").let { a -> (0 until a.length()).map { a.getString(it) } }
        val goals = o.getJSONArray("goals").let { a ->
            (0 until a.length()).map { k ->
                val g = a.getJSONObject(k)
                val piece = if (g.has("piece")) PieceType.entries.first { it.key == g.getString("piece") }.ordinal else -1
                Goal(GoalType.valueOf(g.getString("type").uppercase()), g.getInt("count"), piece)
            }
        }
        return LevelDef(
            o.getInt("id"), o.getString("name"), Difficulty.valueOf(o.getString("difficulty").uppercase()), o.getInt("moves"),
            o.getJSONArray("colors").ints(), o.getJSONArray("weights").ints(), rows, goals, o.getJSONArray("exits").ints(),
            o.getInt("star2"), o.getInt("star3"), o.getLong("seed"), o.getDouble("botWinRate"),
        )
    }

    fun write(l: LevelDef): String = buildString {
        fun q(s: String) = "\"$s\""
        append("{\"id\":${l.id},\"name\":${q(l.name)},\"difficulty\":${q(l.difficulty.name.lowercase())},\"moves\":${l.moves},")
        append("\"star2\":${l.star2},\"star3\":${l.star3},\"colors\":${l.colors},\"weights\":${l.weights},\"exits\":${l.exits},")
        append("\"seed\":${l.seed},\"botWinRate\":${l.botWinRate},\"goals\":[")
        append(l.goals.joinToString(",") { g ->
            "{\"type\":${q(g.type.name.lowercase())},\"count\":${g.count}" + (if (g.piece >= 0) ",\"piece\":${q(PieceType.entries[g.piece].key)}" else "") + "}"
        })
        append("],\n  \"board\":[${l.rows.joinToString(",\n           ") { q(it) }}]}")
    }
}

/** Structural checks for one level. Used by tests, and at load time to refuse a badly edited level. */
object LevelValidator {
    private const val LEGAL = ".#fFcCbdlg012345"

    fun problems(l: LevelDef): List<String> = buildList {
        if (l.rows.size !in 5..9) add("height ${l.rows.size} is outside 5..9")
        if (l.rows.isEmpty() || l.rows.any { it.length != l.rows[0].length } || l.rows[0].length !in 5..9) { add("rows must share a width of 5..9"); return@buildList }
        val text = l.rows.joinToString("")
        text.filter { it !in LEGAL }.forEach { add("unknown board character '$it'") }
        val free = text.count { it in ".fFl" }
        if (free < 20) add("only $free free cells")
        if (l.moves !in 8..60) add("moves ${l.moves} is outside 8..60")
        if (l.colors.size !in 4..6 || l.colors.any { it !in 0..5 } || l.colors.distinct().size != l.colors.size) add("bad colours")
        if (l.weights.size != l.colors.size || l.weights.any { it <= 0 }) add("bad weights")
        if (l.star2 < 1 || l.star3 <= l.star2 || l.star3 >= l.moves) add("bad star thresholds")
        if (l.goals.size !in 1..4) add("needs 1..4 goals")
        if (l.goals.distinctBy { it.type to it.piece }.size != l.goals.size) add("duplicate goals")
        for (g in l.goals) {
            if (g.count <= 0) add("${g.type} count must be positive")
            val onBoard = when (g.type) {
                GoalType.FROST -> text.count { it in "fFd" }
                GoalType.CRATE -> text.count { it in "cC" }
                GoalType.BRAMBLE -> text.count { it in "bd" }
                GoalType.GLOOM -> text.count { it == 'g' }
                GoalType.POT -> text.count { it in "012345" }
                else -> g.count
            }
            if (onBoard != g.count) add("${g.type} asks for ${g.count} but the board has $onBoard")
            if (g.type == GoalType.COLLECT && g.piece !in l.colors) add("collect goal for a piece that never appears")
            if (g.type == GoalType.LANTERN && (l.exits.isEmpty() || text.count { it == 'l' } > g.count)) add("lantern goal needs exits and at most ${g.count} lanterns")
        }
        for (ch in text) if (ch in "012345" && (ch - '0') !in l.colors) add("pot colour never appears")
        if (l.exits.any { it !in 0 until l.w }) add("exit outside the board")
        if (unreachable(l) > 0) add("${unreachable(l)} cells can never be refilled until a blocker breaks")
        if (isEmpty()) {
            val s = GameSession.start(l, l.seed, false)
            if (s.findMove() == null) add("opening board has no move")
        }
    }

    /** Open cells that gravity (straight or diagonal) cannot feed on the opening board; they would look like a bug. */
    private fun unreachable(l: LevelDef): Int {
        fun fixed(r: Int, c: Int) = l.rows[r][c] in "cCgbd012345"
        val fed = Array(l.h) { BooleanArray(l.w) }
        var bad = 0
        for (r in 0 until l.h) for (c in 0 until l.w) {
            if (l.rows[r][c] == '#') continue
            var up = r - 1; while (up >= 0 && l.rows[up][c] == '#') up--
            fed[r][c] = up < 0 || (fed[up][c] && !fixed(up, c)) || (r > 0 && listOf(c - 1, c + 1).any { it in 0 until l.w && l.rows[r - 1][it] != '#' && fed[r - 1][it] && !fixed(r - 1, it) })
            if (!fed[r][c] && !fixed(r, c)) bad++
        }
        return bad
    }
}
