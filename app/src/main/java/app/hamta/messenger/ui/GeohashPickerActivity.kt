package app.hamta.messenger.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.updateLayoutParams
import app.hamta.messenger.R
import app.hamta.messenger.geohash.Geohash
import app.hamta.messenger.geohash.LocationChannelManager
import app.hamta.messenger.ui.theme.BASE_FONT_SIZE
import app.hamta.messenger.ui.theme.ClayButton
import app.hamta.messenger.ui.theme.ClayIconButton
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.ui.theme.NunitoFontFamily
import app.hamta.messenger.ui.theme.HamtaElevation
import app.hamta.messenger.ui.theme.HamtaShapes
import app.hamta.messenger.ui.theme.HamtaTheme
import app.hamta.messenger.ui.theme.claySurface
import app.hamta.messenger.ui.theme.isAppInDarkTheme

class GeohashPickerActivity : OrientationAwareActivity() {

    companion object {
        const val EXTRA_INITIAL_GEOHASH = "initial_geohash"
        const val EXTRA_RESULT_GEOHASH = "result_geohash"
        private val GEOHASH_PATTERN = Regex("^[0-9b-hjkmnp-z]{1,12}$")
        private const val ASSET_PREFIX = "file:///android_asset/"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initialGeohash = intent.getStringExtra(EXTRA_INITIAL_GEOHASH)?.trim()?.lowercase()
            ?.takeIf { GEOHASH_PATTERN.matches(it) }
        var geohashToFocus: String? = null
        var (initLat, initLon) = 0.0 to 0.0

        if (!initialGeohash.isNullOrEmpty()) {
            geohashToFocus = initialGeohash
            try {
                val (lat, lon) = Geohash.decodeToCenter(initialGeohash)
                initLat = lat
                initLon = lon
            } catch (_: Throwable) {}
        } else {
            // If no initial geohash, try to use the user's coarsest location
            val locationManager = LocationChannelManager.getInstance(applicationContext)
            val channels = locationManager.availableChannels.value
            if (!channels.isNullOrEmpty()) {
                val coarsestChannel = channels.minByOrNull { it.geohash.length }
                if (coarsestChannel != null) {
                    geohashToFocus = coarsestChannel.geohash
                    try {
                        val (lat, lon) = Geohash.decodeToCenter(coarsestChannel.geohash)
                        initLat = lat
                        initLon = lon
                    } catch (_: Throwable) {}
                }
            }
        }

        val initialPrecision = geohashToFocus?.length ?: 5

        setContent {
            HamtaTheme {
                var currentGeohash by remember { mutableStateOf(geohashToFocus ?: "") }
                var precision by remember { mutableStateOf(initialPrecision.coerceIn(1, 12)) }
                var webViewRef by remember { mutableStateOf<WebView?>(null) }

                // Palette from the app theme (Telegram day / night)
                val colorScheme = MaterialTheme.colorScheme
                val isDark = isAppInDarkTheme()
                val isDarkState = rememberUpdatedState(isDark)

                // Re-apply map tiles theme when the app theme changes
                LaunchedEffect(isDark) {
                    webViewRef?.evaluateJavascript(
                        "window.setMapTheme('${if (isDark) "dark" else "light"}')",
                        null
                    )
                }

                Scaffold { padding ->
                    Box(Modifier.fillMaxSize()) {
                        AndroidView(
                            factory = { context ->
                                WebView(context).apply {
                                    settings.javaScriptEnabled = true
                                    // Leaflet is bundled locally; no DOM storage needed.
                                    settings.domStorageEnabled = false
                                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                                    // Keep local asset loading while blocking file/content access from scripts.
                                    settings.allowFileAccess = true
                                    settings.allowContentAccess = false
                                    settings.allowFileAccessFromFileURLs = false
                                    settings.allowUniversalAccessFromFileURLs = false
                                    settings.javaScriptCanOpenWindowsAutomatically = false
                                    settings.setSupportMultipleWindows(false)
                                    settings.setGeolocationEnabled(false)
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        settings.safeBrowsingEnabled = true
                                    }
                                    webChromeClient = WebChromeClient()
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                            val url = request?.url?.toString() ?: return true
                                            return !url.startsWith(ASSET_PREFIX)
                                        }

                                        @Deprecated("Deprecated in Java")
                                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                                            return url == null || !url.startsWith(ASSET_PREFIX)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            super.onPageFinished(view, url)
                                            // Initialize to last/initial geohash if provided, otherwise center
                                            val safeGeohash = geohashToFocus?.takeIf { GEOHASH_PATTERN.matches(it) }
                                            if (!safeGeohash.isNullOrEmpty()) {
                                                evaluateJavascript(
                                                    "window.focusGeohash('$safeGeohash')",
                                                    null
                                                )
                                            } else {
                                                evaluateJavascript(
                                                    "window.setCenter(${initLat}, ${initLon})",
                                                    null
                                                )
                                            }

                                            // Apply theme to map tiles, following the app theme preference
                                            val theme = if (isDarkState.value) "dark" else "light"
                                            evaluateJavascript("window.setMapTheme('" + theme + "')", null)
                                        }
                                    }
                                    addJavascriptInterface(object {
                                        @JavascriptInterface
                                        fun onGeohashChanged(geohash: String) {
                                            val clean = geohash.trim().lowercase()
                                            if (!GEOHASH_PATTERN.matches(clean)) return
                                            runOnUiThread {
                                                currentGeohash = clean
                                            }
                                        }
                                    }, "Android")

                                    loadUrl("${ASSET_PREFIX}geohash_picker.html")
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(padding),
                            update = { webView ->
                                webViewRef = webView
                                // ensure it fills parent
                                webView.updateLayoutParams<ViewGroup.LayoutParams> {
                                    width = ViewGroup.LayoutParams.MATCH_PARENT
                                    height = ViewGroup.LayoutParams.MATCH_PARENT
                                }
                            },
                            onRelease = { webView ->
                                // Best-effort cleanup to avoid leaks and timers
                                try { webView.evaluateJavascript("window.cleanup && window.cleanup()", null) } catch (_: Throwable) {}
                                try { webView.stopLoading() } catch (_: Throwable) {}
                                try { webView.clearHistory() } catch (_: Throwable) {}
                                try { webView.clearCache(true) } catch (_: Throwable) {}
                                try { webView.loadUrl("about:blank") } catch (_: Throwable) {}
                                try { webView.removeAllViews() } catch (_: Throwable) {}
                                try { webView.destroy() } catch (_: Throwable) {}
                            }
                        )

                        // Floating info pill
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 20.dp)
                                .fillMaxWidth(0.75f)
                                .claySurface(
                                    shape = RoundedCornerShape(HamtaShapes.CardRadius),
                                    color = colorScheme.surface,
                                    elevation = HamtaElevation.Low
                                )
                        ) {
                            Text(
                                text = stringResource(R.string.pan_zoom_instruction),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                fontFamily = NunitoFontFamily,
                                color = colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }

                        // Floating bottom controls
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 20.dp, start = 16.dp, end = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Geohash label
                            Box(
                                modifier = Modifier.claySurface(
                                    shape = RoundedCornerShape(HamtaShapes.ChipRadius),
                                    color = colorScheme.surface,
                                    elevation = HamtaElevation.Low
                                )
                            ) {
                                Text(
                                    text = if (currentGeohash.isNotEmpty())
                                        "#$currentGeohash"
                                    else
                                        stringResource(R.string.select),
                                    fontSize = BASE_FONT_SIZE.sp,
                                    fontFamily = NunitoFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    color = colorScheme.onSurface,
                                    modifier = Modifier
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }

                            // Button row
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Decrease precision
                                ClayIconButton(
                                    onClick = {
                                        precision = (precision - 1).coerceAtLeast(1)
                                        webViewRef?.evaluateJavascript("window.setPrecision($precision)", null)
                                    },
                                    size = 46.dp,
                                    shape = CircleShape,
                                    containerColor = colorScheme.surface,
                                    contentColor = colorScheme.onSurface
                                ) {
                                    FaIcon(
                                        glyph = FaIcons.ChevronDown,
                                        contentDescription = stringResource(R.string.cd_decrease_precision),
                                        size = 16.dp
                                    )
                                }

                                // Increase precision
                                ClayIconButton(
                                    onClick = {
                                        precision = (precision + 1).coerceAtMost(12)
                                        webViewRef?.evaluateJavascript("window.setPrecision($precision)", null)
                                    },
                                    size = 46.dp,
                                    shape = CircleShape,
                                    containerColor = colorScheme.surface,
                                    contentColor = colorScheme.onSurface
                                ) {
                                    FaIcon(
                                        glyph = FaIcons.Plus,
                                        contentDescription = stringResource(R.string.cd_increase_precision),
                                        size = 16.dp
                                    )
                                }

                                // Select button
                                ClayButton(
                                    onClick = {
                                        webViewRef?.evaluateJavascript("window.getGeohash()") { value ->
                                            val candidate = value?.trim('"')?.trim()?.lowercase() ?: ""
                                            val gh = when {
                                                GEOHASH_PATTERN.matches(candidate) -> candidate
                                                GEOHASH_PATTERN.matches(currentGeohash) -> currentGeohash
                                                else -> return@evaluateJavascript
                                            }
                                            val result = Intent().apply { putExtra(EXTRA_RESULT_GEOHASH, gh) }
                                            setResult(Activity.RESULT_OK, result)
                                            finish()
                                        }
                                    },
                                    shape = RoundedCornerShape(HamtaShapes.ButtonRadius),
                                    color = colorScheme.primary,
                                    contentColor = colorScheme.onPrimary,
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
                                ) {
                                    FaIcon(
                                        glyph = FaIcons.Check,
                                        contentDescription = stringResource(R.string.cd_select_geohash),
                                        size = 16.dp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.select),
                                        fontSize = (BASE_FONT_SIZE - 2).sp,
                                        fontFamily = NunitoFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
