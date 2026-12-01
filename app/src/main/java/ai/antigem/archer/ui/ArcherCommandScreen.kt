package ai.antigem.archer.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LaptopChromebook
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ai.antigem.archer.AgentPersonalityPreset
import ai.antigem.archer.AgentVoicePreset
import ai.antigem.archer.FastVisionRouter
import ai.antigem.archer.JarvisNodeModal
import ai.antigem.archer.MultimodalAgentBridge
import ai.antigem.archer.MultimodalLiveSessionState
import ai.antigem.archer.PermanentScreenCaptureService
import ai.antigem.archer.PrivateSpaceVault
import ai.antigem.archer.ScreenCaptureSessionBus
import ai.antigem.archer.SmartRoutinesEngine
import ai.antigem.archer.VoiceBiometricsEngine
import ai.antigem.ui.chat.ChatViewModel
import kotlinx.coroutines.launch

private val WarningAmber = Color(0xFFFFB300)

/**
 * Archer AI Main Command Screen matching the exact ai-duber front UI,
 * backed by Gemini Multimodal Live sensory conduit + full AntiGem Agent Engine.
 */
@Composable
fun ArcherCommandScreen(
    onNavigateToIde: () -> Unit,
    onNavigateToChat: () -> Unit,
    onNavigateToTerminal: () -> Unit,
    onNavigateToBrowser: () -> Unit,
    chatViewModel: ChatViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    val liveService = remember(context) { ArcherMultimodalHudHostState.getOrCreateLiveService(context) }
    val liveState by liveService.state.collectAsState()
    val screenCaptureState by ScreenCaptureSessionBus.state.collectAsState()

    LaunchedEffect(context) {
        VoiceBiometricsEngine.init(context)
    }

    var typedCommand by remember { mutableStateOf("") }
    var isAutoTypeMode by remember { mutableStateOf(false) }
    var showApiKeySheet by remember { mutableStateOf(false) }
    var showAntiGemHubSheet by remember { mutableStateOf(false) }
    var showSmartRoutinesSheet by remember { mutableStateOf(false) }
    var showVoiceBiometricsSheet by remember { mutableStateOf(false) }
    var showMemoryVaultSheet by remember { mutableStateOf(false) }
    var showSoulSheet by remember { mutableStateOf(false) }
    var voiceBiometricsTab by remember { mutableStateOf(0) }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && result.data != null) {
            PermanentScreenCaptureService.startWithProjectionGrant(
                context,
                result.resultCode,
                result.data!!
            )
        }
    }

    val livePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            scope.launch { liveService.startLiveSession() }
        }
    }

    val toggleLiveSession: () -> Unit = {
        if (liveState.isLiveActive) {
            scope.launch { liveService.stopLiveSession() }
        } else {
            val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                scope.launch { liveService.startLiveSession() }
            } else {
                val perms = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                livePermissionsLauncher.launch(perms.toTypedArray())
            }
        }
    }

    val toggleScreenShare: () -> Unit = {
        if (screenCaptureState.hasMediaProjectionGrant) {
            PermanentScreenCaptureService.stopService(context)
        } else {
            val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? android.media.projection.MediaProjectionManager
            projectionManager?.let { pm ->
                screenCaptureLauncher.launch(pm.createScreenCaptureIntent())
            }
        }
    }

    val handleSendCommand: (String) -> Unit = { text ->
        val clean = text.trim()
        if (clean.isNotBlank()) {
            val isCodeRelated = clean.contains("code", ignoreCase = true) ||
                clean.contains("write", ignoreCase = true) ||
                clean.contains("script", ignoreCase = true) ||
                clean.contains("file", ignoreCase = true) ||
                clean.contains("python", ignoreCase = true) ||
                clean.contains("kotlin", ignoreCase = true) ||
                clean.contains("html", ignoreCase = true) ||
                clean.contains("css", ignoreCase = true) ||
                clean.contains("js", ignoreCase = true) ||
                clean.contains("edit", ignoreCase = true) ||
                clean.contains("কোড") ||
                clean.contains("প্রোগ্রাম") ||
                clean.contains("ফাংশন")

            chatViewModel.sendMessage(clean)
            typedCommand = ""
            focusManager.clearFocus()

            if (isCodeRelated) {
                chatViewModel.requestViewMode("IDE")
                onNavigateToIde()
            }
        }
    }

    BackHandler(enabled = showApiKeySheet || showAntiGemHubSheet || showSmartRoutinesSheet || showVoiceBiometricsSheet || showMemoryVaultSheet || showSoulSheet) {
        showApiKeySheet = false
        showAntiGemHubSheet = false
        showSmartRoutinesSheet = false
        showVoiceBiometricsSheet = false
        showMemoryVaultSheet = false
        showSoulSheet = false
    }

    val hasApiKey = liveService.getEffectiveApiKey().isNotBlank()
    val archerTranscriptText = when {
        liveState.aiTranscript.isNotBlank() -> liveState.aiTranscript
        !hasApiKey -> "স্যার, উপরে বাম পাশের চাবি আইকনে ট্যাপ করে আপনার Gemini API Key দিন।"
        else -> "জি স্যার, আমি প্রস্তুত। আপনার যেকোনো প্রশ্ন বা আদেশ বলুন।"
    }
    val userTranscriptText = when {
        typedCommand.isNotBlank() -> typedCommand
        liveState.userTranscript.isNotBlank() -> liveState.userTranscript
        liveState.isMicRecording -> "শুনছি... এখন আপনার কথা বলুন"
        else -> "মাইকে বলুন অথবা নিচে টাইপ করুন..."
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF020B06))
    ) {
        ArcherEmeraldCyberBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 1. Exact Top Header Bar: History + KEY (Left) | Bot Icon + AI-DUBER (Center) | Neon Green Bug Button (Right)
                ArcherTopHeaderBar(
                    isLiveActive = liveState.isLiveActive,
                    hasCustomGeminiKey = hasApiKey,
                    onOpenGeminiKeyDialog = { showApiKeySheet = true },
                    onTapLogoWake = toggleLiveSession,
                    onOpenSettingsModal = { showAntiGemHubSheet = true }
                )

                // 2. Classic 2-Button Top Action Row: SHARE SCREEN | SMART ROUTINES
                val isScreenActive = screenCaptureState.hasMediaProjectionGrant || liveState.isScreenShareActive
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArcherBeveledTopButton(
                        label = if (isScreenActive) "● SCREEN SHARE ON" else "SHARE SCREEN",
                        icon = Icons.Default.LaptopChromebook,
                        hasDoubleFrame = isScreenActive,
                        onClick = toggleScreenShare,
                        modifier = Modifier.weight(1f)
                    )
                    ArcherBeveledTopButton(
                        label = "SMART ROUTINES",
                        icon = Icons.Default.AutoAwesome,
                        hasDoubleFrame = true,
                        onClick = { showSmartRoutinesSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                }

                // 3. Full-width ANTIGEM AGENT ENGINE bar
                ArcherBeveledTopButton(
                    label = "ANTIGEM AGENT ENGINE • CONFIGURE AGENTS",
                    icon = Icons.Default.SmartToy,
                    hasDoubleFrame = true,
                    onClick = { showAntiGemHubSheet = true },
                    modifier = Modifier.fillMaxWidth()
                )

                // 4. Exact Neon-Green Rounded TRANSCRIPT Box
                ArcherTranscriptBox(
                    archerText = archerTranscriptText,
                    userText = userTranscriptText,
                    isListening = liveState.isMicRecording,
                    isSpeaking = liveState.isAudioPlaying,
                    isTyping = typedCommand.isNotBlank(),
                    onReplaySpeech = {
                        scope.launch {
                            MultimodalAgentBridge.speakViaMultimodal(archerTranscriptText)
                        }
                    },
                    onStopSpeech = {
                        if (liveState.isLiveActive) scope.launch { liveService.stopLiveSession() }
                    },
                    onTapTranscript = onNavigateToChat
                )

                // 5. Center Stage: 4 Left Pill Nodes (MEMORY, CHAT, SOUL, SETTINGS) + Circuit Traces + 3D Globe
                JarvisCircuitAndGlobeStage(
                    isSpeaking = liveState.isAudioPlaying,
                    isListening = liveState.isMicRecording && !liveState.isAudioPlaying,
                    isThinking = liveState.isThinking,
                    rmsLevel = liveState.rmsLevel,
                    ttsEnabled = !liveState.isSpeakerMuted,
                    onOpenNodeModal = { modal ->
                        when (modal) {
                            JarvisNodeModal.CHAT_AND_MESSAGES -> onNavigateToChat()
                            JarvisNodeModal.SOUL_AND_WAKE -> showSoulSheet = true
                            JarvisNodeModal.MEMORY_AND_IDS -> showMemoryVaultSheet = true
                            JarvisNodeModal.SETTINGS_AND_PERMS -> showAntiGemHubSheet = true
                            JarvisNodeModal.MULTIMODAL_LIVE_API_HUB -> showApiKeySheet = true
                            else -> showAntiGemHubSheet = true
                        }
                    },
                    onGlobeTap = toggleLiveSession,
                    onStopClick = {
                        if (liveState.isLiveActive) scope.launch { liveService.stopLiveSession() }
                    },
                    onToggleTts = { liveService.toggleSpeaker() },
                    onOpenApiKeyClick = { showApiKeySheet = true }
                )

                // 6. Compact Live Control Strip below Globe
                ArcherLiveCompactBar(
                    liveState = liveState,
                    hasApiKey = hasApiKey,
                    screenShareActive = isScreenActive,
                    onToggleLive = toggleLiveSession,
                    onToggleMic = { liveService.toggleMic() },
                    onToggleScreen = toggleScreenShare,
                    onCaptureVision = {
                        scope.launch {
                            val vis = FastVisionRouter.captureScreen(modeRaw = "auto")
                            ai.antigem.MainActivity.showToast("Screen captured: ${vis.resolvedMode} (${vis.uiNodeCount} nodes)")
                        }
                    },
                    onOpenHub = { showApiKeySheet = true }
                )

                // 6b. Voice Biometrics & Boss Addressing HUD Pill
                UpgradedVoiceBiometricsHudBar(
                    onOpenDetailSheet = { tab ->
                        voiceBiometricsTab = tab
                        showVoiceBiometricsSheet = true
                    },
                    onQuickBossEnroll = {
                        VoiceBiometricsEngine.startFiveSecondVoiceEnrollment(
                            context = context,
                            speakerName = "বস",
                            isOwnerBoss = true,
                            onComplete = { msg -> ai.antigem.MainActivity.showToast(msg) }
                        )
                    },
                    onQuickGuestEnroll = {
                        VoiceBiometricsEngine.startFiveSecondVoiceEnrollment(
                            context = context,
                            speakerName = "মেহমান",
                            isOwnerBoss = false,
                            onComplete = { msg -> ai.antigem.MainActivity.showToast(msg) }
                        )
                    }
                )
            }

            // 7. Bottom Voice/Text Command Bar matching screenshot
            ArcherBottomCommandBar(
                typedText = typedCommand,
                onTypedTextChange = { typedCommand = it },
                isDirectAutoTypeMode = isAutoTypeMode,
                onToggleAutoTypeMode = { isAutoTypeMode = !isAutoTypeMode },
                isListening = liveState.isMicRecording,
                isThinking = liveState.isThinking,
                onMicClick = {
                    if (liveState.isLiveActive) liveService.toggleMic() else toggleLiveSession()
                },
                onSendClick = { handleSendCommand(typedCommand) }
            )
        }

        // Gemini Live API Key & Voice Hub Sheet
        if (showApiKeySheet) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter
            ) {
                MultimodalLiveApiHubSheet(
                    currentApiKey = liveService.getEffectiveApiKey(),
                    onSaveApiKey = { k -> liveService.saveUserApiKey(k) },
                    onDismiss = { showApiKeySheet = false }
                )
            }
        }

        // AntiGem Full Workspace & Agent Engine Sheet
        if (showAntiGemHubSheet) {
            AntiGemEngineHubSheet(
                onNavigateToIde = {
                    showAntiGemHubSheet = false
                    onNavigateToIde()
                },
                onNavigateToTerminal = {
                    showAntiGemHubSheet = false
                    onNavigateToTerminal()
                },
                onNavigateToChat = {
                    showAntiGemHubSheet = false
                    onNavigateToChat()
                },
                onNavigateToBrowser = {
                    showAntiGemHubSheet = false
                    onNavigateToBrowser()
                },
                onNavigateToFiles = {
                    showAntiGemHubSheet = false
                    chatViewModel.requestViewMode("FILES")
                },
                onNavigateToNotes = {
                    showAntiGemHubSheet = false
                    chatViewModel.requestViewMode("NOTES")
                },
                onOpenApiKey = {
                    showAntiGemHubSheet = false
                    showApiKeySheet = true
                },
                onDismiss = { showAntiGemHubSheet = false }
            )
        }

        // Smart Routines Modal Sheet
        if (showSmartRoutinesSheet) {
            SmartRoutinesSheet(
                onRunRoutine = { routineId ->
                    val res = SmartRoutinesEngine.executeRoutine(
                        context = context,
                        routineIdOrQuery = routineId,
                        onSpeakStatus = { summary ->
                            scope.launch { MultimodalAgentBridge.speakViaMultimodal(summary) }
                        }
                    )
                    ai.antigem.MainActivity.showToast(res.summaryBn)
                    showSmartRoutinesSheet = false
                },
                onDismiss = { showSmartRoutinesSheet = false }
            )
        }

        // Voice Biometrics Detail Sheet
        if (showVoiceBiometricsSheet) {
            VoiceBiometricsDetailSheet(
                initialTab = voiceBiometricsTab,
                onSpeakStatus = { msg ->
                    scope.launch { MultimodalAgentBridge.speakViaMultimodal(msg) }
                },
                onDismiss = { showVoiceBiometricsSheet = false }
            )
        }

        // Memory & Private Vault Sheet
        if (showMemoryVaultSheet) {
            MemoryVaultSheet(
                onOpenFiles = {
                    showMemoryVaultSheet = false
                    chatViewModel.requestViewMode("FILES")
                },
                onOpenNotes = {
                    showMemoryVaultSheet = false
                    chatViewModel.requestViewMode("NOTES")
                },
                onDismiss = { showMemoryVaultSheet = false }
            )
        }

        // Soul, Voice & Personality Sheet
        if (showSoulSheet) {
            var selectedPersonality by remember { mutableStateOf(AgentPersonalityPreset.CORE_JARVIS_BOSS) }
            SoulAndVoiceSheet(
                activeVoice = AgentVoicePreset.fromIdOrVoiceName(liveState.activeVoiceName),
                activePersonality = selectedPersonality,
                onSelectVoice = { preset ->
                    liveService.updateVoicePreset(preset)
                    ai.antigem.MainActivity.showToast("ভয়েস সেট হয়েছে: ${preset.displayNameBn}")
                },
                onSelectPersonality = { preset ->
                    selectedPersonality = preset
                    liveService.updatePersonality(preset)
                    ai.antigem.MainActivity.showToast("পারসোনালিটি সেট হয়েছে: ${preset.displayNameBn}")
                },
                onOpenIde = {
                    showSoulSheet = false
                    onNavigateToIde()
                },
                onDismiss = { showSoulSheet = false }
            )
        }
    }
}

@Composable
private fun ArcherTopHeaderBar(
    isLiveActive: Boolean,
    hasCustomGeminiKey: Boolean,
    onOpenGeminiKeyDialog: () -> Unit,
    onTapLogoWake: () -> Unit,
    onOpenSettingsModal: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color(0xFF0A2918),
                        Color(0xFF103822),
                        Color(0xFF0A2918)
                    )
                )
            )
            .border(1.dp, MatrixGreen.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        // Left: History Icon + KEY Pill
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .clickable { onOpenGeminiKeyDialog() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = "History & API Key",
                tint = MatrixGreen,
                modifier = Modifier.size(22.dp)
            )
            Surface(
                color = if (hasCustomGeminiKey) MatrixGreen.copy(alpha = 0.22f) else Color(0xFF071F12),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, MatrixGreen.copy(alpha = 0.65f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = if (hasCustomGeminiKey) MatrixGreen else CyberCyan,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (hasCustomGeminiKey) "KEY ✓" else "KEY",
                        color = Color.White,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 8.5.sp
                    )
                }
            }
        }

        // Center: SmartToy Icon + AI-DUBER Title
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .clickable { onTapLogoWake() },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.SmartToy,
                contentDescription = "AI-DUBER Core",
                tint = if (isLiveActive) MatrixGreen else CyberCyan,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = "AI-DUBER",
                color = Color(0xFFE8FFF4),
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.5.sp,
                letterSpacing = 1.8.sp
            )
        }

        // Right: Solid Bright Neon-Green Rounded Square Bug/Engine Button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(MatrixGreen)
                .clickable { onOpenSettingsModal() }
        ) {
            Icon(
                imageVector = Icons.Default.BugReport,
                contentDescription = "AntiGem Engine",
                tint = Color(0xFF03180C),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ArcherBeveledTopButton(
    label: String,
    icon: ImageVector,
    hasDoubleFrame: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val outerCut = CutCornerShape(10.dp)
    val innerCut = CutCornerShape(8.dp)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(44.dp)
            .clip(outerCut)
            .background(
                if (hasDoubleFrame) {
                    Brush.linearGradient(
                        colors = listOf(
                            MatrixGreen.copy(alpha = 0.85f),
                            CyberCyan.copy(alpha = 0.85f),
                            Color(0xFFE8FFF6).copy(alpha = 0.9f)
                        )
                    )
                } else {
                    Brush.linearGradient(
                        colors = listOf(
                            CyberCyan.copy(alpha = 0.45f),
                            MatrixGreen.copy(alpha = 0.45f)
                        )
                    )
                }
            )
            .border(
                width = if (hasDoubleFrame) 1.8.dp else 1.4.dp,
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFFE0FFF2), CyberCyan, MatrixGreen)
                ),
                shape = outerCut
            )
            .clickable { onClick() }
            .padding(if (hasDoubleFrame) 2.5.dp else 1.5.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clip(innerCut)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF0E2920), Color(0xFF06130E))
                    )
                )
                .border(1.dp, CyberCyan.copy(alpha = 0.65f), innerCut)
                .padding(horizontal = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = MatrixGreen,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = label,
                    color = Color.White,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 9.5.sp,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ArcherTranscriptBox(
    archerText: String,
    userText: String,
    isListening: Boolean,
    isSpeaking: Boolean,
    isTyping: Boolean,
    onReplaySpeech: () -> Unit,
    onStopSpeech: () -> Unit,
    onTapTranscript: () -> Unit
) {
    val boxShape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(boxShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0B301E), Color(0xFF061B11), Color(0xFF030F09))
                )
            )
            .border(
                width = 1.8.dp,
                brush = Brush.horizontalGradient(listOf(MatrixGreen, CyberCyan, MatrixGreen)),
                shape = boxShape
            )
            .clickable { onTapTranscript() }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "TRANSCRIPT",
                    color = MatrixGreen,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 11.sp,
                    letterSpacing = 1.3.sp
                )
                Surface(
                    color = if (isSpeaking) PulseRose.copy(alpha = 0.25f) else Color(0xFF08291D),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (isSpeaking) PulseRose else CyberCyan.copy(alpha = 0.85f)),
                    modifier = Modifier.clickable {
                        if (isSpeaking) onStopSpeech() else onReplaySpeech()
                    }
                ) {
                    Text(
                        text = if (isSpeaking) "⏹ থামান" else "🔊 শুনুন",
                        color = if (isSpeaking) Color.White else CyberCyan,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 8.8.sp,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.5.dp)
                    )
                }
            }

            Text(
                text = when {
                    isSpeaking -> "🔊 VOICE SPEAKING"
                    isListening -> "● LIVE MIC"
                    isTyping -> "● LIVE TYPING"
                    else -> "TAP TO OPEN CONSOLE"
                },
                color = when {
                    isSpeaking -> CyberCyan
                    isListening -> PulseRose
                    isTyping -> CyberCyan
                    else -> MatrixGreen.copy(alpha = 0.75f)
                },
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 0.6.sp
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1.1f)) {
                Text(
                    text = "ARCHER",
                    color = MatrixGreen.copy(alpha = 0.9f),
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 10.sp,
                    letterSpacing = 0.9.sp
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = archerText,
                    color = MatrixGreen,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(0.95f),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = "YOU",
                    color = CyberCyan,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 10.sp,
                    letterSpacing = 0.9.sp,
                    textAlign = TextAlign.End
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = userText,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    textAlign = TextAlign.End,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ArcherLiveCompactBar(
    liveState: MultimodalLiveSessionState,
    hasApiKey: Boolean,
    screenShareActive: Boolean,
    onToggleLive: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleScreen: () -> Unit,
    onCaptureVision: () -> Unit,
    onOpenHub: () -> Unit
) {
    val live = liveState.isLiveActive
    val connected = live && liveState.isWebSocketConnected
    val barShape = RoundedCornerShape(22.dp)
    val dotColor = when {
        !hasApiKey -> WarningAmber
        !live -> CyberCyan
        connected -> MatrixGreen
        else -> WarningAmber
    }
    val statusText = when {
        !hasApiKey -> "উপরে চাবি (Key..."
        !live -> "GEMINI LIVE STANDBY"
        connected -> "LIVE CONNECTED"
        else -> "CONNECTING..."
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(barShape)
            .background(Color(0xFF0A1116))
            .border(1.3.dp, PulseRose.copy(alpha = 0.75f), barShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(dotColor)
        )

        Text(
            text = statusText,
            color = Color(0xFFE0FFF4),
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        // Mic button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Color(0xFF0D281D))
                .border(1.dp, if (liveState.isMicRecording) MatrixGreen else PulseRose, CircleShape)
                .clickable { onToggleMic() }
        ) {
            Icon(
                imageVector = if (liveState.isMicRecording) Icons.Default.Mic else Icons.Default.MicOff,
                contentDescription = "Mic",
                tint = if (liveState.isMicRecording) MatrixGreen else PulseRose,
                modifier = Modifier.size(16.dp)
            )
        }

        // Screen Share button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Color(0xFF151C22))
                .border(1.dp, if (screenShareActive) MatrixGreen else Color(0xFF3E4F59), CircleShape)
                .clickable { onToggleScreen() }
        ) {
            Icon(
                imageVector = if (screenShareActive) Icons.Default.ScreenShare else Icons.Default.StopScreenShare,
                contentDescription = "Screen Share",
                tint = if (screenShareActive) MatrixGreen else Color(0xFF8FA3AE),
                modifier = Modifier.size(15.dp)
            )
        }

        // Touch / Vision Capture button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Color(0xFF151C22))
                .border(1.dp, Color(0xFF3E4F59), CircleShape)
                .clickable { onCaptureVision() }
        ) {
            Icon(
                imageVector = Icons.Default.TouchApp,
                contentDescription = "Capture Screen",
                tint = Color(0xFF8FA3AE),
                modifier = Modifier.size(15.dp)
            )
        }

        // Settings / Live Hub button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Color(0xFF09222C))
                .border(1.dp, CyberCyan.copy(alpha = 0.7f), CircleShape)
                .clickable { onOpenHub() }
        ) {
            Icon(
                imageVector = Icons.Default.Settings,
                contentDescription = "Live API Hub",
                tint = CyberCyan,
                modifier = Modifier.size(15.dp)
            )
        }

        // Pink STOP / LIVE button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (live) Color(0xFFFF5E84) else MatrixGreen)
                .clickable { onToggleLive() }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = if (live) "STOP" else "LIVE",
                color = if (live) Color.White else Color(0xFF02140A),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.SansSerif
            )
        }
    }
}

@Composable
private fun ArcherBottomCommandBar(
    typedText: String,
    onTypedTextChange: (String) -> Unit,
    isDirectAutoTypeMode: Boolean,
    onToggleAutoTypeMode: () -> Unit,
    isListening: Boolean,
    isThinking: Boolean,
    onMicClick: () -> Unit,
    onSendClick: () -> Unit
) {
    val barShape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clip(barShape)
            .background(Color(0xFF050F0B))
            .border(1.4.dp, MatrixGreen.copy(alpha = 0.85f), barShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            color = if (isDirectAutoTypeMode) MatrixGreen else Color(0xFF0B2219),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, if (isDirectAutoTypeMode) MatrixGreen else CyberCyan.copy(alpha = 0.6f)),
            modifier = Modifier.clickable { onToggleAutoTypeMode() }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Keyboard,
                    contentDescription = "Type Mode",
                    tint = if (isDirectAutoTypeMode) Color.Black else MatrixGreen,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (isDirectAutoTypeMode) "AUTO" else "TYPE",
                    color = if (isDirectAutoTypeMode) Color.Black else MatrixGreen,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 9.5.sp
                )
            }
        }

        OutlinedTextField(
            value = typedText,
            onValueChange = onTypedTextChange,
            placeholder = {
                Text(
                    text = "এখানে টাইপ করুন বা আদেশ লিখুন...",
                    fontSize = 11.sp,
                    color = Color(0xFF88B4A8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSendClick() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MatrixGreen,
                unfocusedBorderColor = Color(0xFF1D4234),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = MatrixGreen
            ),
            modifier = Modifier.weight(1f)
        )

        IconButton(
            onClick = onMicClick,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (isListening) PulseRose else Color(0xFF0C261C))
                .border(1.dp, if (isListening) PulseRose else CyberCyan, CircleShape)
        ) {
            Icon(
                imageVector = if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                contentDescription = "Voice",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }

        IconButton(
            onClick = onSendClick,
            enabled = typedText.isNotBlank() && !isThinking,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (typedText.isNotBlank()) MatrixGreen else Color(0xFF0C2219))
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Send",
                tint = if (typedText.isNotBlank()) Color(0xFF02120A) else Color(0xFF527A6E),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun AntiGemEngineHubSheet(
    onNavigateToIde: () -> Unit,
    onNavigateToTerminal: () -> Unit,
    onNavigateToChat: () -> Unit,
    onNavigateToBrowser: () -> Unit,
    onNavigateToFiles: () -> Unit,
    onNavigateToNotes: () -> Unit,
    onOpenApiKey: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF06160F))
                .border(1.5.dp, MatrixGreen.copy(alpha = 0.7f), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ANTIGEM AGENT ENGINE",
                    color = MatrixGreen,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    letterSpacing = 1.2.sp
                )
                Text(
                    text = "MCP 127.0.0.1:1240 ✓",
                    color = CyberCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EngineHubTile("Code IDE", Icons.Default.Code, MatrixGreen, onNavigateToIde, Modifier.weight(1f))
                EngineHubTile("Terminal", Icons.Default.Terminal, CyberCyan, onNavigateToTerminal, Modifier.weight(1f))
                EngineHubTile("Agent Chat", Icons.AutoMirrored.Filled.Chat, PulseRose, onNavigateToChat, Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EngineHubTile("Browser", Icons.Default.Language, CyberCyan, onNavigateToBrowser, Modifier.weight(1f))
                EngineHubTile("Files", Icons.Default.Folder, MatrixGreen, onNavigateToFiles, Modifier.weight(1f))
                EngineHubTile("Notes", Icons.Default.AutoAwesome, PulseRose, onNavigateToNotes, Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EngineHubTile("API Key", Icons.Default.Key, WarningAmber, onOpenApiKey, Modifier.weight(1f))
                val ctx = LocalContext.current
                EngineHubTile(
                    "Accessibility",
                    Icons.Default.TouchApp,
                    if (ai.antigem.data.automation.AutomationAccessibilityService.instance != null) MatrixGreen else PulseRose,
                    {
                        ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun EngineHubTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0B2217))
            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = accent, modifier = Modifier.size(22.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArcherEmeraldCyberBackground() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF0E3921),
                    Color(0xFF072314),
                    Color(0xFF04140B),
                    Color(0xFF020B06),
                    Color(0xFF010603)
                )
            )
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    MatrixGreen.copy(alpha = 0.22f),
                    Color(0xFF0B3B21).copy(alpha = 0.14f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.5f, size.height * 0.14f),
                radius = size.width * 0.85f
            ),
            radius = size.width * 0.85f,
            center = Offset(size.width * 0.5f, size.height * 0.14f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    MatrixGreen.copy(alpha = 0.20f),
                    CyberCyan.copy(alpha = 0.12f),
                    Color(0xFF052E19).copy(alpha = 0.10f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.68f, size.height * 0.54f),
                radius = size.width * 0.72f
            ),
            radius = size.width * 0.72f,
            center = Offset(size.width * 0.68f, size.height * 0.54f)
        )

        val gridSpacing = 28.dp.toPx()
        val gridColor = MatrixGreen.copy(alpha = 0.048f)
        var x = 0f
        while (x < size.width) {
            drawLine(color = gridColor, start = Offset(x, 0f), end = Offset(x, size.height), strokeWidth = 0.8.dp.toPx())
            x += gridSpacing
        }
        var y = 0f
        while (y < size.height) {
            drawLine(color = gridColor, start = Offset(0f, y), end = Offset(size.width, y), strokeWidth = 0.8.dp.toPx())
            y += gridSpacing
        }

        val starOffsets = listOf(
            Offset(0.12f, 0.22f),
            Offset(0.86f, 0.19f),
            Offset(0.28f, 0.34f),
            Offset(0.74f, 0.31f),
            Offset(0.18f, 0.68f),
            Offset(0.91f, 0.72f),
            Offset(0.44f, 0.79f),
            Offset(0.62f, 0.86f)
        )
        starOffsets.forEachIndexed { idx, rel ->
            drawCircle(
                color = if (idx % 2 == 0) MatrixGreen.copy(alpha = 0.28f) else CyberCyan.copy(alpha = 0.24f),
                radius = 1.6.dp.toPx(),
                center = Offset(size.width * rel.x, size.height * rel.y)
            )
        }
    }
}

@Composable
private fun SmartRoutinesSheet(
    onRunRoutine: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val routinesState by SmartRoutinesEngine.state.collectAsState()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF06160F))
                .border(1.5.dp, MatrixGreen.copy(alpha = 0.75f), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "SMART ROUTINES",
                color = MatrixGreen,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                letterSpacing = 1.2.sp
            )
            routinesState.routines.forEach { routine ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0B2217))
                        .border(1.dp, CyberCyan.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable { onRunRoutine(routine.id) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = routine.titleBn,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            text = routine.subtitleBn,
                            color = Color(0xFF9AC9B5),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = MatrixGreen.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MatrixGreen)
                    ) {
                        Text(
                            text = "RUN",
                            color = MatrixGreen,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryVaultSheet(
    onOpenFiles: () -> Unit,
    onOpenNotes: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isPinConfigured by PrivateSpaceVault.isInitialized.collectAsState()
    val isUnlocked by PrivateSpaceVault.isUnlocked.collectAsState()
    val entries by PrivateSpaceVault.entries.collectAsState()
    var pinInput by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }

    androidx.compose.runtime.LaunchedEffect(context) {
        PrivateSpaceVault.refreshState(context)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF06160F))
                .border(1.5.dp, CyberCyan.copy(alpha = 0.75f), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(enabled = false) {}
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "MEMORY & PRIVATE VAULT",
                color = CyberCyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                letterSpacing = 1.2.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EngineHubTile("AntiGem Files", Icons.Default.Folder, MatrixGreen, onOpenFiles, Modifier.weight(1f))
                EngineHubTile("AntiGem Notes", Icons.Default.AutoAwesome, CyberCyan, onOpenNotes, Modifier.weight(1f))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0B2217))
                    .border(1.dp, MatrixGreen.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (!isPinConfigured) "প্রাইভেট ভল্ট সেটআপ করুন (AES-GCM)"
                    else if (isUnlocked) "ভল্ট আনলকড • ${entries.size} টি সিক্রেট"
                    else "ভল্ট লক করা আছে",
                    color = MatrixGreen,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                if (!isUnlocked) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = { pinInput = it },
                            placeholder = { Text("PIN লিখুন (৪+ ডিজিট)", fontSize = 11.sp, color = Color(0xFF88B4A8)) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MatrixGreen,
                                unfocusedBorderColor = CyberCyan.copy(alpha = 0.45f),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = MatrixGreen,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.clickable {
                                val res = if (!isPinConfigured) {
                                    PrivateSpaceVault.setupVault(context, pinInput)
                                } else {
                                    PrivateSpaceVault.unlock(context, pinInput)
                                }
                                statusMsg = res.second
                            }
                        ) {
                            Text(
                                text = if (!isPinConfigured) "SET" else "UNLOCK",
                                color = Color(0xFF02140A),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                } else {
                    Surface(
                        color = PulseRose.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, PulseRose),
                        modifier = Modifier.clickable {
                            PrivateSpaceVault.lock()
                            pinInput = ""
                            statusMsg = "ভল্ট লক করা হয়েছে"
                        }
                    ) {
                        Text(
                            text = "LOCK VAULT",
                            color = PulseRose,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 10.5.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                if (statusMsg.isNotBlank()) {
                    Text(text = statusMsg, color = CyberCyan, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun SoulAndVoiceSheet(
    activeVoice: AgentVoicePreset,
    activePersonality: AgentPersonalityPreset,
    onSelectVoice: (AgentVoicePreset) -> Unit,
    onSelectPersonality: (AgentPersonalityPreset) -> Unit,
    onOpenIde: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF06160F))
                .border(1.5.dp, MatrixGreen.copy(alpha = 0.75f), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(enabled = false) {}
                .padding(18.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SOUL • VOICE & PERSONALITY",
                    color = MatrixGreen,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp
                )
                Surface(
                    color = CyberCyan.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, CyberCyan),
                    modifier = Modifier.clickable { onOpenIde() }
                ) {
                    Text(
                        text = "</> CODE IDE",
                        color = CyberCyan,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(text = "Gemini Live Voice", color = CyberCyan, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AgentVoicePreset.entries.take(3).forEach { preset ->
                    val selected = preset == activeVoice
                    Surface(
                        color = if (selected) MatrixGreen.copy(alpha = 0.22f) else Color(0xFF0B2217),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (selected) MatrixGreen else Color(0xFF1F4735)),
                        modifier = Modifier.weight(1f).clickable { onSelectVoice(preset) }
                    ) {
                        Text(
                            text = preset.liveVoiceName,
                            color = if (selected) MatrixGreen else Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                }
            }

            Text(text = "Agent Personality", color = CyberCyan, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
            AgentPersonalityPreset.entries.forEach { preset ->
                val selected = preset == activePersonality
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) MatrixGreen.copy(alpha = 0.16f) else Color(0xFF0B2217))
                        .border(1.dp, if (selected) MatrixGreen else Color(0xFF1F4735), RoundedCornerShape(12.dp))
                        .clickable { onSelectPersonality(preset) }
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = preset.displayNameBn,
                        color = if (selected) MatrixGreen else Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    if (selected) {
                        Text(text = "ACTIVE ✓", color = MatrixGreen, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}
