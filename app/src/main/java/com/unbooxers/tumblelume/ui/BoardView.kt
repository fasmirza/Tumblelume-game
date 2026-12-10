package com.unbooxers.tumblelume.ui

import android.content.res.Resources
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.unbooxers.tumblelume.R
import com.unbooxers.tumblelume.engine.*
import kotlin.math.*

/** Board art decoded once and kept as bitmaps, so drawing a frame is nothing but image blits. */
class BoardArt(private val res: Resources) {
    private fun load(id: Int) = BitmapFactory.decodeResource(res, id).asImageBitmap()
    val pieces = listOf(R.drawable.p_berry, R.drawable.p_star, R.drawable.p_leaf, R.drawable.p_drop, R.drawable.p_crystal, R.drawable.p_blossom).map(::load)
    val prism = load(R.drawable.p_prism); val line = load(R.drawable.ov_line); val burst = load(R.drawable.ov_burst); val wings = load(R.drawable.ov_wings)
    val crate = load(R.drawable.b_crate); val crate2 = load(R.drawable.b_crate2); val pot = load(R.drawable.b_pot)
    val gloom = load(R.drawable.b_gloom); val bramble = load(R.drawable.b_bramble); val lantern = load(R.drawable.b_lantern)
}

val PIECE_COLORS = listOf(Color(0xFFFF3B52), Color(0xFFFFC81E), Color(0xFF4FD13F), Color(0xFF2E9BFF), Color(0xFFA64BF4), Color(0xFFFF7FC0))

/** One drawn piece. Positions are in cells, so the same animation fits any board size. */
class Sprite(var piece: Piece, var x: Float, var y: Float) {
    var sx = 1f; var sy = 1f; var alpha = 1f; var rot = 0f; var glow = 0f
}
private class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float, val color: Color, val size: Float, val life: Float, val kind: Int) { var age = 0f }
private class Effect(val kind: FxKind, val x: Float, val y: Float, val targets: List<Offset>, val life: Float) { var age = 0f }
private class FloatText(val text: String, val x: Float, val y: Float, val big: Boolean) { var age = 0f }
/** A collected piece on its way to the goal panel. Root pixels. */
class Flyer(val piece: Int, val from: Offset, val goal: Int, val delay: Float) { var age = 0f }

/** Owns everything that moves on the board. The engine has already decided the result; this only shows it. */
class BoardAnimator(board: Board, private val level: LevelDef, private val calm: () -> Boolean, private val play: (String, Float, Float) -> Unit, private val buzz: (Boolean) -> Unit) {
    var view = board.copy(); private set
    val sprites = LinkedHashMap<Int, Sprite>()
    private val ghosts = ArrayList<Sprite>()
    private val particles = ArrayList<Particle>()
    private val effects = ArrayList<Effect>()
    private val texts = ArrayList<FloatText>()
    val flyers = ArrayList<Flyer>()
    private var shake = 0f
    private var clock = 0f
    /** Read while drawing; bumping it repaints without recomposing. */
    var frame by mutableIntStateOf(0); private set
    /** Bumped when the board comes to rest, to refresh TalkBack labels. */
    var settled by mutableIntStateOf(0); private set
    var selected by mutableStateOf<Int?>(null)
    var hint: Pair<Int, Int>? = null
    var cheer by mutableStateOf<String?>(null)
    var boardOrigin = Offset.Zero; var cellPx = 1f
    val w = board.w; val h = board.h

    init { sync(board) }

    private fun sync(b: Board) {
        view = b.copy()
        val live = HashSet<Int>()
        for (i in 0 until b.size) b.pieces[i]?.let { p ->
            live += p.id
            val s = sprites.getOrPut(p.id) { Sprite(p, (i % w).toFloat(), (i / w).toFloat()) }
            s.piece = p; s.x = (i % w).toFloat(); s.y = (i / w).toFloat(); s.sx = 1f; s.sy = 1f; s.alpha = 1f; s.rot = 0f; s.glow = 0f
        }
        sprites.keys.retainAll(live)
    }

    /** Advances particles and other decoration; called once per display frame. */
    fun tick(dt: Float) {
        clock += dt
        particles.removeAll { p -> p.age += dt; p.x += p.vx * dt; p.y += p.vy * dt; p.vy += 9f * dt; p.vx *= 1 - 1.5f * dt; p.age > p.life }
        effects.removeAll { it.age += dt; it.age > it.life }
        texts.removeAll { it.age += dt; it.age > 1f }
        flyers.removeAll { it.age += dt; it.age > it.delay + .6f }
        shake *= max(0f, 1 - 7 * dt)
        frame++
    }

    private suspend fun run(ms: Float, body: (Float) -> Unit) {
        val t0 = withFrameNanos { it }
        while (true) {
            val e = (withFrameNanos { it } - t0) / 1e6f
            body(min(e, ms)); frame++
            if (e >= ms) return
        }
    }
    private fun at(cell: Int, b: Board = view) = b.pieces[cell]?.let { sprites[it.id] }
    private fun seg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
    private fun outBack(t: Float): Float { val u = t - 1; return 1 + 2.4f * u * u * u + 1.4f * u * u }
    private fun inOut(t: Float) = t * t * (3 - 2 * t)

    /** Opening: pieces rain in, column by column. */
    suspend fun deal() {
        if (calm()) return
        sprites.values.forEach { it.alpha = 0f }
        val home = sprites.values.associateWith { it.y }
        run(950f) { t ->
            for ((s, y) in home) {
                val k = seg(t, s.x * 28 + (h - 1 - y) * 38, s.x * 28 + (h - 1 - y) * 38 + 380)
                s.alpha = min(1f, k * 4); s.y = y - (1 - bounce(k)) * (h + 1) * .7f
            }
        }
        sync(view); settled++
    }
    private fun bounce(t: Float): Float {
        val n = 7.5625f; val d = 2.75f
        return when { t < 1 / d -> n * t * t; t < 2 / d -> { val x = t - 1.5f / d; n * x * x + .75f }; t < 2.5f / d -> { val x = t - 2.25f / d; n * x * x + .9375f }; else -> { val x = t - 2.625f / d; n * x * x + .984375f } }
    }

    suspend fun play(steps: List<Step>, onHud: (Hud) -> Unit) {
        hint = null; selected = null
        for (s in steps) when (s) {
            is Step.Swap -> swap(s)
            is Step.Clear -> { onHud(s.hud); clear(s) }
            is Step.Fall -> fall(s)
            is Step.LanternHome -> { onHud(s.hud); lanternHome(s) }
            is Step.Spread -> { onHud(s.hud); spread(s) }
            is Step.Shuffle -> shuffle(s)
        }
        settled++
    }

    private suspend fun swap(s: Step.Swap) {
        val a = at(s.a); val b = at(s.b)
        val dx = (s.b % w - s.a % w).toFloat(); val dy = (s.b / w - s.a / w).toFloat()
        val ax = (s.a % w).toFloat(); val ay = (s.a / w).toFloat()
        if (s.valid) {
            play("swap", .7f, 1f)
            run(if (calm()) 60f else 150f) { t ->
                val k = inOut(t / if (calm()) 60f else 150f); val lift = sin(k * PI.toFloat()) * .12f
                a?.let { it.x = ax + dx * k; it.y = ay + dy * k; it.sx = 1 + lift; it.sy = 1 + lift }
                b?.let { it.x = ax + dx * (1 - k); it.y = ay + dy * (1 - k); it.sx = 1 - lift; it.sy = 1 - lift }
            }
            val p = view.pieces[s.a]; view.pieces[s.a] = view.pieces[s.b]; view.pieces[s.b] = p
        } else {
            play("bad", .8f, 1f); buzz(false)
            // A blocked or pointless swap leans toward the neighbour, shakes its head, and returns.
            val near = abs(dx) + abs(dy) == 1f && b != null && view.movable(s.a) && view.movable(s.b)
            run(240f) { t ->
                val k = sin(t / 240f * PI.toFloat()) * if (near) .45f else .12f
                a?.let { it.x = ax + dx.coerceIn(-1f, 1f) * k; it.y = ay + dy.coerceIn(-1f, 1f) * k; it.rot = sin(t / 18f) * 7 * (1 - t / 240f) }
                if (near) b?.let { it.x = ax + dx * (1 - k); it.y = ay + dy * (1 - k) }
            }
        }
        a?.let { it.sx = 1f; it.sy = 1f; it.rot = 0f }; b?.let { it.sx = 1f; it.sy = 1f }
        if (!s.valid) sync(view)
    }

    private fun burstParticles(x: Float, y: Float, color: Color, n: Int, kind: Int = 0) {
        val k = if (calm()) n / 4 else n
        repeat(k) {
            val a = Math.random().toFloat() * 6.283f; val v = 1.2f + Math.random().toFloat() * 3.4f
            particles += Particle(x, y, cos(a) * v, sin(a) * v - 1.2f, if (it % 4 == 0) Color.White else color, .05f + Math.random().toFloat() * .09f, .35f + Math.random().toFloat() * .35f, kind)
        }
    }

    private suspend fun clear(s: Step.Clear) {
        val unit = if (calm()) 0f else 42f
        val popMs = if (calm()) 120f else 210f
        val before = view
        val start = HashMap<Sprite, Offset>()
        val pull = HashMap<Sprite, Offset>()
        for (hit in s.hits) {
            val sp = hit.piece?.let { sprites[it.id] } ?: continue
            start[sp] = Offset(sp.x, sp.y)
            // Pieces that make a special rush together into it.
            if (hit.delay == 0 && hit.piece.special == Special.NONE) s.created.firstOrNull { c ->
                val d = abs(c.cell % w - hit.cell % w) + abs(c.cell / w - hit.cell / w); d <= 4 && (c.piece.color == hit.piece.color || c.piece.isPrism)
            }?.let { pull[sp] = Offset((it.cell % w).toFloat(), (it.cell / w).toFloat()) }
        }
        val popped = BooleanArray(s.hits.size); val fired = BooleanArray(s.fx.size)
        val total = max(popMs, (s.hits.maxOfOrNull { it.delay } ?: 0) * unit + popMs).coerceAtMost(1150f)
        if (s.hits.isNotEmpty() && s.fx.isEmpty()) play("match${s.combo.coerceIn(1, 6)}", .9f, 1f)
        if (s.hits.isNotEmpty()) buzz(s.fx.isNotEmpty())
        val flights = HashMap<Int, Int>()
        val fresh = s.created.map { c -> Sprite(c.piece, (c.cell % w).toFloat(), (c.cell / w).toFloat()).also { it.alpha = 0f; sprites[c.piece.id] = it } }
        if (s.created.isNotEmpty() && s.hits.isNotEmpty()) play("make", .8f, 1f)
        run(total) { t ->
            s.fx.forEachIndexed { i, f -> if (!fired[i] && t >= f.delay * unit) { fired[i] = true; launch(f, unit) } }
            s.hits.forEachIndexed { i, hit ->
                val t0 = min(hit.delay * unit, total - popMs); val k = seg(t, t0, t0 + popMs)
                val sp = hit.piece?.let { sprites[it.id] }
                if (k > 0f && !popped[i]) { popped[i] = true; impact(hit, before, s.after, flights) }
                if (sp != null) {
                    val to = pull[sp]; val o = start[sp]!!
                    if (to != null) { val e = k * k; sp.x = o.x + (to.x - o.x) * e; sp.y = o.y + (to.y - o.y) * e; sp.sx = 1 - .5f * e; sp.sy = sp.sx; sp.alpha = 1 - seg(k, .8f, 1f) }
                    else { val g = if (k < .28f) 1 + .22f * (k / .28f) else 1.22f * (1 - (k - .28f) / .72f); sp.sx = g; sp.sy = g; sp.glow = min(1f, k * 3); sp.alpha = 1 - seg(k, .6f, 1f); sp.rot = k * 24 }
                }
            }
            fresh.forEach { val k = seg(t, popMs * .45f, popMs * .45f + 260f); it.alpha = min(1f, k * 3); val g = .3f + .7f * outBack(k); it.sx = g; it.sy = g; it.glow = 1 - k }
        }
        if (s.hits.size >= 3) {
            val cx = s.hits.map { it.cell % w }.average().toFloat(); val cy = s.hits.map { it.cell / w }.average().toFloat()
            texts += FloatText("+${s.hits.size * 10 * s.combo}", cx, cy, s.hits.size > 8)
        }
        if (s.combo >= 3) cheer = when (s.combo) { 3 -> "Lovely!"; 4 -> "Glowing!"; 5 -> "Radiant!"; else -> "Luminous!" }
        for (c in s.created) burstParticles((c.cell % w).toFloat(), (c.cell / w).toFloat(), Color(0xFFFFE27A), 10, 1)
        sync(s.after)
    }

    private fun impact(hit: Hit, before: Board, after: Board, flights: HashMap<Int, Int>) {
        val i = hit.cell; val x = (i % w).toFloat(); val y = (i / w).toFloat()
        val p = hit.piece
        if (p != null && p.color >= 0) {
            burstParticles(x, y, PIECE_COLORS[p.color], 8)
            val g = level.goals.indexOfFirst { it.type == GoalType.COLLECT && it.piece == p.color }
            if (g >= 0 && !calm() && (flights[g] ?: 0) < 9) {
                val n = flights[g] ?: 0; flights[g] = n + 1
                flyers += Flyer(p.color, boardOrigin + Offset((x + .5f) * cellPx, (y + .5f) * cellPx), g, n * .035f)
            }
        }
        val b = before.blocks[i]
        if (b != null) {
            view.blocks[i] = after.blocks[i]
            val c = when (b.kind) { BlockKind.CRATE -> Color(0xFFD9994F); BlockKind.GLOOM -> Color(0xFF6F52A8); BlockKind.POT -> Color(0xFFE5DEFF) }
            burstParticles(x, y, c, 14, 2)
            when (b.kind) { BlockKind.CRATE -> play("crate", .9f, 1f); BlockKind.GLOOM -> play("gloom", .8f, 1.4f); BlockKind.POT -> play("frost", .9f, .8f) }
        }
        if (before.frost[i] != after.frost[i]) { view.frost[i] = after.frost[i]; burstParticles(x, y, Color(0xFFCFF4FF), 12, 2); play("frost", .8f, 1f) }
        if (before.bramble[i] && !after.bramble[i]) { view.bramble[i] = false; burstParticles(x, y, Color(0xFF5FC24A), 12, 2); play("crate", .6f, 1.5f) }
    }

    private fun launch(f: Fx, unit: Float) {
        val x = (f.cell % w).toFloat(); val y = (f.cell / w).toFloat()
        effects += Effect(f.kind, x, y, f.targets.map { Offset((it % w).toFloat(), (it / w).toFloat()) }, if (f.kind == FxKind.FLY) max(.2f, 6 * unit / 1000) else .5f)
        when (f.kind) {
            FxKind.ROW, FxKind.COL -> { play("line", .9f, 1f); shake = max(shake, .05f) }
            FxKind.BURST -> { play("burst", 1f, 1f); shake = max(shake, .12f); burstParticles(x, y, Color(0xFFFFC04A), 26, 1) }
            FxKind.BIG_BURST -> { play("burst", 1f, .8f); shake = max(shake, .22f); burstParticles(x, y, Color(0xFFFFC04A), 44, 1) }
            FxKind.PRISM -> play("prism", 1f, 1f)
            FxKind.ALL -> { play("prism", 1f, .9f); play("burst", 1f, .7f); shake = max(shake, .25f); burstParticles(x, y, Color.White, 60, 1) }
            FxKind.FLY -> play("fly", .9f, 1f)
        }
    }

    private suspend fun fall(s: Step.Fall) {
        val ticks = s.paths.maxOf { it.ticks.last() }
        // Each tick is a little shorter than the last, which reads as gravity.
        val at = FloatArray(ticks + 2); for (k in 1..ticks + 1) at[k] = at[k - 1] + if (calm()) 22f else max(34f, 74f - 9f * k)
        class Run(val sp: Sprite, val p: FallPath, val land: Float)
        val runs = s.paths.map { p ->
            val sp = sprites.getOrPut(p.piece.id) { Sprite(p.piece, 0f, 0f).also { it.alpha = 0f } }
            sp.piece = p.piece; Run(sp, p, at[p.ticks.last()])
        }
        val landed = BooleanArray(runs.size)
        fun cy(p: FallPath, k: Int) = if (p.cells[k] < 0) (p.cells[k + 1] / w - 1).toFloat() else (p.cells[k] / w).toFloat()
        fun cx(p: FallPath, k: Int) = ((if (p.cells[k] < 0) p.cells[k + 1] else p.cells[k]) % w).toFloat()
        val settle = if (calm()) 0f else 150f
        run(at[ticks] + settle) { t ->
            runs.forEachIndexed { n, r ->
                val p = r.p; var k = 0
                while (k < p.ticks.size - 1 && t >= at[p.ticks[k + 1]]) k++
                if (t < at[p.ticks[0]]) { if (p.cells[0] < 0) r.sp.alpha = 0f; return@forEachIndexed }
                if (k < p.ticks.size - 1) {
                    val u = seg(t, at[p.ticks[k]], at[p.ticks[k + 1]])
                    r.sp.x = cx(p, k) + (cx(p, k + 1) - cx(p, k)) * u; r.sp.y = cy(p, k) + (cy(p, k + 1) - cy(p, k)) * u
                    r.sp.alpha = if (p.cells[k] < 0) u else 1f; r.sp.sy = 1.05f; r.sp.sx = .97f
                } else {
                    r.sp.x = cx(p, k); r.sp.y = cy(p, k); r.sp.alpha = 1f
                    if (!landed[n]) { landed[n] = true; if (n % 3 == 0) play("land", .35f, .9f + n % 5 * .05f) }
                    val u = if (settle == 0f) 1f else seg(t, r.land, r.land + settle); val q = sin(u * PI.toFloat() * 2) * (1 - u) * .16f
                    r.sp.sy = 1 - q; r.sp.sx = 1 + q * .7f
                }
            }
        }
        sync(s.after)
    }

    private suspend fun lanternHome(s: Step.LanternHome) {
        play("lantern", 1f, 1f)
        val list = s.cells.mapNotNull { at(it) }
        val y0 = list.map { it.y }
        s.cells.forEach { burstParticles((it % w).toFloat(), (it / w).toFloat(), Color(0xFFFFE27A), 24, 1) }
        run(420f) { t -> val k = t / 420f; list.forEachIndexed { i, sp -> sp.y = y0[i] + .9f * k * k; sp.alpha = 1 - k; sp.sx = 1 + .3f * k; sp.sy = sp.sx; sp.glow = k } }
        sync(s.after)
    }

    private suspend fun spread(s: Step.Spread) {
        play("gloom", .8f, 1f)
        val sp = at(s.cell)
        burstParticles((s.cell % w).toFloat(), (s.cell / w).toFloat(), Color(0xFF6F52A8), 14, 2)
        run(200f) { t -> sp?.let { it.sx = 1 - t / 200f; it.sy = it.sx } }
        sync(s.after)
    }

    private suspend fun shuffle(s: Step.Shuffle) {
        play("shuffle", 1f, 1f)
        if (s.automatic) cheer = "No moves left, so the board reshuffled"
        val from = sprites.mapValues { Offset(it.value.x, it.value.y) }
        val to = HashMap<Int, Offset>(); for (i in 0 until s.after.size) s.after.pieces[i]?.let { to[it.id] = Offset((i % w).toFloat(), (i / w).toFloat()) }
        val c = Offset((w - 1) / 2f, (h - 1) / 2f); val ms = if (calm()) 150f else 620f
        run(ms) { t ->
            val k = t / ms
            for ((id, sp) in sprites) {
                val a = from[id] ?: continue; val b = to[id] ?: continue
                if (a == b) continue
                val m = Offset(c.x + (a.x - c.x) * .25f, c.y + (a.y - c.y) * .25f)
                val u = if (k < .5f) inOut(k * 2) else inOut(k * 2 - 1)
                val p = if (k < .5f) a + (m - a) * u else m + (b - m) * u
                sp.x = p.x; sp.y = p.y; sp.rot = k * 360
            }
        }
        sync(s.after)
    }

    // ---------- Drawing ----------

    fun DrawScope.paint(art: BoardArt, bold: Boolean, targeting: Boolean) {
        val c = size.width / w
        val ox = if (shake > .01f && !calm()) sin(clock * 70) * shake * c else 0f
        val oy = if (shake > .01f && !calm()) cos(clock * 83) * shake * c else 0f
        translate(ox, oy) {
            if (targeting) drawRoundRect(Color(0xFFFFE27A).copy(alpha = .6f + .3f * sin(clock * 5)), Offset(-6f, -6f), Size(size.width + 12f, size.height + 12f), CornerRadius(c * .25f), style = Stroke(c * .09f))
            // Floor: frost and selection sit under the pieces.
            for (i in 0 until view.size) {
                if (!view.mask[i]) continue
                val x = i % w * c; val y = i / w * c
                if (view.frost[i] > 0) frost(x, y, c, view.frost[i])
                if (selected == i) drawRoundRect(Color(0xFFFFE27A).copy(alpha = .55f + .25f * sin(clock * 6)), Offset(x + 1, y + 1), Size(c - 2, c - 2), CornerRadius(c * .2f))
            }
            for (i in 0 until view.size) if (view.mask[i]) view.blocks[i]?.let { block(art, it, i % w * c, i / w * c, c) }
            for (s in sprites.values) sprite(art, s, c, bold)
            for (i in 0 until view.size) if (view.bramble[i]) image(art.bramble, i % w * c + c / 2, i / w * c + c / 2, c * 1.02f, 1f, 1f, 1f, 0f)
            effects.forEach { effect(it, c, art) }
            for (p in particles) {
                val k = 1 - p.age / p.life; val o = Offset((p.x + .5f) * c, (p.y + .5f) * c); val r = p.size * c * (if (p.kind == 2) 1f else k)
                when (p.kind) {
                    1 -> { drawCircle(p.color.copy(alpha = .35f * k), r * 2.4f, o); drawCircle(p.color.copy(alpha = k), r, o) }
                    2 -> rotate(p.age * 500, o) { drawRoundRect(p.color.copy(alpha = min(1f, k * 2)), o - Offset(r, r * .7f), Size(r * 2, r * 1.4f), CornerRadius(r * .3f)) }
                    else -> drawCircle(p.color.copy(alpha = min(1f, k * 1.6f)), r, o)
                }
            }
        }
        for (t in texts) {
            val paint = android.graphics.Paint().apply { isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER; textSize = c * (if (t.big) .62f else .44f); typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD) }
            val k = t.age; val a = (255 * (1 - seg(k, .6f, 1f))).toInt(); val y = (t.y + .5f - k * .8f) * c; val x = (t.x + .5f) * c
            drawContext.canvas.nativeCanvas.apply {
                paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = c * .09f; paint.color = 0x4B2A85; paint.alpha = a; drawText(t.text, x, y, paint)
                paint.style = android.graphics.Paint.Style.FILL; paint.color = 0xFFF3B0; paint.alpha = a; drawText(t.text, x, y, paint)
            }
        }
    }

    private fun DrawScope.frost(x: Float, y: Float, c: Float, n: Int) {
        val o = Offset(x + c * .03f, y + c * .03f); val s = Size(c * .94f, c * .94f); val r = CornerRadius(c * .16f)
        drawRoundRect(Brush.linearGradient(if (n > 1) listOf(Color(0xFFFFFFFF), Color(0xFF9FDCFF)) else listOf(Color(0xE6D9F3FF), Color(0xCC7FC8F8)), o, o + Offset(s.width, s.height)), o, s, r)
        drawRoundRect(Color.White.copy(alpha = .9f), o, s, r, style = Stroke(c * .045f))
        if (n > 1) for (k in 0..2) drawLine(Color(0xFF5FA8E0), o + Offset(s.width * (.15f + .3f * k), 0f), o + Offset(s.width * (.02f + .36f * k), s.height), c * .03f)
        else { drawLine(Color.White, o + Offset(c * .1f, c * .3f), o + Offset(c * .3f, c * .1f), c * .05f, StrokeCap.Round) }
    }
    private fun DrawScope.block(art: BoardArt, b: Block, x: Float, y: Float, c: Float) {
        val cx = x + c / 2; val cy = y + c / 2
        when (b.kind) {
            BlockKind.CRATE -> image(if (b.hp > 1) art.crate2 else art.crate, cx, cy, c, 1f, 1f, 1f, 0f)
            BlockKind.GLOOM -> { val q = if (calm()) 0f else sin(clock * 2.6f + cx) * .04f; image(art.gloom, cx, cy, c * 1.02f, 1 + q, 1 - q, 1f, 0f) }
            BlockKind.POT -> { image(art.pot, cx, cy, c, 1f, 1f, 1f, 0f); image(art.pieces[b.color], cx, cy + c * .14f, c * .5f, 1f, 1f, 1f, 0f) }
        }
    }
    private fun DrawScope.image(b: ImageBitmap, cx: Float, cy: Float, size: Float, sx: Float, sy: Float, alpha: Float, rot: Float, filter: ColorFilter? = null) {
        val dw = (size * sx).roundToInt(); val dh = (size * sy).roundToInt()
        if (dw <= 0 || dh <= 0 || alpha <= 0f) return
        val d: DrawScope.() -> Unit = { drawImage(b, dstOffset = IntOffset((cx - dw / 2f).roundToInt(), (cy - dh / 2f).roundToInt()), dstSize = IntSize(dw, dh), alpha = alpha.coerceIn(0f, 1f), colorFilter = filter, filterQuality = FilterQuality.Medium) }
        if (rot == 0f) d() else rotate(rot, Offset(cx, cy)) { d() }
    }
    private val white = ColorFilter.lighting(Color.White, Color(0xFF909090))

    private fun DrawScope.sprite(art: BoardArt, s: Sprite, c: Float, bold: Boolean) {
        var cx = (s.x + .5f) * c; var cy = (s.y + .5f) * c
        val p = s.piece; val live = !calm()
        val cell = s.y.roundToInt() * w + s.x.roundToInt()
        hint?.let { (a, b) -> if (live && (cell == a || cell == b)) {
            val d = if (cell == a) 1f else -1f; val k = max(0f, sin(clock * 5f)) * .12f * c * d
            if (b == a + 1) cx += k else cy += k
        } else if (cell == a || cell == b) drawCircle(Color.White.copy(alpha = .5f), c * .48f, Offset(cx, cy)) }
        val base = c * .98f; val f = if (s.glow > .3f) white else null
        // Feet stay planted while a piece squashes.
        val py = cy + (1 - s.sy) * base * .4f
        if (p.isLantern) {
            drawCircle(Brush.radialGradient(listOf(Color(0xAAFFE27A), Color.Transparent), Offset(cx, py), c * .62f), c * .62f, Offset(cx, py), alpha = s.alpha)
            image(art.lantern, cx, py, c * .98f, s.sx, s.sy, s.alpha, s.rot + if (live) sin(clock * 2 + s.x) * 5 else 0f); return
        }
        val throb = if (live && p.special != Special.NONE) .05f * sin(clock * 5 + s.x) else 0f
        if (p.special != Special.NONE) drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .55f), Color.Transparent), Offset(cx, py), c * .6f), c * .6f, Offset(cx, py), alpha = s.alpha)
        if (p.special == Special.FLY) image(art.wings, cx, py - c * .02f, c * 1.15f, s.sx * (1 + if (live) .12f * sin(clock * 22) else 0f), s.sy, s.alpha, s.rot)
        if (p.isPrism) image(art.prism, cx, py, c * .96f, s.sx + throb, s.sy + throb, s.alpha, s.rot + if (live) sin(clock * 1.5f) * 12 else 0f, f)
        else {
            if (bold && p.color >= 0) drawCircle(Color.White, base * .5f, Offset(cx, py), alpha = s.alpha, style = Stroke(c * .04f))
            val k = if (p.special == Special.NONE) 1f else .86f
            image(art.pieces[p.color.coerceAtLeast(0)], cx, py, base * k, s.sx + throb, s.sy + throb, s.alpha, s.rot, f)
        }
        when (p.special) {
            Special.ROW -> image(art.line, cx, py, c * (1.02f + throb), s.sx, s.sy, s.alpha, 0f)
            Special.COL -> image(art.line, cx, py, c * (1.02f + throb), s.sx, s.sy, s.alpha, 90f)
            Special.BURST -> image(art.burst, cx, py, c * .98f, s.sx + throb, s.sy + throb, s.alpha, if (live) clock * 50 else 0f)
            else -> Unit
        }
    }

    private fun DrawScope.effect(e: Effect, c: Float, art: BoardArt) {
        val k = (e.age / e.life).coerceIn(0f, 1f); val o = Offset((e.x + .5f) * c, (e.y + .5f) * c); val fade = 1 - k
        when (e.kind) {
            FxKind.ROW, FxKind.COL -> {
                val len = if (e.kind == FxKind.ROW) size.width else size.height; val v = if (e.kind == FxKind.ROW) Offset(1f, 0f) else Offset(0f, 1f)
                val reach = min(1f, k * 1.5f) * len
                for (d in listOf(-1f, 1f)) {
                    val head = o + v * (reach * d); val tail = o + v * (max(0f, reach - c * 3.2f) * d)
                    drawLine(Brush.linearGradient(listOf(Color.Transparent, Color(0xFFFFE27A).copy(alpha = fade)), tail, head + v * (.01f * d)), tail, head, c * .62f * fade, StrokeCap.Round)
                    drawLine(Color.White.copy(alpha = fade), tail, head, c * .22f * fade, StrokeCap.Round)
                    drawCircle(Color.White.copy(alpha = fade), c * .34f * fade, head)
                }
            }
            FxKind.BURST, FxKind.BIG_BURST, FxKind.ALL -> {
                val r = c * when (e.kind) { FxKind.BURST -> 2.5f; FxKind.BIG_BURST -> 3.4f; else -> w.toFloat() } * (1 - (1 - k).pow(3))
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .85f * fade), Color(0xFFFFB13D).copy(alpha = .5f * fade), Color.Transparent), o, max(1f, r)), r, o)
                drawCircle(Color.White.copy(alpha = fade), r, o, style = Stroke(c * .2f * fade))
            }
            FxKind.PRISM -> e.targets.forEachIndexed { i, t ->
                val u = ((k * 2.4f) - i * .03f).coerceIn(0f, 1f); if (u <= 0f) return@forEachIndexed
                val end = Offset((t.x + .5f) * c, (t.y + .5f) * c); val d = end - o; val n = Offset(-d.y, d.x) / max(1f, d.getDistance())
                val path = Path().apply { moveTo(o.x, o.y); for (q in 1..6) { val z = q / 6f * u; val j = if (q == 6) 0f else sin(q * 12.9f + i * 7 + floor(clock * 24) * 3) * c * .16f; lineTo(o.x + d.x * z + n.x * j, o.y + d.y * z + n.y * j) } }
                val col = PIECE_COLORS[(i + floor(clock * 12).toInt()) % 6]
                drawPath(path, col.copy(alpha = fade), style = Stroke(c * .13f, cap = StrokeCap.Round)); drawPath(path, Color.White.copy(alpha = fade), style = Stroke(c * .05f, cap = StrokeCap.Round))
                if (u >= 1f) drawCircle(Color.White.copy(alpha = fade * .8f), c * .45f * fade, end)
            }
            FxKind.FLY -> e.targets.firstOrNull()?.let { t ->
                val end = Offset((t.x + .5f) * c, (t.y + .5f) * c); val u = inOut(k); val mid = (o + end) / 2f + Offset(0f, -c * 2)
                fun q(z: Float) = o * ((1 - z) * (1 - z)) + mid * (2 * z * (1 - z)) + end * (z * z)
                for (g in 5 downTo 1) drawCircle(Color(0xFFFFF0A0).copy(alpha = .12f * (6 - g)), c * .2f, q((u - g * .05f).coerceAtLeast(0f)))
                val p = q(u); val big = c * (1 + .5f * sin(u * PI.toFloat()))
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF6C0), Color.Transparent), p, big * .6f), big * .6f, p)
                image(art.wings, p.x, p.y, big, 1 + .2f * sin(clock * 40), 1f, 1f, 0f); drawCircle(Color.White, big * .16f, p)
            }
        }
    }
}

/** Frame, tiles and exits. Static, so it is drawn apart from the pieces. The outline follows any board shape. */
fun DrawScope.boardFloor(board: Board, exits: List<Int>, bold: Boolean) {
    val c = size.width / board.w
    // Holes sealed inside the board are part of the frame; only the outside is open air.
    val outside = BooleanArray(board.size); val q = ArrayDeque<Int>()
    for (i in 0 until board.size) if (!board.mask[i] && (board.row(i) == 0 || board.col(i) == 0 || board.row(i) == board.h - 1 || board.col(i) == board.w - 1)) { outside[i] = true; q.add(i) }
    while (q.isNotEmpty()) board.neighbors(q.removeFirst()) { j -> if (!board.mask[j] && !outside[j]) { outside[j] = true; q.add(j) } }
    fun each(grow: Float, r: Float, brush: Brush) { for (i in 0 until board.size) if (!outside[i]) drawRoundRect(brush, Offset(i % board.w * c - grow, i / board.w * c - grow), Size(c + 2 * grow, c + 2 * grow), CornerRadius(r)) }
    val g = 1.dp.toPx()
    // Radius equals the overhang, so neighbouring cells join in a straight edge.
    // One layer for the soft rim, so overlapping cells do not darken each other.
    drawContext.canvas.saveLayer(Rect(-30 * g, -30 * g, size.width + 30 * g, size.height + 30 * g), Paint().apply { alpha = .33f })
    each(13 * g, 13 * g, SolidColor(Color(0xFF120A33)))
    drawContext.canvas.restore()
    each(10 * g, 10 * g, Brush.verticalGradient(listOf(Color(0xFFFFE9A6), Color(0xFFFFC53D), Color(0xFFD98A17)), 0f, size.height))
    each(5.5f * g, 5.5f * g, SolidColor(Color(0xFFB96A08)))
    each(4 * g, 4 * g, SolidColor(Color(0xFF232A74)))
    for (i in 0 until board.size) {
        if (!board.mask[i]) continue
        val odd = (i % board.w + i / board.w) % 2 == 1
        val col = if (bold) (if (odd) Color(0xFF10133F) else Color(0xFF171B52)) else if (odd) Color(0xFF39439E) else Color(0xFF434FB2)
        drawRoundRect(col, Offset(i % board.w * c + g * .8f, i / board.w * c + g * .8f), Size(c - 1.6f * g, c - 1.6f * g), CornerRadius(c * .14f))
        drawRoundRect(Color(0x14FFFFFF), Offset(i % board.w * c + g * 2, i / board.w * c + g * 2), Size(c - 4 * g, c * .4f), CornerRadius(c * .12f))
    }
    for (col in exits) {
        val b = board.bottomOf(col); if (b < 0) continue
        val x = (col + .5f) * c; val y = (b / board.w + 1) * c + 2 * g
        drawPath(Path().apply { moveTo(x - c * .24f, y - c * .02f); lineTo(x + c * .24f, y - c * .02f); lineTo(x, y + c * .2f); close() }, Color(0xFFFFF3B0))
    }
}

@Composable
fun BoardView(anim: BoardAnimator, level: LevelDef, art: BoardArt, bold: Boolean, targeting: Boolean, enabled: Boolean, onSwap: (Int, Int) -> Unit, onTap: (Int) -> Unit, modifier: Modifier) {
    val swap by rememberUpdatedState(onSwap); val tap by rememberUpdatedState(onTap); val on by rememberUpdatedState(enabled)
    Box(modifier.pointerInput(anim) {
        awaitEachGesture {
            val d = awaitFirstDown(); if (!on) return@awaitEachGesture
            val c = size.width.toFloat() / anim.w
            val x = (d.position.x / c).toInt(); val y = (d.position.y / c).toInt()
            if (x !in 0 until anim.w || y !in 0 until anim.h) return@awaitEachGesture
            val from = y * anim.w + x
            while (true) {
                val e = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                val o = e.position - d.position
                if (max(abs(o.x), abs(o.y)) > c * .35f) {
                    e.consume()
                    val nx = x + if (abs(o.x) > abs(o.y)) sign(o.x).toInt() else 0; val ny = y + if (abs(o.x) > abs(o.y)) 0 else sign(o.y).toInt()
                    if (nx in 0 until anim.w && ny in 0 until anim.h) swap(from, ny * anim.w + nx)
                    break
                }
                if (!e.pressed) { tap(from); break }
            }
        }
    }) {
        Canvas(Modifier.fillMaxSize()) { boardFloor(anim.view, level.exits, bold) }
        Canvas(Modifier.fillMaxSize().graphicsLayer { }) { anim.frame; with(anim) { paint(art, bold, targeting) } }
        BoardLabels(anim, enabled, onTap)
    }
}

/** Invisible grid of labelled buttons, so the whole board can be played with TalkBack: select one cell, then its neighbour. */
@Composable private fun BoardLabels(anim: BoardAnimator, enabled: Boolean, onTap: (Int) -> Unit) {
    key(anim.settled) {
        Column(Modifier.fillMaxSize()) {
            for (r in 0 until anim.h) Row(Modifier.weight(1f)) {
                for (c in 0 until anim.w) {
                    val i = r * anim.w + c; val v = anim.view
                    Box(Modifier.weight(1f).fillMaxHeight().then(if (!v.mask[i]) Modifier else Modifier.semantics {
                        contentDescription = describe(v, i) + ", row ${r + 1}, column ${c + 1}"
                        selected = anim.selected == i
                        if (enabled) onClick("select") { onTap(i); true }
                    }))
                }
            }
        }
    }
}
private fun describe(v: Board, i: Int): String {
    v.blocks[i]?.let { return when (it.kind) { BlockKind.CRATE -> "Crate, ${it.hp} hits left"; BlockKind.GLOOM -> "Gloom"; BlockKind.POT -> "${PieceType.entries[it.color].label} pot" } }
    val p = v.pieces[i]
    val name = when { p == null -> "Empty"; p.isLantern -> "Lantern"; p.isPrism -> "Prism Orb"; else -> PieceType.entries[p.color].label + if (p.special != Special.NONE) " ${p.special.label}" else "" }
    return name + (if (v.bramble[i]) ", in brambles" else "") + when (v.frost[i]) { 0 -> ""; 1 -> ", on frost"; else -> ", on thick frost" }
}
