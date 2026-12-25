package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.components.liquidGlassBorder
import com.example.ui.theme.ElizaGlassFill
import com.example.ui.theme.ElizaGlassFillElevated
import org.json.JSONTokener
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object ElizaBrowserUrlHelper {
    private const val DEFAULT_HOME = "https://duckduckgo.com"
    private val domainOnlyRegex = Regex(
        "^(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(?:[/?#].*)?$"
    )

    fun isSafeWebUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("https://") || lower.startsWith("http://")
    }

    fun normalizeBrowserInput(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return DEFAULT_HOME
        val lower = trimmed.lowercase()
        if (lower.startsWith("javascript:") ||
            lower.startsWith("file:") ||
            lower.startsWith("content:") ||
            lower.startsWith("data:")
        ) {
            return DEFAULT_HOME
        }
        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            return trimmed
        }
        if (!trimmed.contains(' ') && domainOnlyRegex.matches(trimmed)) {
            return "https://$trimmed"
        }
        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
        return "https://duckduckgo.com/?q=$encoded"
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ElizaBrowserDialog(
    initialUrl: String,
    autoReadAfterLoad: Boolean = false,
    onReadAndSummarizePage: (url: String, title: String, extractedText: String) -> Unit,
    onOpenExternal: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val normalizedInitial = remember(initialUrl) {
        ElizaBrowserUrlHelper.normalizeBrowserInput(initialUrl)
    }

    var addressInput by remember(normalizedInitial) { mutableStateOf(normalizedInitial) }
    var currentUrl by remember(normalizedInitial) { mutableStateOf(normalizedInitial) }
    var pageTitle by remember { mutableStateOf("Mini-Navegador Eliza") }
    var loadProgress by remember { mutableIntStateOf(15) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var isExtractingPage by remember { mutableStateOf(false) }
    var consumedAutoRead by remember(normalizedInitial, autoReadAfterLoad) { mutableStateOf(!autoReadAfterLoad) }

    val webView = remember {
        WebView(context).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadsImagesAutomatically = true
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                setSupportZoom(true)
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            }
        }
    }

    val extractPageAndSummarize: () -> Unit = {
        if (!isExtractingPage) {
            isExtractingPage = true
            val js = "(function(){ var el = document.querySelector('article, main') || document.body; return el ? (el.innerText || '').slice(0, 4800) : ''; })();"
            webView.evaluateJavascript(js) { rawResult ->
                isExtractingPage = false
                val decoded = runCatching {
                    val parsed = JSONTokener(rawResult ?: "\"\"").nextValue()
                    parsed as? String ?: ""
                }.getOrDefault("")
                onReadAndSummarizePage(
                    webView.url ?: currentUrl,
                    webView.title ?: pageTitle,
                    decoded.trim()
                )
            }
        }
    }

    DisposableEffect(webView) {
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                loadProgress = newProgress.coerceIn(0, 100)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    pageTitle = title
                }
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val target = request?.url?.toString().orEmpty()
                if (ElizaBrowserUrlHelper.isSafeWebUrl(target)) {
                    return false
                }
                val scheme = request?.url?.scheme?.lowercase().orEmpty()
                if (scheme in setOf("tel", "mailto", "geo")) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(target))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank()) {
                    currentUrl = url
                    addressInput = url
                }
                canGoBack = view?.canGoBack() == true
                canGoForward = view?.canGoForward() == true
                if (!consumedAutoRead) {
                    consumedAutoRead = true
                    extractPageAndSummarize()
                }
            }
        }

        onDispose {
            webView.stopLoading()
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            webView.clearHistory()
            webView.removeAllViews()
            webView.destroy()
        }
    }

    LaunchedEffect(normalizedInitial) {
        webView.loadUrl(normalizedInitial)
    }

    val navigateToInput: () -> Unit = {
        keyboardController?.hide()
        val resolved = ElizaBrowserUrlHelper.normalizeBrowserInput(addressInput)
        currentUrl = resolved
        addressInput = resolved
        webView.loadUrl(resolved)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(8.dp)
                .testTag("eliza_browser_dialog"),
            shape = RoundedCornerShape(26.dp),
            color = ElizaGlassFillElevated,
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
            shadowElevation = 14.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header & Toolbar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pageTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.browser_subtitle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { if (webView.canGoBack()) webView.goBack() },
                                enabled = canGoBack,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("browser_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_browser_back)
                                )
                            }
                            IconButton(
                                onClick = { if (webView.canGoForward()) webView.goForward() },
                                enabled = canGoForward,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("browser_forward_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = stringResource(R.string.cd_browser_forward)
                                )
                            }
                            IconButton(
                                onClick = { webView.reload() },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("browser_reload_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = stringResource(R.string.cd_browser_reload)
                                )
                            }
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("browser_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_browser_close)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = addressInput,
                            onValueChange = { addressInput = it },
                            placeholder = { Text(stringResource(R.string.browser_url_hint)) },
                            singleLine = true,
                            shape = CircleShape,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { navigateToInput() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ElizaGlassFill,
                                unfocusedContainerColor = ElizaGlassFill,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("browser_url_input")
                        )
                        Button(
                            onClick = navigateToInput,
                            shape = CircleShape,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("browser_go_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(R.string.cd_browser_go),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (loadProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { loadProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(CircleShape)
                        )
                    }
                }

                // Embedded WebView
                AndroidView(
                    factory = { webView },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("browser_webview")
                )

                // Footer Eliza Web Reading & External Handoff Actions
                Surface(
                    color = ElizaGlassFill,
                    border = liquidGlassBorder(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = extractPageAndSummarize,
                            enabled = !isExtractingPage,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("browser_summarize_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isExtractingPage) {
                                    "Lendo página…"
                                } else {
                                    stringResource(R.string.browser_read_page_btn)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = { onOpenExternal(webView.url ?: currentUrl) },
                            shape = CircleShape,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("browser_open_external_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.browser_external_btn))
                        }
                    }
                }
            }
        }
    }
}
