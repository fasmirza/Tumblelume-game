package com.unbooxers.tumblelume.data

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.ads.*
import com.google.android.gms.ads.rewarded.*
import com.google.android.ump.*
import com.unbooxers.tumblelume.BuildConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/** Google AdMob rewarded ads. Everything here runs on the main thread. Nothing is asked of Google until the player's age group is known. */
class AdMobAds(private val context: Context) : AdProvider {
    /** True while the player waits for an ad to arrive. */
    var loading by mutableStateOf(false); private set
    private val main = MainScope()
    private val consent = UserMessagingPlatform.getConsentInformation(context)
    private val setup = Mutex()
    private var started = false
    /** Null until the player has answered the age question. */
    private var child: Boolean? = null
    private var activity = WeakReference<Activity>(null)
    private var ready: RewardedAd? = null
    private var readyAt = 0L
    private var request: CompletableDeferred<Unit>? = null

    /** Call with each new activity once the age group is known: asks for consent where the law needs it, then fetches one ad ahead of time. */
    suspend fun prepare(a: Activity, isChild: Boolean) { activity = WeakReference(a); child = isChild; if (start()) fetch() }

    /** Whether the law where the player lives requires a way to change their ad choices. */
    val choicesRequired get() = consent.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    fun showChoices() { activity.get()?.let { a -> UserMessagingPlatform.showPrivacyOptionsForm(a) { } } }

    private suspend fun start(): Boolean = setup.withLock {
        if (started) return consent.canRequestAds()
        val a = activity.get() ?: return false
        val young = child ?: return false
        withTimeoutOrNull(TIMEOUT) {
            suspendCancellableCoroutine { c ->
                consent.requestConsentInfoUpdate(a, ConsentRequestParameters.Builder().setTagForUnderAgeOfConsent(young).build(), { if (c.isActive) c.resume(Unit) }, { if (c.isActive) c.resume(Unit) })
            }
        }
        // No timeout here: the player may be reading the form.
        suspendCancellableCoroutine { c -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(a) { if (c.isActive) c.resume(Unit) } }
        if (!consent.canRequestAds()) return false
        // Set before the first request. Everyone gets ads rated G; children's are also never personalised and carry no advertising ID.
        MobileAds.setRequestConfiguration(RequestConfiguration.Builder().setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_G)
            .setAgeRestrictedTreatment(if (young) AgeRestrictedTreatment.CHILD else AgeRestrictedTreatment.UNSPECIFIED).build())
        withContext(Dispatchers.IO) { MobileAds.initialize(context) { } }
        started = true
        true
    }

    /** Google stops paying for an ad after an hour, so an older one is thrown away. */
    private fun fresh() = ready?.takeIf { SystemClock.elapsedRealtime() - readyAt < 55 * 60_000 }

    private suspend fun fetch(): RewardedAd? {
        fresh()?.let { return it }
        val r = request?.takeIf { it.isActive } ?: CompletableDeferred<Unit>().also { d ->
            request = d
            RewardedAd.load(context, BuildConfig.ADMOB_REWARDED_ID, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) { ready = ad; readyAt = SystemClock.elapsedRealtime(); d.complete(Unit) }
                override fun onAdFailedToLoad(adError: LoadAdError) { d.complete(Unit) }
            })
        }
        withTimeoutOrNull(TIMEOUT) { r.await() }
        return fresh()
    }

    override suspend fun show(onEarned: () -> Unit): AdOutcome = withContext(Dispatchers.Main.immediate) {
        val ad = fresh() ?: try { loading = true; if (start()) fetch() else null } finally { loading = false }
        val a = activity.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
        if (ad == null || a == null) return@withContext AdOutcome.UNAVAILABLE
        ready = null
        val closed = CompletableDeferred<Boolean>()
        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() { closed.complete(true) }
            override fun onAdFailedToShowFullScreenContent(adError: AdError) { closed.complete(false) }
        }
        ad.show(a) { if (!earned) { earned = true; onEarned() } }
        val shown = closed.await()
        if (shown && !earned) delay(300) // some networks report the reward just after the ad closes
        main.launch { fetch() }
        when { earned -> AdOutcome.WATCHED; shown -> AdOutcome.CLOSED_EARLY; else -> AdOutcome.UNAVAILABLE }
    }

    private companion object { const val TIMEOUT = 10_000L }
}
