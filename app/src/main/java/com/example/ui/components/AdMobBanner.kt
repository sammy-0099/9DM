package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView

@Composable
fun AdMobBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val unitId = remember(context) { context.getString(R.string.admob_banner_id) }

    val adView = remember(unitId) {
        runCatching {
            AdView(context).apply {
                adUnitId = unitId
                val metrics = context.resources.displayMetrics
                val adWidth = (metrics.widthPixels / metrics.density).toInt().coerceAtLeast(320)
                setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, adWidth))
                loadAd(AdRequest.Builder().build())
            }
        }.getOrNull()
    }

    if (adView != null) {
        DisposableEffect(adView) {
            onDispose {
                runCatching { adView.destroy() }
            }
        }
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { adView },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
