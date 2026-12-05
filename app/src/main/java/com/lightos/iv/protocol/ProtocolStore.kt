package com.lightos.iv.protocol

import android.annotation.SuppressLint
import android.content.Context
import android.util.AtomicFile
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.time.LocalDate
import kotlin.coroutines.resume

/** One day's checks, and any meal swapped for another. Named as the owner's web page named them. */
@Serializable
data class DayLog(
    val fasting: Boolean = false,
    val movement: Boolean = false,
    val meal1: Boolean = false,
    val meal2: Boolean = false,
    val meal1Swap: String? = null,
    val meal2Swap: String? = null,
) {
    fun isOn(id: String) = when (id) {
        "fasting" -> fasting
        "movement" -> movement
        "meal1" -> meal1
        "meal2" -> meal2
        else -> false
    }

    fun toggled(id: String) = when (id) {
        "fasting" -> copy(fasting = !fasting)
        "movement" -> copy(movement = !movement)
        "meal1" -> copy(meal1 = !meal1)
        "meal2" -> copy(meal2 = !meal2)
        else -> this
    }

    val done get() = listOf(fasting, movement, meal1, meal2).count { it }
}

@Serializable
data class Biomarker(
    val id: String,
    val date: String,
    val weight: Double? = null,
    val cholesterol: Int? = null,
)

/** Everything kept for the protocol. The same shape as the web page's backup, so either can read the other's. */
@Serializable
data class ProtocolState(
    val startDate: String? = null,
    val twoMinuteMode: Boolean = false,
    val logs: Map<String, DayLog> = emptyMap(),
    val prepChecks: Map<String, Boolean> = emptyMap(),
    val groceryChecks: Map<String, Boolean> = emptyMap(),
    val milestones: Map<String, Boolean> = emptyMap(),
    val biomarkers: List<Biomarker> = emptyList(),
) {
    fun start(): LocalDate = startDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
    fun log(date: LocalDate): DayLog = logs[date.toString()] ?: DayLog()
    fun withLog(date: LocalDate, change: (DayLog) -> DayLog) = copy(logs = logs + (date.toString() to change(log(date))))
}

/**
 * The protocol, kept in one file on the phone. Read once, written in the background after
 * each change, newest wins. A file that can't be read is set aside, never written over.
 */
class ProtocolStore private constructor(context: Context) {
    private val app = context.applicationContext
    private val file = AtomicFile(File(app.filesDir, "protocol.json"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<ProtocolState> = _state.asStateFlow()

    init {
        scope.launch {
            var written = _state.value
            _state.collect { v ->
                if (v == written) return@collect
                runCatching {
                    val out = file.startWrite()
                    try {
                        out.write(json.encodeToString(ProtocolState.serializer(), v).toByteArray(Charsets.UTF_8))
                        file.finishWrite(out)
                    } catch (e: Exception) {
                        file.failWrite(out)
                        throw e
                    }
                }.onSuccess { written = v }
            }
        }
    }

    private fun read(): ProtocolState {
        if (!file.baseFile.exists()) return ProtocolState()
        return runCatching { decode(String(file.readFully(), Charsets.UTF_8)) }.getOrElse {
            runCatching {
                val aside = File(app.filesDir, "unreadable").apply { mkdirs() }
                file.baseFile.copyTo(File(aside, "protocol-${System.currentTimeMillis()}"))
            }
            ProtocolState()
        }
    }

    fun update(change: (ProtocolState) -> ProtocolState) = _state.update(change)

    /** The first time, day 1 is today. */
    fun begin() {
        if (_state.value.startDate == null) update { it.copy(startDate = it.startDate ?: LocalDate.now().toString()) }
    }

    fun export(): String = json.encodeToString(ProtocolState.serializer(), _state.value)

    /**
     * Brings over what the owner checked in the web version of the protocol (10.35.0), once,
     * if there's nothing here yet. It lived in that page's own storage.
     */
    suspend fun bringOverWebVersion() {
        if (file.baseFile.exists() || _state.value != ProtocolState()) return
        if (!File(app.dataDir, "app_webview").exists()) return
        val raw = withContext(Dispatchers.Main) { readWebStorage(app) } ?: return
        val old = runCatching { decode(raw) }.getOrNull() ?: return
        if (_state.value == ProtocolState()) _state.value = old
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

        /** A backup from here or from the web page. Throws when it isn't one. */
        fun decode(raw: String): ProtocolState = json.decodeFromString(ProtocolState.serializer(), raw)

        @Volatile private var instance: ProtocolStore? = null

        fun get(context: Context): ProtocolStore =
            instance ?: synchronized(this) { instance ?: ProtocolStore(context).also { instance = it } }

        @SuppressLint("SetJavaScriptEnabled")
        private suspend fun readWebStorage(context: Context): String? = withTimeoutOrNull(5_000) {
            suspendCancellableCoroutine { done ->
                val web = WebView(context)
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript("localStorage.getItem('sol_6month_protocol_v1')") { result ->
                            val text = runCatching { json.parseToJsonElement(result).jsonPrimitive.contentOrNull }.getOrNull()
                            if (done.isActive) done.resume(text)
                            view.destroy()
                        }
                    }
                }
                done.invokeOnCancellation { web.post { web.destroy() } }
                // The same address as the web version, so its storage is the one read.
                web.loadUrl("file:///android_asset/protocol/index.html")
            }
        }
    }
}
