package com.unbooxers.tumblelume

import com.unbooxers.tumblelume.data.*
import com.unbooxers.tumblelume.engine.*
import com.unbooxers.tumblelume.level.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Checks the shipped level files themselves, so a hand edit that breaks a level fails the build. */
class CampaignTest {
    private val dir = listOf(File("src/main/assets/levels"), File("app/src/main/assets/levels")).first { it.exists() }
    private val levels = (1..7).flatMap { LevelCodec.parseChapter(File(dir, "chapter_$it.json").readText()) }

    @Test fun sevenHundredLevelsNumberedInOrder() = assertEquals((1..700).toList(), levels.map { it.id })

    @Test fun everyLevelIsStructurallyValid() {
        val bad = levels.mapNotNull { l -> LevelValidator.problems(l).takeIf { it.isNotEmpty() }?.let { "${l.id}: $it" } }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    @Test fun everyLevelIsDifferent() {
        val same = levels.groupBy { listOf(it.rows, it.goals, it.colors, it.moves) }.filterValues { it.size > 1 }
        assertTrue("identical: ${same.values.map { g -> g.map { it.id } }}", same.isEmpty())
    }

    @Test fun validatorCatchesBadEdits() {
        val l = levels[100]
        assertTrue(LevelValidator.problems(l.copy(moves = 0)).isNotEmpty())
        assertTrue(LevelValidator.problems(l.copy(rows = listOf("..", "..."))).isNotEmpty())
        assertTrue(LevelValidator.problems(l.copy(goals = emptyList())).isNotEmpty())
        assertTrue(LevelValidator.problems(l.copy(goals = listOf(Goal(GoalType.CRATE, 99)))).isNotEmpty())
    }

    @Test fun mechanicsArriveOneAtATimeAndChaptersMixDifficulty() {
        val first = GoalType.entries.associateWith { t -> levels.firstOrNull { l -> l.goals.any { it.type == t } }?.id }
        assertEquals(listOf(16, 41, 101, 201, 401, 501), listOf(GoalType.FROST, GoalType.CRATE, GoalType.BRAMBLE, GoalType.LANTERN, GoalType.GLOOM, GoalType.POT).map { first[it] })
        levels.groupBy { it.chapter }.forEach { (c, l) ->
            assertTrue("chapter $c", l.any { it.difficulty == Difficulty.HARD } && l.any { it.difficulty == Difficulty.EASY } && l.any { it.difficulty == Difficulty.NORMAL })
            assertEquals(Difficulty.EXPERT, l.last().difficulty)
        }
    }

    /** The promise that nothing has to be bought: a simple bot with no boosters beats every level within a few attempts. */
    @Test fun everyLevelCanBeWonWithoutBoosters() {
        val lost = levels.parallelStream().filter { l -> (0 until 25).none { Bot.play(l, 31_337L * l.id + it).status == Status.WON } }.map { it.id }.toList()
        assertTrue("never won in 25 tries: $lost", lost.isEmpty())
    }

    @Test fun chapterRestorationIsAffordableWithOneStarWins() = assertTrue(PlayerState.TASK_COSTS.sum() <= 100)

    @Test fun progressSurvivesSaving() {
        val s = PlayerState(stars = mapOf(1 to 3, 2 to 1), coins = 77, boosters = mapOf(Booster.MOVES to 1, Booster.SHUFFLE to 0, Booster.MALLET to 4, Booster.BURST to 9),
            restored = listOf(5, 1, 0, 0, 0, 0, 0), settings = Settings(music = false, reducedMotion = true), seen = setOf("welcome"), claimed = setOf("win1"), giftDay = 9, session = "x|y")
        assertEquals(s, PlayerCodec.decode(PlayerCodec.encode(s)))
        assertEquals(3, s.unlocked)
    }

    @Test fun lastLevelDoesNotUnlockANonexistentOne() = assertEquals(700, PlayerState(stars = (1..700).associateWith { 1 }).unlocked)
}
