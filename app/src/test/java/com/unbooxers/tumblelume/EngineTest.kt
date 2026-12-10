package com.unbooxers.tumblelume

import com.unbooxers.tumblelume.engine.*
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    private fun level(rows: List<String>, goals: List<Goal> = listOf(Goal(GoalType.SCORE, 1_000_000)), exits: List<Int> = emptyList(), moves: Int = 30) =
        LevelDef(1, "t", Difficulty.EASY, moves, listOf(0, 1, 2, 3, 4), listOf(1, 1, 1, 1, 1), rows, goals, exits, 2, 4, 1, 1.0)
    private val plain = List(8) { "........" }

    /** Fills the board with a pattern that has no matches, then lets the test place pieces. */
    private fun session(l: LevelDef = level(plain), put: Map<Int, Piece> = emptyMap()): GameSession {
        val s = GameSession.start(l, 42)
        var id = 10_000
        for (i in 0 until s.board.size) if (s.board.pieces[i]?.isLantern == false) {
            val r = i / l.w; val c = i % l.w
            s.board.pieces[i] = Piece(id++, (r * 2 + c) % 5)
        }
        put.forEach { (i, p) -> s.board.pieces[i] = p }
        return s
    }
    private fun firstClear(st: List<Step>) = st.filterIsInstance<Step.Clear>().first()
    private fun p(id: Int, c: Int, s: Special = Special.NONE) = Piece(id, c, s)

    @Test fun dealtBoardsHaveNoMatchesAndAMove() {
        for (seed in 0L until 300) {
            val s = GameSession.start(level(plain), seed)
            assertNotNull(s.findMove())
            assertTrue("deal should leave no match", s.fork(1).let { f -> f.shuffleBooster(); f.findMove() != null })
        }
    }
    @Test fun invalidSwapCostsNothing() {
        val s = session()
        val bad = (0 until 63).first { it % 8 < 7 && !s.isValidSwap(it, it + 1) }
        val before = s.board.pieces.toList()
        val st = s.swap(bad, bad + 1)
        assertFalse((st.single() as Step.Swap).valid)
        assertEquals(30, s.movesLeft); assertEquals(before, s.board.pieces.toList())
        assertFalse((s.swap(0, 63).single() as Step.Swap).valid)
    }
    /** Colour 5 never occurs naturally here, so only the placed pieces can match. */
    private fun made(vararg cells: Int, from: Int, to: Int): Special? {
        val s = session(put = cells.associateWith { p(it + 1, 5) } + (from to p(999, 5)))
        val st = s.swap(from, to)
        assertEquals(29, s.movesLeft)
        return firstClear(st).created.firstOrNull { it.piece.color == 5 || it.piece.isPrism }?.piece?.special
    }
    @Test fun threeMakesNothing() = assertNull(made(16, 17, from = 10, to = 18))
    @Test fun fourMakesLine() = assertEquals(Special.ROW, made(16, 17, 19, from = 10, to = 18))
    @Test fun verticalFourMakesColumn() = assertEquals(Special.COL, made(2, 10, 26, from = 19, to = 18))
    @Test fun lShapeMakesBurst() = assertEquals(Special.BURST, made(16, 17, 26, 34, from = 19, to = 18))
    @Test fun fiveMakesPrism() = assertEquals(Special.PRISM, made(16, 17, 19, 20, from = 10, to = 18))
    @Test fun squareMakesFirefly() = assertEquals(Special.FLY, made(16, 17, 24, from = 33, to = 25))

    @Test fun lineCombosClearRowAndColumn() {
        val s = session(put = mapOf(27 to p(1, 0, Special.ROW), 28 to p(2, 1, Special.COL)))
        val hit = firstClear(s.swap(27, 28)).hits.map { it.cell }.toSet()
        for (c in 0 until 8) assertTrue(24 + c in hit)
        for (r in 0 until 8) assertTrue(r * 8 + 4 in hit)
    }
    @Test fun doublePrismClearsBoard() {
        val s = session(put = mapOf(27 to p(1, -1, Special.PRISM), 28 to p(2, -1, Special.PRISM)))
        assertEquals(64, firstClear(s.swap(27, 28)).hits.map { it.cell }.toSet().size)
    }
    @Test fun prismClearsChosenColour() {
        val s = session(put = mapOf(27 to p(1, -1, Special.PRISM), 28 to p(2, 5), 60 to p(3, 5)))
        val hit = firstClear(s.swap(27, 28)).hits.map { it.cell }.toSet()
        assertTrue(60 in hit && 27 in hit)
    }
    @Test fun tapFiresSpecialForOneMove() {
        val s = session(put = mapOf(27 to p(1, 0, Special.BURST)))
        assertTrue(firstClear(s.fire(27)).hits.size >= 13); assertEquals(29, s.movesLeft)
        assertTrue(s.fire((0 until 64).first { !s.canFire(it) }).isEmpty())
    }
    @Test fun crateTakesOneHitPerWaveAndFrostMelts() {
        val rows = plain.toMutableList().also { it[3] = "...C...."; it[2] = "fff....." }
        val s = session(level(rows), mapOf(16 to p(1, 5), 17 to p(2, 5), 10 to p(3, 5)))
        s.swap(10, 18)
        assertEquals(0, (16..18).sumOf { s.board.frost[it] })
        val s2 = session(level(rows), mapOf(18 to p(1, 5), 19 to p(2, 5), 12 to p(3, 5)))
        val c = firstClear(s2.swap(12, 20))
        assertEquals(1, c.after.blocks[27]?.hp)
    }
    @Test fun brambleFreesPieceWithoutRemovingIt() {
        val rows = plain.toMutableList().also { it[2] = "b......." }
        val s = session(level(rows), mapOf(16 to p(1, 5), 17 to p(2, 5), 10 to p(3, 5)))
        val c = firstClear(s.swap(10, 18))
        assertFalse(c.after.bramble[16]); assertEquals(1, c.after.pieces[16]?.id)
    }
    @Test fun lanternReachesExit() {
        val rows = plain.toMutableList().also { it[7] = "l......." }
        val s = session(level(rows, listOf(Goal(GoalType.LANTERN, 1)), listOf(0)))
        s.mallet(7) // any resolving action settles the board
        assertEquals(1, s.lanternsHome); assertEquals(Status.WON, s.status)
    }
    @Test fun boardIsAlwaysFullAfterMove() {
        for (seed in 0L until 100) {
            val s = GameSession.start(level(listOf("........", "........", "..#..#..", "..c..c..", "........", "...##...", "........", "........")), seed)
            repeat(15) { s.findMove()?.let { (a, b) -> s.swap(a, b) } }
            for (i in 0 until s.board.size) if (s.board.mask[i] && s.board.blocks[i] == null) assertNotNull("hole at $i seed $seed", s.board.pieces[i])
        }
    }
    @Test fun saveRoundTripContinuesIdentically() {
        val l = level(plain.toMutableList().also { it[4] = "bfFcCg01" }.toList())
        val a = GameSession.start(l, 9)
        repeat(4) { a.findMove()?.let { (x, y) -> a.swap(x, y) } }
        val b = GameSession.decode(l, a.encode())!!
        repeat(6) { val m = a.findMove()!!; assertEquals(m, b.findMove()); a.swap(m.first, m.second); b.swap(m.first, m.second) }
        assertEquals(a.encode(), b.encode())
        assertNull(GameSession.decode(l, "garbage"))
    }
    @Test fun extraMovesDoNotBuyStars() {
        val s = GameSession.start(level(plain, moves = 5), 3)
        s.addMoves(5); assertEquals(3, s.stars())
        repeat(4) { s.findMove()!!.let { (a, b) -> s.swap(a, b) } }
        assertEquals(6, s.movesLeft); assertEquals(1, s.stars())
    }
}
