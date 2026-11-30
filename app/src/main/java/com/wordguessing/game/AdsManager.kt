package com.wordguessing.game

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/**
 * Centralized Google Mobile Ads and UMP handling.
 *
 * Test ad unit IDs are intentionally used until the app's production AdMob
 * account and ad units are configured.
 */
object AdsManager {

    private const val PREFS_NAME = "word_guessing_ads"
    private const val KEY_COMPLETED_WORDS = "completed_words"
    private const val KEY_ADS_REMOVED = "ads_removed"
    private const val WORDS_PER_INTERSTITIAL = 7

    private const val TEST_BANNER_ID = "ca-app-pub-3940256099942544/6300978111"
    private const val TEST_INTERSTITIAL_ID = "ca-app-pub-3940256099942544/1033173712"

    @Volatile
    private var sdkReady = false
    private var interstitialAd: InterstitialAd? = null
    private var isLoadingInterstitial = false

    fun requestConsentAndInitialize(
        activity: Activity,
        onConsentFlowComplete: (() -> Unit)? = null
    ) {
        val consentInformation =
            UserMessagingPlatform.getConsentInformation(activity)

        val parameters = ConsentRequestParameters.Builder().build()

        consentInformation.requestConsentInfoUpdate(
            activity,
            parameters,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) {
                    initializeIfAllowed(activity, onConsentFlowComplete)
                }
            },
            {
                // A previously stored consent decision may still allow ads.
                initializeIfAllowed(activity, onConsentFlowComplete)
            }
        )
    }

    private fun initializeIfAllowed(
        context: Context,
        onReady: (() -> Unit)? = null
    ) {
        val consentInformation =
            UserMessagingPlatform.getConsentInformation(context)

        if (!consentInformation.canRequestAds()) {
            onReady?.invoke()
            return
        }

        if (sdkReady) {
            onReady?.invoke()
            return
        }

        MobileAds.initialize(context) {
            sdkReady = true
            loadInterstitial(context.applicationContext)
            onReady?.invoke()
        }
    }

    fun isPrivacyOptionsRequired(context: Context): Boolean {
        return UserMessagingPlatform.getConsentInformation(context)
            .privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }

    fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) {
            if (UserMessagingPlatform.getConsentInformation(activity).canRequestAds()) {
                initializeIfAllowed(activity)
            }
        }
    }

    fun areAdsRemoved(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ADS_REMOVED, false)
    }

    fun setAdsRemoved(context: Context, removed: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ADS_REMOVED, removed)
            .apply()
    }

    fun createBanner(activity: Activity, container: LinearLayout) {
        container.removeAllViews()

        if (areAdsRemoved(activity)) {
            container.visibility = View.GONE
            return
        }

        container.visibility = View.VISIBLE

        val consentInformation =
            UserMessagingPlatform.getConsentInformation(activity)

        if (!consentInformation.canRequestAds() || !sdkReady) {
            return
        }

        val density = activity.resources.displayMetrics.density
        val horizontalPaddingPx =
            (activity.resources.displayMetrics.widthPixels -
                container.paddingLeft -
                container.paddingRight).coerceAtLeast(1)
        val adWidth = (horizontalPaddingPx / density).toInt()

        val adView = AdView(activity).apply {
            adUnitId = TEST_BANNER_ID
            setAdSize(
                AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(
                    activity,
                    adWidth
                )
            )
        }

        container.addView(
            adView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        adView.loadAd(AdRequest.Builder().build())
    }

    fun recordCompletedWordAndShowIfDue(
        activity: Activity,
        onContinue: () -> Unit
    ) {
        if (areAdsRemoved(activity)) {
            onContinue()
            return
        }
        recordCompletedWord(activity)
        showIfDue(activity, onContinue)
    }

    fun recordCompletedWord(context: Context) {
        if (areAdsRemoved(context)) return

        val preferences =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val completedWords =
            preferences.getInt(KEY_COMPLETED_WORDS, 0) + 1

        preferences.edit()
            .putInt(KEY_COMPLETED_WORDS, completedWords)
            .apply()
    }

    fun recordOnlineCompletedWordOnce(
        context: Context,
        gameCode: String,
        roundNumber: Int
    ) {
        if (areAdsRemoved(context) || gameCode.isBlank() || roundNumber <= 0) return

        val preferences =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastRoundKey = "online_last_round_$gameCode"
        val lastCountedRound = preferences.getInt(lastRoundKey, 0)

        if (roundNumber <= lastCountedRound) return

        val completedWords =
            preferences.getInt(KEY_COMPLETED_WORDS, 0) + 1

        preferences.edit()
            .putInt(lastRoundKey, roundNumber)
            .putInt(KEY_COMPLETED_WORDS, completedWords)
            .apply()
    }

    fun showIfDue(
        activity: Activity,
        onContinue: () -> Unit
    ) {
        if (areAdsRemoved(activity)) {
            onContinue()
            return
        }

        val completedWords = activity
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_COMPLETED_WORDS, 0)

        if (completedWords < WORDS_PER_INTERSTITIAL) {
            onContinue()
            return
        }

        showInterstitialIfReady(activity, onContinue)
    }

    private fun showInterstitialIfReady(
        activity: Activity,
        onContinue: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            onContinue()
            return
        }

        val ad = interstitialAd
        if (ad == null) {
            loadInterstitial(activity.applicationContext)
            onContinue()
            return
        }

        interstitialAd = null
        var continued = false

        fun continueOnce() {
            if (!continued) {
                continued = true
                onContinue()
            }
        }

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                reduceCompletedWordCounter(activity)
                loadInterstitial(activity.applicationContext)
                continueOnce()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                loadInterstitial(activity.applicationContext)
                continueOnce()
            }
        }

        try {
            ad.show(activity)
        } catch (_: Exception) {
            loadInterstitial(activity.applicationContext)
            continueOnce()
        }
    }

    private fun reduceCompletedWordCounter(context: Context) {
        val preferences =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = preferences.getInt(KEY_COMPLETED_WORDS, 0)
        preferences.edit()
            .putInt(
                KEY_COMPLETED_WORDS,
                (current - WORDS_PER_INTERSTITIAL).coerceAtLeast(0)
            )
            .apply()
    }

    private fun loadInterstitial(context: Context) {
        if (!sdkReady || isLoadingInterstitial || interstitialAd != null) {
            return
        }

        isLoadingInterstitial = true

        InterstitialAd.load(
            context,
            TEST_INTERSTITIAL_ID,
            AdRequest.Builder().build(),
            object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) {
                    interstitialAd = ad
                    isLoadingInterstitial = false
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    interstitialAd = null
                    isLoadingInterstitial = false
                }
            }
        )
    }
}
