package com.mamatiquest.app.services

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.facebook.ads.Ad
import com.facebook.ads.AdError
import com.facebook.ads.AdSettings
import com.facebook.ads.AudienceNetworkAds
import com.facebook.ads.InterstitialAd
import com.facebook.ads.InterstitialAdListener
import com.facebook.ads.NativeAdListener
import com.facebook.ads.NativeBannerAd
import com.facebook.ads.RewardedVideoAd
import com.facebook.ads.RewardedVideoAdListener
import com.mamatiquest.app.BuildConfig
import com.mamatiquest.app.models.GameMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Meta Audience Network, kept deliberately out of the way of play: an opt-in
 * rewarded video (extra hint), native banner ads drawn as the app's own cards on
 * menu screens (see NativeAdCard), and one interstitial after every 10th solo
 * game of each mode — shown only once the player leaves the result screen, never mid-game.
 * The Play listing targets ages 13+ (Meta doesn't serve child-directed apps), so
 * the Families-policy restrictions the AdMob build carried no longer apply.
 * Debug builds turn on Meta's test mode so test taps never hit real inventory.
 * iOS still uses AdMob: `Services/Ads/AdsManager.swift`.
 */
object AdsManager {
    private const val TAG = "AdsManager"
    // Placements in Monetization Manager > WordQuest > Android app > "Ad Space for android".
    private const val INTERSTITIAL_ID = "1012769471850062_1012769605183382"
    private const val NATIVE_BANNER_ID = "1012769471850062_1012769598516716"
    private const val REWARDED_ID = "1012769471850062_1012769608516715"

    private val initStarted = AtomicBoolean(false)
    private val _isReady = MutableStateFlow(false)
    /** True once the SDK is initialized and requests can go out. */
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _rewardedAvailable = MutableStateFlow(false)
    val rewardedAvailable: StateFlow<Boolean> = _rewardedAvailable.asStateFlow()

    private var rewardedAd: RewardedVideoAd? = null
    private var rewardedLoading = false

    /** Solo games of one mode between interstitials (word search and trivia count separately). */
    private const val GAMES_PER_INTERSTITIAL = 10
    private const val PREFS = "ads"
    private var interstitialAd: InterstitialAd? = null
    private var interstitialLoading = false

    /** Wait after a failed load (offline, no fill) before asking again; Meta asks for 30s+. */
    private const val RETRY_DELAY_MS = 60_000L
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Called while an interstitial or rewarded ad is on screen; cleared once it closes. */
    private var onInterstitialClosed: (() -> Unit)? = null
    private var onRewardedEarned: (() -> Unit)? = null
    private var onRewardedClosed: (() -> Unit)? = null

    fun start(activity: Activity) {
        if (!initStarted.compareAndSet(false, true)) return
        val appContext = activity.applicationContext
        if (BuildConfig.DEBUG) AdSettings.setTestMode(true)
        AudienceNetworkAds.buildInitSettings(appContext)
            .withInitListener { result ->
                if (!result.isSuccess) {
                    Log.w(TAG, "Audience Network init failed: ${result.message}")
                    return@withInitListener
                }
                _isReady.value = true
                loadRewarded(appContext)
                loadInterstitial(appContext)
            }
            .initialize()
    }

    private fun loadRewarded(context: Context) {
        if (rewardedAd != null || rewardedLoading) return
        rewardedLoading = true
        val ad = RewardedVideoAd(context, REWARDED_ID)
        val listener = object : RewardedVideoAdListener {
            override fun onAdLoaded(loaded: Ad) {
                rewardedLoading = false
                rewardedAd = ad
                _rewardedAvailable.value = true
            }

            override fun onError(failed: Ad?, error: AdError) {
                Log.w(TAG, "Rewarded failed to load (${error.errorCode}): ${error.errorMessage}")
                rewardedLoading = false
                rewardedAd = null
                _rewardedAvailable.value = false
                ad.destroy()
                mainHandler.postDelayed({ loadRewarded(context) }, RETRY_DELAY_MS)
            }

            override fun onRewardedVideoCompleted() {
                onRewardedEarned?.invoke()
                onRewardedEarned = null
            }

            override fun onRewardedVideoClosed() {
                ad.destroy()
                onRewardedClosed?.invoke()
                onRewardedClosed = null
                onRewardedEarned = null
                loadRewarded(context)
            }

            override fun onAdClicked(clicked: Ad) {}
            override fun onLoggingImpression(shown: Ad) {}
        }
        ad.loadAd(ad.buildLoadAdConfig().withAdListener(listener).build())
    }

    private fun loadInterstitial(context: Context) {
        if (interstitialAd != null || interstitialLoading) return
        interstitialLoading = true
        val ad = InterstitialAd(context, INTERSTITIAL_ID)
        val listener = object : InterstitialAdListener {
            override fun onAdLoaded(loaded: Ad) {
                interstitialLoading = false
                interstitialAd = ad
            }

            override fun onError(failed: Ad?, error: AdError) {
                Log.w(TAG, "Interstitial failed (${error.errorCode}): ${error.errorMessage}")
                interstitialLoading = false
                if (interstitialAd === ad) interstitialAd = null
                ad.destroy()
                mainHandler.postDelayed({ loadInterstitial(context) }, RETRY_DELAY_MS)
            }

            override fun onInterstitialDismissed(dismissed: Ad) {
                ad.destroy()
                onInterstitialClosed?.invoke()
                onInterstitialClosed = null
                loadInterstitial(context)
            }

            override fun onInterstitialDisplayed(shown: Ad) {}
            override fun onAdClicked(clicked: Ad) {}
            override fun onLoggingImpression(shown: Ad) {}
        }
        ad.loadAd(ad.buildLoadAdConfig().withAdListener(listener).build())
    }

    /**
     * Call when the player leaves a finished solo game of [mode]. Every 10th game
     * of that mode shows an interstitial first; [then] (the navigation they tapped)
     * runs once it closes, or straight away otherwise. If no ad is loaded on the
     * 10th game, the count stays due so the next game tries again.
     */
    fun afterSoloGame(activity: Activity, mode: GameMode, then: () -> Unit) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = when (mode) {
            GameMode.TRIVIA -> "triviaGamesSinceInterstitial"
            GameMode.WORD_SEARCH -> "wordSearchGamesSinceInterstitial"
        }
        val played = prefs.getInt(key, 0) + 1
        val ad = interstitialAd?.takeIf { it.isAdLoaded && !it.isAdInvalidated }
        if (played < GAMES_PER_INTERSTITIAL || ad == null) {
            prefs.edit().putInt(key, played).apply()
            if (ad == null) discardStaleInterstitial(activity.applicationContext)
            then()
            return
        }
        prefs.edit().putInt(key, 0).apply()
        interstitialAd = null
        onInterstitialClosed = then
        if (!ad.show()) {
            onInterstitialClosed = null
            ad.destroy()
            then()
            loadInterstitial(activity.applicationContext)
        }
    }

    /** Meta ads expire after about an hour; drop an expired one so a fresh one loads. */
    private fun discardStaleInterstitial(context: Context) {
        if (!_isReady.value) return
        interstitialAd?.let {
            it.destroy()
            interstitialAd = null
        }
        loadInterstitial(context)
    }

    /**
     * Loads one native banner ad for a menu card; [onLoaded] isn't called if
     * nothing fills. The caller owns the ad and must destroy() it.
     */
    fun loadNativeBanner(context: Context, onLoaded: (NativeBannerAd) -> Unit) {
        val ad = NativeBannerAd(context, NATIVE_BANNER_ID)
        val listener = object : NativeAdListener {
            override fun onAdLoaded(loaded: Ad) {
                if (ad.isAdInvalidated) ad.destroy() else onLoaded(ad)
            }

            override fun onError(failed: Ad?, error: AdError) {
                Log.w(TAG, "Native banner failed (${error.errorCode}): ${error.errorMessage}")
                ad.destroy()
            }

            override fun onMediaDownloaded(downloaded: Ad) {}
            override fun onAdClicked(clicked: Ad) {}
            override fun onLoggingImpression(shown: Ad) {}
        }
        ad.loadAd(ad.buildLoadAdConfig().withAdListener(listener).build())
    }

    /**
     * Shows the rewarded ad if one is loaded. [onReward] runs only if the player
     * watched it through; [onFinished] runs once the ad is gone either way.
     */
    fun showRewarded(activity: Activity, onReward: () -> Unit, onFinished: () -> Unit = {}) {
        val ad = rewardedAd
        rewardedAd = null
        _rewardedAvailable.value = false
        if (ad == null || !ad.isAdLoaded || ad.isAdInvalidated) {
            ad?.destroy()
            loadRewarded(activity.applicationContext)
            onFinished()
            return
        }
        onRewardedEarned = onReward
        onRewardedClosed = onFinished
        if (!ad.show()) {
            onRewardedEarned = null
            onRewardedClosed = null
            ad.destroy()
            loadRewarded(activity.applicationContext)
            onFinished()
        }
    }
}
