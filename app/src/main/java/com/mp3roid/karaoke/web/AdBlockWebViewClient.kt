package com.mp3roid.karaoke.web

import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

class AdBlockWebViewClient(private val context: Context) : WebViewClient() {

    private val blockedDomains = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "googletagmanager.com",
        "google-analytics.com",
        "facebook.com/tr",
        "facebook.net",
        "adservice.google.com",
        "youtube.com/ads",
        "youtube.com/pagead",
        "youtube.com/ptracking",
        "youtube.com/api/stats/ads",
        "serving-sys.com",
        "adnxs.com",
        "outbrain.com",
        "taboola.com",
        "moatads.com",
        "scorecardresearch.com"
    )

    private val blockedKeywords = listOf(
        "pagead", "ads?", "advert", "tracking", "analytics", "/shorts/"
    )

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString().lowercase()
        if (isBlocked(url)) {
            return emptyResponse()
        }
        return super.shouldInterceptRequest(view, request)
    }

    @Deprecated("Deprecated in Java")
    override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? {
        if (isBlocked(url.lowercase())) {
            return emptyResponse()
        }
        return super.shouldInterceptRequest(view, url)
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        // Block Shorts navigation entirely
        if (url.contains("/shorts/")) return true
        return false
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        // For a kids app: do not ignore SSL errors silently; cancel.
        handler.cancel()
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        // Hide ad containers via JS
        view.evaluateJavascript(
            "(function(){" +
                "var s=document.createElement('style');" +
                "s.innerHTML='ytd-ad-slot-renderer,ytd-banner-promo-renderer,.ytp-ad-module,.video-ads{display:none!important;}';" +
                "document.head.appendChild(s);" +
                "})()", null
        )
    }

    private fun isBlocked(url: String): Boolean {
        if (blockedDomains.any { url.contains(it) }) return true
        // Block shorts paths
        if (url.contains("/shorts/")) return true
        return false
    }

    private fun emptyResponse(): WebResourceResponse {
        return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
    }
}