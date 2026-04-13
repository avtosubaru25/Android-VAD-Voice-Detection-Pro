package com.konovalov.vad.example.websocket

import android.util.Log
import okhttp3.*
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import android.os.Handler
import android.os.Looper

class WebSocketManager(
    private val apiKey: String,
    private val listener: WebSocketListener? = null
) {
    companion object {
        private const val TAG = "WebSocketManager"
        private const val OPENAI_REALTIME_URL = "wss://api.openai.com/v1/realtime?model=gpt-4o-realtime-preview-2024-10-01"
        private const val RECONNECT_DELAY_MS = 3000L
        private const val MAX_RECONNECT_ATTEMPTS = 5
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS) // No timeout for streaming
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val webSocket = AtomicReference<WebSocket?>()
    private val isConnected = AtomicBoolean(false)
    private val isConnecting = AtomicBoolean(false)
    private val reconnectAttempts = AtomicReference(0)
    private val shouldReconnect = AtomicBoolean(true)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var reconnectRunnable: Runnable? = null

    interface WebSocketListener {
        fun onConnected()
        fun onDisconnected()
        fun onTranscriptionReceived(text: String)
        fun onError(error: String)
        fun onAudioReceived(audioData: ByteArray)
    }

    private val webSocketListener = object : okhttp3.WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            Log.d(TAG, "WebSocket connected")
            isConnected.set(true)
            isConnecting.set(false)
            reconnectAttempts.set(0)
            
            // Send session configuration
            sendSessionConfig()
            
            listener?.onConnected()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            Log.d(TAG, "Received text message: $text")
            handleTextMessage(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            Log.d(TAG, "Received binary message: ${bytes.size} bytes")
            listener?.onAudioReceived(bytes.toByteArray())
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, "WebSocket closing: $code $reason")
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, "WebSocket closed: $code $reason")
            isConnected.set(false)
            isConnecting.set(false)
            listener?.onDisconnected()
            
            // Auto-reconnect if not intentionally closed
            if (code != 1000) {
                scheduleReconnect()
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.e(TAG, "WebSocket error", t)
            isConnected.set(false)
            isConnecting.set(false)
            listener?.onError(t.message ?: "WebSocket connection failed")
            
            scheduleReconnect()
        }
    }

    fun connect() {
        if (isConnected.get() || isConnecting.get()) {
            Log.d(TAG, "Already connected or connecting")
            return
        }

        shouldReconnect.set(true)
        isConnecting.set(true)
        Log.d(TAG, "Connecting to OpenAI Realtime API...")

        val request = Request.Builder()
            .url(OPENAI_REALTIME_URL)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("OpenAI-Beta", "realtime=v1")
            .build()

        val ws = client.newWebSocket(request, webSocketListener)
        webSocket.set(ws)
    }

    fun disconnect() {
        Log.d(TAG, "Disconnecting WebSocket")
        shouldReconnect.set(false)
        
        // Cancel any pending reconnection attempts
        reconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        reconnectRunnable = null
        
        webSocket.get()?.close(1000, "Client disconnect")
        webSocket.set(null)
        isConnected.set(false)
        isConnecting.set(false)
        reconnectAttempts.set(0)
    }

    fun isConnected(): Boolean = isConnected.get()
    
    fun isConnecting(): Boolean = isConnecting.get()
    
    fun getConnectionStatus(): String {
        return when {
            isConnected.get() -> "Connected"
            isConnecting.get() -> "Connecting..."
            reconnectAttempts.get() > 0 -> "Reconnecting (${reconnectAttempts.get()}/$MAX_RECONNECT_ATTEMPTS)"
            else -> "Disconnected"
        }
    }

    fun sendAudioData(audioData: ByteArray) {
        if (!isConnected.get()) {
            Log.w(TAG, "WebSocket not connected, cannot send audio")
            return
        }

        val audioEvent = JSONObject().apply {
            put("type", "input_audio_buffer.append")
            put("audio", android.util.Base64.encodeToString(audioData, android.util.Base64.NO_WRAP))
        }

        webSocket.get()?.send(audioEvent.toString())
    }

    fun commitAudioBuffer() {
        if (!isConnected.get()) {
            Log.w(TAG, "WebSocket not connected, cannot commit audio buffer")
            return
        }

        val commitEvent = JSONObject().apply {
            put("type", "input_audio_buffer.commit")
        }

        webSocket.get()?.send(commitEvent.toString())
    }

    fun generateResponse() {
        if (!isConnected.get()) {
            Log.w(TAG, "WebSocket not connected, cannot generate response")
            return
        }

        val responseEvent = JSONObject().apply {
            put("type", "response.create")
            put("response", JSONObject().apply {
                put("modalities", listOf("text"))
                put("instructions", "Please transcribe the audio.")
            })
        }

        webSocket.get()?.send(responseEvent.toString())
    }

    private fun sendSessionConfig() {
        val sessionConfig = JSONObject().apply {
            put("type", "session.update")
            put("session", JSONObject().apply {
                put("modalities", listOf("text", "audio"))
                put("instructions", "You are a helpful assistant that transcribes audio to text.")
                put("voice", "alloy")
                put("input_audio_format", "pcm16")
                put("output_audio_format", "pcm16")
                put("input_audio_transcription", JSONObject().apply {
                    put("model", "whisper-1")
                })
                put("turn_detection", JSONObject().apply {
                    put("type", "server_vad")
                    put("threshold", 0.5)
                    put("prefix_padding_ms", 300)
                    put("silence_duration_ms", 200)
                })
                put("tools", emptyList<Any>())
                put("tool_choice", "none")
                put("temperature", 0.8)
                put("max_response_output_tokens", "inf")
            })
        }

        webSocket.get()?.send(sessionConfig.toString())
        Log.d(TAG, "Session configuration sent")
    }

    private fun handleTextMessage(message: String) {
        try {
            val json = JSONObject(message)
            val type = json.getString("type")
            
            Log.d(TAG, "Received event type: $type")
            
            when (type) {
                "session.created" -> {
                    Log.d(TAG, "Session created successfully")
                }
                "session.updated" -> {
                    Log.d(TAG, "Session updated successfully")
                }
                "input_audio_buffer.committed" -> {
                    Log.d(TAG, "Audio buffer committed")
                }
                "input_audio_buffer.speech_started" -> {
                    Log.d(TAG, "Speech started")
                }
                "input_audio_buffer.speech_stopped" -> {
                    Log.d(TAG, "Speech stopped")
                }
                "conversation.item.input_audio_transcription.completed" -> {
                    val transcript = json.getString("transcript")
                    Log.d(TAG, "Transcription received: $transcript")
                    listener?.onTranscriptionReceived(transcript)
                }
                "response.created" -> {
                    Log.d(TAG, "Response created")
                }
                "response.done" -> {
                    Log.d(TAG, "Response completed")
                }
                "error" -> {
                    val error = json.getJSONObject("error")
                    val errorMessage = error.getString("message")
                    Log.e(TAG, "OpenAI API error: $errorMessage")
                    listener?.onError(errorMessage)
                }
                else -> {
                    Log.d(TAG, "Unhandled event type: $type")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing message: $message", e)
            listener?.onError("Failed to parse server message")
        }
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect.get()) {
            Log.d(TAG, "Reconnection disabled, not scheduling")
            return
        }
        
        val attempts = reconnectAttempts.get()
        if (attempts >= MAX_RECONNECT_ATTEMPTS) {
            Log.e(TAG, "Max reconnection attempts reached")
            listener?.onError("Connection failed after $MAX_RECONNECT_ATTEMPTS attempts")
            shouldReconnect.set(false)
            return
        }

        // Cancel any existing reconnect attempt
        reconnectRunnable?.let { mainHandler.removeCallbacks(it) }
        
        reconnectAttempts.set(attempts + 1)
        val delay = RECONNECT_DELAY_MS * (attempts + 1) // Exponential backoff
        Log.d(TAG, "Scheduling reconnection attempt ${attempts + 1} in ${delay}ms")
        
        reconnectRunnable = Runnable {
            if (!isConnected.get() && shouldReconnect.get()) {
                Log.d(TAG, "Attempting reconnection ${attempts + 1}/$MAX_RECONNECT_ATTEMPTS")
                connect()
            }
        }
        
        mainHandler.postDelayed(reconnectRunnable!!, delay)
    }
}