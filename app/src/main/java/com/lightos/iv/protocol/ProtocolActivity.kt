package com.lightos.iv.protocol

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts

/**
 * The owner's 6-Month Protocol, the whole page as they wrote it, opened from Today.
 * It lives in the app (assets/protocol), works offline, and keeps its checks in the
 * page's own storage on this phone. Back closes it.
 */
class ProtocolActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var pending: ValueCallback<Array<Uri>>? = null

    private val pick = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        pending?.onReceiveValue(uri?.let { arrayOf(it) } ?: emptyArray())
        pending = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = true
            webViewClient = object : WebViewClient() {}
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
                ): Boolean {
                    pending?.onReceiveValue(null)
                    pending = callback
                    pick.launch("*/*")
                    return true
                }
            }
            loadUrl("file:///android_asset/protocol/index.html")
        }
        setContentView(web)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finish()
        })
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
