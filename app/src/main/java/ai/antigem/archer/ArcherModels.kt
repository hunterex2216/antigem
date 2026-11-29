package ai.antigem.archer

import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class AgentVoiceGender(val labelBn: String) {
    MALE("পুরুষ কণ্ঠ"),
    FEMALE("নারী কণ্ঠ")
}

enum class AgentVoicePreset(
    val id: String,
    val displayNameBn: String,
    val liveVoiceName: String,
    val gender: AgentVoiceGender,
    val tag: String
) {
    AOEDE_FEMALE("aoede", "আয়েডি (Aoede)", "Aoede", AgentVoiceGender.FEMALE, "মিষ্ট ও স্পষ্ট"),
    CHARON_MALE("charon", "ক্যারন (Charon)", "Charon", AgentVoiceGender.MALE, "গম্ভীর ও প্রফেশনাল"),
    FENRIR_MALE("fenrir", "ফেনরির (Fenrir)", "Fenrir", AgentVoiceGender.MALE, "দৃঢ় ও কমান্ডিং"),
    KORE_FEMALE("kore", "কোরি (Kore)", "Kore", AgentVoiceGender.FEMALE, "শান্ত ও মার্জিত"),
    PUCK_MALE("puck", "পাক (Puck)", "Puck", AgentVoiceGender.MALE, "উদ্যমী ও জীবন্ত");

    companion object {
        fun fromIdOrVoiceName(value: String?): AgentVoicePreset {
            if (value.isNullOrBlank()) return CHARON_MALE
            val clean = value.trim().lowercase(Locale.ROOT)
            return entries.firstOrNull {
                it.id.equals(clean, ignoreCase = true) ||
                    it.liveVoiceName.equals(clean, ignoreCase = true)
            } ?: CHARON_MALE
        }
    }
}

enum class AgentPersonalityPreset(
    val id: String,
    val displayNameBn: String,
    val liveVoiceName: String,
    val systemPrompt: String
) {
    CORE_JARVIS_BOSS(
        id = "core_jarvis_boss",
        displayNameBn = "আর্চার বস / জার্ভিস মোড",
        liveVoiceName = "Charon",
        systemPrompt = "You are Archer AI, the elite multimodal assistant operating inside AntiGem Android OS. You speak natural Bengali and English fluently. Be decisive, precise, and proactive."
    ),
    CODE_ARCHITECT(
        id = "code_architect",
        displayNameBn = "কোড ও টেক আর্কিটেক্ট",
        liveVoiceName = "Fenrir",
        systemPrompt = "You are Archer AI Tech Lead. Focus on coding, architecture, terminal commands, and system engineering with sharp clarity."
    ),
    BILINGUAL_ASSISTANT(
        id = "bilingual_assistant",
        displayNameBn = "সহজ বাংলা ও ইংরেজি সহযোগী",
        liveVoiceName = "Aoede",
        systemPrompt = "You are Archer AI, a friendly, ultra-fast bilingual voice companion. Speak naturally and assist with everyday tasks."
    );

    companion object {
        fun fromId(id: String?): AgentPersonalityPreset {
            if (id.isNullOrBlank()) return CORE_JARVIS_BOSS
            return entries.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) } ?: CORE_JARVIS_BOSS
        }
    }
}

enum class JarvisNodeModal {
    NONE,
    MEMORY_AND_IDS,
    CHAT_AND_MESSAGES,
    SOUL_AND_WAKE,
    SETTINGS_AND_PERMS,
    LIVE_CAMERA_VISION,
    CODING_AND_ARGON,
    MULTIMODAL_LIVE_API_HUB
}

enum class LiveConnectionEngine(
    val id: String,
    val badgeText: String,
    val labelBn: String
) {
    AUTO_HYBRID(
        id = "auto_hybrid",
        badgeText = "GEMINI LIVE WEBSOCKET",
        labelBn = "Gemini Live WebSocket (BidiGenerateContent)"
    ),
    WEBSOCKET_DIRECT(
        id = "websocket_direct",
        badgeText = "DIRECT WS",
        labelBn = "Direct WebSocket Pipeline"
    ),
    HTTP_REST(
        id = "http_rest",
        badgeText = "FALLBACK REST",
        labelBn = "HTTP REST Audio/Text Fallback"
    )
}

data class MultimodalLiveSessionState(
    val isLiveActive: Boolean = false,
    val isConnecting: Boolean = false,
    val isWebSocketConnected: Boolean = false,
    val isMicRecording: Boolean = false,
    val isSpeakerMuted: Boolean = false,
    val isAudioPlaying: Boolean = false,
    val isThinking: Boolean = false,
    val isScreenShareActive: Boolean = false,
    val isCameraStreamEnabled: Boolean = false,
    val liveModelName: String = "models/gemini-2.5-flash-native-audio-preview",
    val activeVoiceName: String = "Charon",
    val connectionEngine: LiveConnectionEngine = LiveConnectionEngine.AUTO_HYBRID,
    val latencyMs: Long = 0L,
    val streamedScreenFrames: Int = 0,
    val streamedCameraFrames: Int = 0,
    val sentAudioChunks: Long = 0L,
    val receivedAudioChunks: Long = 0L,
    val rmsLevel: Float = 0f,
    val userTranscript: String = "",
    val aiTranscript: String = "",
    val statusTextBn: String = "স্ট্যান্ডবাই",
    val lastError: String = ""
)

data class ScreenCaptureSessionState(
    val hasMediaProjectionGrant: Boolean = false,
    val isCapturingFrames: Boolean = false,
    val isPermanentAutoResumeEnabled: Boolean = false,
    val capturedFrameCount: Int = 0,
    val statusBn: String = "স্ক্রিন শেয়ার স্ট্যান্ডবাই"
)

enum class FastVisionMode(val wireName: String) {
    FAST_UI_TREE("fast_ui_tree"),
    LIVE_SCREEN("live_screen"),
    AUTO("auto");

    companion object {
        fun fromWire(raw: String?): FastVisionMode {
            return when (raw?.trim()?.lowercase(Locale.ROOT)) {
                "fast_ui_tree", "ui_tree", "tree" -> FAST_UI_TREE
                "live_screen", "screen", "screenshot" -> LIVE_SCREEN
                else -> AUTO
            }
        }
    }
}

data class RichUiNode(
    val index: Int,
    val zone: String,
    val className: String,
    val viewId: String,
    val text: String,
    val contentDesc: String,
    val hintText: String,
    val bounds: Rect,
    val cx: Int,
    val cy: Int,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val focused: Boolean,
    val selected: Boolean
) {
    val bestLabel: String
        get() = text.ifBlank { contentDesc }.ifBlank { hintText }.ifBlank { viewId }
}

data class RichScreenObservation(
    val packageName: String,
    val windowTitle: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val isKeyboardVisible: Boolean,
    val nodes: List<RichUiNode>,
    val capturedAt: Long = System.currentTimeMillis()
)

data class FastVisionResult(
    val requestedMode: String,
    val resolvedMode: String,
    val latencyMs: Long,
    val packageName: String = "",
    val windowTitle: String = "",
    val screenWidth: Int = 0,
    val screenHeight: Int = 0,
    val isKeyboardVisible: Boolean = false,
    val uiTreeAvailable: Boolean = false,
    val uiNodeCount: Int = 0,
    val clickableCount: Int = 0,
    val textNodesJson: JSONArray = JSONArray(),
    val clickableElementsJson: JSONArray = JSONArray(),
    val imageAttached: Boolean = false,
    val jpegBase64: String = "",
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val jpegBytes: Int = 0,
    val visualSummary: String = "",
    val note: String = ""
) {
    fun toJson(includeBase64Field: Boolean = true): JSONObject = JSONObject().apply {
        put("requested_mode", requestedMode)
        put("resolved_mode", resolvedMode)
        put("latency_ms", latencyMs)
        put("package_name", packageName)
        put("window_title", windowTitle)
        put("screen_resolution", if (screenWidth > 0 && screenHeight > 0) "${screenWidth}x${screenHeight}" else "")
        put("screen_width", screenWidth)
        put("screen_height", screenHeight)
        put("keyboard_visible", isKeyboardVisible)
        put("ui_tree_available", uiTreeAvailable)
        put("ui_node_count", uiNodeCount)
        put("clickable_count", clickableCount)
        put("visible_text_nodes", textNodesJson)
        put("clickable_elements", clickableElementsJson)
        put("image_attached", imageAttached)
        if (imageAttached) {
            put("image_width", imageWidth)
            put("image_height", imageHeight)
            put("image_mime_type", "image/jpeg")
            put("image_bytes", jpegBytes)
            if (includeBase64Field) {
                put("image_base64", jpegBase64)
            }
        }
        put("visual_summary", visualSummary)
        if (note.isNotBlank()) {
            put("note", note)
        }
    }
}

data class ArcherMcpServerState(
    val isRunning: Boolean = false,
    val host: String = "127.0.0.1",
    val port: Int = 1236,
    val isPortBusy: Boolean = false,
    val statusText: String = "Antigravity MCP: 127.0.0.1:1236",
    val lastError: String = "",
    val handledRequests: Int = 0
)
