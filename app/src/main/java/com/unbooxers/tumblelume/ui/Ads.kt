package com.unbooxers.tumblelume.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.unbooxers.tumblelume.GameViewModel
import com.unbooxers.tumblelume.R
import com.unbooxers.tumblelume.data.*
import kotlinx.coroutines.delay

/** The one button that starts an ad. It always names the reward and says it is an ad. */
@Composable fun AdButton(vm: GameViewModel, reward: AdReward, text: String, modifier: Modifier = Modifier, size: TextUnit = 17.sp, tone: Tone = Tone.HONEY) =
    Chunky(text, modifier.semantics { contentDescription = "Watch an ad for ${reward.label}" }, tone, R.drawable.i_ad, enabled = !vm.adBusy, size = size) { vm.watchAd(reward) }

@Composable fun LoadingAd(onCancel: () -> Unit) = Popup(onCancel, dismissable = false) { Panel("Finding an ad") {
    androidx.compose.material3.CircularProgressIndicator()
    Chunky("Cancel", Modifier.fillMaxWidth(), Tone.PLUM, onClick = onCancel)
} }

// ---------- Age question ----------

/** Neutral by design, as Google Play requires: no age is suggested, and nothing hints that an answer changes anything. */
@Composable fun AgeScreen(onDone: (year: Int, month: Int) -> Unit) = Box(Modifier.fillMaxSize()) {
    var month by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    val now = remember { java.util.Calendar.getInstance() }
    val m = month.toIntOrNull()?.takeIf { it in 1..12 }
    val y = year.toIntOrNull()?.takeIf { it in 1900..now.get(java.util.Calendar.YEAR) }
    val ok = m != null && y != null && (y < now.get(java.util.Calendar.YEAR) || m <= now.get(java.util.Calendar.MONTH) + 1)
    Backdrop(0); Fireflies()
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        Logo(46.sp)
        Panel("When were you born?", Modifier.widthIn(max = 480.dp)) {
            Body("Please enter the month and year.")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(month, { v -> if (v.length <= 2 && v.all(Char::isDigit)) month = v }, Modifier.weight(1f), label = { Text("Month (1-12)") }, isError = month.length == 2 && m == null,
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next))
                OutlinedTextField(year, { v -> if (v.length <= 4 && v.all(Char::isDigit)) year = v }, Modifier.weight(1f), label = { Text("Year") }, isError = year.length == 4 && y == null,
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done))
            }
            Body("Your birth date is not saved.", size = 13.sp, color = Color(0xFF6A5890))
            Chunky("Continue", Modifier.fillMaxWidth(), enabled = ok) { if (ok) onDone(y, m) }
        }
    }
}

// ---------- First-launch tutorial ----------

private const val PAGES = 5

/** Shown on first launch and again from Settings. */
@Composable fun TourScreen(doneLabel: String, onDone: () -> Unit) = Box(Modifier.fillMaxSize()) {
    var page by remember { mutableIntStateOf(0) }
    val calm = LocalCalm.current
    BackHandler(page > 0) { page-- }
    Backdrop(0); Fireflies()
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.padding(top = 20.dp).arrive()) { Logo(46.sp) }
        Art(if (page == 0) R.drawable.c_pim_cheer else R.drawable.c_pim_happy, if (page == 0) 220.dp else 130.dp, Modifier.bob(8.dp, 900, 2f))
        Column(Modifier.widthIn(max = 480.dp).arrive(250), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AnimatedContent(page, label = "tour", transitionSpec = {
                val d = if (targetState > initialState) 1 else -1
                if (calm) fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                else (slideInHorizontally(tween(320)) { it * d } + fadeIn()) togetherWith (slideOutHorizontally(tween(260)) { -it * d } + fadeOut())
            }) { p ->
                Panel(listOf("Hello, I'm Pim!", "Match three", "Boosters help", "Free with an ad", "Out of moves?")[p], tone = listOf(Tone.PLUM, Tone.GREEN, Tone.PLUM, Tone.HONEY, Tone.CORAL)[p]) {
                    when (p) {
                        0 -> {
                            Body("Every light in the valley has tumbled out of the sky. Match pieces, win stars, and help me put things right.")
                            Body("All 700 levels are free. No lives, no timers, and you can always try again.", size = 14.sp, color = Color(0xFF6A5890))
                        }
                        1 -> { MatchDemo(); Body("Swipe a piece onto its neighbour to line up three alike. Reach the goal at the top before your moves run out.") }
                        2 -> {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                for (b in Booster.entries) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Art(b.art(), 56.dp, Modifier.bob(3.dp, 900 + b.ordinal * 130)); Body(b.title, size = 12.sp) }
                            }
                            Body("Stuck? Tap a booster under the board. You start with two of each.")
                        }
                        3 -> {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Art(R.drawable.i_ad, 76.dp, Modifier.pulse(.08f)); Title("=", 30.sp, Ink.text)
                                for (a in listOf(R.drawable.i_mallet, R.drawable.i_burst, R.drawable.i_coin)) Art(a, 52.dp, Modifier.bob(3.dp, 1000))
                            }
                            Body("Want more? Look for this picture, in the shop or when you pick a booster. Watch one short ad to get any booster, or $AD_GLOWDROPS glowdrops.")
                            Body("Ads are always your choice. They never start by themselves.", size = 14.sp, color = Color(0xFF6A5890))
                        }
                        else -> { MovesDemo(); Body("If your moves run out before the level is done, tap the ad button to get $AD_MOVES more moves. You keep your board and carry on.") }
                    }
                }
            }
            Row(Modifier.clearAndSetSemantics { contentDescription = "Page ${page + 1} of $PAGES" }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 0 until PAGES) { val w by animateDpAsState(if (i == page) 26.dp else 10.dp, label = "dot"); Box(Modifier.size(w, 10.dp).clip(RoundedCornerShape(5.dp)).background(if (i == page) Ink.honey else Color(0xB3FFFFFF))) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (page < PAGES - 1) Chunky("Skip", tone = Tone.PLUM, size = 16.sp, onClick = onDone) else Chunky("Back", tone = Tone.PLUM, size = 16.sp) { page-- }
                Chunky(if (page < PAGES - 1) "Next" else doneLabel, Modifier.weight(1f).pulse(.02f)) { if (page < PAGES - 1) page++ else onDone() }
            }
        }
    }
}

/** Loops a swipe that brings a third berry into line. */
@Composable private fun MatchDemo() {
    val calm = LocalCalm.current
    val t = if (calm) .5f else rememberInfiniteTransition(label = "match").animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "t").value
    val k = FastOutSlowInEasing.transform(((t - .2f) / .22f).coerceIn(0f, 1f)); val gone = ((t - .55f) / .15f).coerceIn(0f, 1f)
    val back = ((t - .9f) / .1f).coerceIn(0f, 1f)
    val cell = 50.dp
    Box(Modifier.size(cell * 3, cell * 2).clip(RoundedCornerShape(14.dp)).background(Ink.deep).clearAndSetSemantics { }) {
        val art = listOf(R.drawable.p_berry, R.drawable.p_berry, R.drawable.p_drop, R.drawable.p_leaf, R.drawable.p_star, R.drawable.p_berry)
        art.forEachIndexed { i, a ->
            val berry = a == R.drawable.p_berry
            val row = when (i) { 2 -> k; 5 -> 1 - k; else -> (i / 3).toFloat() }
            Art(a, cell - 8.dp, Modifier.offset(cell * (i % 3) + 4.dp, cell * row + 4.dp).graphicsLayer {
                val s = if (berry) (1 - gone) * (1 + gone * .8f) else 1f; scaleX = s; scaleY = s; alpha = 1 - back
            })
        }
        if (!calm && t < .5f) Canvas(Modifier.fillMaxSize()) {
            val c = Offset(cell.toPx() * 2.5f, cell.toPx() * (1.5f - k)); drawCircle(Color.White.copy(alpha = .9f), 10.dp.toPx(), c); drawCircle(Ink.plum, 10.dp.toPx(), c, style = Stroke(3.dp.toPx()))
        }
    }
}

/** The move counter at zero, then the extra moves arriving. */
@Composable private fun MovesDemo() {
    val calm = LocalCalm.current
    var full by remember { mutableStateOf(calm) }
    if (!calm) LaunchedEffect(Unit) { while (true) { full = false; delay(1400); full = true; delay(1800) } }
    val s by animateFloatAsState(if (full) 1.12f else 1f, spring(.4f, 300f), label = "grow")
    val col by animateColorAsState(if (full) Ink.plum else Color(0xFFD83A52), label = "col")
    Row(Modifier.heightIn(min = 96.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Art(R.drawable.i_ad, 64.dp, Modifier.pulse(.08f))
        Title("=", 30.sp, Ink.text)
        Box(Modifier.size(76.dp).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape).background(Ink.honey).padding(5.dp).clip(CircleShape).background(col), contentAlignment = Alignment.Center) { Title(if (full) "+$AD_MOVES" else "0", 30.sp) }
    }
}
