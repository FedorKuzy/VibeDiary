package ru.mesh.expressive.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ru.mesh.expressive.data.local.InAppBrowserStore
import ru.mesh.expressive.ui.theme.PillShape
import ru.mesh.expressive.util.LocalDohProxyServer

/**
 * Встроенный браузер в стиле Telegram:
 * - Постоянная сессия (CookieManager + DOM Storage + современный Chrome Mobile User-Agent —
 *   достаточно один раз войти в Gemini / Google / любой сайт, и сессия сохранится навсегда).
 * - Встроенный DNS-over-HTTPS (DoH) прямо внутри приложения (вводишь `dns.comss.one` или любой
 *   другой DNS — работает без настройки системного Частного DNS на телефоне).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TelegramInAppBrowserDialog(
    initialUrl: String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { InAppBrowserStore.load(context) }
    val config by InAppBrowserStore.state.collectAsState()

    val startUrl = remember(initialUrl, config.lastUrl) {
        if (initialUrl.isNullOrBlank() || initialUrl == "__LAST__") config.lastUrl
        else InAppBrowserStore.normalizeWebUrl(initialUrl)
    }

    var currentUrl by remember { mutableStateOf(startUrl) }
    var urlInput by remember { mutableStateOf(startUrl) }
    var pageTitle by remember { mutableStateOf("Браузер") }
    var progress by remember { mutableFloatStateOf(0f) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var showDnsPanel by remember { mutableStateOf(false) }
    var dohEnabledDraft by remember(config.dohEnabled) { mutableStateOf(config.dohEnabled) }
    var dohInputDraft by remember(config.dohServerInput) { mutableStateOf(config.dohServerInput) }
    var dohStatusText by remember { mutableStateOf(if (config.dohEnabled) "DoH: ${config.dohServerInput}" else "Системный DNS") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Применяем сохранённый DoH-прокси при открытии браузера
    LaunchedEffect(config.dohEnabled, config.dohServerInput) {
        LocalDohProxyServer.applyToWebView(
            enabled = config.dohEnabled,
            dohEndpointUrl = config.normalizedDohEndpoint
        ) { ok, msg ->
            dohStatusText = if (ok) msg else "Ошибка DoH: $msg"
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            // Выключаем proxy override при закрытии браузера, чтобы МЭШ WebView не трогать
            LocalDohProxyServer.applyToWebView(false, "")
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(enabled = canGoBack) {
            webViewRef?.goBack()
        }

        Surface(
            modifier = Modifier
                .fillMaxSize(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(bottom = 12.dp)
            ) {
                // 1. Шапка в стиле Telegram-браузера
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Закрыть")
                    }

                    // Адресная строка (можно вводить любой URL или поиск)
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = if (config.dohEnabled) Color(0xFF22C55E) else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        placeholder = { Text("Ссылка или поиск...", maxLines = 1) },
                        textStyle = MaterialTheme.typography.bodySmall,
                        shape = PillShape,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                val normalized = InAppBrowserStore.normalizeWebUrl(urlInput)
                                urlInput = normalized
                                currentUrl = normalized
                                InAppBrowserStore.saveLastUrl(context, normalized)
                                webViewRef?.loadUrl(normalized)
                                focusManager.clearFocus()
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )

                    // Кнопка настройки встроенного DNS (DoH)
                    Surface(
                        onClick = { showDnsPanel = !showDnsPanel },
                        shape = PillShape,
                        color = if (config.dohEnabled) Color(0x2822C55E) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (config.dohEnabled) Color(0xFF22C55E) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = "DNS",
                                tint = if (config.dohEnabled) Color(0xFF22C55E) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "DNS",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (config.dohEnabled) Color(0xFF22C55E) else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // 2. Быстрые закладки (Gemini / ChatGPT / Perplexity / МЭШ / Решу ЕГЭ)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    InAppBrowserStore.DEFAULT_BOOKMARKS.forEach { bm ->
                        val active = currentUrl.contains(Uri.parse(bm.url).host ?: bm.url, ignoreCase = true)
                        FilterChip(
                            selected = active,
                            onClick = {
                                urlInput = bm.url
                                currentUrl = bm.url
                                InAppBrowserStore.saveLastUrl(context, bm.url)
                                webViewRef?.loadUrl(bm.url)
                            },
                            label = {
                                Text(bm.title, maxLines = 1, softWrap = false)
                            }
                        )
                    }
                }

                // 3. Раскрывающаяся панель встроенного DNS (DoH) — как «Частный DNS» Android, но прямо в приложении!
                AnimatedVisibility(visible = showDnsPanel) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Встроенный DNS (DoH)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = dohStatusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (config.dohEnabled) Color(0xFF22C55E) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Switch(
                                    checked = dohEnabledDraft,
                                    onCheckedChange = { dohEnabledDraft = it }
                                )
                            }

                            OutlinedTextField(
                                value = dohInputDraft,
                                onValueChange = { dohInputDraft = it },
                                label = { Text("Адрес DNS (например dns.comss.one)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                InAppBrowserStore.DOH_PRESETS.forEach { (name, host) ->
                                    FilterChip(
                                        selected = dohInputDraft.trim().equals(host, ignoreCase = true),
                                        onClick = {
                                            dohInputDraft = host
                                            dohEnabledDraft = true
                                        },
                                        label = { Text(name, maxLines = 1, softWrap = false) }
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    InAppBrowserStore.updateDoh(context, dohEnabledDraft, dohInputDraft)
                                    val endpoint = InAppBrowserStore.normalizeDohEndpoint(dohInputDraft)
                                    LocalDohProxyServer.applyToWebView(dohEnabledDraft, endpoint) { ok, msg ->
                                        dohStatusText = if (ok) msg else "Ошибка: $msg"
                                        webViewRef?.reload()
                                    }
                                    showDnsPanel = false
                                    focusManager.clearFocus()
                                },
                                shape = PillShape,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Применить DNS и обновить страницу", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // 4. Полоса прогресса загрузки
                if (progress > 0f && progress < 1f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                    )
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                }

                // 5. Сам WebView с постоянной сессией и чистым мобильным Chrome User-Agent
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                val cm = CookieManager.getInstance()
                                cm.setAcceptCookie(true)
                                cm.setAcceptThirdPartyCookies(this, true)

                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                    mediaPlaybackRequiresUserGesture = false
                                    javaScriptCanOpenWindowsAutomatically = true
                                    setSupportMultipleWindows(false)
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    // Убираем "; wv" из User-Agent, чтобы вход в Google / Gemini работал как в Chrome
                                    val baseUa = userAgentString ?: ""
                                    userAgentString = baseUa
                                        .replace("; wv)", ")")
                                        .replace("Version/4.0 ", "")
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        if (!url.isNullOrBlank()) {
                                            currentUrl = url
                                            urlInput = url
                                            InAppBrowserStore.saveLastUrl(ctx, url)
                                        }
                                        canGoBack = view?.canGoBack() == true
                                        canGoForward = view?.canGoForward() == true
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        if (!url.isNullOrBlank()) {
                                            currentUrl = url
                                            urlInput = url
                                            InAppBrowserStore.saveLastUrl(ctx, url)
                                        }
                                        canGoBack = view?.canGoBack() == true
                                        canGoForward = view?.canGoForward() == true
                                        runCatching { CookieManager.getInstance().flush() }
                                    }

                                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                        val uri = request?.url ?: return false
                                        val scheme = uri.scheme?.lowercase().orEmpty()
                                        if (scheme == "http" || scheme == "https") {
                                            return false // открываем внутри нашего браузера
                                        }
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                        }
                                        return true
                                    }
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress / 100f
                                    }

                                    override fun onReceivedTitle(view: WebView?, title: String?) {
                                        if (!title.isNullOrBlank()) pageTitle = title
                                    }
                                }

                                webViewRef = this
                                loadUrl(startUrl)
                            }
                        }
                    )
                }

                // 6. Нижняя навигационная панель браузера (как в Telegram)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { webViewRef?.goBack() }, enabled = canGoBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                    IconButton(onClick = { webViewRef?.goForward() }, enabled = canGoForward) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Вперёд")
                    }
                    Text(
                        text = pageTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Обновить")
                    }
                    IconButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                            }.onFailure {
                                Toast.makeText(context, "Не удалось открыть во внешнем браузере", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Открыть в браузере")
                    }
                }
            }
        }
    }
}
