package com.jarvis.assistant.live

import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.data.JarvisConstants
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

/**
 * Low-latency OkHttp WebSocket client for Gemini Live BidiGenerateContent API.
 * Detects quota/429 responses so LiveVoiceSession can seamlessly rotate to the next free API key.
 */
class GeminiLiveClient(
    private val okHttpClient: OkHttpClient = defaultClient()
) {

    data class FunctionCallItem(val id: String, val name: String, val args: JsonObject)

    interface Listener {
        fun onSetupComplete()
        fun onAudioChunk(pcmBytes: ByteArray)
        fun onInterrupted()
        fun onTurnComplete()
        fun onInputTranscription(text: String)
        fun onToolCalls(calls: List<FunctionCallItem>)
        fun onGoAway()
        fun onClosed(code: Int, reason: String, isQuotaError: Boolean)
        fun onFailure(errorSummary: String, isTransient: Boolean, isQuotaError: Boolean)
    }

    private val gson = Gson()
    private var webSocket: WebSocket? = null

    fun connect(
        apiKey: String,
        modelId: String,
        voiceName: String,
        systemInstruction: String,
        includeTools: Boolean,
        listener: Listener
    ) {
        val url = "${JarvisConstants.GEMINI_WS_ENDPOINT}?key=$apiKey"
        val request = Request.Builder().url(url).build()
        DebugLogger.updateWsStatus("connecting")

        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                DebugLogger.updateWsStatus("open")
                val setupPayload = buildSetupPayload(modelId, voiceName, systemInstruction, includeTools)
                ws.send(gson.toJson(setupPayload))
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleJsonMessage(text, listener)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                handleJsonMessage(bytes.utf8(), listener)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(code, reason)
                val quota = isQuotaReason(code, reason)
                DebugLogger.updateWsStatus("closed:$code")
                listener.onClosed(code, reason, quota)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                val quota = isQuotaReason(code, reason)
                DebugLogger.updateWsStatus("closed:$code")
                listener.onClosed(code, reason, quota)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                val httpCode = response?.code
                val msg = when {
                    httpCode != null -> "http $httpCode"
                    !t.message.isNullOrBlank() -> t.message!!.take(40).lowercase()
                    else -> "socket failed"
                }
                val isQuota = httpCode == 429 || msg.contains("quota") || msg.contains("resource_exhausted")
                val isTransient = httpCode == null || httpCode >= 500 || isQuota
                DebugLogger.updateWsStatus("fail:$msg")
                DebugLogger.e("WS", "Failure: $msg (quota=$isQuota)")
                listener.onFailure(msg, isTransient, isQuota)
            }
        })
    }

    fun sendAudioChunk(pcmBytes: ByteArray) {
        val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
        val audio = JsonObject().apply {
            addProperty("mimeType", "audio/pcm;rate=16000")
            addProperty("data", b64)
        }
        val root = JsonObject().apply {
            add("realtimeInput", JsonObject().apply { add("audio", audio) })
        }
        webSocket?.send(gson.toJson(root))
    }

    fun sendClientUserText(text: String) {
        val part = JsonObject().apply { addProperty("text", text) }
        val turn = JsonObject().apply {
            addProperty("role", "user")
            add("parts", JsonArray().apply { add(part) })
        }
        val root = JsonObject().apply {
            add("clientContent", JsonObject().apply {
                add("turns", JsonArray().apply { add(turn) })
                addProperty("turnComplete", true)
            })
        }
        webSocket?.send(gson.toJson(root))
    }

    fun sendToolResponses(responses: List<Pair<FunctionCallItem, JsonObject>>) {
        val list = JsonArray()
        for ((call, resultObj) in responses) {
            list.add(JsonObject().apply {
                if (call.id.isNotEmpty()) addProperty("id", call.id)
                addProperty("name", call.name)
                add("response", JsonObject().apply { add("result", resultObj) })
            })
        }
        val root = JsonObject().apply {
            add("toolResponse", JsonObject().apply { add("functionResponses", list) })
        }
        webSocket?.send(gson.toJson(root))
    }

    fun close(code: Int = 1000, reason: String = "done") {
        val ws = webSocket
        webSocket = null
        ws?.close(code, reason)
    }

    private fun handleJsonMessage(raw: String, listener: Listener) {
        val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return

        if (root.has("setupComplete")) {
            DebugLogger.updateWsStatus("live")
            listener.onSetupComplete()
        }
        if (root.has("goAway")) listener.onGoAway()

        if (root.has("toolCall")) {
            val calls = parseToolCalls(root.getAsJsonObject("toolCall"))
            if (calls.isNotEmpty()) listener.onToolCalls(calls)
        }

        if (root.has("serverContent")) {
            val sc = root.getAsJsonObject("serverContent")
            if (sc.has("interrupted") && sc.get("interrupted").asBoolean) listener.onInterrupted()
            if (sc.has("inputTranscription")) {
                val txt = sc.getAsJsonObject("inputTranscription").get("text")?.asString.orEmpty()
                if (txt.isNotBlank()) listener.onInputTranscription(txt)
            }
            if (sc.has("modelTurn")) {
                val parts = sc.getAsJsonObject("modelTurn").getAsJsonArray("parts")
                if (parts != null) {
                    for (el in parts) {
                        val partObj = el.asJsonObject
                        if (partObj.has("inlineData")) {
                            val inline = partObj.getAsJsonObject("inlineData")
                            val mime = inline.get("mimeType")?.asString.orEmpty()
                            val data = inline.get("data")?.asString.orEmpty()
                            if (mime.startsWith("audio/pcm") && data.isNotEmpty()) {
                                listener.onAudioChunk(Base64.decode(data, Base64.DEFAULT))
                            }
                        }
                    }
                }
            }
            if (sc.has("turnComplete") && sc.get("turnComplete").asBoolean) listener.onTurnComplete()
        }
    }

    private fun parseToolCalls(toolCall: JsonObject): List<FunctionCallItem> {
        val arr = toolCall.getAsJsonArray("functionCalls") ?: return emptyList()
        val result = ArrayList<FunctionCallItem>(arr.size())
        for (el in arr) {
            val obj = el.asJsonObject
            val id = obj.get("id")?.asString.orEmpty()
            val name = obj.get("name")?.asString.orEmpty()
            val args = obj.getAsJsonObject("args") ?: JsonObject()
            if (name.isNotEmpty()) result.add(FunctionCallItem(id, name, args))
        }
        return result
    }

    private fun buildSetupPayload(
        modelId: String,
        voiceName: String,
        systemInstructionText: String,
        includeTools: Boolean
    ): JsonObject {
        val generationConfig = JsonObject().apply {
            add("responseModalities", JsonArray().apply { add("AUDIO") })
            add("speechConfig", JsonObject().apply {
                add("voiceConfig", JsonObject().apply {
                    add("prebuiltVoiceConfig", JsonObject().apply {
                        addProperty("voiceName", voiceName)
                    })
                })
            })
        }

        val setup = JsonObject().apply {
            addProperty("model", modelId.ifBlank { JarvisConstants.DEFAULT_GEMINI_MODEL })
            add("generationConfig", generationConfig)
            if (systemInstructionText.isNotBlank()) {
                add("systemInstruction", JsonObject().apply {
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", systemInstructionText) })
                    })
                })
            }
            add("realtimeInputConfig", JsonObject().apply {
                add("automaticActivityDetection", JsonObject().apply {
                    addProperty("disabled", false)
                    addProperty("silenceDurationMs", 650)
                })
            })
            add("inputAudioTranscription", JsonObject())
            if (includeTools) {
                add("tools", JsonArray().apply {
                    add(JsonObject().apply {
                        add("functionDeclarations", ToolDeclarations.buildFunctionDeclarations())
                    })
                })
            }
        }
        return JsonObject().apply { add("setup", setup) }
    }

    private fun isQuotaReason(code: Int, reason: String): Boolean {
        val r = reason.lowercase()
        return code == 1013 || code == 1008 || r.contains("quota") || r.contains("429") || r.contains("resource_exhausted")
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()

        suspend fun testConnection(apiKey: String, modelId: String): Boolean {
            val trimmed = apiKey.trim()
            if (trimmed.isEmpty()) return false
            val result = CompletableDeferred<Boolean>()
            val client = GeminiLiveClient()
            client.connect(
                apiKey = trimmed,
                modelId = modelId,
                voiceName = JarvisConstants.DEFAULT_VOICE,
                systemInstruction = "",
                includeTools = false,
                listener = object : Listener {
                    override fun onSetupComplete() { result.complete(true) }
                    override fun onAudioChunk(pcmBytes: ByteArray) {}
                    override fun onInterrupted() {}
                    override fun onTurnComplete() {}
                    override fun onInputTranscription(text: String) {}
                    override fun onToolCalls(calls: List<FunctionCallItem>) {}
                    override fun onGoAway() {}
                    override fun onClosed(code: Int, reason: String, isQuotaError: Boolean) { result.complete(false) }
                    override fun onFailure(errorSummary: String, isTransient: Boolean, isQuotaError: Boolean) { result.complete(false) }
                }
            )
            val ok = withTimeoutOrNull(9_000L) { result.await() } ?: false
            client.close()
            return ok
        }
    }
}
