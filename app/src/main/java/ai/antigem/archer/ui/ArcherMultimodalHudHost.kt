package ai.antigem.archer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ai.antigem.archer.JarvisNodeModal
import ai.antigem.archer.MultimodalLiveService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object ArcherMultimodalHudHostState {
    private val _isVisible = MutableStateFlow(false)
    val isVisible = _isVisible.asStateFlow()

    @Volatile
    private var sharedService: MultimodalLiveService? = null

    fun getOrCreateLiveService(context: android.content.Context): MultimodalLiveService {
        val cur = sharedService
        if (cur != null) return cur
        synchronized(this) {
            val existing = sharedService
            if (existing != null) return existing
            val created = MultimodalLiveService(context.applicationContext)
            sharedService = created
            return created
        }
    }

    fun show() {
        _isVisible.value = true
    }

    fun hide() {
        _isVisible.value = false
    }

    fun toggle() {
        _isVisible.value = !_isVisible.value
    }
}

/**
 * 3D Holographic Particle Globe Stage & Multimodal Live HUD Host.
 * Accessible from the main screen and floating orb.
 */
@Composable
fun ArcherMultimodalHudHost() {
    val context = LocalContext.current
    val isVisible by ArcherMultimodalHudHostState.isVisible.collectAsState()
    val liveService = remember(context) { ArcherMultimodalHudHostState.getOrCreateLiveService(context) }
    val liveState by liveService.state.collectAsState()
    val scope = rememberCoroutineScope()

    var showApiHubSheet by remember { mutableStateOf(false) }

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn() + slideInVertically { it / 4 },
        exit = fadeOut() + slideOutVertically { it / 4 }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xF5020B0A),
                            Color(0xF8041416),
                            Color(0xF802090C)
                        )
                    )
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. Top Multimodal Live Studio Bar
                MultimodalLiveStudioBar(
                    liveState = liveState,
                    onToggleLiveSession = {
                        if (liveState.isLiveActive) {
                            liveService.stopLiveSession()
                        } else {
                            liveService.startLiveSession()
                        }
                    },
                    onToggleMic = { liveService.toggleMic() },
                    onToggleSpeaker = { liveService.toggleSpeaker() },
                    onToggleScreenShare = { liveService.toggleScreenShare() },
                    onToggleCamera = { liveService.toggleCameraStream() },
                    onOpenApiHub = { showApiHubSheet = true }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // 2. Center Stage: 3D Holographic Particle Globe & Circuit Traces
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    JarvisCircuitAndGlobeStage(
                        isSpeaking = liveState.isAudioPlaying,
                        isListening = liveState.isMicRecording && liveState.rmsLevel > 0.05f,
                        isThinking = liveState.isThinking,
                        ttsEnabled = !liveState.isSpeakerMuted,
                        onOpenNodeModal = { modal ->
                            when (modal) {
                                JarvisNodeModal.MULTIMODAL_LIVE_API_HUB -> showApiHubSheet = true
                                else -> {}
                            }
                        },
                        onGlobeTap = {
                            if (liveState.isLiveActive) {
                                liveService.stopLiveSession()
                            } else {
                                liveService.startLiveSession()
                            }
                        },
                        onStopClick = { liveService.stopLiveSession() },
                        onToggleTts = { liveService.toggleSpeaker() },
                        rmsLevel = liveState.rmsLevel,
                        onOpenApiKeyClick = { showApiHubSheet = true }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 3. Bottom Multimodal Live HUD Card
                MultimodalLiveHudOverlayCard(
                    liveState = liveState,
                    onClose = { ArcherMultimodalHudHostState.hide() },
                    onTapMic = { liveService.toggleMic() },
                    onTapScreen = { liveService.toggleScreenShare() },
                    onTapCamera = { liveService.toggleCameraStream() },
                    onTapStop = { liveService.stopLiveSession() },
                    onOpenSettings = { showApiHubSheet = true }
                )
            }

            // 4. API Hub Modal Sheet
            if (showApiHubSheet) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    MultimodalLiveApiHubSheet(
                        currentApiKey = liveService.getEffectiveApiKey(),
                        onSaveApiKey = { key ->
                            liveService.saveUserApiKey(key)
                        },
                        onDismiss = { showApiHubSheet = false }
                    )
                }
            }
        }
    }
}
