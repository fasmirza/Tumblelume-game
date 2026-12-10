package com.unbooxers.tumblelume

import com.unbooxers.tumblelume.engine.*

/** One-move-lookahead player. It never uses boosters and cannot see upcoming drops, so its win rate is a fair floor. */
object Bot {
    private fun value(s: GameSession): Double {
        var v = 0.0
        val b = s.board
        for (g in s.level.goals) v -= s.remaining(g) * when (g.type) { GoalType.COLLECT -> 4.0; GoalType.LANTERN -> 30.0; GoalType.SCORE -> 0.02; else -> 12.0 }
        for (i in 0 until b.size) {
            v -= b.frost[i] * 5; b.blocks[i]?.let { v -= it.hp * 4 }; if (b.bramble[i]) v -= 3
            val p = b.pieces[i] ?: continue
            v += when (p.special) { Special.NONE -> 0.0; Special.FLY -> 5.0; Special.ROW, Special.COL -> 5.0; Special.BURST -> 8.0; Special.PRISM -> 14.0 }
            if (p.isLantern) v -= (b.h - b.row(i)) * 2.0
        }
        return v + s.score * 0.002
    }

    fun play(level: LevelDef, seed: Long): GameSession {
        val s = GameSession.start(level, seed, false)
        val r = Rng(seed xor 77)
        while (s.status == Status.PLAYING) {
            val moves = ArrayList<Pair<Int, Int>>()
            s.forEachMove { a, b -> moves.add(a to b) }
            for (i in 0 until s.board.size) if (s.canFire(i)) moves.add(i to -1)
            if (moves.isEmpty()) break
            var best = moves[0]; var bv = -1e18
            for (m in moves) {
                val f = s.fork(r.nextLong())
                if (m.second < 0) f.fire(m.first) else f.swap(m.first, m.second)
                val v = value(f)
                if (v > bv) { bv = v; best = m }
            }
            if (best.second < 0) s.fire(best.first) else s.swap(best.first, best.second)
        }
        return s
    }
}
