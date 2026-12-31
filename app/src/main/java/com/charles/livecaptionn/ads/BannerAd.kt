package com.charles.livecaptionn.ads

import android.util.Log
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.charles.livecaptionn.LiveCaptionApp
import com.charles.livecaptionn.billing.PremiumState
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError

@Composable
fun BannerAd(modifier: Modifier = Modifier) {
    if (!AdUnits.ENABLED || AdUnits.BANNER.isBlank()) return

    val app = LocalContext.current.applicationContext as LiveCaptionApp
    val premium by app.container.premiumRepository.state.collectAsState(initial = PremiumState.EMPTY)
    if (premium.hasAdFree) return
    // Don't touch the ads SDK on the main thread until it has finished initializing.
    val adsReady by AdsInitState.ready.collectAsState()
    if (!adsReady) return

    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { context ->
            AdView(context).apply {
                setAdSize(AdSize.BANNER)
                adUnitId = AdUnits.BANNER
                // The ad's web view can keep input focus after it has left the
                // window. Android (mostly 11) then crashes the app with "parameter
                // must be a descendant of this view" on the next draw. Taps on
                // the ad don't need focus and still work.
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                adListener = object : AdListener() {
                    override fun onAdLoaded() {
                        Log.d("BannerAd", "Banner ad loaded.")
                    }
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        Log.w("BannerAd", "Banner ad failed to load: ${error.message}")
                    }
                }
                loadAd(AdRequest.Builder().build())
            }
        },
        onRelease = { adView ->
            try { adView.destroy() } catch (_: Throwable) {}
        }
    )
}
