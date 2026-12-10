package com.unbooxers.tumblelume.data

/** What one watched ad pays. The player always picks it first, and an ad is never shown unasked. */
sealed interface AdReward {
    val label: String
    data class Item(val booster: Booster) : AdReward { override val label get() = "1 ${booster.title}" }
    data object Glowdrops : AdReward { override val label get() = "$AD_GLOWDROPS glowdrops" }
    /** Adds to the attempt in progress, so GameViewModel pays it rather than [grant]. */
    data object Moves : AdReward { override val label get() = "$AD_MOVES more moves" }
}
const val AD_GLOWDROPS = 50
const val AD_MOVES = 5

fun PlayerState.grant(r: AdReward) = when (r) {
    is AdReward.Item -> copy(boosters = boosters + (r.booster to count(r.booster) + 1))
    AdReward.Glowdrops -> copy(coins = coins + AD_GLOWDROPS)
    AdReward.Moves -> this
}

enum class AdOutcome { WATCHED, CLOSED_EARLY, UNAVAILABLE }

/** The only door to advertising. */
interface AdProvider {
    /** Calls [onEarned] once, on the main thread, as soon as the reward is due. Returns when the ad is off screen. */
    suspend fun show(onEarned: () -> Unit): AdOutcome
}
