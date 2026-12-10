package com.unbooxers.tumblelume.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.unbooxers.tumblelume.*
import com.unbooxers.tumblelume.R
import com.unbooxers.tumblelume.data.*
import com.unbooxers.tumblelume.engine.Difficulty
import com.unbooxers.tumblelume.level.CHAPTERS
import kotlinx.coroutines.launch
import kotlin.math.*

private val START = TextAlign.Start

@Composable fun Logo(size: TextUnit = 52.sp) {
    val calm = LocalCalm.current
    val t = if (calm) 0f else rememberInfiniteTransition(label = "logo").animateFloat(0f, 6.2832f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "t").value
    val cols = listOf(Color(0xFFFF8A8A), Color(0xFFFFD34D), Color(0xFF8BE67A), Color(0xFF7CC8FF), Color(0xFFD3A4FF), Color(0xFFFFA3D1))
    Row(Modifier.clearAndSetSemantics { contentDescription = "Tumblelume"; heading() }) {
        "Tumblelume".forEachIndexed { i, c ->
            Box(Modifier.graphicsLayer { translationY = sin(t + i * .6f) * 5.dp.toPx(); rotationZ = sin(t + i) * 3 }) { Title("$c", size, cols[i % 6]) }
        }
    }
}

@Composable fun LoadingScreen() = Box(Modifier.fillMaxSize()) {
    Backdrop(6); Fireflies()
    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { Art(R.drawable.c_pim_happy, 150.dp, Modifier.bob()); Logo(44.sp); Title("Gathering lights…", 18.sp) }
}

@Composable fun HomeScreen(vm: GameViewModel) {
    val s = vm.state; val ch = (s.unlocked - 1) / 100
    Box(Modifier.fillMaxSize()) {
        Backdrop(ch); Fireflies()
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(R.drawable.i_coin, s.coins, "glowdrops"); Pill(R.drawable.i_star, s.starsFree, "stars to spend"); Spacer(Modifier.weight(1f))
                RoundIcon(R.drawable.i_gear, "Settings") { vm.open(Screen.Settings) }
            }
            Spacer(Modifier.weight(.6f))
            Box(Modifier.arrive()) { Logo() }
            Title(CHAPTERS[ch].title, 20.sp)
            BoxWithConstraints(Modifier.weight(3f), contentAlignment = Alignment.Center) { Art(R.drawable.c_pim_happy, minOf(maxHeight, 260.dp), Modifier.bob(9.dp, 1200, 2f)) }
            val saved = vm.savedLevel
            Chunky(if (saved != null) "Resume level $saved" else if (s.stars.size >= 700) "Replay level 700" else "Play level ${s.unlocked}", Modifier.widthIn(min = 260.dp).heightIn(min = 72.dp).arrive(120).pulse(.03f), size = 26.sp) {
                if (saved != null) vm.resume() else vm.brief(s.unlocked)
            }
            Spacer(Modifier.height(22.dp))
            val claimable = ACHIEVEMENTS.count { it.id !in s.claimed && it.progress(s) >= it.target } + if (vm.giftReady) 1 else 0
            val n = s.restored[ch]; val canFix = n < 5 && s.starsFree >= PlayerState.TASK_COSTS[n]
            Row(Modifier.padding(bottom = 14.dp).widthIn(max = 480.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xB31C2056)).padding(vertical = 12.dp, horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                NavItem(R.drawable.i_map, "Map", Tone.GREEN, null) { vm.open(Screen.Map) }
                NavItem(R.drawable.i_mallet, "Restore", Tone.HONEY, if (canFix) "!" else null) { vm.open(Screen.Restore(ch)) }
                NavItem(R.drawable.i_trophy, "Awards", Tone.PLUM, if (claimable > 0) "$claimable" else null) { vm.open(Screen.Awards) }
                NavItem(R.drawable.i_shop, "Shop", Tone.CORAL, null) { vm.open(Screen.Shop) }
            }
        }
    }
}
@Composable private fun NavItem(icon: Int, label: String, tone: Tone, badge: String?, onClick: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    RoundIcon(icon, label, size = 60.dp, tone = tone, badge = badge, onClick = onClick); Box(Modifier.clearAndSetSemantics { }) { Title(label, 14.sp) }
}

// ---------- Map ----------

private sealed class Stop { class Level(val id: Int) : Stop(); class Banner(val ch: Int) : Stop(); object End : Stop() }
private val STOPS: List<Stop> = buildList { for (ch in 0..6) { add(Stop.Banner(ch)); for (n in 1..100) add(Stop.Level(ch * 100 + n)) }; add(Stop.End) }
private fun pathX(p: Float) = .5f + .29f * sin(p * .62f) + .05f * sin(p * 1.7f)

@Composable fun MapScreen(vm: GameViewModel) {
    val s = vm.state
    val here = STOPS.indexOfFirst { it is Stop.Level && it.id == s.unlocked }
    val screenH = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height }
    val list = rememberLazyListState(here, -screenH / 2)
    Box(Modifier.fillMaxSize().background(Color(CHAPTERS[0].ground))) {
        LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true, contentPadding = PaddingValues(bottom = 60.dp)) {
            items(STOPS.size, key = { it }, contentType = { STOPS[it]::class }) { i ->
                when (val st = STOPS[i]) {
                    is Stop.Level -> LevelStop(vm, st.id, i)
                    is Stop.Banner -> BannerStop(vm, st.ch, i)
                    Stop.End -> EndStop(i)
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC1C2056), Color.Transparent))).statusBarsPadding()) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BackButton { vm.back() }; Spacer(Modifier.weight(1f)); Pill(R.drawable.i_star, s.starsFree, "stars to spend"); Pill(R.drawable.i_coin, s.coins, "glowdrops")
            }
        }
        val scope = rememberCoroutineScope()
        val away by remember { derivedStateOf { abs(list.firstVisibleItemIndex - here) > 14 } }
        if (away) Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp)) { Chunky("Back to level ${s.unlocked}", tone = Tone.HONEY) { scope.launch { list.scrollToItem(here, -screenH / 2) } } }
    }
}
/** The ground and the winding path, drawn per row. Rows sample one continuous curve, so they join without seams. */
private fun Modifier.ground(index: Int, chapter: Int) = drawBehind {
    val c = CHAPTERS[chapter]
    drawRect(Color(c.ground))
    for (k in 0..2) {
        val x = ((index * 61 + k * 37) % 100) / 100f * size.width; val y = (.16f + ((index * 29 + k * 53) % 68) / 100f) * size.height
        drawOval(Color(c.shade).copy(alpha = .55f), Offset(x - 60.dp.toPx(), y - 9.dp.toPx()), Size(120.dp.toPx(), 18.dp.toPx()))
        drawCircle(Color.White.copy(alpha = .35f), 2.5.dp.toPx(), Offset((x * 1.7f) % size.width, size.height - y))
    }
    val path = Path()
    for (k in -1..11) { val u = k / 10f; val x = pathX(index - .5f + u) * size.width; val y = size.height * (1 - u); if (k == -1) path.moveTo(x, y) else path.lineTo(x, y) }
    clipRect { drawPath(path, Color(0x30302040), style = Stroke(44.dp.toPx())); drawPath(path, Color(c.shade), style = Stroke(40.dp.toPx())); drawPath(path, Color(c.path), style = Stroke(32.dp.toPx())) }
}

@Composable private fun LevelStop(vm: GameViewModel, id: Int, index: Int) {
    val ch = (id - 1) / 100; val s = vm.state
    val open = id <= s.unlocked; val stars = s.stars[id]; val now = id == s.unlocked && stars == null
    BoxWithConstraints(Modifier.fillMaxWidth().height(92.dp).ground(index, ch)) {
        val x = pathX(index.toFloat())
        // Scenery fills whichever side the path leaves open, with an occasional extra on the near side.
        val left = x > .5f
        for (k in 0..1) {
            if (k == 1 && index % 4 != 1) continue
            val onLeft = left xor (k == 1)
            val big = (if (k == 0) 76 + index * 13 % 40 else 48).dp
            val room = maxWidth * (if (onLeft) x else 1 - x) - 44.dp - big
            if (room < (-14).dp) continue
            val inset = room * ((index * 37 + k * 50) % 100 / 100f)
            Art(artId("o_${ch + 1}_${(index * 7 + k * 2) % 5 + 1}"), big, Modifier.align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd).offset(x = if (onLeft) inset else -inset, y = (index * 11 % 24 - 12).dp))
        }
        val d = if (now) 72.dp else 60.dp
        val level = remember(id) { vm.levels.get(id) }
        val (top, face, lip) = when {
            !open -> Triple(Color(0xFFD5D3E6), Color(0xFFA5A1C2), Color(0xFF75719A))
            level.difficulty == Difficulty.EXPERT -> Triple(Color(0xFFFF8E92), Color(0xFFD83A52), Color(0xFF8E1C36))
            level.difficulty == Difficulty.HARD -> Triple(Color(0xFFB79AFF), Color(0xFF7B52D8), Color(0xFF4A2A97))
            else -> Triple(Color(CHAPTERS[ch].accent).copy(alpha = .6f).compositeOver(Color.White), Color(CHAPTERS[ch].accent), Color(CHAPTERS[ch].accentDark))
        }
        Box(Modifier.offset(x = maxWidth * x - d / 2, y = 46.dp - d / 2)) {
            if (now) Box(Modifier.size(d).pulse(.35f, 900).clip(CircleShape).background(Color(0x66FFF3B0)))
            Box(Modifier.size(d).drawBehind {
                val r = size.minDimension / 2
                drawOval(Color(0x44201040), Offset(0f, r * .5f), Size(size.width, size.height * .85f))
                drawCircle(lip, r, center + Offset(0f, 5.dp.toPx())); drawCircle(if (now) Color(0xFFFFF3B0) else Color.White, r)
                drawCircle(Brush.verticalGradient(listOf(top, face)), r - 4.dp.toPx()); drawOval(Color(0x59FFFFFF), Offset(size.width * .25f, size.height * .12f), Size(size.width * .5f, size.height * .22f))
            }.clip(CircleShape).clickable(enabled = open, role = androidx.compose.ui.semantics.Role.Button) { vm.sound.play("tap"); vm.brief(id) }
                .clearAndSetSemantics { contentDescription = "Level $id, ${level.difficulty.label}, " + when { !open -> "locked"; stars != null -> "$stars stars"; else -> "next level" }; if (open) onClick("play") { vm.brief(id); true } }, contentAlignment = Alignment.Center) {
                if (open) Title("$id", if (id > 99) 18.sp else 22.sp) else Art(R.drawable.i_lock, 28.dp)
            }
            if (stars != null) Stars(stars, 19.dp, Modifier.align(Alignment.BottomCenter).offset(y = 12.dp))
            else if (level.difficulty >= Difficulty.HARD) Box(Modifier.align(Alignment.BottomCenter).offset(y = 12.dp).clip(CircleShape).background(lip).padding(horizontal = 8.dp, vertical = 1.dp)) { Title(level.difficulty.label, 12.sp) }
        }
        if (now) Art(R.drawable.c_pim_happy, 62.dp, Modifier.offset(x = maxWidth * x + 26.dp, y = (-4).dp).bob(5.dp, 600, 5f))
    }
}

@Composable private fun BannerStop(vm: GameViewModel, ch: Int, index: Int) {
    val c = CHAPTERS[ch]; val open = vm.state.unlocked > ch * 100
    Box(Modifier.fillMaxWidth().height(250.dp).ground(index, ch), contentAlignment = Alignment.Center) {
        if (ch > 0) Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(70.dp)) { // clouds hide the border between two lands
            for (k in 0..8) { val r = (26 + k * 17 % 16).dp.toPx(); drawCircle(Color.White.copy(alpha = .93f), r, Offset(size.width * k / 8f, size.height * .75f + (k % 2) * 8.dp.toPx())) }
        }
        Box(Modifier.padding(20.dp).widthIn(max = 440.dp)) {
            Panel("Chapter ${ch + 1}", tone = Tone.HONEY) {
                Title(c.title, 22.sp, Ink.text)
                if (open) Chunky("Restore (${vm.state.restored[ch]}/5)", tone = Tone.GREEN, size = 15.sp) { vm.open(Screen.Restore(ch)) } else Body("Finish chapter $ch to visit", size = 14.sp)
            }
        }
    }
}
@Composable private fun EndStop(index: Int) = Column(Modifier.fillMaxWidth().ground(index, 6).padding(top = 170.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Art(R.drawable.o_7_5, 120.dp); Title("Every light, home again", 20.sp)
}

// ---------- Briefing and story ----------

@Composable fun BriefingPopup(vm: GameViewModel, id: Int) {
    val level = remember(id) { vm.levels.get(id) }; val s = vm.state
    var bonus by remember { mutableStateOf(false) }
    val tone = when (level.difficulty) { Difficulty.EXPERT -> Tone.CORAL; Difficulty.HARD -> Tone.PLUM; else -> Tone.GREEN }
    Popup({ vm.closeBriefing() }) {
        Panel("Level $id", tone = tone) {
            Body(level.name, size = 15.sp, color = Color(0xFF6A5890))
            Box(Modifier.clip(CircleShape).background(tone.face).padding(horizontal = 16.dp, vertical = 4.dp)) { Title(if (level.isFinale) "Chapter finale: ${level.difficulty.label}" else level.difficulty.label, 15.sp) }
            Stars(s.stars[id] ?: 0, 46.dp)
            Body("3 stars with ${level.star3} moves left, 2 stars with ${level.star2}", size = 13.sp)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color(0x14000000)).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Title("Goals in ${level.moves + if (bonus) 3 else 0} moves", 17.sp, Ink.text); Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { level.goals.forEach { g -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f, false)) { GoalArt(g, 46.dp); Title("${g.count}", 18.sp, Ink.text); Body(g.words(), size = 12.sp) } } }
            }
            val n = s.count(Booster.MOVES); val can = vm.canUse(Booster.MOVES)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(2.dp, if (bonus) Color(0xFF23933F) else Color(0x33000000), RoundedCornerShape(18.dp)).clickable(enabled = can, role = Role.Checkbox) { bonus = !bonus }
                .semantics { toggleableState = if (bonus) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Art(R.drawable.i_moves, 40.dp)
                Column(Modifier.weight(1f)) { Title("Add 3 moves (optional)", 15.sp, Ink.text); Body(if (n > 0) "Uses 1 of your $n" else "Costs ${Booster.MOVES.cost} glowdrops, you have ${s.coins}", size = 13.sp, align = START) }
                Checkbox(bonus, null, enabled = can, colors = CheckboxDefaults.colors(checkedColor = Color(0xFF23933F)))
            }
            if (n == 0) AdButton(vm, AdReward.Item(Booster.MOVES), "Watch ad: get 1 free", Modifier.fillMaxWidth(), 15.sp)
            val win = if (s.stars[id] == null) "Win: " + vm.rewardLines(level, 0, 0).sumOf { it.second } + " glowdrops, plus 10 for each star" else "Replay: 5 glowdrops, plus 10 for each new star"
            Body(win, size = 13.sp, color = Color(0xFF6A5890))
            Chunky("Play", Modifier.fillMaxWidth(), size = 24.sp) { vm.start(id, bonus) }
            Chunky("Back", Modifier.fillMaxWidth(), Tone.PLUM, size = 16.sp) { vm.closeBriefing() }
        }
    }
}

@Composable fun StoryPopup(vm: GameViewModel, ch: Int) {
    val c = CHAPTERS[ch]
    Popup({ vm.closeStory() }, dismissable = false, scrim = Color(0xFF120C38)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Title("Chapter ${ch + 1}", 20.sp, Color(0xFFFFE27A), Modifier.arrive()); Title(c.title, 34.sp, modifier = Modifier.arrive(120))
            Box(Modifier.arrive(240).clip(RoundedCornerShape(30.dp)).border(5.dp, Ink.honey, RoundedCornerShape(30.dp)).fillMaxWidth().height(260.dp), contentAlignment = Alignment.BottomCenter) {
                Image(androidx.compose.ui.res.painterResource(artId("bg_${ch + 1}")), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                Art(if (ch == 2) R.drawable.c_mags else R.drawable.c_pim_happy, 150.dp, Modifier.bob())
            }
            Panel(null, Modifier.arrive(380)) { Body(c.story); Chunky("Onward", Modifier.fillMaxWidth()) { vm.closeStory() } }
        }
    }
}

// ---------- Restore ----------

@Composable fun RestoreScreen(vm: GameViewModel, start: Int) {
    val s = vm.state; val last = (s.unlocked - 1) / 100
    var ch by remember { mutableIntStateOf(start) }
    val c = CHAPTERS[ch]; val n = s.restored[ch]
    // Where each of the five props stands: x and y as fractions of the scene, then size as a fraction of its width.
    val spots = listOf(Triple(.05f, .37f, .27f), Triple(.69f, .38f, .28f), Triple(.37f, .46f, .28f), Triple(.04f, .62f, .38f), Triple(.58f, .63f, .40f))
    Box(Modifier.fillMaxSize()) {
        Backdrop(ch); if (n == 5) Fireflies(count = 34)
        Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) { BackButton { vm.back() }; Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Title(c.title, 22.sp, modifier = Modifier.semantics { heading() }); Title("$n of 5 restored", 14.sp) }; Pill(R.drawable.i_star, s.starsFree, "stars to spend") }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().widthIn(max = 640.dp)) {
                for (k in 0 until 5) {
                    val (x, y, w) = spots[k]; val done = k < n
                    val a by animateFloatAsState(if (done) 1f else 0f, spring(.45f, 120f), label = "fix$k")
                    Image(androidx.compose.ui.res.painterResource(artId("o_${ch + 1}_${k + 1}")), if (done) c.tasks[k] + ", done" else null,
                        Modifier.offset(maxWidth * x, maxHeight * y).size(minOf(maxWidth * w, maxHeight * .34f)).graphicsLayer { val v = if (done) .6f + .4f * a else 1f; scaleX = v; scaleY = v; transformOrigin = TransformOrigin(.5f, 1f); alpha = if (done) 1f else .55f },
                        colorFilter = if (done) null else ColorFilter.tint(Ink.night))
                }
                if (n == 5) Art(R.drawable.c_pim_cheer, 110.dp, Modifier.align(Alignment.BottomEnd).bob(8.dp, 500, 4f))
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).widthIn(max = 520.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Panel(null) {
                    if (n < 5) {
                        val cost = PlayerState.TASK_COSTS[n]
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Art(artId("o_${ch + 1}_${n + 1}"), 64.dp)
                            Column(Modifier.weight(1f)) { Title(c.tasks[n], 18.sp, Ink.text); Body(if (s.starsFree >= cost) "You have enough stars." else "Win ${cost - s.starsFree} more stars to do this.", size = 13.sp, align = START) }
                            Chunky("$cost", icon = R.drawable.i_star, enabled = s.starsFree >= cost) { vm.restoreTask(ch) }
                        }
                    } else Body(c.done)
                }
                if (last > 0) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (k in 0..last) Chunky("${k + 1}", tone = if (k == ch) Tone.HONEY else Tone.PLUM, size = 16.sp, modifier = Modifier.semantics { contentDescription = "Chapter ${k + 1}" }) { ch = k } }
            }
        }
    }
}

// ---------- Shop, awards, settings ----------

@Composable private fun Page(vm: GameViewModel, title: String, coins: Boolean, content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize()) {
    Backdrop((vm.state.unlocked - 1) / 100, .35f)
    Column(Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(title, if (coins) vm.state.coins else null) { vm.back() }
        Column(Modifier.weight(1f).widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp), content = content)
    }
}

@Composable fun ShopScreen(vm: GameViewModel) {
    var buyBooster by remember { mutableStateOf<Booster?>(null) }
    Page(vm, "Mags's Stall", true) {
        Row(verticalAlignment = Alignment.CenterVertically) { Art(R.drawable.c_mags, 96.dp, Modifier.bob(4.dp)); Body("Everything here is optional. Every level can be won without it.", Modifier.weight(1f), color = Color.White, align = START) }
        Panel("Boosters", tone = Tone.GREEN) {
            Body("Get one with glowdrops, or free by watching a short ad.", size = 14.sp)
            for (b in Booster.entries) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Art(b.art(), 50.dp); Column(Modifier.weight(1f)) { Title(b.title, 16.sp, Ink.text); Body(b.effect + " You have ${vm.state.count(b)}.", size = 12.sp, align = START) }
                Column(Modifier.width(IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AdButton(vm, AdReward.Item(b), "Free", Modifier.fillMaxWidth(), 15.sp)
                    Chunky("${b.cost}", icon = R.drawable.i_coin, size = 16.sp, enabled = vm.state.coins >= b.cost, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Buy one ${b.title} for ${b.cost} glowdrops" }) { buyBooster = b }
                }
            }
        }
        Panel("Free glowdrops", tone = Tone.CORAL) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Art(R.drawable.i_coin, 50.dp); Body("$AD_GLOWDROPS glowdrops for watching a short ad, as often as you like.", Modifier.weight(1f), 14.sp, align = START)
                AdButton(vm, AdReward.Glowdrops, "Free", size = 15.sp)
            }
        }
    }
    buyBooster?.let { b -> Popup({ buyBooster = null }) { Panel("Buy booster?") {
        Art(b.art(), 84.dp); Body("1 ${b.title} for ${b.cost} glowdrops. You have ${vm.state.coins}.")
        Chunky("Buy 1 for ${b.cost}", Modifier.fillMaxWidth(), icon = R.drawable.i_coin, enabled = vm.state.coins >= b.cost) { buyBooster = null; vm.buyBooster(b) }
        Chunky("Cancel", Modifier.fillMaxWidth(), Tone.PLUM) { buyBooster = null } } } }
}

@Composable fun AwardsScreen(vm: GameViewModel) = Page(vm, "Awards", true) {
    val s = vm.state
    Panel("Daily gift", tone = Tone.GREEN) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Art(R.drawable.i_gift, 62.dp, if (vm.giftReady) Modifier.bob(4.dp, 500, 4f) else Modifier)
            Body("${GameViewModel.GIFT} glowdrops, once a day. No streaks, so missing a day costs nothing.", Modifier.weight(1f), 14.sp, align = START)
            Chunky(if (vm.giftReady) "Open" else "Opened", enabled = vm.giftReady, size = 16.sp) { vm.claimGift() }
        }
    }
    Panel("Achievements", tone = Tone.HONEY) {
        for (a in ACHIEVEMENTS) {
            val v = a.progress(s).coerceAtMost(a.target); val got = a.id in s.claimed
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Art(R.drawable.i_trophy, 42.dp)
                Column(Modifier.weight(1f)) {
                    Title(a.title, 16.sp, Ink.text); Body("${a.text} ($v/${a.target})", size = 13.sp, align = START)
                    Box(Modifier.fillMaxWidth().padding(top = 3.dp).height(8.dp).clip(CircleShape).background(Color(0xFFDCC9A2))) { Box(Modifier.fillMaxWidth(v / a.target.toFloat()).fillMaxHeight().clip(CircleShape).background(Color(0xFF2FA84F))) }
                }
                if (got) Body("Claimed", size = 13.sp) else Chunky("${a.reward}", icon = R.drawable.i_coin, size = 15.sp, enabled = v >= a.target, modifier = Modifier.semantics { contentDescription = "Claim ${a.reward} glowdrops for ${a.title}" }) { vm.claim(a) }
            }
        }
    }
}

@Composable private fun Toggle(label: String, note: String?, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Switch) { set(!on) }.semantics(true) { toggleableState = if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }, verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Body(label, align = START); if (note != null) Body(note, size = 13.sp, color = Color(0xFF6A5890), align = START) }
    Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF23933F)))
}
@Composable fun SoundSwitches(vm: GameViewModel) = Column {
    val t = vm.state.settings
    Toggle("Music", null, t.music) { v -> vm.settings { it.copy(music = v) } }
    Toggle("Sound effects", null, t.sound) { v -> vm.settings { it.copy(sound = v) } }
    Toggle("Vibration", null, t.vibration) { v -> vm.settings { it.copy(vibration = v) } }
}

@Composable fun SettingsScreen(vm: GameViewModel) {
    var confirm by remember { mutableStateOf(false) }
    Page(vm, "Settings", false) {
        val t = vm.state.settings
        Panel("Sound and touch") { SoundSwitches(vm) }
        Panel("Accessibility", tone = Tone.GREEN) {
            Toggle("Reduced motion", "Fewer particles, no shaking, simple fades", t.reducedMotion) { v -> vm.settings { it.copy(reducedMotion = v) } }
            Toggle("Bolder board", "Darker tiles and white rings around pieces", t.boldBoard) { v -> vm.settings { it.copy(boldBoard = v) } }
            Toggle("Move hints", "Shows a move after a few quiet seconds", t.hints) { v -> vm.settings { it.copy(hints = v) } }
            Body("Every piece has its own shape, and the board works with TalkBack: choose a piece, then its neighbour. Text follows your system size.", size = 13.sp, color = Color(0xFF6A5890))
        }
        Panel("About", tone = Tone.HONEY) {
            Chunky("How to play", Modifier.fillMaxWidth(), Tone.GREEN) { vm.open(Screen.Tour) }
            if (vm.ads.choicesRequired) Chunky("Ad privacy choices", Modifier.fillMaxWidth(), Tone.PLUM) { vm.ads.showChoices() }
            Chunky("Privacy", Modifier.fillMaxWidth(), Tone.PLUM) { vm.open(Screen.Privacy) }
            Chunky("Erase all progress", Modifier.fillMaxWidth(), Tone.CORAL) { confirm = true }
        }
    }
    if (confirm) Popup({ confirm = false }) { Panel("Erase everything?", tone = Tone.CORAL) {
        Body("This deletes every star, glowdrop and restoration on this device. It cannot be undone.")
        Chunky("Keep my progress", Modifier.fillMaxWidth()) { confirm = false }
        Chunky("Erase", Modifier.fillMaxWidth(), Tone.CORAL) { confirm = false; vm.resetProgress() } } }
}

@Composable fun PrivacyScreen(vm: GameViewModel) = Page(vm, "Privacy", false) {
    Panel("The short version") {
        Body("Tumblelume has no accounts. Your levels, stars and glowdrops are never sent to the advertiser.", align = START)
        Body("Ads come from Google AdMob, and play only when you ask for one. To fetch them, Google collects some information from this device whenever the game is open, such as its internet address, rough location worked out from that, and how ads are used. For players aged 16 and over this can include the advertising ID, and ads may be personalised. Google explains this at policies.google.com/technologies/partner-sites. You can reset or delete the advertising ID in Android's settings.", align = START)
        Body("For parents: players under 16 only get ads treated by Google as child-directed. Those are never personalised and do not use the advertising ID. The game asks for a birth month and year to work this out, keeps only whether the player is under 16, and sends nothing else about the player.", align = START)
        Body("Your progress is saved on this device. If Android's own backup is switched on, Android may copy that save to your Google account so it survives a new phone.", align = START)
        Body("The full privacy policy is at unbooxers.com/tumblelume-privacy-policy", align = START)
    }
}
