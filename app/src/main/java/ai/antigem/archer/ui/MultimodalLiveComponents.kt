package ai.antigem.archer.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ai.antigem.archer.LiveConnectionEngine
import ai.antigem.archer.MultimodalLiveSessionState
import ai.antigem.archer.ScreenCaptureSessionBus
import java.util.concurrent.Executors

val PulseRose = Color(0xFFFF4D8D)

@Composable
fun PremiumActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primaryColor: Color = CyberCyan,
    secondaryColor: Color = MatrixGreen,
    isOutlined: Boolean = false,
    testTag: String = ""
) {
    val shape = RoundedCornerShape(10.dp)
    val baseMod = if (testTag.isNotBlank()) modifier.testTag(testTag) else modifier

    if (isOutlined) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = baseMod
                .height(40.dp)
                .clip(shape)
                .background(Color(0xFF071B19))
                .border(1.dp, primaryColor.copy(alpha = 0.65f), shape)
                .clickable { onClick() }
                .padding(horizontal = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (icon != null) {
                    Icon(imageVector = icon, contentDescription = null, tint = primaryColor, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(text = text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = baseMod
                .height(40.dp)
                .clip(shape)
                .background(Brush.horizontalGradient(listOf(primaryColor, secondaryColor)))
                .clickable { onClick() }
                .padding(horizontal = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (icon != null) {
                    Icon(imageVector = icon, contentDescription = null, tint = Color(0xFF031613), modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(text = text, color = Color(0xFF031613), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
fun MultimodalLiveStudioBar(
    liveState: MultimodalLiveSessionState,
    onToggleLiveSession: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleScreenShare: () -> Unit,
    onToggleCamera: () -> Unit,
    onOpenApiHub: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color(0xDD031614),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.2.dp, CyberCyan.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onToggleLiveSession() }
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (liveState.isWebSocketConnected) MatrixGreen else if (liveState.isConnecting) ParticleGold else Color.Gray)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (liveState.isLiveActive) "GEMINI LIVE" else "OFFLINE",
                    color = if (liveState.isWebSocketConnected) MatrixGreen else Color.LightGray,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.SansSerif
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleMic, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (liveState.isMicRecording) Icons.Default.Mic else Icons.Default.MicOff,
                        contentDescription = "Mic",
                        tint = if (liveState.isMicRecording) MatrixGreen else Color.Gray,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(onClick = onToggleScreenShare, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Default.ScreenShare,
                        contentDescription = "Screen",
                        tint = if (liveState.isScreenShareActive) CyberCyan else Color.Gray,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(onClick = onToggleCamera, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (liveState.isCameraStreamEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                        contentDescription = "Camera",
                        tint = if (liveState.isCameraStreamEnabled) PulseRose else Color.Gray,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(onClick = onOpenApiHub, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = "Key",
                        tint = ParticleGold,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun MultimodalLiveHudOverlayCard(
    liveState: MultimodalLiveSessionState,
    onClose: () -> Unit,
    onTapMic: () -> Unit,
    onTapScreen: () -> Unit,
    onTapCamera: () -> Unit,
    onTapStop: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xF5041417)),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.5.dp, CyberCyan.copy(alpha = 0.75f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (liveState.isWebSocketConnected) MatrixGreen else ParticleGold)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "ARCHER MULTIMODAL LIVE",
                        color = CyberCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenSettings, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Key, contentDescription = "Config", tint = ParticleGold, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Status message line
            Text(
                text = liveState.statusTextBn,
                color = Color.LightGray,
                fontSize = 11.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (liveState.aiTranscript.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = Color(0xFF031A18),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MatrixGreen.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Archer: ${liveState.aiTranscript}",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(8.dp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Control Buttons Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onTapMic,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (liveState.isMicRecording) MatrixGreen.copy(alpha = 0.25f) else Color.DarkGray
                    ),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(if (liveState.isMicRecording) Icons.Default.Mic else Icons.Default.MicOff, null, tint = if (liveState.isMicRecording) MatrixGreen else Color.White, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (liveState.isMicRecording) "Mic ON" else "Mic Muted", fontSize = 11.sp, color = Color.White)
                }

                FilledTonalButton(
                    onClick = onTapScreen,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (liveState.isScreenShareActive) CyberCyan.copy(alpha = 0.25f) else Color.DarkGray
                    ),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(Icons.Default.ScreenShare, null, tint = if (liveState.isScreenShareActive) CyberCyan else Color.White, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (liveState.isScreenShareActive) "Screen ON" else "Screen OFF", fontSize = 11.sp, color = Color.White)
                }

                FilledTonalButton(
                    onClick = onTapStop,
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = StopCrimson.copy(alpha = 0.25f)),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(Icons.Default.Stop, null, tint = StopCrimson, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("STOP", fontSize = 11.sp, color = StopCrimson, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun MultimodalLiveApiHubSheet(
    currentApiKey: String,
    onSaveApiKey: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var keyInput by rememberSaveable { mutableStateOf(currentApiKey) }

    Surface(
        color = Color(0xF506161B),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        border = BorderStroke(1.5.dp, CyberCyan.copy(alpha = 0.8f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Gemini Live API Settings",
                    color = CyberCyan,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "Archer AI Multimodal Live voice ও screen perception ব্যবহারের জন্য আপনার Google Gemini API Key দিন।",
                color = Color.LightGray,
                fontSize = 12.sp
            )

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                label = { Text("Gemini API Key", color = CyberCyan) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(onClick = onDismiss) {
                    Text("বাতিল", color = Color.White)
                }
                Spacer(modifier = Modifier.width(10.dp))
                Button(
                    onClick = {
                        onSaveApiKey(keyInput.trim())
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MatrixGreen)
                ) {
                    Text("সংরক্ষণ করুন", color = Color(0xFF021714), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
