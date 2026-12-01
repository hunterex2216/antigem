package ai.antigem.archer

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import ai.antigem.data.jarvis.JarvisPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

private const val TAG = "MultimodalLiveService"
private const val PREFS_ARCHER = "archer_ai_live_prefs"
private const val KEY_ARCHER_API_KEY = "archer_gemini_api_key"

class MultimodalLiveService(
    val context: Context,
    private val onLiveSpokenChunkOrReply: (textChunk: String, isFinalTurn: Boolean) -> Unit = { _, _ -> },
    private val onExecuteLiveActionTag: (userUtterance: String, rawAiResponse: String) -> Unit = { _, _ -> },
    private val onBargeInInterruptRequested: () -> Unit = {},
    private val onUserTranscript: (String) -> Unit = {}
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(MultimodalLiveSessionState())
    val state: StateFlow<MultimodalLiveSessionState> = _state.asStateFlow()

    @Volatile
    private var latestCameraBitmap: Bitmap? = null

    @Volatile
    private var latestScreenBitmap: Bitmap? = null

    private var framePumpJob: Job? = null
    private var audioRecordPumpJob: Job? = null
    private var audioPlaybackPumpJob: Job? = null
    private var activeWebSocket: WebSocket? = null

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    private val audioTrackLock = Any()
    private var liveOutputAudioTrack: AudioTrack? = null
    private val pcmPlaybackQueue = ConcurrentLinkedQueue<ByteArray>()
    @Volatile
    private var lastAudioChunkPlayedAtMs: Long = 0L

    private var liveModelCandidates: List<String> = listOf(
        "models/gemini-2.0-flash-exp",
        "models/gemini-2.5-flash-native-audio-preview",
        "models/gemini-3.8-live"
    )
    @Volatile private var modelIndex = 0
    private val wsBidiModel: String get() = liveModelCandidates[modelIndex.coerceIn(0, liveModelCandidates.size - 1)]
    @Volatile private var setupDone = false

    @Volatile private var activePersonality: AgentPersonalityPreset = AgentPersonalityPreset.CORE_JARVIS_BOSS
    @Volatile private var activeVoicePreset: AgentVoicePreset = AgentVoicePreset.CHARON_MALE
    @Volatile private var customPersonalityPrompt: String = ""
    @Volatile private var userApiKey: String = ""

    private var mcpBridgeJob: Job? = null

    init {
        MultimodalAgentBridge.attachLiveService(context, this)
        scope.launch { ArcherMultimodalMcpServer.start(context) }
        mcpBridgeJob = scope.launch {
            MultimodalAgentBridge.commands.collect { cmd ->
                when (cmd) {
                    is MultimodalBridgeCommand.Speak -> handleMcpBridgeSpeakCommand(cmd)
                }
            }
        }
        val prefs = context.getSharedPreferences(PREFS_ARCHER, Context.MODE_PRIVATE)
        userApiKey = prefs.getString(KEY_ARCHER_API_KEY, "") ?: ""
    }

    fun saveUserApiKey(key: String) {
        val clean = key.trim()
        userApiKey = clean
        context.getSharedPreferences(PREFS_ARCHER, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ARCHER_API_KEY, clean)
            .apply()
    }

    fun getEffectiveApiKey(): String {
        if (userApiKey.isNotBlank()) return userApiKey
        val jarvisKey = JarvisPreferences.ttsApiKey.value.trim()
        if (jarvisKey.isNotBlank()) return jarvisKey
        return ""
    }

    fun updateVoicePreset(voicePreset: AgentVoicePreset, reconnectIfActive: Boolean = true) {
        activeVoicePreset = voicePreset
        _state.value = _state.value.copy(activeVoiceName = voicePreset.liveVoiceName)
        if (reconnectIfActive && _state.value.isLiveActive) {
            connectDirectBidiWebSocketIfPossible()
        }
    }

    fun updatePersonality(preset: AgentPersonalityPreset, customPrompt: String = "") {
        activePersonality = preset
        customPersonalityPrompt = customPrompt.trim()
    }

    fun startLiveSession(customApiKey: String = "") {
        if (customApiKey.isNotBlank()) {
            saveUserApiKey(customApiKey)
        }
        val key = getEffectiveApiKey()
        if (key.isBlank()) {
            _state.value = _state.value.copy(
                isLiveActive = false,
                statusTextBn = "Gemini API Key প্রয়োজন — সেটিংসে গিয়ে Key দিন"
            )
            onLiveSpokenChunkOrReply("Gemini API Key প্রয়োজন। দয়া করে সেটিংসে গিয়ে আপনার Gemini API Key দিন।", false)
            return
        }

        scope.launch { ArcherMultimodalMcpServer.start(context) }
        modelIndex = 0
        setupDone = false

        val screenReady = ScreenCaptureSessionBus.isPermanentlyReady()
        _state.value = _state.value.copy(
            isLiveActive = true,
            isConnecting = true,
            isScreenShareActive = screenReady,
            liveModelName = wsBidiModel,
            statusTextBn = "Gemini Live কানেক্ট হচ্ছে..."
        )

        connectDirectBidiWebSocketIfPossible()
        startAudioPlaybackPump()
        startRealTimeAudioRecordPump()
        startFrameCapturePump()
    }

    fun stopLiveSession(customStatusBn: String = "গ্লোবে ট্যাপ করে কথা বলুন") {
        framePumpJob?.cancel()
        framePumpJob = null
        audioRecordPumpJob?.cancel()
        audioRecordPumpJob = null
        audioPlaybackPumpJob?.cancel()
        audioPlaybackPumpJob = null
        stopAndFlushLiveAudioTrack()
        disconnectWebSocket()

        _state.value = _state.value.copy(
            isLiveActive = false,
            isConnecting = false,
            isWebSocketConnected = false,
            isMicRecording = false,
            isAudioPlaying = false,
            isThinking = false,
            rmsLevel = 0f,
            statusTextBn = customStatusBn
        )
    }

    fun toggleMic(): Boolean {
        val next = !_state.value.isMicRecording
        _state.value = _state.value.copy(isMicRecording = next)
        if (next && _state.value.isLiveActive && (audioRecordPumpJob == null || audioRecordPumpJob?.isActive != true)) {
            startRealTimeAudioRecordPump()
        }
        return next
    }

    fun toggleSpeaker(): Boolean {
        val next = !_state.value.isSpeakerMuted
        _state.value = _state.value.copy(isSpeakerMuted = next)
        if (next) {
            stopAndFlushLiveAudioTrack()
        }
        return next
    }

    fun toggleScreenShare(): Boolean {
        val next = !_state.value.isScreenShareActive
        _state.value = _state.value.copy(isScreenShareActive = next)
        if (next && !ScreenCaptureSessionBus.isPermanentlyReady()) {
            ScreenCaptureSessionBus.requestOneTimeScreenCapturePermission()
        }
        return next
    }

    fun toggleCameraStream(): Boolean {
        val next = !_state.value.isCameraStreamEnabled
        _state.value = _state.value.copy(isCameraStreamEnabled = next)
        return next
    }

    fun updateLatestCameraFrame(bitmap: Bitmap) {
        latestCameraBitmap = bitmap
    }

    suspend fun ensureLiveReadyForMcpBridge(unmuteMic: Boolean): Boolean {
        if (!_state.value.isLiveActive) {
            startLiveSession()
        }
        if (unmuteMic && !_state.value.isMicRecording) {
            _state.value = _state.value.copy(isMicRecording = true)
        }
        return withTimeoutOrNull(6500L) {
            while (_state.value.isLiveActive && !_state.value.isWebSocketConnected) {
                delay(120L)
            }
            _state.value.isWebSocketConnected
        } ?: false
    }

    private fun connectDirectBidiWebSocketIfPossible() {
        val apiKey = getEffectiveApiKey()
        if (apiKey.isBlank()) {
            _state.value = _state.value.copy(
                isConnecting = false,
                statusTextBn = "Gemini API Key দিন"
            )
            return
        }

        val wsUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        disconnectWebSocket()
        setupDone = false

        val request = Request.Builder().url(wsUrl).build()
        activeWebSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                activeWebSocket = webSocket
                _state.value = _state.value.copy(
                    isConnecting = false,
                    isWebSocketConnected = true,
                    liveModelName = wsBidiModel,
                    statusTextBn = "লাইভ সংযুক্ত ($wsBidiModel)"
                )
                webSocket.send(buildSetupJson())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.isNotBlank()) handleIncomingWebSocketJson(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val t = runCatching { bytes.utf8() }.getOrDefault("")
                if (t.trimStart().startsWith("{")) handleIncomingWebSocketJson(t)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                handleSocketDown(webSocket, t.message ?: "Network error")
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                runCatching { webSocket.close(code, reason) }
                handleSocketDown(webSocket, "$code $reason")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleSocketDown(webSocket, "$code $reason")
            }
        })
    }

    private fun handleSocketDown(ws: WebSocket, reason: String) {
        if (ws !== activeWebSocket) return
        val wasSetup = setupDone
        setupDone = false
        activeWebSocket = null
        _state.value = _state.value.copy(
            isWebSocketConnected = false,
            isAudioPlaying = false,
            rmsLevel = 0f
        )
        stopAndFlushLiveAudioTrack()
        if (!_state.value.isLiveActive) return

        Log.w(TAG, "Gemini Live WebSocket disconnected: $reason")
        scope.launch {
            if (!wasSetup && modelIndex < liveModelCandidates.size - 1) {
                modelIndex++
            }
            delay(1200L)
            if (_state.value.isLiveActive && activeWebSocket == null) {
                connectDirectBidiWebSocketIfPossible()
            }
        }
    }

    private fun disconnectWebSocket() {
        try {
            activeWebSocket?.close(1000, "Normal closure")
        } catch (_: Exception) {}
        activeWebSocket = null
    }

    private fun buildSetupJson(): String = JSONObject().apply {
        put("setup", JSONObject().apply {
            put("model", wsBidiModel)
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().put("AUDIO"))
                put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", activeVoicePreset.liveVoiceName))))
            })
            val systemPrompt = (customPersonalityPrompt.ifBlank { activePersonality.systemPrompt }) +
                "\n\nYou are Archer AI, the voice and vision assistant front-end of AntiGem Android. You speak natural Bengali and English aloud.\n" +
                "STRICT ROUTING RULES:\n" +
                "1. NORMAL CHAT: For casual conversation, greetings, or general knowledge questions that do not require tools, files, coding, or phone actions, answer directly and naturally.\n" +
                "2. AGENT TASKS (coding, files, Google Drive, terminal, browser, research, creating/editing anything): NEVER pretend to do the work yourself. Immediately call `delegate_to_antigem_agent` with `mode=\"async_task\"` (and `is_coding=true` if code/programming/file editing is involved), and tell the user briefly in Bengali: 'আচ্ছা অপেক্ষা করুন, আমি এন্টিজেম এজেন্টকে নির্দেশ দিচ্ছি। এজেন্ট ফিরে এসে রেসপন্স করলে আপনাকে আপডেট দিচ্ছি।'\n" +
                "3. DEVICE / APP / UI CONTROL (tapping, swiping, opening apps, controlling phone settings, screen automation): Immediately call `delegate_to_antigem_agent` with `mode=\"direct_control\"` and `is_coding=false`. Do NOT give your own answer or instructions—hand over directly to the AntiGem agent and let the agent speak and respond through you."
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            put("tools", JSONArray().put(JSONObject().put("functionDeclarations", buildLiveToolsDeclarations())))
            put("inputAudioTranscription", JSONObject())
            put("outputAudioTranscription", JSONObject())
        })
    }.toString()

    private fun buildLiveToolsDeclarations(): JSONArray = JSONArray().apply {
        put(JSONObject().apply {
            put("name", "delegate_to_antigem_agent")
            put("description", "Send any real task, coding request, Google Drive/file/terminal operation, or device/UI control command to the main AntiGem autonomous agent.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().apply {
                    put("task", JSONObject().put("type", "STRING").put("description", "Clear description of the user's request for the AntiGem agent."))
                    put("mode", JSONObject().put("type", "STRING").put("description", "async_task for background/agent tasks, or direct_control for device/UI control."))
                    put("is_coding", JSONObject().put("type", "BOOLEAN").put("description", "True if the task involves writing, editing, or viewing code."))
                })
                put("required", JSONArray().put("task").put("mode"))
            })
        })
        put(JSONObject().apply {
            put("name", "multimodal_see_screen")
            put("description", "Inspect the Android screen for visible UI elements, text, and visual content.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().put("mode", JSONObject().put("type", "STRING").put("description", "auto, fast_ui_tree, or live_screen")))
            })
        })
        put(JSONObject().apply {
            put("name", "android_action")
            put("description", "Perform a navigation or gesture action: tap, swipe, back, or home.")
            put("parameters", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().apply {
                    put("action", JSONObject().put("type", "STRING").put("description", "tap, swipe, back, or home"))
                    put("x", JSONObject().put("type", "INTEGER").put("description", "X coordinate"))
                    put("y", JSONObject().put("type", "INTEGER").put("description", "Y coordinate"))
                })
                put("required", JSONArray().put("action"))
            })
        })
    }

    private fun handleIncomingWebSocketJson(jsonString: String) {
        try {
            val root = JSONObject(jsonString)
            if (root.has("setupComplete")) {
                setupDone = true
                _state.value = _state.value.copy(statusTextBn = "কথা বলুন — শুনছি...")
                return
            }

            val serverContent = root.optJSONObject("serverContent")
            if (serverContent != null) {
                if (serverContent.optBoolean("interrupted", false)) {
                    stopAndFlushLiveAudioTrack()
                    onBargeInInterruptRequested()
                    _state.value = _state.value.copy(isAudioPlaying = false, isThinking = false)
                    return
                }

                val modelTurn = serverContent.optJSONObject("modelTurn")
                if (modelTurn != null) {
                    val parts = modelTurn.optJSONArray("parts")
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val part = parts.optJSONObject(i) ?: continue
                            val inlineData = part.optJSONObject("inlineData")
                            if (inlineData != null) {
                                val mime = inlineData.optString("mimeType", "")
                                if (mime.startsWith("audio/pcm")) {
                                    val b64 = inlineData.optString("data", "")
                                    if (b64.isNotBlank()) {
                                        val pcm = Base64.decode(b64, Base64.NO_WRAP)
                                        if (pcm.isNotEmpty() && !_state.value.isSpeakerMuted) {
                                            pcmPlaybackQueue.offer(pcm)
                                            _state.value = _state.value.copy(
                                                isAudioPlaying = true,
                                                receivedAudioChunks = _state.value.receivedAudioChunks + 1
                                            )
                                        }
                                    }
                                }
                            }

                            val text = part.optString("text", "")
                            if (text.isNotBlank()) {
                                _state.value = _state.value.copy(aiTranscript = text)
                                onLiveSpokenChunkOrReply(text, false)
                            }
                        }
                    }
                }

                val inputTranscription = serverContent.optJSONObject("inputTranscription")
                if (inputTranscription != null) {
                    val userText = inputTranscription.optString("text", "").trim()
                    if (userText.isNotBlank()) {
                        _state.value = _state.value.copy(userTranscript = userText)
                        MultimodalAgentBridge.onUserPartialTranscript(userText)
                    }
                }

                val outputTranscription = serverContent.optJSONObject("outputTranscription")
                if (outputTranscription != null) {
                    val aiText = outputTranscription.optString("text", "").trim()
                    if (aiText.isNotBlank()) {
                        _state.value = _state.value.copy(aiTranscript = aiText)
                    }
                }

                val turnComplete = serverContent.optBoolean("turnComplete", false)
                if (turnComplete) {
                    _state.value = _state.value.copy(isThinking = false)
                    val latestUser = _state.value.userTranscript.trim()
                    if (latestUser.isNotBlank()) {
                        MultimodalAgentBridge.onUserFinalTranscript(latestUser)
                    }
                }
            }

            val toolCall = root.optJSONObject("toolCall")
            if (toolCall != null) {
                handleLiveToolCall(toolCall)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error handling incoming WS JSON: ${e.message}")
        }
    }

    private fun handleLiveToolCall(toolCall: JSONObject) {
        val functionCalls = toolCall.optJSONArray("functionCalls") ?: return
        scope.launch {
            val responses = JSONArray()
            for (i in 0 until functionCalls.length()) {
                val call = functionCalls.optJSONObject(i) ?: continue
                val callId = call.optString("id", "")
                val name = call.optString("name", "")
                val args = call.optJSONObject("args") ?: JSONObject()

                val result = when (name) {
                    "delegate_to_antigem_agent" -> {
                        val task = args.optString("task", "").trim()
                        val mode = args.optString("mode", "async_task")
                        val isCoding = args.optBoolean("is_coding", false)
                        MultimodalAgentBridge.dispatchToAgent(task = task, mode = mode, isCoding = isCoding)
                        if (mode == "direct_control") {
                            JSONObject()
                                .put("status", "handed_over_to_agent")
                                .put("instruction", "Direct device control handed over to AntiGem agent. Do not speak unless the agent asks you to.")
                        } else {
                            JSONObject()
                                .put("status", "dispatched_to_agent")
                                .put("instruction", "Task dispatched to AntiGem agent. Tell the user briefly in Bengali that the agent has started and you will update them when the agent responds.")
                        }
                    }
                    "multimodal_see_screen" -> {
                        val mode = args.optString("mode", "auto")
                        val vision = FastVisionRouter.captureScreen(mode)
                        vision.toJson(includeBase64Field = false)
                    }
                    "android_action" -> {
                        val action = args.optString("action", "").lowercase()
                        val acc = ai.antigem.data.automation.AutomationAccessibilityService.instance
                        if (acc == null) {
                            JSONObject().put("status", "error").put("reason", "Accessibility service is not enabled")
                        } else {
                            val ok = when (action) {
                                "back" -> acc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                                "home" -> acc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
                                "tap" -> {
                                    val x = args.optInt("x", 540).toFloat()
                                    val y = args.optInt("y", 1000).toFloat()
                                    val path = android.graphics.Path().apply { moveTo(x, y) }
                                    acc.gesture(path, 60L)
                                }
                                "swipe" -> {
                                    val x = args.optInt("x", 540).toFloat()
                                    val y = args.optInt("y", 1400).toFloat()
                                    val path = android.graphics.Path().apply {
                                        moveTo(x, y)
                                        lineTo(x, (y - 600f).coerceAtLeast(100f))
                                    }
                                    acc.gesture(path, 320L)
                                }
                                else -> false
                            }
                            JSONObject().put("status", if (ok) "ok" else "failed").put("action", action)
                        }
                    }
                    else -> JSONObject().put("status", "ok")
                }

                responses.put(JSONObject().apply {
                    put("id", callId)
                    put("name", name)
                    put("response", JSONObject().put("result", result))
                })
            }

            val toolResponse = JSONObject().apply {
                put("toolResponse", JSONObject().put("functionResponses", responses))
            }.toString()

            activeWebSocket?.send(toolResponse)
        }
    }

    private fun startAudioPlaybackPump() {
        audioPlaybackPumpJob?.cancel()
        audioPlaybackPumpJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 24000
            val channelConfig = AudioFormat.CHANNEL_OUT_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelConfig, audioFormat).coerceAtLeast(4096)

            synchronized(audioTrackLock) {
                try {
                    liveOutputAudioTrack?.release()
                } catch (_: Exception) {}
                liveOutputAudioTrack = AudioTrack(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelConfig)
                        .setEncoding(audioFormat)
                        .build(),
                    minBuf * 2,
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
                )
                liveOutputAudioTrack?.play()
            }

            while (isActive) {
                val chunk = pcmPlaybackQueue.poll()
                if (chunk != null && chunk.isNotEmpty()) {
                    lastAudioChunkPlayedAtMs = System.currentTimeMillis()
                    synchronized(audioTrackLock) {
                        try {
                            liveOutputAudioTrack?.write(chunk, 0, chunk.size)
                        } catch (_: Exception) {}
                    }
                } else {
                    if (System.currentTimeMillis() - lastAudioChunkPlayedAtMs > 450L && _state.value.isAudioPlaying) {
                        _state.value = _state.value.copy(isAudioPlaying = false)
                    }
                    delay(15L)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRealTimeAudioRecordPump() {
        audioRecordPumpJob?.cancel()
        audioRecordPumpJob = scope.launch(Dispatchers.IO) {
            val hasMicPerm = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMicPerm) {
                _state.value = _state.value.copy(statusTextBn = "মাইক্রোফোন পারমিশন প্রয়োজন")
                return@launch
            }

            val sampleRate = 16000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat).coerceAtLeast(2048)

            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    minBuf * 2
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder.release()
                    recorder = AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        channelConfig,
                        audioFormat,
                        minBuf * 2
                    )
                }
                recorder.startRecording()
                _state.value = _state.value.copy(isMicRecording = true)

                val buffer = ByteArray(1024)
                while (isActive && _state.value.isLiveActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0 && !_state.value.isAudioPlaying) {
                        // Compute RMS level for 3D Globe animation
                        var sum = 0.0
                        var count = 0
                        var i = 0
                        while (i < read - 1) {
                            val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
                            val shortVal = sample.toShort()
                            sum += shortVal * shortVal
                            count++
                            i += 2
                        }
                        val rms = if (count > 0) (sqrt(sum / count) / 32768.0).toFloat().coerceIn(0f, 1f) else 0f
                        _state.value = _state.value.copy(rmsLevel = rms)

                        if (_state.value.isWebSocketConnected && setupDone) {
                            val b64 = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP)
                            val mediaChunk = JSONObject().apply {
                                put("realtimeInput", JSONObject().put("mediaChunks", JSONArray().put(JSONObject().apply {
                                    put("mimeType", "audio/pcm;rate=16000")
                                    put("data", b64)
                                })))
                            }.toString()
                            activeWebSocket?.send(mediaChunk)
                            _state.value = _state.value.copy(
                                sentAudioChunks = _state.value.sentAudioChunks + 1
                            )
                        }
                    } else {
                        delay(20L)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord pump error: ${e.message}")
            } finally {
                try {
                    recorder?.stop()
                    recorder?.release()
                } catch (_: Exception) {}
            }
        }
    }

    private fun startFrameCapturePump() {
        framePumpJob?.cancel()
        framePumpJob = scope.launch(Dispatchers.IO) {
            while (isActive && _state.value.isLiveActive) {
                delay(750L)
                if (!_state.value.isWebSocketConnected || !setupDone) continue

                val targetBmp: Bitmap? = when {
                    _state.value.isScreenShareActive -> ScreenCaptureSessionBus.latestCapturedBitmap
                    _state.value.isCameraStreamEnabled -> latestCameraBitmap
                    else -> null
                }

                if (targetBmp != null) {
                    runCatching {
                        val bos = ByteArrayOutputStream(32 * 1024)
                        val scaled = if (maxOf(targetBmp.width, targetBmp.height) > 640) {
                            val s = 640f / maxOf(targetBmp.width, targetBmp.height)
                            Bitmap.createScaledBitmap(targetBmp, (targetBmp.width * s).toInt(), (targetBmp.height * s).toInt(), true)
                        } else targetBmp

                        scaled.compress(Bitmap.CompressFormat.JPEG, 55, bos)
                        val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                        val framePayload = JSONObject().apply {
                            put("realtimeInput", JSONObject().put("mediaChunks", JSONArray().put(JSONObject().apply {
                                put("mimeType", "image/jpeg")
                                put("data", b64)
                            })))
                        }.toString()

                        activeWebSocket?.send(framePayload)
                        if (_state.value.isScreenShareActive) {
                            _state.value = _state.value.copy(streamedScreenFrames = _state.value.streamedScreenFrames + 1)
                        } else {
                            _state.value = _state.value.copy(streamedCameraFrames = _state.value.streamedCameraFrames + 1)
                        }
                    }
                }
            }
        }
    }

    private fun stopAndFlushLiveAudioTrack() {
        pcmPlaybackQueue.clear()
        synchronized(audioTrackLock) {
            try {
                liveOutputAudioTrack?.pause()
                liveOutputAudioTrack?.flush()
                liveOutputAudioTrack?.play()
            } catch (_: Exception) {}
        }
    }

    private suspend fun handleMcpBridgeSpeakCommand(cmd: MultimodalBridgeCommand.Speak) {
        val ready = ensureLiveReadyForMcpBridge(unmuteMic = cmd.keepListeningOpen)
        if (!ready) {
            cmd.ack.complete(false)
            return
        }
        val prompt = "[ANTIGRAVITY_SPEAK_REQUEST]: ${cmd.message}"
        sendClientContentTurnOverWs(prompt)
        cmd.ack.complete(true)
    }

    fun sendClientContentTurnOverWs(promptText: String) {
        if (!_state.value.isWebSocketConnected || activeWebSocket == null) return
        val turnJson = JSONObject().apply {
            put("clientContent", JSONObject().apply {
                put("turns", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", promptText)))
                }))
                put("turnComplete", true)
            })
        }.toString()
        activeWebSocket?.send(turnJson)
    }

    fun release() {
        mcpBridgeJob?.cancel()
        mcpBridgeJob = null
        MultimodalAgentBridge.detachLiveService(this)
        MultimodalAgentBridge.shutdownFallbackTts()
        stopLiveSession()
        synchronized(audioTrackLock) {
            try {
                liveOutputAudioTrack?.release()
            } catch (_: Exception) {}
            liveOutputAudioTrack = null
        }
    }
}
