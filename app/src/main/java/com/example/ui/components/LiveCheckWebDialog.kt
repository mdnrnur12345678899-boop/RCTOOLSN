package com.example.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.data.local.UserPrefs
import com.example.ui.theme.JetBrainsMonoFontFamily
import org.json.JSONArray
import org.json.JSONObject

private class LiveCheckWebBridge(
    private val webView: WebView,
    private val onStatusUpdate: (String) -> Unit,
    private val onResult: (liveUids: Set<String>, dieUids: Set<String>, statusText: String) -> Unit
) {
    @JavascriptInterface
    fun reportStatus(status: String) {
        webView.post {
            onStatusUpdate(status)
        }
    }

    @JavascriptInterface
    fun reportResults(liveJson: String, dieJson: String, statusText: String) {
        webView.post {
            val liveSet = parseUidArray(liveJson)
            val dieSet = parseUidArray(dieJson)
            onResult(liveSet, dieSet, statusText)
        }
    }

    private fun parseUidArray(json: String): Set<String> {
        return runCatching {
            val arr = JSONArray(json)
            buildSet {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) add(v)
                }
            }
        }.getOrDefault(emptySet())
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LiveCheckWebDialog(
    targetUids: List<String>,
    liveUids: Set<String>,
    dieUids: Set<String>,
    statusText: String,
    isChecking: Boolean,
    onStatusUpdate: (String) -> Unit,
    onResultUpdate: (liveUids: Set<String>, dieUids: Set<String>, statusText: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                (parent as? ViewGroup)?.removeView(this)
                destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .testTag("live_check_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 8.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = "Live Check",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "Live UID Check",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = statusText.ifBlank { "dongvanfb.net/check_live_uid/" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("close_live_check_dialog")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close Live Check"
                            )
                        }
                    }
                }

                // Result summary pills per checked UID
                if (targetUids.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(targetUids, key = { it }) { uid ->
                            val isLive = uid in liveUids
                            val isDie = uid in dieUids
                            val bg = when {
                                isLive -> Color(0xFF10B981).copy(alpha = 0.18f)
                                isDie -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                            val border = when {
                                isLive -> Color(0xFF10B981)
                                isDie -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.outlineVariant
                            }
                            val fg = when {
                                isLive -> Color(0xFF10B981)
                                isDie -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Surface(
                                color = bg,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, border)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (isLive) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = "LIVE",
                                            tint = fg,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    } else if (isDie) {
                                        Icon(
                                            imageVector = Icons.Filled.Cancel,
                                            contentDescription = "DIE",
                                            tint = fg,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    Text(
                                        text = when {
                                            isLive -> "$uid • LIVE"
                                            isDie -> "$uid • DIE"
                                            else -> uid
                                        },
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = fg
                                    )
                                }
                            }
                        }
                    }
                }

                // Visible WebView loading https://dongvanfb.net/check_live_uid/
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF0F172A))
                ) {
                    val uidPayload = remember(targetUids) { targetUids.joinToString("\n") }
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                val wv = WebView(ctx).apply {
                                    if (runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false)) {
                                        runCatching {
                                            WebViewCompat.setProfile(this, "rc_live_checker")
                                            val prof = WebViewCompat.getProfile(this)
                                            prof.cookieManager.setAcceptCookie(true)
                                            prof.cookieManager.setAcceptThirdPartyCookies(this, true)
                                        }
                                    }
                                    setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        useWideViewPort = true
                                        loadWithOverviewMode = true
                                        cacheMode = WebSettings.LOAD_DEFAULT
                                        loadsImagesAutomatically = true
                                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    }
                                    addJavascriptInterface(
                                        LiveCheckWebBridge(
                                            webView = this,
                                            onStatusUpdate = onStatusUpdate,
                                            onResult = onResultUpdate
                                        ),
                                        "RchubLiveBridge"
                                    )
                                    webChromeClient = object : WebChromeClient() {}
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val u = request?.url?.toString().orEmpty()
                                            return !(u.startsWith("https://") || u.startsWith("http://"))
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                onStatusUpdate(error?.description?.toString() ?: "Failed to load dongvanfb.net")
                                            }
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            val quotedUids = JSONObject.quote(uidPayload)
                                            val quotedTargetArr = JSONObject.quote(JSONArray(targetUids).toString())
                                            val js = """
                                                (function() {
                                                    window._rchubTargetUidText = $quotedUids;
                                                    window._rchubTargetList = JSON.parse($quotedTargetArr);
                                                    if (window._rchubLiveCheckerRunning) return;
                                                    window._rchubLiveCheckerRunning = true;

                                                    function isVisible(el) {
                                                        return !!(el && (el.offsetParent !== null || el.getClientRects().length > 0));
                                                    }

                                                    function setTextareaValue(el, val) {
                                                        if (!el) return;
                                                        var setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value').set;
                                                        if (setter) setter.call(el, val);
                                                        else el.value = val;
                                                        el.dispatchEvent(new Event('input', { bubbles: true }));
                                                        el.dispatchEvent(new Event('change', { bubbles: true }));
                                                        el.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true }));
                                                    }

                                                    function triggerClick(el) {
                                                        if (!el) return;
                                                        var target = el.closest('button, a, [role="button"], input') || el;
                                                        var opts = { bubbles: true, cancelable: true, view: window };
                                                        try { target.dispatchEvent(new PointerEvent('pointerdown', opts)); } catch(e){}
                                                        try { target.dispatchEvent(new MouseEvent('mousedown', opts)); } catch(e){}
                                                        try { target.dispatchEvent(new PointerEvent('pointerup', opts)); } catch(e){}
                                                        try { target.dispatchEvent(new MouseEvent('mouseup', opts)); } catch(e){}
                                                        target.click();
                                                    }

                                                    function findInputTextarea() {
                                                        var direct = document.querySelector('textarea#list_uid, textarea#uids, textarea[name*="uid" i], textarea[placeholder*="uid" i]');
                                                        if (direct && isVisible(direct)) return direct;
                                                        var areas = document.querySelectorAll('textarea');
                                                        for (var i = 0; i < areas.length; i++) {
                                                            if (isVisible(areas[i])) return areas[i];
                                                        }
                                                        return areas.length > 0 ? areas[0] : null;
                                                    }

                                                    function findCheckLiveButton() {
                                                        var els = document.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"]');
                                                        for (var i = 0; i < els.length; i++) {
                                                            var el = els[i];
                                                            if (!isVisible(el)) continue;
                                                            var txt = (el.innerText || el.textContent || el.value || '').replace(/\s+/g, ' ').trim().toLowerCase();
                                                            if (txt === 'check live' || txt.indexOf('check live') !== -1) {
                                                                return el;
                                                            }
                                                        }
                                                        return null;
                                                    }

                                                    function findOutputBoxes() {
                                                        var inputEl = findInputTextarea();
                                                        var areas = [];
                                                        var allAreas = document.querySelectorAll('textarea');
                                                        for (var i = 0; i < allAreas.length; i++) {
                                                            if (allAreas[i] !== inputEl) areas.push(allAreas[i]);
                                                        }

                                                        var liveBox = document.querySelector('textarea#live, textarea#list_live, textarea#live_uid, textarea[id*="live" i], textarea[name*="live" i]');
                                                        var dieBox = document.querySelector('textarea#die, textarea#list_die, textarea#die_uid, textarea[id*="die" i], textarea[name*="die" i]');

                                                        if (!liveBox && areas.length >= 1) liveBox = areas[0];
                                                        if (!dieBox && areas.length >= 2) dieBox = areas[1];

                                                        // Also inspect label headers ("LIVE 1", "DIE 0") to match nearest textarea if needed
                                                        var headers = document.querySelectorAll('div, span, p, label, h1, h2, h3, h4, h5, strong');
                                                        var liveCount = 0;
                                                        var dieCount = 0;
                                                        for (var h = 0; h < headers.length; h++) {
                                                            var htxt = (headers[h].innerText || '').replace(/\s+/g, ' ').trim();
                                                            var ml = /^LIVE\s*[\[\(]?\s*(\d+)\s*[\]\)]?/i.exec(htxt);
                                                            if (ml) liveCount = Math.max(liveCount, parseInt(ml[1], 10) || 0);
                                                            var md = /^DIE\s*[\[\(]?\s*(\d+)\s*[\]\)]?/i.exec(htxt);
                                                            if (md) dieCount = Math.max(dieCount, parseInt(md[1], 10) || 0);
                                                        }

                                                        return {
                                                            liveText: liveBox ? (liveBox.value || liveBox.innerText || '') : '',
                                                            dieText: dieBox ? (dieBox.value || dieBox.innerText || '') : '',
                                                            liveCount: liveCount,
                                                            dieCount: dieCount
                                                        };
                                                    }

                                                    function extractUidsFromText(txt) {
                                                        if (!txt) return [];
                                                        var matches = String(txt).match(/\b\d{5,25}\b/g) || [];
                                                        var seen = {};
                                                        var out = [];
                                                        for (var i = 0; i < matches.length; i++) {
                                                            if (!seen[matches[i]]) {
                                                                seen[matches[i]] = true;
                                                                out.push(matches[i]);
                                                            }
                                                        }
                                                        return out;
                                                    }

                                                    function tick() {
                                                        try {
                                                            var inp = findInputTextarea();
                                                            if (inp && window._rchubTargetUidText && !window._rchubLiveFilled) {
                                                                if ((inp.value || '').trim() !== window._rchubTargetUidText.trim()) {
                                                                    setTextareaValue(inp, window._rchubTargetUidText);
                                                                }
                                                                if ((inp.value || '').trim() === window._rchubTargetUidText.trim()) {
                                                                    window._rchubLiveFilled = true;
                                                                    if (window.RchubLiveBridge) {
                                                                        window.RchubLiveBridge.reportStatus('UID filled — clicking Check Live...');
                                                                    }
                                                                }
                                                            }

                                                            if (window._rchubLiveFilled && !window._rchubLiveClicked) {
                                                                var btn = findCheckLiveButton();
                                                                if (btn) {
                                                                    window._rchubLiveClicked = true;
                                                                    if (window.RchubLiveBridge) {
                                                                        window.RchubLiveBridge.reportStatus('Checking LIVE status...');
                                                                    }
                                                                    setTimeout(function() { triggerClick(btn); }, 250);
                                                                }
                                                            }

                                                            if (window._rchubLiveClicked) {
                                                                var res = findOutputBoxes();
                                                                var liveList = extractUidsFromText(res.liveText);
                                                                var dieList = extractUidsFromText(res.dieText);
                                                                var sig = liveList.join(',') + '|' + dieList.join(',') + '|' + res.liveCount + '|' + res.dieCount;
                                                                if (sig !== window._rchubLastSig && (liveList.length > 0 || dieList.length > 0 || res.liveCount > 0 || res.dieCount > 0)) {
                                                                    window._rchubLastSig = sig;
                                                                    var lc = Math.max(liveList.length, res.liveCount);
                                                                    var dc = Math.max(dieList.length, res.dieCount);
                                                                    var st = 'LIVE: ' + lc + '  •  DIE: ' + dc;
                                                                    if (window.RchubLiveBridge) {
                                                                        window.RchubLiveBridge.reportResults(
                                                                            JSON.stringify(liveList),
                                                                            JSON.stringify(dieList),
                                                                            st
                                                                        );
                                                                    }
                                                                }
                                                            }
                                                        } catch(e) {}
                                                    }

                                                    tick();
                                                    setInterval(tick, 600);
                                                })();
                                            """.trimIndent()
                                            view?.evaluateJavascript(js, null)
                                        }
                                    }
                                    loadUrl(UserPrefs.TARGET_LIVE_CHECK_URL)
                                }
                                webViewRef = wv
                                addView(
                                    wv,
                                    FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}
