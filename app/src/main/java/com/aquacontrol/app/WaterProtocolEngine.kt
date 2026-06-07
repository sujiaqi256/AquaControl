package com.aquacontrol.app

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Minimal WebView wrapper for running the WASM-based key derivation function.
 * The water heater protocol requires a WASM module (makeKey) that cannot be
 * easily ported to pure Kotlin. This engine loads the WASM from base64 and
 * exposes the makeKey function via JS evaluation.
 */
class WaterProtocolEngine(context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var ready = false
    private val pending = mutableListOf<() -> Unit>()

    @Volatile
    private var keyResult: ByteArray? = null

    @Volatile
    private var authResult: ByteArray? = null

    @Volatile
    private var authError: String? = null

    private var keyLatch = Object()
    private var authLatch = Object()

    init {
        handler.post { initWebView(context) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView(context: Context) {
        webView = WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccessFromFileURLs = true
            settings.allowUniversalAccessFromFileURLs = true
            addJavascriptInterface(Bridge(), "Bridge")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    view?.evaluateJavascript(WASM_JS) { result ->
                        if (result?.contains("object") == true || result?.contains("function") == true) {
                            view.evaluateJavascript("Bridge.onReady()", null)
                        }
                    }
                }
            }
            loadData("<html><body></body></html>", "text/html", "utf-8")
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun onReady() {
            ready = true
            handler.post {
                pending.forEach { it() }
                pending.clear()
            }
        }

        @JavascriptInterface
        fun onKeyResult(json: String) {
            keyResult = parseJsonBytes(json)
            synchronized(keyLatch) { keyLatch.notify() }
        }

        @JavascriptInterface
        fun onAuthResult(json: String) {
            val parsed = tryParseJsonBytes(json)
            if (parsed != null) {
                authResult = parsed
            } else {
                authError = json
            }
            synchronized(authLatch) { authLatch.notify() }
        }
    }

    /**
     * Derive a 4-byte key from 4 input bytes using the WASM makeKey function.
     * Blocks the calling thread until the result is available.
     */
    fun makeKey(b0: Int, b1: Int, b2: Int, b3: Int): ByteArray? {
        keyResult = null
        val js = """
            (function(){
                try {
                    var inst = _wasmInstance;
                    if (!inst) { Bridge.onKeyResult("[]"); return; }
                    inst.exports.makeKey($b0, $b1, $b2, $b3);
                    var mem = new Uint32Array(inst.exports.memory.buffer);
                    var r = mem[524];
                    var result = [(r>>24)&255, (r>>16)&255, (r>>8)&255, r&255];
                    Bridge.onKeyResult(JSON.stringify(result));
                } catch(e) {
                    Bridge.onKeyResult("[]");
                }
            })()
        """.trimIndent()
        executeJs(js)
        synchronized(keyLatch) {
            try { keyLatch.wait(3000) } catch (_: Exception) {}
        }
        return keyResult
    }

    /**
     * Build an authentication response from a notification byte array and device name.
     * Blocks the calling thread until the result is available.
     */
    fun buildAuthResponse(notifBytes: ByteArray, deviceName: String): ByteArray? {
        authResult = null
        authError = null
        val json = "[${notifBytes.joinToString(",") { (it.toInt() and 0xFF).toString() }}]"
        val js = """
            (function(){
                try {
                    var notif = $json;
                    var name = "$deviceName";
                    var n = notif;
                    var r = n[5];
                    var o0 = n[6], o1 = n[7];
                    var s0 = n[8], s1 = n[9];
                    var counter = (o0 << 8) | o1;
                    var nextCounter = counter + 1;
                    var c = (counter === 65535) ? [1, 0] : [(nextCounter >> 8) & 255, nextCounter & 255];

                    var inst = _wasmInstance;
                    if (!inst) { Bridge.onAuthResult("error: wasm not ready"); return; }
                    inst.exports.makeKey(o0, o1, s0, s1);
                    var mem = new Uint32Array(inst.exports.memory.buffer);
                    var keyVal = mem[524];
                    var u = [(keyVal>>24)&255, (keyVal>>16)&255, (keyVal>>8)&255, keyVal&255];

                    var last4 = name.slice(-4);
                    var l = [];
                    for (var i = 0; i < last4.length; i++) l.push(last4.charCodeAt(i) - 48);
                    var f = [];
                    for (var i = 0; i < 4; i++) f.push(u[i] ^ l[i]);

                    var h = [r, c[0], c[1], f[0], f[1], f[2], f[3], 254, 135, 0, 0, 0, 0, 0, 0];

                    // CRC-8
                    var crc = 27167;
                    for (var i = 0; i < h.length; i++) {
                        crc ^= h[i];
                        for (var j = 0; j < 8; j++) {
                            if ((crc & 1) == 1) { crc >>= 1; crc ^= 40961; }
                            else { crc >>= 1; }
                        }
                    }
                    crc = (crc ^ 117) & 255;

                    var result = [254, 254, 9, 175, crc].concat(h);
                    Bridge.onAuthResult(JSON.stringify(result));
                } catch(e) {
                    Bridge.onAuthResult("error: " + e.toString);
                }
            })()
        """.trimIndent()
        executeJs(js)
        synchronized(authLatch) {
            try { authLatch.wait(3000) } catch (_: Exception) {}
        }
        return authResult
    }

    private fun executeJs(script: String) {
        val run: () -> Unit = { webView?.evaluateJavascript(script, null) }
        if (ready) {
            handler.post(run)
        } else {
            pending.add(run)
        }
    }

    fun destroy() {
        handler.post {
            webView?.destroy()
            webView = null
        }
    }

    companion object {
        private fun parseJsonBytes(json: String): ByteArray? {
            return try {
                val trimmed = json.trim().removePrefix("[").removeSuffix("]")
                if (trimmed.isBlank()) return null
                trimmed.split(",").map { it.trim().toInt().toByte() }.toByteArray()
            } catch (_: Exception) { null }
        }

        private fun tryParseJsonBytes(json: String): ByteArray? {
            return try {
                val trimmed = json.trim().removePrefix("[").removeSuffix("]")
                if (trimmed.isBlank() || trimmed.contains("error")) return null
                trimmed.split(",").map { it.trim().toInt().toByte() }.toByteArray()
            } catch (_: Exception) { null }
        }

        // The WASM JS code embedded directly — no need for waterctl.js asset file
        private val WASM_JS = """
            var _wasmBase64 = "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";

            var _wasmInstance = null;

            async function _initWasm() {
                if (_wasmInstance) return _wasmInstance;
                var binary = Uint8Array.from(atob(_wasmBase64), function(c) { return c.charCodeAt(0); });
                var result = await WebAssembly.instantiate(binary.buffer);
                _wasmInstance = result.instance;
                return result.instance;
            }

            _initWasm().then(function(inst) {
                _wasmInstance = inst;
            });

            "ready";
        """.trimIndent()
    }
}
