package com.unbooxers.tumblelume

import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.unbooxers.tumblelume.ui.*
import kotlinx.coroutines.delay
import kotlin.math.hypot

class MainActivity : ComponentActivity() {
    private val vm: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(clear), SystemBarStyle.dark(clear))
        volumeControlStream = AudioManager.STREAM_MUSIC
        setContent { GameTheme { Root(vm) } }
    }
    // Paused rather than stopped, so an ad over the game is never mixed with its music.
    override fun onResume() { super.onResume(); vm.sound.onStart() }
    override fun onPause() { vm.sound.onStop(); super.onPause() }
}

@Composable private fun Root(vm: GameViewModel) {
    val calm = vm.state.settings.reducedMotion || systemAnimationsOff()
    CompositionLocalProvider(LocalSound provides vm.sound, LocalCalm provides calm) {
        // Entering or leaving a level closes a circle of night over the screen and opens it again;
        // every other change is a quick fade and zoom.
        var shown by remember { mutableStateOf(vm.screen) }
        val iris = remember { Animatable(1f) }
        val target = vm.screen
        LaunchedEffect(target) {
            if (target == shown) return@LaunchedEffect
            if ((shown is Screen.Game) != (target is Screen.Game) && !calm) {
                iris.animateTo(0f, tween(300, easing = FastOutLinearInEasing)); shown = target; delay(90)
                iris.animateTo(1f, tween(420, easing = LinearOutSlowInEasing))
            } else { iris.snapTo(1f); shown = target }
        }
        val activity = LocalActivity.current
        LaunchedEffect(vm.state.child) { vm.state.child?.let { if (activity != null) vm.ads.prepare(activity, it) } }
        BackHandler(vm.canGoBack && vm.screen !is Screen.Game) { vm.back() }
        Box(Modifier.fillMaxSize().background(Ink.night)) {
            AnimatedContent(shown, label = "screen", contentKey = { if (it is Screen.Game) "game" else it },
                transitionSpec = {
                    if (initialState is Screen.Game || targetState is Screen.Game) EnterTransition.None togetherWith ExitTransition.None
                    else if (calm) fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                    else (fadeIn(tween(260)) + scaleIn(tween(320), .92f) + slideInVertically(tween(320)) { it / 14 }) togetherWith (fadeOut(tween(160)) + scaleOut(tween(200), 1.05f))
                }) { s ->
                when (s) {
                    Screen.Loading -> LoadingScreen()
                    Screen.Age -> AgeScreen { y, m -> vm.setBirth(y, m) }
                    Screen.Welcome -> TourScreen("Let's go") { vm.finishWelcome(); vm.brief(1) }
                    Screen.Tour -> TourScreen("Done") { vm.back() }
                    Screen.Home -> HomeScreen(vm)
                    Screen.Map -> MapScreen(vm)
                    Screen.Shop -> ShopScreen(vm)
                    Screen.Settings -> SettingsScreen(vm)
                    Screen.Privacy -> PrivacyScreen(vm)
                    Screen.Awards -> AwardsScreen(vm)
                    is Screen.Restore -> RestoreScreen(vm, s.chapter)
                    is Screen.Game -> GameScreen(vm, s)
                }
            }
            if (iris.value < 1f) Canvas(Modifier.fillMaxSize()) {
                val r = hypot(size.width, size.height) / 2 * iris.value
                val hole = Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addOval(Rect(center, r)) }
                drawPath(hole, Ink.night)
                drawCircle(Ink.honey, r, style = Stroke(10.dp.toPx() * iris.value))
            }
            vm.story?.let { StoryPopup(vm, it) }
            vm.briefing?.let { BriefingPopup(vm, it) }
            if (vm.ads.loading) LoadingAd { vm.cancelAd() }
            vm.toast?.let { (title, text) -> Popup({ vm.toast = null }) { Panel(title) { Body(text); Chunky("OK", Modifier.fillMaxWidth()) { vm.toast = null } } } }
        }
    }
}
