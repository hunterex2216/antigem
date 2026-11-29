package ai.antigem.archer.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LaptopChromebook
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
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
import ai.antigem.archer.FastVisionRouter
import ai.antigem.archer.JarvisNodeModal
import ai.antigem.archer.MultimodalLiveService
import ai.antigem.archer.PermanentScreenCaptureService
import ai.antigem.archer.ScreenCaptureSessionBus
import ai.antigem.data.automation.AutomationAccessibilityService
import ai.antigem.data.jarvis.JarvisPreferences
import ai.antigem.ui.chat.ChatViewModel
import kotlinx.coroutines.launch

private val CyberBgColor = Color(0xFF030A07)
private val CyberSurfaceColor = Color(0xFF08140E)
private val MatrixGreen = Color(0xFF00FFA3)
private val CyberCyan = Color(0xFF00E5FF)
private val PulseRose = Color(0xFFFF4D8D)
private val WarningAmber = Color(0xFFFFB300)

/**
 * Archer AI Main Command Screen (ai-duber UI) front-and-center as the primary app interface.
 * Connects directly to Gemini Multimodal Live sensory pipeline and Antigravity autonomous agent.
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

    var activeModal by remember { mutableStateOf(JarvisNodeModal.NONE) }
    var typedCommand by remember { mutableStateOf("") }
    var showApiKeySheet by remember { mutableStateOf(false) }

    // Screen capture permission launcher for MediaProjection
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
                livePermissionsLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA))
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

            // Send prompt to Antigravity Agent backend
            chatViewModel.sendMessage(clean)
            typedCommand = ""
            focusManager.clearFocus()

            // If coding is requested, navigate straight to the IDE so user sees live code!
            if (isCodeRelated) {
                chatViewModel.requestViewMode("IDE")
                onNavigateToIde()
            }
        }
    }

    BackHandler(enabled = activeModal != JarvisNodeModal.NONE) {
        activeModal = JarvisNodeModal.NONE
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CyberBgColor)
    ) {
        // Futuristic Cyber Matrix Grid & Radial Glow Background
        ArcherCyberGridBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Scrollable Content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Top Cyber Bar with Archer Logo, Live MCP status, and AntiGem Workspace Button
                ArcherTopHeaderBar(
                    onOpenKeySheet = { showApiKeySheet = true },
                    onNavigateToIde = onNavigateToIde,
                    onNavigateToChat = onNavigateToChat,
                    onNavigateToTerminal = onNavigateToTerminal
                )

                // 2. Dual Action Row: Screen Share & Code IDE Quick Launchers
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isScreenActive = screenCaptureState.hasMediaProjectionGrant || liveState.isScreenShareActive
                    ArcherBeveledButton(
                        label = if (isScreenActive) "● SCREEN SHARE ON" else "SHARE SCREEN",
                        icon = if (isScreenActive) Icons.Default.ScreenShare else Icons.Default.LaptopChromebook,
                        highlighted = isScreenActive,
                        onClick = toggleScreenShare,
                        modifier = Modifier.weight(1f)
                    )

                    ArcherBeveledButton(
                        label = "⚡ LIVE CODE IDE",
                        icon = Icons.Default.Code,
                        highlighted = true,
                        accentColor = MatrixGreen,
                        onClick = onNavigateToIde,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 3. Neon Transcript Box (Archer Speech | User Voice / Typed)
                ArcherTranscriptBox(
                    archerText = if (liveState.aiTranscript.isNotBlank()) liveState.aiTranscript else "জি স্যার, আমি প্রস্তুত। আপনার নির্দেশ বলুন।",
                    userText = if (typedCommand.isNotBlank()) typedCommand else if (liveState.userTranscript.isNotBlank()) liveState.userTranscript else "মাইকে বলুন অথবা নিচে লিখুন...",
                    isListening = liveState.isMicRecording,
                    isSpeaking = liveState.isAudioPlaying,
                    onGlobeTap = toggleLiveSession
                )

                // 4. Center 3D Holographic Particle Globe Stage with Node Pills
                JarvisParticleGlobeStage(
                    isSpeaking = liveState.isAudioPlaying,
                    isListening = liveState.isMicRecording && !liveState.isAudioPlaying,
                    isThinking = liveState.isThinking,
                    rmsLevel = liveState.rmsLevel,
                    ttsEnabled = !liveState.isSpeakerMuted,
                    onOpenNodeModal = { modal ->
                        when (modal) {
                            JarvisNodeModal.CHAT_AND_MESSAGES -> onNavigateToChat()
                            JarvisNodeModal.CODING_AND_ARGON -> onNavigateToIde()
                            JarvisNodeModal.SETTINGS_AND_PERMS -> activeModal = JarvisNodeModal.SETTINGS_AND_PERMS
                            JarvisNodeModal.MULTIMODAL_LIVE_API_HUB -> showApiKeySheet = true
                            else -> activeModal = modal
                        }
                    },
                    onGlobeTap = toggleLiveSession,
                    onStopClick = {
                        if (liveState.isLiveActive) scope.launch { liveService.stopLiveSession() }
                    },
                    onToggleTts = { liveService.toggleSpeakerMute() },
                    onOpenApiKeyClick = { showApiKeySheet = true }
                )

                // 5. Compact Live Control Strip
                ArcherCompactLiveBar(
                    liveState = liveState,
                    screenShareActive = screenCaptureState.hasMediaProjectionGrant,
                    onToggleLive = toggleLiveSession,
                    onToggleMic = { liveService.toggleMicRecording() },
                    onToggleScreen = toggleScreenShare,
                    onOpenHub = { showApiKeySheet = true }
                )
            }

            // Bottom Cyber Command Center
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Command Input Field + Voice / Send Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Voice Mic Toggle Button
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (liveState.isMicRecording) PulseRose.copy(alpha = 0.25f) else MatrixGreen.copy(alpha = 0.18f))
                            .border(1.5.dp, if (liveState.isMicRecording) PulseRose else MatrixGreen, CircleShape)
                            .clickable {
                                if (liveState.isLiveActive) {
                                    liveService.toggleMicRecording()
                                } else {
                                    toggleLiveSession()
                                }
                            }
                    ) {
                        Icon(
                            imageVector = if (liveState.isMicRecording) Icons.Default.Mic else Icons.Default.MicOff,
                            contentDescription = "mic",
                            tint = if (liveState.isMicRecording) PulseRose else MatrixGreen,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    // Text Input
                    OutlinedTextField(
                        value = typedCommand,
                        onValueChange = { typedCommand = it },
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            Text(
                                "Ask Archer AI or command...",
                                color = Color(0xFF6B8F82),
                                fontSize = 13.5.sp
                            )
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyberCyan,
                            unfocusedBorderColor = MatrixGreen.copy(alpha = 0.4f),
                            focusedContainerColor = CyberSurfaceColor,
                            unfocusedContainerColor = CyberSurfaceColor,
                            focusedTextColor = Color(0xFFE0FFF4),
                            unfocusedTextColor = Color(0xFFE0FFF4)
                        ),
                        shape = RoundedCornerShape(20.dp),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { handleSendCommand(typedCommand) })
                    )

                    // Send Button
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(MatrixGreen, CyberCyan)))
                            .clickable { handleSendCommand(typedCommand) }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "send",
                            tint = Color(0xFF03140C),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Quick Navigation Pills Row: Code, Terminal, See Screen, Chat
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArcherBottomPill(
                        label = "</> Code IDE",
                        icon = Icons.Default.Code,
                        color = MatrixGreen,
                        onClick = onNavigateToIde,
                        modifier = Modifier.weight(1f)
                    )

                    ArcherBottomPill(
                        label = ">_ Terminal",
                        icon = Icons.Default.Terminal,
                        color = CyberCyan,
                        onClick = onNavigateToTerminal,
                        modifier = Modifier.weight(1f)
                    )

                    ArcherBottomPill(
                        label = "💬 Chat",
                        icon = Icons.AutoMirrored.Filled.Chat,
                        color = PulseRose,
                        onClick = onNavigateToChat,
                        modifier = Modifier.weight(1f)
                    )

                    ArcherBottomPill(
                        label = "👁 Vision",
                        icon = Icons.Default.Visibility,
                        color = WarningAmber,
                        onClick = {
                            scope.launch {
                                val vis = FastVisionRouter.captureScreen(modeRaw = "auto")
                                ai.antigem.MainActivity.showToast("Screen captured: ${vis.resolvedMode} (${vis.uiNodeCount} nodes)")
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Modals & Sheets
        if (showApiKeySheet) {
            MultimodalLiveApiHubSheet(
                liveState = liveState,
                onDismiss = { showApiKeySheet = false },
                onSaveApiKey = { k ->
                    liveService.setCustomApiKey(k)
                    JarvisPreferences.pref("tts_api_key", "").let { }
                },
                onSelectVoicePreset = { v -> liveService.updateVoicePreset(v) },
                onSelectPersonality = { p -> liveService.updatePersonality(p) }
            )
        }
    }
}

@Composable
private fun ArcherTopHeaderBar(
    onOpenKeySheet: () -> Unit,
    onNavigateToIde: () -> Unit,
    onNavigateToChat: () -> Unit,
    onNavigateToTerminal: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CyberSurfaceColor)
            .border(1.dp, MatrixGreen.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Archer AI Logo + Live Indicator
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MatrixGreen.copy(alpha = 0.2f))
                    .border(1.dp, MatrixGreen, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.Psychology,
                    contentDescription = null,
                    tint = MatrixGreen,
                    modifier = Modifier.size(16.dp)
                )
            }

            Column {
                Text(
                    text = "ARCHER AI",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "127.0.0.1:1236 MCP ONLINE",
                    color = MatrixGreen,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // AntiGem Workspace Switcher Pills
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MatrixGreen.copy(alpha = 0.15f))
                    .border(1.dp, MatrixGreen, RoundedCornerShape(10.dp))
                    .clickable { onNavigateToIde() }
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "IDE",
                    color = MatrixGreen,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(CyberCyan.copy(alpha = 0.15f))
                    .border(1.dp, CyberCyan, RoundedCornerShape(10.dp))
                    .clickable { onNavigateToChat() }
                    .padding(horizontal = 9.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "CHAT",
                    color = CyberCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace
                )
            }

            IconButton(
                onClick = onOpenKeySheet,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = "api key",
                    tint = WarningAmber,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ArcherBeveledButton(
    label: String,
    icon: ImageVector,
    highlighted: Boolean = false,
    accentColor: Color = CyberCyan,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (highlighted) accentColor.copy(alpha = 0.18f) else CyberSurfaceColor)
            .border(1.2.dp, if (highlighted) accentColor else Color(0xFF1E382B), shape)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (highlighted) accentColor else Color(0xFFB0C0B8),
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            color = if (highlighted) Color.White else Color(0xFFB0C0B8),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun ArcherTranscriptBox(
    archerText: String,
    userText: String,
    isListening: Boolean,
    isSpeaking: Boolean,
    onGlobeTap: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CyberSurfaceColor)
            .border(1.dp, MatrixGreen.copy(alpha = 0.4f), shape)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Archer Speech (Left)
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0B1F16))
                .border(1.dp, MatrixGreen.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isSpeaking) MatrixGreen else CyberCyan)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "ARCHER",
                    color = MatrixGreen,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = archerText,
                color = Color(0xFFE0FFF4),
                fontSize = 11.5.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp
            )
        }

        // User Transcript (Right)
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0B1924))
                .border(1.dp, CyberCyan.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (isListening) PulseRose else CyberCyan)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "YOU",
                    color = CyberCyan,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = userText,
                color = Color(0xFFD6F5FF),
                fontSize = 11.5.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun ArcherCompactLiveBar(
    liveState: ai.antigem.archer.MultimodalLiveSessionState,
    screenShareActive: Boolean,
    onToggleLive: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleScreen: () -> Unit,
    onOpenHub: () -> Unit
) {
    val live = liveState.isLiveActive
    val connected = live && liveState.isWebSocketConnected
    val shape = RoundedCornerShape(14.dp)
    val dotColor = when {
        !live -> CyberCyan
        connected -> MatrixGreen
        else -> WarningAmber
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CyberSurfaceColor)
            .border(1.dp, MatrixGreen.copy(alpha = 0.4f), shape)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(dotColor)
        )

        Text(
            text = if (!live) "GEMINI LIVE STANDBY" else if (connected) "LIVE CONNECTED" else "CONNECTING...",
            color = Color(0xFFE0FFF4),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )

        // Mic Toggle
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (liveState.isMicRecording) MatrixGreen.copy(alpha = 0.2f) else PulseRose.copy(alpha = 0.2f))
                .border(1.dp, if (liveState.isMicRecording) MatrixGreen else PulseRose, CircleShape)
                .clickable { onToggleMic() }
        ) {
            Icon(
                imageVector = if (liveState.isMicRecording) Icons.Default.Mic else Icons.Default.MicOff,
                contentDescription = null,
                tint = if (liveState.isMicRecording) MatrixGreen else PulseRose,
                modifier = Modifier.size(16.dp)
            )
        }

        // Primary LIVE / STOP Button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(if (live) Brush.horizontalGradient(listOf(PulseRose, Color(0xFFFF758F))) else Brush.horizontalGradient(listOf(MatrixGreen, CyberCyan)))
                .clickable { onToggleLive() }
                .padding(horizontal = 14.dp, vertical = 5.dp)
        ) {
            Text(
                text = if (live) "STOP" else "LIVE",
                color = if (live) Color.White else Color(0xFF03140C),
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun ArcherBottomPill(
    label: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.5f), shape)
            .clickable { onClick() }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ArcherCyberGridBackground() {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        // Radial green-cyan glow at center
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF00FFA3).copy(alpha = 0.08f),
                    Color(0xFF00E5FF).copy(alpha = 0.03f),
                    Color.Transparent
                ),
                center = Offset(w / 2f, h * 0.45f),
                radius = w * 0.75f
            ),
            radius = w * 0.75f,
            center = Offset(w / 2f, h * 0.45f)
        )

        // Subtle matrix cyber grid lines
        val step = 38f
        var x = 0f
        while (x < w) {
            drawLine(
                color = Color(0xFF00FFA3).copy(alpha = 0.025f),
                start = Offset(x, 0f),
                end = Offset(x, h),
                strokeWidth = 1f
            )
            x += step
        }
        var y = 0f
        while (y < h) {
            drawLine(
                color = Color(0xFF00FFA3).copy(alpha = 0.025f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
            y += step
        }
    }
}
