package com.example.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.example.R
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AdMobManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var initialized = false

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoadingInterstitial = false

    private var downloadCounter = 0
    private var lastShownMs = 0L

    fun initializeAsync() {
        if (initialized) return
        initialized = true
        scope.launch {
            runCatching {
                MobileAds.initialize(context.applicationContext) {
                    preloadInterstitial()
                }
            }.onFailure {
                Log.w("AdMobManager", "MobileAds init skipped: ${it.localizedMessage}")
            }
        }
    }

    fun preloadInterstitial() {
        if (isLoadingInterstitial || interstitialAd != null) return
        isLoadingInterstitial = true
        val unitId = context.getString(R.string.admob_interstitial_id)
        val request = AdRequest.Builder().build()
        CoroutineScope(Dispatchers.Main).launch {
            runCatching {
                InterstitialAd.load(
                    context.applicationContext,
                    unitId,
                    request,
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
            }.onFailure {
                isLoadingInterstitial = false
            }
        }
    }

    fun onDownloadStarted(activity: Activity?) {
        downloadCounter++
        val now = System.currentTimeMillis()
        // Show interstitial gently at most once every 3 downloads and >= 90s cooldown
        if (downloadCounter % 3 != 1 || now - lastShownMs < 90_000L) {
            if (interstitialAd == null) preloadInterstitial()
            return
        }
        val act = activity ?: return
        val ad = interstitialAd
        if (ad == null) {
            preloadInterstitial()
            return
        }
        lastShownMs = now
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                interstitialAd = null
                preloadInterstitial()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                interstitialAd = null
                preloadInterstitial()
            }
        }
        runCatching { ad.show(act) }
    }
}
