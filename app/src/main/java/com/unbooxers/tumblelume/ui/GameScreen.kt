package com.unbooxers.tumblelume.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.unbooxers.tumblelume.GameViewModel
import com.unbooxers.tumblelume.R
import com.unbooxers.tumblelume.Screen
import com.unbooxers.tumblelume.data.*
import com.unbooxers.tumblelume.engine.*
import com.unbooxers.tumblelume.level.LESSONS
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

val PIECE_ART = listOf(R.drawable.p_berry, R.drawable.p_star, R.drawable.p_leaf, R.drawable.p_drop, R.drawable.p_crystal, R.drawable.p_blossom)
fun Goal.art() = when (type) {
    GoalType.COLLECT -> PIECE_ART[piece]; GoalType.CRATE -> R.drawable.b_crate; GoalType.BRAMBLE -> R.drawable.b_bramble; GoalType.LANTERN -> R.drawable.b_lantern
    GoalType.GLOOM -> R.drawable.b_gloom; GoalType.POT -> R.drawable.b_pot; GoalType.SCORE -> R.drawable.i_trophy; GoalType.FROST -> 0
}
fun Goal.words() = if (type == GoalType.COLLECT) "${PieceType.entries[piece].label}" else type.label
fun Booster.art() = when (this) { Booster.MOVES -> R.drawable.i_moves; Booster.SHUFFLE -> R.drawable.i_shuffle; Booster.MALLET -> R.drawable.i_mallet; Booster.BURST -> R.drawable.i_burst }

@Composable fun GoalArt(g: Goal, size: Dp) {
    if (g.type == GoalType.FROST) Canvas(Modifier.size(size)) {
        val r = CornerRadius(this.size.width * .2f)
        drawRoundRect(Brush.linearGradient(listOf(Color.White, Color(0xFF7FC8F8))), size = this.size, cornerRadius = r); drawRoundRect(Color(0xFF5FA8E0), size = this.size, cornerRadius = r, style = Stroke(this.size.width * .07f))
        drawLine(Color.White, Offset(this.size.width * .2f, this.size.height * .55f), Offset(this.size.width * .55f, this.size.height * .2f), this.size.width * .1f, StrokeCap.Round)
    } else Art(g.art(), size)
}

private enum class Phase { PLAY, WON, LOST }

@Composable
fun GameScreen(vm: GameViewModel, screen: Screen.Game) {
    // Held for the life of this attempt, so the board can finish its exit transition after the view model moves on.
    val session = remember(screen.key) { vm.session } ?: return
    key(screen.key) { Attempt(vm, session) }
}

@Composable
private fun Attempt(vm: GameViewModel, session: GameSession) {
    val level = session.level
    val calm = LocalCalm.current; val calmNow by rememberUpdatedState(calm)
    val view = LocalView.current; val res = LocalContext.current.resources
    val art = remember { BoardArt(res) }
    val anim = remember {
        BoardAnimator(session.board, level, { calmNow }, { n, v, r -> vm.sound.play(n, v, r) }) { heavy ->
            if (vm.state.settings.vibration) view.performHapticFeedback(if (heavy) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }
    val scope = rememberCoroutineScope()
    var hud by remember { mutableStateOf(session.hud()) }
    var phase by remember { mutableStateOf(Phase.PLAY) }
    var busy by remember { mutableStateOf(true) }
    var banner by remember { mutableStateOf(!calm) }
    var paused by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Booster?>(null) }
    var target by remember { mutableStateOf<Booster?>(null) }
    var queued by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var lesson by remember { mutableStateOf(LESSONS[level.id]?.takeIf { "lesson${level.id}" !in vm.state.seen }) }
    val goalAt = remember { mutableStateMapOf<Int, Offset>() }

    fun endLesson() { if (lesson != null) { lesson = null; vm.markSeen("lesson${level.id}") } }

    /** Plays a resolved action, then anything queued while it ran, then settles the outcome. */
    fun perform(steps: List<Step>) {
        if (steps.isEmpty()) return
        busy = true
        scope.launch {
            var todo = steps
            while (todo.isNotEmpty()) {
                anim.play(todo) { hud = it }
                hud = session.hud()
                val q = queued; queued = null
                todo = if (q != null && session.status == Status.PLAYING && session.board.movable(q.first) && session.board.movable(q.second) && session.isValidSwap(q.first, q.second)) vm.act { it.swap(q.first, q.second) } else emptyList()
            }
            when (session.status) {
                Status.WON -> { endLesson(); anim.cheer = "Goal complete!"; delay(350); anim.play(session.finale()) { hud = it }; delay(250); vm.sound.play("win"); phase = Phase.WON }
                Status.LOST -> { delay(450); vm.sound.play("lose"); phase = Phase.LOST }
                Status.PLAYING -> Unit
            }
            busy = false
        }
    }
    fun swap(a: Int, b: Int) {
        target = null
        if (phase != Phase.PLAY) return
        if (busy) { queued = a to b; return }
        val steps = vm.act { it.swap(a, b) }
        if (steps.firstOrNull().let { it is Step.Swap && it.valid }) endLesson()
        perform(steps)
    }
    fun tap(i: Int) {
        if (busy || phase != Phase.PLAY) return
        target?.let { b -> vm.useBooster(b, i)?.let { target = null; perform(it) } ?: vm.sound.play("bad"); return }
        val sel = anim.selected
        when {
            sel == i && session.canFire(i) -> { anim.selected = null; endLesson(); perform(vm.act { it.fire(i) }) }
            sel == i -> anim.selected = null
            sel != null && session.board.adjacent(sel, i) -> { anim.selected = null; swap(sel, i) }
            session.board.movable(i) -> { anim.selected = i; vm.sound.play("tap", .6f); anim.settled.let { } }
            else -> anim.selected = null
        }
    }

    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) { val n = withFrameNanos { it }; anim.tick(((n - last) / 1e9f).coerceAtMost(.05f)); last = n }
    }
    LaunchedEffect(Unit) {
        delay(if (calm) 0 else 250); anim.deal(); busy = false
        if (session.status == Status.LOST) phase = Phase.LOST
        delay(600); banner = false
        if (level.id == 1 && lesson != null) anim.hint = session.findMove()
    }
    // Extra moves arrived after a loss: pick the same board back up.
    LaunchedEffect(vm.continues) { if (phase == Phase.LOST && session.status == Status.PLAYING) { hud = session.hud(); phase = Phase.PLAY } }
    // After a quiet spell, two pieces lean toward each other.
    LaunchedEffect(anim.settled, busy, vm.state.settings.hints) {
        if (!busy && vm.state.settings.hints) { delay(6000); if (phase == Phase.PLAY) anim.hint = session.findMove() }
    }
    BackHandler(phase == Phase.PLAY) { if (target != null) target = null else paused = true }

    Box(Modifier.fillMaxSize()) {
        Backdrop(level.chapter, .12f)
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Header(session, hud, goalAt) { paused = true }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                val cell = min((min(maxWidth.value, 640f) - 28f) / level.w, (maxHeight.value - 40f) / level.h).dp
                BoardView(anim, level, art, vm.state.settings.boldBoard, target != null, phase == Phase.PLAY, ::swap, ::tap,
                    Modifier.size(cell * level.w, cell * level.h).onGloballyPositioned { anim.boardOrigin = it.positionInRoot(); anim.cellPx = it.size.width / level.w.toFloat() })
                if (lesson != null && level.id == 1 && !calm) Pointer(anim, cell)
            }
            AnimatedContent(when { target != null -> 1; lesson != null && !banner -> 2; else -> 0 }, label = "tray",
                transitionSpec = { (slideInVertically { it / 2 } + fadeIn()) togetherWith fadeOut() }) { mode ->
                Box(Modifier.fillMaxWidth().heightIn(min = 136.dp).padding(bottom = 10.dp), contentAlignment = Alignment.Center) {
                    when (mode) {
                        1 -> Row(Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xE61C2056)).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            target?.let { Art(it.art(), 44.dp) }
                            Body("Tap a piece on the board", color = Color.White, modifier = Modifier.weight(1f, false).semantics { liveRegion = LiveRegionMode.Polite })
                            Chunky("Cancel", tone = Tone.PLUM, size = 16.sp) { target = null }
                        }
                        2 -> lesson?.let { l -> LessonCard(l.title, l.text, artId(l.art)) { endLesson() } }
                        else -> Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                            for (b in listOf(Booster.SHUFFLE, Booster.MALLET, Booster.BURST)) {
                                val n = vm.state.count(b)
                                RoundIcon(b.art(), b.title, size = 66.dp, badge = if (n > 0) "$n" else "+") { if (!busy && phase == Phase.PLAY) asking = b }
                            }
                        }
                    }
                }
            }
        }
        Flyers(anim, goalAt)
        Cheer(anim)
        GoalBanner(banner, level)

        if (paused) PausePopup(vm, level.id, onResume = { paused = false }, onRestart = { paused = false; vm.restart() }, onLeave = { paused = false; vm.toMap() })
        asking?.let { b -> BoosterPopup(vm, b, { asking = null }) {
            asking = null
            if (b == Booster.SHUFFLE) vm.useBooster(b, 0)?.let { perform(it) } else { target = b; anim.selected = null }
        } }
        if (phase == Phase.WON) vm.win?.let { WinPopup(vm, level, it, session.score) }
        if (phase == Phase.LOST) LostPopup(vm, session, hud)
    }
}

@Composable private fun Header(session: GameSession, hud: Hud, goalAt: MutableMap<Int, Offset>, onPause: () -> Unit) {
    val level = session.level
    Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val low = hud.moves <= 5
        val col by animateColorAsState(if (low) Color(0xFFD83A52) else Ink.plum, label = "moves")
        val s = remember { Animatable(1f) }
        LaunchedEffect(hud.moves) { s.snapTo(1.18f); s.animateTo(1f, spring(.4f, 500f)) }
        Column(Modifier.graphicsLayer { scaleX = s.value; scaleY = s.value }.defaultMinSize(78.dp, 78.dp).drawBehind {
            drawCircle(Color(0x55120A33), size.minDimension / 2, center + Offset(0f, 4.dp.toPx()))
            drawCircle(Brush.verticalGradient(listOf(Color(0xFFFFE08A), Ink.honeyDark)), size.minDimension / 2)
            drawCircle(Brush.verticalGradient(listOf(col.copy(alpha = .85f).compositeOver(Color.White), col)), size.minDimension / 2 - 5.dp.toPx())
        }.clearAndSetSemantics { contentDescription = "${hud.moves} moves left"; liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Title("${hud.moves}", 30.sp); Title("moves", 11.sp)
        }
        Column(Modifier.weight(1f).drawBehind {
            val r = CornerRadius(22.dp.toPx())
            drawRoundRect(Color(0x55120A33), Offset(0f, 4.dp.toPx()), size, r)
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFFFE08A), Ink.honeyDark)), size = size, cornerRadius = r)
            val i = 4.dp.toPx(); drawRoundRect(Ink.cream, Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(r.x - i))
        }.padding(horizontal = 12.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                level.goals.forEachIndexed { i, g ->
                    val left = hud.remaining[i]
                    val b = remember { Animatable(1f) }
                    LaunchedEffect(left) { if (left < g.count) { delay(250); b.snapTo(1.25f); b.animateTo(1f, spring(.4f, 500f)) } }
                    Column(Modifier.clearAndSetSemantics { contentDescription = "${g.words()}: " + if (left == 0) "done" else "$left to go" }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.graphicsLayer { scaleX = b.value; scaleY = b.value }.onGloballyPositioned { goalAt[i] = it.boundsInRoot().center }) { GoalArt(g, 36.dp) }
                        Text(if (left == 0) "Done" else "$left", fontWeight = FontWeight.Black, fontSize = if (left == 0) 14.sp else 17.sp, color = if (left == 0) Color(0xFF1B8A3A) else Ink.text)
                    }
                }
            }
            StarBar(session, hud)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PauseButton(onPause); Title("${hud.score}", 13.sp, modifier = Modifier.semantics { contentDescription = "Score ${hud.score}" })
        }
    }
}

/** Moves remaining against the star thresholds, so the star rule is visible rather than a secret. */
@Composable private fun StarBar(session: GameSession, hud: Hud) {
    val l = session.level; val left = (hud.moves - session.extraMoves).coerceAtLeast(0)
    val f by animateFloatAsState(left / l.moves.toFloat(), tween(400), label = "bar")
    val n = if (left >= l.star3) 3 else if (left >= l.star2) 2 else 1
    Row(Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics { contentDescription = "Finishing now would earn $n star" + if (n > 1) "s" else "" }, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.weight(1f).height(10.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color(0xFFDCC9A2), size = size, cornerRadius = r)
            drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFFFD765), Color(0xFFF59A1E))), size = Size(size.width * f.coerceIn(0f, 1f), size.height), cornerRadius = r)
            for (s in listOf(l.star2, l.star3)) drawLine(Ink.text, Offset(size.width * s / l.moves, 0f), Offset(size.width * s / l.moves, size.height), 2.dp.toPx())
        }
        Spacer(Modifier.width(6.dp)); Stars(n, 15.dp)
    }
}

@Composable private fun PauseButton(onClick: () -> Unit) {
    GlyphButton("Pause", onClick) { c, k -> for (s in listOf(-1f, 1f)) drawLine(Color.White, c + Offset(s * k * .75f, -k), c + Offset(s * k * .75f, k), 6.dp.toPx(), StrokeCap.Round) }
}

@Composable private fun LessonCard(title: String, text: String, art: Int, onDone: () -> Unit) = Box(Modifier.widthIn(max = 520.dp).arrive()) {
    Panel(null, Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Box(contentAlignment = Alignment.BottomEnd) { Art(R.drawable.c_pim_happy, 78.dp, Modifier.bob(3.dp)); if (art != 0) Box(Modifier.size(38.dp).clip(CircleShape).background(Ink.deep), contentAlignment = Alignment.Center) { Art(art, 30.dp) } }
            Column(Modifier.weight(1f)) { Title(title, 18.sp, Ink.text); Body(text, size = 14.sp, align = androidx.compose.ui.text.style.TextAlign.Start) }
            Chunky("OK", tone = Tone.GREEN, size = 16.sp, onClick = onDone)
        }
    }
}

/** Level-one hint: a finger gliding along a legal swap. */
@Composable private fun Pointer(anim: BoardAnimator, cell: Dp) {
    val t by rememberInfiniteTransition(label = "hand").animateFloat(0f, 1f, infiniteRepeatable(tween(1500)), label = "t")
    Canvas(Modifier.size(cell * anim.w, cell * anim.h)) {
        anim.frame
        val (a, b) = anim.hint ?: return@Canvas
        val c = cell.toPx(); fun p(i: Int) = Offset((i % anim.w + .5f) * c, (i / anim.w + .5f) * c)
        val k = ((t - .2f) / .45f).coerceIn(0f, 1f); val o = p(a) + (p(b) - p(a)) * (k * k * (3 - 2 * k)); val f = if (t > .8f) (1 - t) * 5 else min(1f, t * 8)
        drawLine(Color.White.copy(alpha = .5f * f), p(a), o, c * .18f, StrokeCap.Round)
        drawCircle(Color(0xFFFFE27A).copy(alpha = .45f * f), c * .42f, o); drawCircle(Color.White.copy(alpha = .95f * f), c * .22f, o); drawCircle(Ink.plum.copy(alpha = f), c * .22f, o, style = Stroke(c * .05f))
    }
}

@Composable private fun Flyers(anim: BoardAnimator, goalAt: Map<Int, Offset>) {
    val res = LocalContext.current.resources
    val bmp = remember { PIECE_ART.map { android.graphics.BitmapFactory.decodeResource(res, it).asImageBitmap() } }
    Canvas(Modifier.fillMaxSize()) {
        anim.frame
        for (f in anim.flyers) {
            val to = goalAt[f.goal] ?: continue
            val k = ((f.age - f.delay) / .55f).coerceIn(0f, 1f); if (k <= 0f || k >= 1f) continue
            val e = k * k * (3 - 2 * k); val mid = (f.from + to) / 2f + Offset((f.from.x - size.width / 2) * .4f, -20f)
            val p = f.from * ((1 - e) * (1 - e)) + mid * (2 * e * (1 - e)) + to * (e * e)
            val s = (anim.cellPx * (.75f + .25f * sin(k * 3.14f) - .25f * k)).roundToInt()
            drawImage(bmp[f.piece], dstOffset = IntOffset((p.x - s / 2).roundToInt(), (p.y - s / 2).roundToInt()), dstSize = IntSize(s, s))
        }
    }
}

@Composable private fun BoxScope.Cheer(anim: BoardAnimator) {
    val text = anim.cheer
    var shown by remember { mutableStateOf("") }
    val k = remember { Animatable(0f) }
    LaunchedEffect(text) { if (text != null) { shown = text; k.snapTo(.01f); k.animateTo(1f, spring(.45f, 380f)); delay(if (text.length > 20) 1600 else 550); k.animateTo(0f, tween(200)); anim.cheer = null } }
    if (k.value > 0f) Box(Modifier.align(Alignment.Center).padding(24.dp).graphicsLayer { alpha = k.value.coerceIn(0f, 1f); scaleX = .4f + .6f * k.value; scaleY = scaleX; rotationZ = -4f * k.value }
        .semantics { liveRegion = LiveRegionMode.Polite }) { Title(shown, if (shown.length > 20) 24.sp else 46.sp, Color(0xFFFFE27A)) }
}

@Composable private fun BoxScope.GoalBanner(show: Boolean, level: LevelDef) {
    AnimatedVisibility(show, Modifier.align(Alignment.Center), enter = slideInHorizontally(spring(.7f, 300f)) { -it } + fadeIn(), exit = slideOutHorizontally(tween(260)) { it } + fadeOut()) {
        Box(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0x005B45B5), Color(0xF05B45B5), Color(0xF05B45B5), Color(0x005B45B5)))).padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Title("Level ${level.id}", 26.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) { level.goals.forEach { g -> Column(horizontalAlignment = Alignment.CenterHorizontally) { GoalArt(g, 52.dp); Title("${g.count}", 22.sp) } } }
            }
        }
    }
}

// ---------- Popups ----------

@Composable private fun PausePopup(vm: GameViewModel, level: Int, onResume: () -> Unit, onRestart: () -> Unit, onLeave: () -> Unit) = Popup(onResume) {
    Panel("Paused") {
        Body("Level $level. Leaving or restarting ends this attempt. It costs nothing, though boosters already used stay used.", size = 15.sp)
        SoundSwitches(vm)
        Chunky("Resume", Modifier.fillMaxWidth(), onClick = onResume)
        Chunky("Restart level", Modifier.fillMaxWidth(), Tone.HONEY, onClick = onRestart)
        Chunky("Exit to map", Modifier.fillMaxWidth(), Tone.PLUM, onClick = onLeave)
    }
}

@Composable private fun BoosterPopup(vm: GameViewModel, b: Booster, onClose: () -> Unit, onUse: () -> Unit) = Popup(onClose) {
    val n = vm.state.count(b); val ok = vm.canUse(b)
    Panel(b.title) {
        Art(b.art(), 92.dp, Modifier.bob())
        Body(b.effect)
        Body(if (n > 0) "You have $n." else if (ok) "You have none. Using one costs ${b.cost} glowdrops (you have ${vm.state.coins})."
            else "You have none, and it costs ${b.cost} glowdrops. You have ${vm.state.coins}. Winning levels earns more, or watch an ad to get one free.", size = 15.sp, color = Color(0xFF6A5890))
        Chunky(if (n > 0) "Use 1" else "Use for ${b.cost}", Modifier.fillMaxWidth(), icon = if (n > 0) null else R.drawable.i_coin, enabled = ok, onClick = onUse)
        AdButton(vm, AdReward.Item(b), "Watch ad: get 1 free", Modifier.fillMaxWidth())
        Chunky("Not now", Modifier.fillMaxWidth(), Tone.PLUM, onClick = onClose)
    }
}

@Composable private fun WinPopup(vm: GameViewModel, level: LevelDef, win: com.unbooxers.tumblelume.WinResult, score: Int) {
    Popup({ vm.toMap() }, dismissable = false, scrim = Color(0xC0120C38)) {
        val calm = LocalCalm.current
        Sunburst(Modifier.size(420.dp).offset(y = (-40).dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Art(R.drawable.c_pim_cheer, 140.dp, Modifier.bob(8.dp, 500, 4f).offset(y = 12.dp))
            Panel(if (level.isFinale) "Chapter complete!" else "Level complete!", tone = Tone.HONEY) {
                Row(Modifier.clearAndSetSemantics { contentDescription = "${win.stars} of 3 stars" }, verticalAlignment = Alignment.Bottom) {
                    for (i in 1..3) {
                        val a = remember { Animatable(if (calm) 1f else 0f) }
                        LaunchedEffect(Unit) { if (i <= win.stars) { delay(350L + i * 280L); vm.sound.play("star", 1f, .9f + i * .12f); a.animateTo(1f, spring(.42f, 300f)) } }
                        Box(contentAlignment = Alignment.Center) {
                            val s = if (i == 2) 86.dp else 70.dp
                            Art(R.drawable.i_star_off, s)
                            if (i <= win.stars) Art(R.drawable.i_star, s, Modifier.graphicsLayer { val v = a.value; scaleX = 2.4f - 1.4f * v; scaleY = scaleX; alpha = v.coerceIn(0f, 1f); rotationZ = (1 - v) * 90 })
                        }
                    }
                }
                Body("Score $score")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0x14000000)).padding(12.dp)) {
                    win.breakdown.forEach { (t, n) -> Row(Modifier.fillMaxWidth()) { Body(t, Modifier.weight(1f), 15.sp, align = androidx.compose.ui.text.style.TextAlign.Start); Body("+$n", size = 15.sp) } }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) { Body("Glowdrops earned", Modifier.weight(1f), 17.sp, align = androidx.compose.ui.text.style.TextAlign.Start); Art(R.drawable.i_coin, 24.dp); Title(" ${win.coins}", 18.sp, Ink.text) }
                }
                if (level.isFinale) Body(com.unbooxers.tumblelume.level.CHAPTERS[level.chapter].done, size = 15.sp)
                Chunky(if (level.id == 700) "Back to map" else "Next level", Modifier.fillMaxWidth().pulse(.02f)) { vm.next() }
                Chunky("Map", Modifier.fillMaxWidth(), Tone.PLUM) { vm.toMap() }
            }
        }
        if (!calm) Confetti(Modifier.matchParentSize())
    }
}

@Composable private fun LostPopup(vm: GameViewModel, session: GameSession, hud: Hud) = Popup({ vm.toMap() }, dismissable = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Art(R.drawable.c_pim_gentle, 130.dp, Modifier.bob(4.dp).offset(y = 12.dp))
        Panel("Out of moves") {
            Body(listOf("Every try lights the way a little. Ready for another?", "A fresh board might fall kinder. Shall we?", "Pim believes in you, and also in snacks.")[session.score % 3])
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                session.level.goals.forEachIndexed { i, g -> Column(horizontalAlignment = Alignment.CenterHorizontally) { GoalArt(g, 40.dp); Body(if (hud.remaining[i] == 0) "Done" else "${hud.remaining[i]} left", size = 14.sp) } }
            }
            Body("Keep this board: watch a short ad for $AD_MOVES more moves.", size = 15.sp)
            AdButton(vm, AdReward.Moves, "Watch ad: +$AD_MOVES moves", Modifier.fillMaxWidth())
            Chunky("Try again", Modifier.fillMaxWidth()) { vm.restart() }
            Chunky("Map", Modifier.fillMaxWidth(), Tone.PLUM) { vm.toMap() }
            if (!session.continued) {
                val can = vm.state.coins >= GameViewModel.CONTINUE_COST
                Body("Or no ad: ${GameViewModel.CONTINUE_MOVES} more moves for ${GameViewModel.CONTINUE_COST} glowdrops, once per attempt. You have ${vm.state.coins}.", size = 13.sp, color = Color(0xFF6A5890))
                if (can) Chunky("Keep going", icon = R.drawable.i_coin, tone = Tone.HONEY, size = 15.sp) { vm.continueAttempt() }
            }
        }
    }
}

@Composable fun Confetti(modifier: Modifier) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(3200, easing = LinearEasing)) }
    Canvas(modifier) {
        val k = t.value
        if (k < 1f) for (i in 0 until 70) {
            val a = i * 2.399f; val v = .5f + (i * 37 % 100) / 110f; val s = k * 3.2f
            val x = size.width / 2 + cos(a) * v * size.width * .75f * (1 - (1 - min(1f, s)).pow(2))
            val y = size.height * .35f + (sin(a) * v - .5f) * size.height * .5f * (1 - (1 - min(1f, s)).pow(2)) + s * s * size.height * .09f
            rotate(s * 260 + i * 40, Offset(x, y)) { drawRoundRect(PIECE_COLORS[i % 6].copy(alpha = (1 - k) * 2f.coerceAtMost(1f)), Offset(x - 8, y - 5), Size(8.dp.toPx(), 5.dp.toPx() * (.4f + .6f * abs(cos(s * 5 + i)))), CornerRadius(4f)) }
        }
    }
}
