package com.unbooxers.tumblelume

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.unbooxers.tumblelume.audio.Sound
import com.unbooxers.tumblelume.data.*
import com.unbooxers.tumblelume.engine.*
import com.unbooxers.tumblelume.level.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

sealed interface Screen {
    data object Loading : Screen
    data object Age : Screen
    data object Welcome : Screen
    data object Tour : Screen
    data object Home : Screen
    data object Map : Screen
    data object Shop : Screen
    data object Settings : Screen
    data object Privacy : Screen
    data object Awards : Screen
    data class Restore(val chapter: Int) : Screen
    /** [key] changes on every attempt, so a retry gets a fresh board view without a loading step. */
    data class Game(val level: Int, val key: Int) : Screen
}

class WinResult(val stars: Int, val oldStars: Int, val coins: Int, val breakdown: List<Pair<String, Int>>)

class GameViewModel(app: Application) : AndroidViewModel(app) {
    private val repo: ProgressRepository = LocalProgressRepository(app)
    val levels = LevelRepository(app)
    val sound = Sound(app)
    val ads = AdMobAds(app)
    private var adJob: Job? = null

    var state by mutableStateOf(repo.load()); private set
    private val stack = mutableStateListOf<Screen>(Screen.Loading)
    val screen: Screen get() = stack.last()

    var session: GameSession? = null; private set
    var win by mutableStateOf<WinResult?>(null); private set
    var briefing by mutableStateOf<Int?>(null); private set
    var story by mutableStateOf<Int?>(null); private set
    /** A one-button message: heading, then text. */
    var toast by mutableStateOf<Pair<String, String>?>(null)
    var adBusy by mutableStateOf(false); private set
    /** Goes up each time an ended attempt is continued, so the game screen can carry on. */
    var continues by mutableIntStateOf(0); private set

    init {
        applySettings()
        viewModelScope.launch {
            // Show the game as soon as the current chapter is ready; the rest load behind it.
            withContext(Dispatchers.IO) { levels.chapter((state.unlocked - 1) / 100) }
            stack.clear(); stack.add(if (state.child == null) Screen.Age else first())
            withContext(Dispatchers.IO) { for (ch in 0..6) levels.chapter(ch) }
        }
        sound.music(false)
    }

    private fun update(f: (PlayerState) -> PlayerState) { state = f(state); repo.save(state) }
    private fun applySettings() { sound.soundOn = state.settings.sound; sound.musicOn = state.settings.music }
    fun settings(f: (Settings) -> Settings) { update { it.copy(settings = f(it.settings)) }; applySettings() }
    fun markSeen(key: String) = update { it.copy(seen = it.seen + key) }

    // ---------- Navigation ----------

    fun open(s: Screen) { if (screen != s) stack.add(s); sound.play("whoosh", .6f) }
    fun home() { leaveLevel(); stack.clear(); stack.add(Screen.Home) }
    private fun first() = if ("welcome" in state.seen) Screen.Home else Screen.Welcome
    fun setBirth(year: Int, month: Int) {
        if (state.child != null) return // answered once, so a child cannot simply try another date
        val now = Calendar.getInstance()
        update { it.copy(child = isChild(year, month, now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1)) }
        stack.clear(); stack.add(first())
    }
    fun finishWelcome() { markSeen("welcome"); stack.clear(); stack.add(Screen.Home) }
    val canGoBack get() = stack.size > 1
    fun back() { if (stack.size > 1) { if (screen is Screen.Game) leaveLevel(); stack.removeAt(stack.lastIndex) } }
    fun toMap() { leaveLevel(); stack.clear(); stack.add(Screen.Home); stack.add(Screen.Map) }

    fun brief(id: Int) {
        if (id > state.unlocked) return
        val ch = (id - 1) / 100
        if ((id - 1) % 100 == 0 && "story$ch" !in state.seen) story = ch else briefing = id
    }
    fun closeStory() { story?.let { markSeen("story$it"); story = null; briefing = it * 100 + 1 } }
    fun closeBriefing() { briefing = null }

    // ---------- Playing ----------

    val hasSavedAttempt get() = state.session != null
    val savedLevel get() = state.session?.substringBefore(',')?.toIntOrNull()

    fun resume() {
        val text = state.session ?: return
        val restored = savedLevel?.takeIf { it in 1..state.unlocked }?.let { GameSession.decode(levels.get(it), text) }
        if (restored == null) { update { it.copy(session = null) }; return }
        session = restored
        show(restored.level.id)
    }

    fun start(id: Int, bonusMoves: Boolean) {
        val level = levels.get(id)
        if (bonusMoves && !spendBooster(Booster.MOVES)) return
        update { it.copy(attempts = it.attempts + 1) }
        val s = GameSession.start(level, level.seed + state.attempts * 7919L)
        if (bonusMoves) s.addMoves(3)
        if ("lesson$id" !in state.seen) LESSONS[id]?.gift?.let { s.gift(it); if (id == 12) s.gift(Special.BURST) }
        session = s; briefing = null
        saveAttempt()
        show(id)
    }

    private fun show(id: Int) {
        win = null; briefing = null
        if (screen is Screen.Game) stack.removeAt(stack.lastIndex)
        if (stack.isEmpty()) stack.add(Screen.Home)
        stack.add(Screen.Game(id, state.attempts))
        sound.music(true)
    }

    private fun saveAttempt() = update { it.copy(session = session?.encode()) }
    private fun leaveLevel() {
        sound.music(false)
        if (session != null) { session = null; win = null; update { it.copy(session = null) } }
    }

    /** Runs one engine action and saves the outcome, including any reward, before a single frame is animated. */
    fun act(action: (GameSession) -> List<Step>): List<Step> {
        val s = session ?: return emptyList()
        if (s.status != Status.PLAYING) return emptyList()
        val steps = action(s)
        val clears = steps.filterIsInstance<Step.Clear>()
        val stats = state.copy(
            specialsMade = state.specialsMade + clears.sumOf { it.created.size },
            bestCombo = maxOf(state.bestCombo, clears.maxOfOrNull { it.combo } ?: 0))
        if (s.status == Status.WON) reward(s, stats) else { state = stats; saveAttempt() }
        return steps
    }

    private fun reward(s: GameSession, stats: PlayerState) {
        val id = s.level.id; val stars = s.stars(); val old = state.stars[id] ?: 0
        val lines = rewardLines(s.level, stars, old)
        val coins = lines.sumOf { it.second }
        win = WinResult(stars, old, coins, lines)
        state = stats.copy(stars = stats.stars + (id to maxOf(stars, old)), coins = stats.coins + coins, session = null)
        repo.save(state)
    }

    fun rewardLines(level: LevelDef, stars: Int, old: Int): List<Pair<String, Int>> = buildList {
        if (old == 0) {
            add("Level complete" to 20)
            if (level.difficulty == Difficulty.HARD) add("Hard level" to 10)
            if (level.difficulty == Difficulty.EXPERT) add("Expert level" to 20)
        } else add("Replay" to 5)
        if (stars > old) add("${stars - old} new star${if (stars - old > 1) "s" else ""}" to (stars - old) * 10)
    }

    /** Takes one from inventory, or buys one with glowdrops. */
    private fun spendBooster(b: Booster): Boolean {
        if (state.count(b) > 0) { update { it.copy(boosters = it.boosters + (b to it.count(b) - 1)) }; return true }
        if (state.coins >= b.cost) { update { it.copy(coins = it.coins - b.cost) }; return true }
        return false
    }
    fun canUse(b: Booster) = state.count(b) > 0 || state.coins >= b.cost

    /** Returns null when the target is not usable; nothing is spent in that case. */
    fun useBooster(b: Booster, cell: Int): List<Step>? {
        val s = session ?: return null
        if (s.status != Status.PLAYING) return null
        if (b == Booster.MALLET && !s.canMallet(cell)) return null
        if (b == Booster.BURST && !s.canColorBurst(cell)) return null
        if (!spendBooster(b)) return null
        return act { when (b) { Booster.MALLET -> it.mallet(cell); Booster.BURST -> it.colorBurst(cell); Booster.SHUFFLE -> it.shuffleBooster(); Booster.MOVES -> { it.addMoves(3); emptyList() } } }
    }

    fun continueAttempt(): Boolean {
        val s = session ?: return false
        if (s.status != Status.LOST || s.continued || state.coins < CONTINUE_COST) return false
        s.addMoves(CONTINUE_MOVES, true)
        state = state.copy(coins = state.coins - CONTINUE_COST); saveAttempt(); continues++
        return true
    }

    /** Shows an ad the player asked for. The reward is saved as soon as it is earned, while the ad is still up. */
    fun watchAd(reward: AdReward) {
        if (adBusy) return
        val attempt = session
        if (reward == AdReward.Moves && attempt?.status != Status.LOST) return
        adBusy = true
        adJob = viewModelScope.launch {
            val outcome = try {
                ads.show {
                    if (reward != AdReward.Moves) update { it.grant(reward) }
                    else if (attempt != null && session === attempt && attempt.status == Status.LOST) { attempt.addMoves(AD_MOVES); saveAttempt() }
                }
            } finally { adBusy = false }
            when (outcome) {
                AdOutcome.WATCHED -> { if (reward == AdReward.Moves) continues++ else toast = "Thank you" to "You got ${reward.label}."; sound.play("coin") }
                AdOutcome.UNAVAILABLE -> toast = "No ad right now" to "There is no ad to show at the moment. Check your connection, or try again in a little while."
                AdOutcome.CLOSED_EARLY -> Unit
            }
        }
    }
    /** Gives up waiting for an ad. Does nothing once one is on screen. */
    fun cancelAd() { if (ads.loading) adJob?.cancel() }

    fun restart() { session?.let { start(it.level.id, false) } }

    fun next() {
        val id = session?.level?.id ?: return
        if (id >= PlayerState.LEVEL_COUNT) toMap() else { toMap(); brief(id + 1) }
    }

    // ---------- Progression ----------

    fun restoreTask(ch: Int) {
        val n = state.restored[ch]
        if (n >= 5 || state.starsFree < PlayerState.TASK_COSTS[n]) return
        update { it.copy(restored = it.restored.mapIndexed { i, v -> if (i == ch) v + 1 else v }) }
        sound.play("win", .7f)
    }

    fun claim(a: Achievement) {
        if (a.id in state.claimed || a.progress(state) < a.target) return
        update { it.copy(claimed = it.claimed + a.id, coins = it.coins + a.reward) }; sound.play("coin")
    }

    private fun today(): Long = Calendar.getInstance().let { it.get(Calendar.YEAR) * 1000L + it.get(Calendar.DAY_OF_YEAR) }
    val giftReady get() = today() > state.giftDay
    fun claimGift() { if (giftReady) { update { it.copy(giftDay = today(), coins = it.coins + GIFT) }; sound.play("coin") } }

    fun buyBooster(b: Booster) {
        if (state.coins < b.cost) return
        update { it.copy(coins = it.coins - b.cost, boosters = it.boosters + (b to it.count(b) + 1)) }; sound.play("coin")
    }

    fun resetProgress() { leaveLevel(); state = PlayerState(settings = state.settings, child = state.child); repo.save(state); stack.clear(); stack.add(Screen.Welcome) }

    override fun onCleared() { sound.release() }

    companion object { const val CONTINUE_COST = 90; const val CONTINUE_MOVES = 5; const val GIFT = 25 }
}
