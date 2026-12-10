package com.unbooxers.tumblelume.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class Booster(val title: String, val effect: String, val cost: Int) {
    MOVES("Bonus Moves", "Start the level with 3 extra moves. Extra moves never count toward stars.", 60),
    SHUFFLE("Breeze Shuffle", "Mixes up every loose piece on the board. Does not use a move.", 40),
    MALLET("Lume Mallet", "Tap any one piece or blocker to hit it once. Does not use a move.", 50),
    BURST("Colour Burst", "Tap a piece to clear every piece of that kind. Does not use a move.", 80),
}

data class Settings(
    val music: Boolean = true, val sound: Boolean = true, val vibration: Boolean = true,
    val reducedMotion: Boolean = false, val boldBoard: Boolean = false, val hints: Boolean = true,
)

/** Everything that is saved. Immutable, so a reward and the end of a level always reach disk together. */
data class PlayerState(
    val stars: Map<Int, Int> = emptyMap(),
    val coins: Int = 150,
    val boosters: Map<Booster, Int> = Booster.entries.associateWith { 2 },
    /** How many restoration tasks are finished in each chapter. */
    val restored: List<Int> = List(7) { 0 },
    val settings: Settings = Settings(),
    val seen: Set<String> = emptySet(),
    val claimed: Set<String> = emptySet(),
    val giftDay: Long = 0,
    val specialsMade: Int = 0,
    val bestCombo: Int = 0,
    val attempts: Int = 0,
    /** An unfinished attempt, encoded by GameSession.encode(). */
    val session: String? = null,
    /** Whether to show only children's ads. Null until the age question is answered. The birth date itself is never kept. */
    val child: Boolean? = null,
) {
    val unlocked: Int get() = ((stars.keys.maxOrNull() ?: 0) + 1).coerceAtMost(LEVEL_COUNT)
    val starsEarned: Int get() = stars.values.sum()
    val starsFree: Int get() = starsEarned - restored.sumOf { n -> TASK_COSTS.take(n).sum() }
    fun count(b: Booster) = boosters[b] ?: 0

    companion object {
        const val LEVEL_COUNT = 700
        /** One chapter of one-star wins (100 stars) always covers its five tasks (80 stars). */
        val TASK_COSTS = listOf(8, 12, 16, 20, 24)
    }
}

/**
 * Under 16 counts as a child: it covers the US rule (13) and the highest age of consent in Europe (16).
 * The day is not asked, so someone whose birthday falls this month counts as not having had it yet.
 */
fun isChild(birthYear: Int, birthMonth: Int, year: Int, month: Int) = (year - birthYear) * 12 + (month - birthMonth) <= 16 * 12

/** Swap this implementation for a cloud-backed one to add cross-device saves. */
interface ProgressRepository {
    fun load(): PlayerState
    fun save(state: PlayerState)
}

class LocalProgressRepository(context: Context) : ProgressRepository {
    private val prefs = context.getSharedPreferences("progress", Context.MODE_PRIVATE)
    override fun load() = prefs.getString("state", null)?.let { runCatching { PlayerCodec.decode(it) }.getOrNull() } ?: PlayerState()
    // One value, one write: the save can never be half-updated. apply() is flushed before the app stops.
    override fun save(state: PlayerState) = prefs.edit().putString("state", PlayerCodec.encode(state)).apply()
}

object PlayerCodec {
    fun encode(s: PlayerState): String = JSONObject().apply {
        put("v", 1)
        put("stars", JSONObject(s.stars.mapKeys { it.key.toString() }))
        put("coins", s.coins)
        put("boosters", JSONObject(s.boosters.mapKeys { it.key.name }))
        put("restored", JSONArray(s.restored))
        put("seen", JSONArray(s.seen.toList())); put("claimed", JSONArray(s.claimed.toList()))
        put("giftDay", s.giftDay); put("specials", s.specialsMade); put("combo", s.bestCombo); put("attempts", s.attempts)
        s.session?.let { put("session", it) }
        s.child?.let { put("child", it) }
        put("settings", JSONObject().apply {
            put("music", s.settings.music); put("sound", s.settings.sound); put("vibration", s.settings.vibration)
            put("reducedMotion", s.settings.reducedMotion); put("boldBoard", s.settings.boldBoard); put("hints", s.settings.hints)
        })
    }.toString()

    fun decode(text: String): PlayerState {
        val o = JSONObject(text); val d = PlayerState()
        fun strings(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
        val t = o.optJSONObject("settings") ?: JSONObject()
        return PlayerState(
            stars = o.getJSONObject("stars").let { m -> m.keys().asSequence().associate { it.toInt() to m.getInt(it) } },
            coins = o.getInt("coins"),
            boosters = o.getJSONObject("boosters").let { m -> Booster.entries.associateWith { m.optInt(it.name, 0) } },
            restored = o.getJSONArray("restored").let { a -> List(7) { a.optInt(it, 0) } },
            settings = Settings(t.optBoolean("music", true), t.optBoolean("sound", true), t.optBoolean("vibration", true),
                t.optBoolean("reducedMotion", false), t.optBoolean("boldBoard", false), t.optBoolean("hints", true)),
            seen = strings("seen"), claimed = strings("claimed"), giftDay = o.optLong("giftDay", d.giftDay),
            specialsMade = o.optInt("specials"), bestCombo = o.optInt("combo"), attempts = o.optInt("attempts"),
            session = if (o.has("session")) o.getString("session") else null,
            child = if (o.has("child")) o.getBoolean("child") else null,
        )
    }
}

class Achievement(val id: String, val title: String, val text: String, val target: Int, val reward: Int, val progress: (PlayerState) -> Int)

val ACHIEVEMENTS = listOf(
    Achievement("win1", "First Light", "Complete 1 level", 1, 25) { it.stars.size },
    Achievement("win25", "Path Finder", "Complete 25 levels", 25, 50) { it.stars.size },
    Achievement("win100", "Chapter One", "Complete 100 levels", 100, 100) { it.stars.size },
    Achievement("win350", "Halfway Home", "Complete 350 levels", 350, 200) { it.stars.size },
    Achievement("win700", "Keeper of the Valley", "Complete all 700 levels", 700, 500) { it.stars.size },
    Achievement("star50", "Star Gatherer", "Earn 50 stars", 50, 50) { it.starsEarned },
    Achievement("star500", "Constellation", "Earn 500 stars", 500, 150) { it.starsEarned },
    Achievement("make20", "Spark Maker", "Create 20 special pieces", 20, 30) { it.specialsMade },
    Achievement("make500", "Bright Mind", "Create 500 special pieces", 500, 150) { it.specialsMade },
    Achievement("combo5", "Chain Reaction", "Set off a 5-step cascade", 5, 40) { it.bestCombo },
    Achievement("fix5", "Good Neighbour", "Finish 5 restorations", 5, 50) { it.restored.sum() },
    Achievement("fix35", "Valley Restored", "Finish all 35 restorations", 35, 300) { it.restored.sum() },
)
