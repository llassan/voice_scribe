package com.vikash.voicescribe.ads

import android.content.Context
import android.util.Log
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.vikash.voicescribe.BuildConfig

/**
 * Advertising, kept to the smallest thing that can earn anything: one banner on
 * the recordings list and nothing anywhere else.
 *
 * Deliberately absent:
 *  - no banner on the transcript screen, where people read and play audio;
 *  - no interstitial when transcription finishes, which is the exact moment the
 *    user wants their result;
 *  - no rewarded ads, because gating transcription would contradict the one
 *    promise the store listing is built on ("unlimited and free — forever").
 *
 * The advertising ID permissions are removed in the manifest, so everything
 * served here is non-personalised.
 */
private const val TAG = "VoiceScribeAds"

object Ads {
    fun init(context: Context) {
        // VoiceScribe is rated Everyone / PEGI 3 on the store, so the ads it serves
        // have to suit that rating rather than the default, which allows more. Play
        // treats a mismatch here as the app's problem, not the network's.
        //
        // This was G, the most restrictive tier, and the cost was measurable: a
        // 37.9% match rate over a week, meaning roughly two of every three banner
        // requests came back unfilled and the strip sat empty. PG still excludes
        // the adult tiers (T and MA) that would actually embarrass an
        // Everyone-rated app, while opening up the bulk of the inventory G was
        // turning away. The strict G ceiling binds on child-directed apps and the
        // Designed for Families programme; this is a productivity app in neither.
        MobileAds.setRequestConfiguration(
            RequestConfiguration.Builder()
                .setMaxAdContentRating(RequestConfiguration.MAX_AD_CONTENT_RATING_PG)
                .build()
        )
        // Initialising touches disk and network, so it stays off the main thread.
        val app = context.applicationContext
        Thread { MobileAds.initialize(app) {} }.start()
    }
}

/**
 * A banner sized to the current screen width. Its height is reserved before the
 * ad arrives so the record button underneath never jumps while the user is
 * reaching for it.
 */
@Composable
fun BannerAd(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    val size = remember(widthDp) {
        AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp)
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(size.height.dp)
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            // Both the modifier and the layout params are needed. Without them the
            // AdView wraps content, measures to zero height inside the Box and draws
            // nothing at all — the banner silently occupies reserved space while
            // showing an empty grey strip, with no error anywhere in the log.
            modifier = Modifier.fillMaxWidth().height(size.height.dp),
            factory = { ctx ->
                AdView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setAdSize(size)
                    adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
                    adListener = object : AdListener() {
                        override fun onAdFailedToLoad(error: LoadAdError) {
                            // An unfilled banner is normal and harmless; it just
                            // leaves the strip empty. Logged because a permanent
                            // failure is otherwise completely invisible.
                            Log.w(TAG, "Banner failed: ${'$'}{error.code} ${'$'}{error.message}")
                        }

                        override fun onAdLoaded() {
                            Log.i(TAG, "Banner loaded")
                        }
                    }
                    loadAd(AdRequest.Builder().build())
                }
            },
            onRelease = { it.destroy() },
        )
    }
}

/**
 * The inline-adaptive banner shown inside the recordings list.
 *
 * Two differences from the anchored strip above the record bar, both deliberate:
 *
 *  - It is inline adaptive, so Google picks a height (roughly 250-300 dp) and can
 *    serve the larger creatives that an 50-90 dp anchored strip cannot. Those pay
 *    several times more per impression and draw on a wider pool of demand.
 *  - It takes zero height until an ad has actually arrived. Reserving 300 dp of
 *    empty space for an ad that may never fill would be far worse than the jump,
 *    and here a jump is harmless: it happens inside scrolling content, not under
 *    the record button, where a shifting target invites the accidental taps AdMob
 *    counts as invalid traffic.
 *
 * The AdView is created by [rememberInlineBannerAd] at screen level rather than
 * inside the list item. A LazyColumn disposes items that scroll out of view, so
 * creating it in the item would destroy and reload the ad every time the user
 * scrolled past it.
 */
class InlineBanner internal constructor(internal val view: AdView) {
    internal var loaded by mutableStateOf(false)
}

@Composable
fun rememberInlineBannerAd(): InlineBanner {
    val context = LocalContext.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    val banner = remember(widthDp) {
        val view = AdView(context).apply {
            adUnitId = BuildConfig.ADMOB_BANNER_UNIT_ID
            setAdSize(AdSize.getCurrentOrientationInlineAdaptiveBannerAdSize(context, widthDp))
        }
        InlineBanner(view).also { holder ->
            view.adListener = object : AdListener() {
                override fun onAdLoaded() {
                    holder.loaded = true
                    Log.i(TAG, "Inline banner loaded")
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    holder.loaded = false
                    Log.w(TAG, "Inline banner failed: ${'$'}{error.code} ${'$'}{error.message}")
                }
            }
            view.loadAd(AdRequest.Builder().build())
        }
    }
    // The banner holds a web view, which is real memory; release it with the screen.
    DisposableEffect(banner) { onDispose { banner.view.destroy() } }
    return banner
}

@Composable
fun InlineBannerAd(banner: InlineBanner, modifier: Modifier = Modifier) {
    if (!banner.loaded) return
    AndroidView(
        factory = { banner.view },
        modifier = modifier.fillMaxWidth(),
    )
}
