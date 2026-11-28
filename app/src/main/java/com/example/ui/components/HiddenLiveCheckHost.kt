package com.example.ui.components

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.data.local.UserPrefs
import org.json.JSONArray
import org.json.JSONObject

private class HiddenLiveCheckBridge(
    private val webView: WebView,
    private val onResult: (liveUids: Set<String>, dieUids: Set<String>, statusText: String) -> Unit
) {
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
fun HiddenLiveCheckHost(
    targetUids: List<String>,
    isChecking: Boolean,
    onResultUpdate: (liveUids: Set<String>, dieUids: Set<String>, statusText: String) -> Unit
) {
    if (!isChecking || targetUids.isEmpty()) return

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

    AndroidView(
        modifier = Modifier.size(1.dp),
        factory = { ctx ->
            FrameLayout(ctx).apply {
                visibility = View.GONE
                val wv = WebView(ctx).apply {
                    if (runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false)) {
                        runCatching {
                            WebViewCompat.setProfile(this, "rc_live_checker")
                            val prof = WebViewCompat.getProfile(this)
                            prof.cookieManager.setAcceptCookie(true)
                            prof.cookieManager.setAcceptThirdPartyCookies(this, true)
                        }
                    }
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        cacheMode = WebSettings.LOAD_DEFAULT
                    }
                    addJavascriptInterface(
                        HiddenLiveCheckBridge(
                            webView = this,
                            onResult = onResultUpdate
                        ),
                        "RchubLiveBridge"
                    )
                    webChromeClient = object : WebChromeClient() {}
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            val uidPayload = targetUids.joinToString("\n")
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
