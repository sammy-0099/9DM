package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.db.DownloadFormat
import com.example.download.StreamInspector
import com.example.ui.components.FormatBadge
import com.example.ui.components.NineDmIcons
import java.net.URLEncoder
import java.util.Locale

data class DetectedWebMedia(
    val url: String,
    val format: DownloadFormat,
    val source: String,
    val referer: String,
    val userAgent: String,
    val cookies: String,
    val detectedAt: Long = System.currentTimeMillis()
)

private class NineDmJsBridge(
    private val onUrlFound: (String) -> Unit
) {
    @JavascriptInterface
    fun reportMediaUrl(url: String?) {
        if (!url.isNullOrBlank() && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
            onUrlFound(url.trim())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(
    onDownloadDetectedLink: (url: String, userAgent: String, referer: String, cookies: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

    var currentUrl by remember { mutableStateOf("https://www.google.com") }
    var addressInput by remember { mutableStateOf("https://www.google.com") }
    var pageProgress by remember { mutableIntStateOf(100) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var desktopMode by remember { mutableStateOf(false) }
    var showDetectedSheet by remember { mutableStateOf(false) }

    val detectedLinks = remember { mutableStateListOf<DetectedWebMedia>() }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun recordDetectedUrl(rawUrl: String, source: String, refererUrl: String) {
        val clean = rawUrl.trim()
        if (!clean.startsWith("http://", true) && !clean.startsWith("https://", true)) return
        val lower = clean.lowercase(Locale.ROOT)
        val noQuery = lower.substringBefore("?")

        // Ignore obvious web assets
        if (noQuery.endsWith(".js") || noQuery.endsWith(".css") || noQuery.endsWith(".png") ||
            noQuery.endsWith(".jpg") || noQuery.endsWith(".jpeg") || noQuery.endsWith(".svg") ||
            noQuery.endsWith(".woff2") || noQuery.endsWith(".ico") || noQuery.endsWith(".gif")
        ) {
            return
        }

        val format = when {
            noQuery.endsWith(".m3u8") || noQuery.endsWith(".m3u") ||
                lower.contains(".m3u8?") || lower.contains("mpegurl") ||
                (lower.contains("m3u8") && !lower.endsWith(".ts")) -> DownloadFormat.HLS_M3U8
            noQuery.endsWith(".mp3") || noQuery.endsWith(".m4a") ||
                noQuery.endsWith(".aac") || noQuery.endsWith(".ogg") -> DownloadFormat.AUDIO
            noQuery.endsWith(".mp4") || noQuery.endsWith(".mkv") ||
                noQuery.endsWith(".webm") || noQuery.endsWith(".mov") ||
                lower.contains("mime=video") || lower.contains(".mp4?") -> DownloadFormat.MP4
            else -> return
        }

        val ua = webViewRef?.settings?.userAgentString ?: StreamInspector.DEFAULT_USER_AGENT
        val cookies = runCatching { CookieManager.getInstance().getCookie(clean) ?: CookieManager.getInstance().getCookie(refererUrl) }.getOrNull().orEmpty()

        val entry = DetectedWebMedia(
            url = clean,
            format = format,
            source = source,
            referer = refererUrl,
            userAgent = ua,
            cookies = cookies
        )
        webViewRef?.post {
            if (detectedLinks.none { it.url == clean }) {
                detectedLinks.add(0, entry)
            }
        }
    }

    fun navigateTo(input: String) {
        focusManager.clearFocus()
        val trimmed = input.trim()
        if (trimmed.isBlank()) return
        val target = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${URLEncoder.encode(trimmed, "UTF-8")}"
        }
        addressInput = target
        webViewRef?.loadUrl(target)
    }

    fun injectDomSniffer(view: WebView?) {
        val js = """
            (function() {
                try {
                    var els = document.querySelectorAll('video, audio, source');
                    for (var i = 0; i < els.length; i++) {
                        var s = els[i].currentSrc || els[i].src || els[i].getAttribute('src');
                        if (s && s.indexOf('http') === 0) {
                            NineDmSniffer.reportMediaUrl(s);
                        }
                    }
                } catch(e) {}
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { webViewRef?.destroy() }
        }
    }

    val fabColor by animateColorAsState(
        targetValue = if (detectedLinks.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
        label = "sniffer_fab_color"
    )
    val fabContentColor by animateColorAsState(
        targetValue = if (detectedLinks.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        label = "sniffer_fab_text"
    )

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .align(Alignment.TopCenter)
        ) {
            // Compact Browser Toolbar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { webViewRef?.goBack() },
                            enabled = canGoBack,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar página", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { webViewRef?.goForward() },
                            enabled = canGoForward,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(NineDmIcons.ArrowForward, contentDescription = "Avançar página", modifier = Modifier.size(18.dp))
                        }

                        OutlinedTextField(
                            value = addressInput,
                            onValueChange = { addressInput = it },
                            placeholder = { Text("Buscar ou colar site…", maxLines = 1) },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            trailingIcon = {
                                if (addressInput.isNotBlank()) {
                                    IconButton(onClick = { addressInput = "" }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Limpar", modifier = Modifier.size(15.dp))
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { navigateTo(addressInput) }),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("browser_url_input")
                        )

                        IconButton(
                            onClick = { webViewRef?.reload() },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Recarregar", modifier = Modifier.size(18.dp))
                        }

                        Surface(
                            color = if (desktopMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clickable {
                                desktopMode = !desktopMode
                                webViewRef?.let { wv ->
                                    wv.settings.userAgentString = if (desktopMode) {
                                        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"
                                    } else {
                                        StreamInspector.DEFAULT_USER_AGENT
                                    }
                                    wv.settings.useWideViewPort = desktopMode
                                    wv.reload()
                                }
                            }
                        ) {
                            Text(
                                text = "PC",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (desktopMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Quick access bookmarks strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Google" to "https://www.google.com",
                            "DuckDuckGo" to "https://duckduckgo.com",
                            "Archive Vídeo" to "https://archive.org/details/movies",
                            "Vimeo" to "https://vimeo.com"
                        ).forEach { (title, url) ->
                            AssistChip(
                                onClick = { navigateTo(url) },
                                label = { Text(title, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            if (pageProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { pageProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            }

            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            builtInZoomControls = true
                            displayZoomControls = false
                            userAgentString = StreamInspector.DEFAULT_USER_AGENT
                        }
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                        addJavascriptInterface(
                            NineDmJsBridge { found ->
                                recordDetectedUrl(found, "Vídeo da página", currentUrl)
                            },
                            "NineDmSniffer"
                        )

                        setDownloadListener { dlUrl, userAgent, _, _, _ ->
                            val cookies = runCatching { CookieManager.getInstance().getCookie(dlUrl) }.getOrNull().orEmpty()
                            onDownloadDetectedLink(dlUrl, userAgent.ifBlank { StreamInspector.DEFAULT_USER_AGENT }, currentUrl, cookies)
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                pageProgress = newProgress
                                if (newProgress >= 80) {
                                    injectDomSniffer(view)
                                }
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    addressInput = url
                                }
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (!url.isNullOrBlank()) {
                                    currentUrl = url
                                    addressInput = url
                                }
                                canGoBack = view?.canGoBack() == true
                                canGoForward = view?.canGoForward() == true
                                injectDomSniffer(view)
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString().orEmpty()
                                if (reqUrl.isNotBlank()) {
                                    recordDetectedUrl(reqUrl, "Rede (Sniffer)", currentUrl)
                                }
                                return super.shouldInterceptRequest(view, request)
                            }
                        }

                        loadUrl(currentUrl)
                        webViewRef = this
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }

        // Floating Media / M3U8 / MP4 Link Detector Button
        ExtendedFloatingActionButton(
            onClick = {
                injectDomSniffer(webViewRef)
                showDetectedSheet = true
            },
            containerColor = fabColor,
            contentColor = fabContentColor,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 14.dp, bottom = 14.dp)
                .testTag("browser_sniffer_fab"),
            icon = {
                BadgedBox(
                    badge = {
                        if (detectedLinks.isNotEmpty()) {
                            Badge(
                                containerColor = MaterialTheme.colorScheme.tertiary,
                                contentColor = MaterialTheme.colorScheme.onTertiary
                            ) {
                                Text("${detectedLinks.size}")
                            }
                        }
                    }
                ) {
                    Icon(NineDmIcons.Radar, contentDescription = "Detectar links de vídeo")
                }
            },
            text = {
                Text(
                    text = if (detectedLinks.isNotEmpty()) "Mídia (${detectedLinks.size})" else "Detectar",
                    fontWeight = FontWeight.SemiBold
                )
            }
        )
    }

    if (showDetectedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDetectedSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Links Detectados (${detectedLinks.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Row {
                        TextButton(onClick = { injectDomSniffer(webViewRef) }) {
                            Text("Reescanear")
                        }
                        if (detectedLinks.isNotEmpty()) {
                            TextButton(onClick = { detectedLinks.clear() }) {
                                Text("Limpar")
                            }
                        }
                    }
                }

                if (detectedLinks.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(NineDmIcons.Radar, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                            Text("Dê play no vídeo da página para capturar automaticamente streams .m3u8 e .mp4.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(320.dp)
                    ) {
                        items(detectedLinks, key = { it.url }) { media ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FormatBadge(format = media.format, qualityLabel = media.source)
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                            shape = CircleShape
                                        ) {
                                            Text(
                                                text = "Capturado",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = media.url,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Button(
                                        onClick = {
                                            showDetectedSheet = false
                                            onDownloadDetectedLink(media.url, media.userAgent, media.referer, media.cookies)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(NineDmIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Analisar Qualidades & Baixar")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
