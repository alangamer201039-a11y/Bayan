package com.example.ui.components

import android.content.Context
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.ui.theme.LocalBayanColors
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object BayanImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        return instance ?: synchronized(this) {
            instance ?: buildLoader(context.applicationContext).also { instance = it }
        }
    }

    private fun buildLoader(appContext: Context): ImageLoader {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val original = chain.request()
                val originReferer = "${original.url.scheme}://${original.url.host}/"
                val reqWithReferer = original.newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                    .header("Accept", "image/avif,image/webp,image/apng,image/png,image/jpeg,*/*;q=0.8")
                    .header("Accept-Language", "ar-IQ,ar;q=0.95,ckb;q=0.9,en;q=0.7")
                    .header("Referer", originReferer)
                    .build()
                val response = chain.proceed(reqWithReferer)
                if (response.code == 403 || response.code == 401) {
                    response.close()
                    val retryNoReferer = original.newBuilder()
                        .header(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                        )
                        .header("Accept", "image/avif,image/webp,image/apng,image/png,image/jpeg,*/*;q=0.8")
                        .build()
                    chain.proceed(retryNoReferer)
                } else {
                    response
                }
            }
            .build()

        return ImageLoader.Builder(appContext)
            .okHttpClient(okHttp)
            .memoryCache {
                MemoryCache.Builder(appContext)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(appContext.cacheDir.resolve("bayan_image_cache"))
                    .maxSizeBytes(40L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(220)
            .build()
    }
}

@Composable
fun BayanNewsImage(
    imageUrl: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    onLoadFailed: () -> Unit = {}
) {
    val context = LocalContext.current
    val imageLoader = remember(context) { BayanImageLoader.get(context) }
    val normalizedInitial = remember(imageUrl) { imageUrl.trim().replace(" ", "%20") }
    var effectiveUrl by remember(normalizedInitial) { mutableStateOf(normalizedInitial) }
    var triedFallbackScheme by remember(normalizedInitial) { mutableStateOf(false) }
    var isLoading by remember(effectiveUrl) { mutableStateOf(true) }

    val request = remember(effectiveUrl, context) {
        ImageRequest.Builder(context)
            .data(effectiveUrl)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .crossfade(true)
            .build()
    }

    Box(modifier = modifier) {
        if (isLoading) {
            LoadingShimmerBox()
        }

        AsyncImage(
            model = request,
            imageLoader = imageLoader,
            contentDescription = contentDescription,
            contentScale = contentScale,
            onLoading = { isLoading = true },
            onSuccess = { state ->
                val intrinsic = state.painter.intrinsicSize
                val isTinyPixel = (intrinsic.width.isFinite() && intrinsic.width in 0f..16f) ||
                    (intrinsic.height.isFinite() && intrinsic.height in 0f..16f)
                isLoading = false
                if (isTinyPixel) {
                    onLoadFailed()
                }
            },
            onError = {
                val toggledUrl = when {
                    !triedFallbackScheme && effectiveUrl.startsWith("http://", ignoreCase = true) ->
                        "https://" + effectiveUrl.substring(7)
                    !triedFallbackScheme && effectiveUrl.startsWith("https://", ignoreCase = true) ->
                        "http://" + effectiveUrl.substring(8)
                    else -> null
                }
                if (toggledUrl != null) {
                    triedFallbackScheme = true
                    effectiveUrl = toggledUrl
                } else {
                    isLoading = false
                    onLoadFailed()
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
        )
    }
}

@Composable
private fun LoadingShimmerBox() {
    val bayanColors = LocalBayanColors.current
    val transition = rememberInfiniteTransition(label = "news_img_shimmer")
    val shimmerAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "news_img_alpha"
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(shimmerAlpha)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        bayanColors.pillBackground,
                        bayanColors.accentBlue.copy(alpha = 0.14f),
                        bayanColors.pillBackground
                    )
                )
            )
    )
}
