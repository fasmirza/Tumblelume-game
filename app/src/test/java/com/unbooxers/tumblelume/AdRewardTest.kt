package com.unbooxers.tumblelume

import com.unbooxers.tumblelume.data.*
import com.unbooxers.tumblelume.engine.*
import org.junit.Assert.*
import org.junit.Test

class AdRewardTest {
    @Test fun eachAdPaysExactlyOneReward() {
        val s = PlayerState()
        for (b in Booster.entries) {
            val r = s.grant(AdReward.Item(b))
            assertEquals(s.copy(boosters = s.boosters + (b to 3)), r)
            assertEquals(r, PlayerCodec.decode(PlayerCodec.encode(r)))
        }
        assertEquals(s.copy(coins = 150 + AD_GLOWDROPS), s.grant(AdReward.Glowdrops))
    }

    @Test fun ageGroupErrsTowardChild() {
        assertTrue(isChild(2026, 1, 2026, 12)); assertTrue(isChild(2014, 6, 2026, 12)); assertTrue(isChild(2011, 1, 2026, 12))
        assertTrue("birthday month counts as not yet 16", isChild(2010, 12, 2026, 12))
        assertFalse(isChild(2010, 11, 2026, 12)); assertFalse(isChild(1980, 12, 2026, 12))
        for (c in listOf(null, true, false)) assertEquals(c, PlayerCodec.decode(PlayerCodec.encode(PlayerState(child = c))).child)
    }

    @Test fun extraMovesReviveALostBoardEveryTime() {
        val l = LevelDef(1, "t", Difficulty.EASY, 2, listOf(0, 1, 2, 3, 4), listOf(1, 1, 1, 1, 1), List(7) { "......." }, listOf(Goal(GoalType.SCORE, 99_000_000)), emptyList(), 2, 4, 1, 1.0)
        for (seed in 0L until 100) {
            val s = GameSession.start(l, seed)
            repeat(3) {
                while (s.status == Status.PLAYING) s.findMove()!!.let { (a, b) -> s.swap(a, b) }
                assertEquals(Status.LOST, s.status)
                assertNotNull("a continued board must have a move", s.findMove())
                val saved = GameSession.decode(l, s.encode())!!
                saved.addMoves(AD_MOVES); assertEquals(Status.PLAYING, saved.status); assertFalse(saved.continued)
                s.addMoves(AD_MOVES); assertEquals(AD_MOVES, s.movesLeft)
            }
        }
    }
}
