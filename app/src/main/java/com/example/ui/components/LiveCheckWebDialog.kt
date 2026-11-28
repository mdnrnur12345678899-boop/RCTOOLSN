package com.example.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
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
        webView.post { onStatusUpdate(status) }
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
                            contentDescription = "Live Check View",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "Live UID Check (Auto View)",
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
                                contentDescription = "Close"
                            )
                        }
                    }
                }

                // Result pills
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
                                        Icon(Icons.Filled.CheckCircle, "LIVE", tint = fg, modifier = Modifier.size(13.dp))
                                    } else if (isDie) {
                                        Icon(Icons.Filled.Cancel, "DIE", tint = fg, modifier = Modifier.size(13.dp))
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
                                        color = fg,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                // Visible WebView loading dongvanfb.net/check_live_uid/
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
                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            val quotedUids = JSONObject.quote(uidPayload)
                                            val js = """
                                                (function() {
                                                    window._rchubTargetUidText = $quotedUids;
                                                    if (window._rchubCheckedRunning) return;
                                                    window._rchubCheckedRunning = true;

                                                    function setInputValue(el, val) {
                                                        if (!el) return;
                                                        el.focus();
                                                        var setter = Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype, 'value')?.set ||
                                                                     Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value')?.set;
                                                        if (setter) {
                                                            setter.call(el, val);
                                                        } else {
                                                            el.value = val;
                                                        }
                                                        el.dispatchEvent(new Event('input', { bubbles: true }));
                                                        el.dispatchEvent(new Event('change', { bubbles: true }));
                                                        el.dispatchEvent(new Event('keyup', { bubbles: true }));
                                                        el.dispatchEvent(new Event('blur', { bubbles: true }));
                                                    }

                                                    function triggerClick(el) {
                                                        if (!el) return;
                                                        el.focus();
                                                        var opts = { bubbles: true, cancelable: true, view: window };
                                                        try { el.dispatchEvent(new PointerEvent('pointerdown', opts)); } catch(e){}
                                                        try { el.dispatchEvent(new MouseEvent('mousedown', opts)); } catch(e){}
                                                        try { el.dispatchEvent(new MouseEvent('pointerup', opts)); } catch(e){}
                                                        try { el.dispatchEvent(new MouseEvent('mouseup', opts)); } catch(e){}
                                                        try { el.click(); } catch(e){}
                                                        try {
                                                            if (window.jQuery && window.jQuery(el).length) {
                                                                window.jQuery(el).trigger('click');
                                                            }
                                                        } catch(e){}
                                                    }

                                                    function findInputTextarea() {
                                                        var areas = document.querySelectorAll('textarea');
                                                        if (areas.length > 0) return areas[0];
                                                        return document.querySelector('input[type="text"], input[type="search"]');
                                                    }

                                                    function findCheckLiveButton() {
                                                        var els = document.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"]');
                                                        for (var i = 0; i < els.length; i++) {
                                                            var el = els[i];
                                                            var txt = (el.innerText || el.textContent || el.value || '').replace(/\s+/g, ' ').trim().toLowerCase();
                                                            if (txt === 'check live' || txt.includes('check live')) {
                                                                return el;
                                                            }
                                                        }
                                                        for (var i = 0; i < els.length; i++) {
                                                            var el = els[i];
                                                            var txt = (el.innerText || el.textContent || el.value || '').replace(/\s+/g, ' ').trim().toLowerCase();
                                                            if (txt.includes('live') || txt.includes('check')) {
                                                                return el;
                                                            }
                                                        }
                                                        return document.querySelector('button[type="submit"], input[type="submit"], .btn-success, .btn-primary');
                                                    }

                                                    function findOutputBoxes() {
                                                        var inputEl = findInputTextarea();
                                                        var areas = document.querySelectorAll('textarea');
                                                        var outputAreas = [];
                                                        for (var i = 0; i < areas.length; i++) {
                                                            if (areas[i] !== inputEl) {
                                                                outputAreas.push(areas[i]);
                                                            }
                                                        }
                                                        var liveText = '';
                                                        var dieText = '';
                                                        if (outputAreas.length >= 1) liveText = outputAreas[0].value || outputAreas[0].innerText || '';
                                                        if (outputAreas.length >= 2) dieText = outputAreas[1].value || outputAreas[1].innerText || '';

                                                        if (!liveText || !dieText) {
                                                            var pres = document.querySelectorAll('pre, div, span');
                                                            for (var p = 0; p < pres.length; p++) {
                                                                var ptxt = pres[p].innerText || '';
                                                                if (ptxt.length > 3 && !liveText && (pres[p].id.toLowerCase().includes('live') || pres[p].className.toLowerCase().includes('live'))) {
                                                                    liveText = ptxt;
                                                                }
                                                                if (ptxt.length > 3 && !dieText && (pres[p].id.toLowerCase().includes('die') || pres[p].className.toLowerCase().includes('die'))) {
                                                                    dieText = ptxt;
                                                                }
                                                            }
                                                        }

                                                        return { liveText: liveText, dieText: dieText };
                                                    }

                                                    function extractUids(txt) {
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

                                                    var attempts = 0;
                                                    var timer = setInterval(function() {
                                                        attempts++;
                                                        var inp = findInputTextarea();
                                                        if (inp && window._rchubTargetUidText) {
                                                            if ((inp.value || '').trim() !== window._rchubTargetUidText.trim()) {
                                                                setInputValue(inp, window._rchubTargetUidText);
                                                            }
                                                            if ((inp.value || '').trim() === window._rchubTargetUidText.trim()) {
                                                                window._rchubFilled = true;
                                                            }
                                                        }

                                                        if (window._rchubFilled && !window._rchubClicked) {
                                                            var btn = findCheckLiveButton();
                                                            if (btn) {
                                                                window._rchubClicked = true;
                                                                setTimeout(function() { triggerClick(btn); }, 500);
                                                            }
                                                        }

                                                        var res = findOutputBoxes();
                                                        var liveUids = extractUids(res.liveText);
                                                        var dieUids = extractUids(res.dieText);

                                                        if (liveUids.length > 0 || dieUids.length > 0 || attempts > 25) {
                                                            if (window.RchubLiveBridge) {
                                                                window.RchubLiveBridge.reportResults(
                                                                    JSON.stringify(liveUids),
                                                                    JSON.stringify(dieUids),
                                                                    "LIVE: " + liveUids.length + "  •  DIE: " + dieUids.length
                                                                );
                                                            }
                                                            if (liveUids.length > 0 || dieUids.length > 0 || attempts > 35) {
                                                                clearInterval(timer);
                                                            }
                                                        }
                                                    }, 400);
                                                })();
                                            """.trimIndent()
                                            view?.evaluateJavascript(js, null)
                                        }
                                    }
                                    loadUrl(UserPrefs.TARGET_LIVE_CHECK_URL)
                                }
                                webViewRef = wv
                                addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                            }
                        }
                    )
                }
            }
        }
    }
}
