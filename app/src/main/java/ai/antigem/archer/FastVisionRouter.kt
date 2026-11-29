package ai.antigem.archer

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import ai.antigem.data.automation.AutomationAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.ArrayDeque
import java.util.Locale

/**
 * Ultra-fast multimodal screen perception router for Antigravity MCP (`multimodal_see_screen`).
 *
 * Modes:
 * - `"fast_ui_tree"`: Reads active package, visible text nodes, clickable elements, and screen bounds
 *   directly from Accessibility in milliseconds without bitmap encoding.
 * - `"live_screen"`: Captures the latest screen frame via [PermanentScreenCaptureService] /
 *   [ScreenCaptureSessionBus] (or Accessibility screenshot fallback) as a compact JPEG base64 string.
 * - `"auto"` (default): Runs `"fast_ui_tree"` first. Returns immediately when the UI tree is rich;
 *   automatically attaches `"live_screen"` when the screen is visual-heavy or UI nodes are sparse.
 */
object FastVisionRouter {

    private const val MAX_TEXT_NODES = 90
    private const val MAX_CLICKABLE_NODES = 60
    private const val MAX_SCREEN_JPEG_DIM = 720
    private const val SCREEN_JPEG_QUALITY = 62

    private const val RICH_TEXT_NODE_THRESHOLD = 4
    private const val RICH_CHAR_COUNT_THRESHOLD = 45

    private data class CapturedFramePayload(
        val jpegBase64: String,
        val width: Int,
        val height: Int,
        val byteCount: Int
    )

    suspend fun captureScreen(
        modeRaw: String? = "auto",
        includeVisualContextDescription: Boolean = true
    ): FastVisionResult {
        val startedAt = System.currentTimeMillis()
        val mode = FastVisionMode.fromWire(modeRaw)

        return when (mode) {
            FastVisionMode.FAST_UI_TREE -> {
                val obs = readUiTreeFast()
                buildResult(
                    requestedMode = mode.wireName,
                    resolvedMode = "fast_ui_tree",
                    startedAtMs = startedAt,
                    observation = obs,
                    frame = null,
                    includeVisualContextDescription = includeVisualContextDescription,
                    note = if (obs == null) {
                        "Accessibility service is not active or active window root is unavailable."
                    } else ""
                )
            }

            FastVisionMode.LIVE_SCREEN -> {
                val obs = readUiTreeFast()
                val frame = captureLiveScreenJpeg()
                buildResult(
                    requestedMode = mode.wireName,
                    resolvedMode = "live_screen",
                    startedAtMs = startedAt,
                    observation = obs,
                    frame = frame,
                    includeVisualContextDescription = includeVisualContextDescription,
                    note = when {
                        frame == null && obs != null -> "Live screen frame unavailable; returned accessibility UI tree."
                        frame == null && obs == null -> "Neither screen frame nor accessibility service returned data."
                        else -> ""
                    }
                )
            }

            FastVisionMode.AUTO -> {
                val obs = readUiTreeFast()
                val isRich = obs != null && isUiTreeRichEnough(obs)

                if (isRich) {
                    buildResult(
                        requestedMode = mode.wireName,
                        resolvedMode = "fast_ui_tree",
                        startedAtMs = startedAt,
                        observation = obs,
                        frame = null,
                        includeVisualContextDescription = includeVisualContextDescription,
                        note = "Native UI tree was rich enough; skipped JPEG encoding for sub-100ms latency."
                    )
                } else {
                    val frame = captureLiveScreenJpeg()
                    val reason = when {
                        obs == null && frame != null -> "Accessibility service inactive; attached live JPEG screen frame."
                        obs == null && frame == null -> "Neither accessibility nor live screen capture returned data."
                        frame != null -> "UI tree sparse or visual-heavy; attached live JPEG screen frame."
                        else -> "Live screen frame capture failed; falling back to partial UI tree."
                    }

                    buildResult(
                        requestedMode = mode.wireName,
                        resolvedMode = if (frame != null) "live_screen" else "fast_ui_tree",
                        startedAtMs = startedAt,
                        observation = obs,
                        frame = frame,
                        includeVisualContextDescription = includeVisualContextDescription,
                        note = reason
                    )
                }
            }
        }
    }

    private suspend fun readUiTreeFast(): RichScreenObservation? {
        val service = AutomationAccessibilityService.instance ?: return null
        return withTimeoutOrNull(1800L) {
            withContext(Dispatchers.Main) {
                runCatching { captureFromAccessibility(service) }.getOrNull()
            }
        }
    }

    private fun captureFromAccessibility(service: AutomationAccessibilityService): RichScreenObservation? {
        val root = try { service.rootInActiveWindow } catch (_: Exception) { null } ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val dm = service.resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(720)
        val screenH = dm.heightPixels.coerceAtLeast(1280)

        var windowTitle = service.foregroundClass.orEmpty()
        var isKeyboardVisible = false
        try {
            val winList = service.windows
            if (!winList.isNullOrEmpty()) {
                for (w in winList) {
                    if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                        isKeyboardVisible = true
                    }
                    if (w.isActive && !w.title.isNullOrBlank()) {
                        windowTitle = w.title.toString().trim()
                    }
                }
            }
        } catch (_: Exception) {}

        val richNodes = ArrayList<RichUiNode>(140)
        val visitedSeen = HashSet<String>(160)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0

        while (queue.isNotEmpty() && visited < 480 && richNodes.size < 140) {
            val cur = queue.removeFirst()
            visited++
            for (i in 0 until cur.childCount) {
                cur.getChild(i)?.let { queue.add(it) }
            }
            if (!cur.isVisibleToUser) continue

            val rect = Rect()
            cur.getBoundsInScreen(rect)
            if (rect.width() <= 4 || rect.height() <= 4) continue
            if (rect.right <= 0 || rect.bottom <= 0 || rect.left >= screenW || rect.top >= screenH) continue

            val text = cur.text?.toString()?.replace('\n', ' ')?.trim().orEmpty().take(110)
            val desc = cur.contentDescription?.toString()?.replace('\n', ' ')?.trim().orEmpty().take(110)
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                cur.hintText?.toString()?.replace('\n', ' ')?.trim().orEmpty().take(80)
            } else ""
            val viewId = cur.viewIdResourceName?.substringAfter('/')?.trim().orEmpty()
            val clsShort = cur.className?.toString()?.substringAfterLast('.')?.trim().orEmpty().ifBlank { "View" }

            val isClickable = cur.isClickable
            val isEditable = cur.isEditable
            val isScrollable = cur.isScrollable

            if (text.isBlank() && desc.isBlank() && hint.isBlank() && !isEditable && !isScrollable && !(isClickable && viewId.isNotBlank())) {
                continue
            }

            val cx = rect.centerX().coerceIn(0, screenW)
            val cy = rect.centerY().coerceIn(0, screenH)
            val dedupKey = "$clsShort|$text|$desc|$viewId|${cx / 12},${cy / 12}|$isEditable|$isScrollable"
            if (!visitedSeen.add(dedupKey)) continue

            val zone = when {
                cy < (screenH * 0.17f) -> "HEADER"
                cy > (screenH * 0.83f) -> "BOTTOM"
                else -> "BODY"
            }

            richNodes.add(
                RichUiNode(
                    index = richNodes.size + 1,
                    zone = zone,
                    className = clsShort,
                    viewId = viewId,
                    text = text,
                    contentDesc = desc,
                    hintText = hint,
                    bounds = rect,
                    cx = cx,
                    cy = cy,
                    clickable = isClickable,
                    editable = isEditable,
                    scrollable = isScrollable,
                    focused = cur.isFocused,
                    selected = cur.isSelected
                )
            )
        }

        return RichScreenObservation(
            packageName = pkg,
            windowTitle = windowTitle,
            screenWidth = screenW,
            screenHeight = screenH,
            isKeyboardVisible = isKeyboardVisible,
            nodes = richNodes
        )
    }

    private fun isUiTreeRichEnough(obs: RichScreenObservation): Boolean {
        if (obs.nodes.isEmpty()) return false

        val pkgLower = obs.packageName.lowercase(Locale.ROOT)
        val visualHeavyPackage = pkgLower.contains("camera") ||
            pkgLower.contains("gallery") ||
            pkgLower.contains("photos") ||
            pkgLower.contains("youtube") ||
            pkgLower.contains("netflix") ||
            pkgLower.contains("maps")

        var meaningfulTextNodes = 0
        var totalReadableChars = 0
        var webViewOrSurfaceCount = 0

        for (node in obs.nodes) {
            val clsLower = node.className.lowercase(Locale.ROOT)
            if (clsLower.contains("webview") || clsLower.contains("surfaceview") || clsLower.contains("textureview") || clsLower.contains("opengl")) {
                webViewOrSurfaceCount++
            }
            val label = node.text.ifBlank { node.contentDesc }.trim()
            if (label.length >= 2) {
                meaningfulTextNodes++
                totalReadableChars += label.length
            }
        }

        if (visualHeavyPackage && meaningfulTextNodes < 10) return false
        if (webViewOrSurfaceCount > 0 && meaningfulTextNodes < 6) return false

        return meaningfulTextNodes >= RICH_TEXT_NODE_THRESHOLD &&
            totalReadableChars >= RICH_CHAR_COUNT_THRESHOLD
    }

    private suspend fun captureLiveScreenJpeg(): CapturedFramePayload? {
        val bitmap: Bitmap = withTimeoutOrNull(4200L) {
            val cached = ScreenCaptureSessionBus.latestCapturedBitmap
            if (cached != null) return@withTimeoutOrNull cached

            // Try accessibility screenshot if available
            val svc = AutomationAccessibilityService.instance
            if (svc != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val scrResult = svc.screenshot()
                if (scrResult.isSuccess) {
                    val bmp = scrResult.getOrNull()
                    if (bmp != null) return@withTimeoutOrNull bmp
                }
            }
            null
        } ?: return null

        return withContext(Dispatchers.Default) {
            runCatching {
                val origW = bitmap.width
                val origH = bitmap.height
                if (origW <= 0 || origH <= 0) return@runCatching null

                val maxDim = MAX_SCREEN_JPEG_DIM
                val scale = if (maxOf(origW, origH) > maxDim) {
                    maxDim.toFloat() / maxOf(origW, origH).toFloat()
                } else 1.0f

                val targetW = ((origW * scale).toInt() / 2) * 2
                val targetH = ((origH * scale).toInt() / 2) * 2

                val scaledBitmap = if (scale < 0.98f) {
                    Bitmap.createScaledBitmap(bitmap, targetW.coerceAtLeast(320), targetH.coerceAtLeast(480), true)
                } else bitmap

                val bos = ByteArrayOutputStream(48 * 1024)
                scaledBitmap.compress(Bitmap.CompressFormat.JPEG, SCREEN_JPEG_QUALITY, bos)
                val bytes = bos.toByteArray()
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)

                CapturedFramePayload(
                    jpegBase64 = b64,
                    width = scaledBitmap.width,
                    height = scaledBitmap.height,
                    byteCount = bytes.size
                )
            }.getOrNull()
        }
    }

    private fun buildResult(
        requestedMode: String,
        resolvedMode: String,
        startedAtMs: Long,
        observation: RichScreenObservation?,
        frame: CapturedFramePayload?,
        includeVisualContextDescription: Boolean,
        note: String
    ): FastVisionResult {
        val latency = System.currentTimeMillis() - startedAtMs
        val textArray = JSONArray()
        val clickableArray = JSONArray()

        var clickableCount = 0
        var uiNodeCount = 0

        val screenW = observation?.screenWidth ?: frame?.width ?: 0
        val screenH = observation?.screenHeight ?: frame?.height ?: 0

        if (observation != null) {
            uiNodeCount = observation.nodes.size

            for (node in observation.nodes) {
                val label = node.bestLabel
                if (label.isNotBlank() && textArray.length() < MAX_TEXT_NODES) {
                    val textObj = JSONObject().apply {
                        put("text", label)
                        put("zone", node.zone)
                        put("x", node.cx)
                        put("y", node.cy)
                        if (node.viewId.isNotBlank()) put("id", node.viewId)
                    }
                    textArray.put(textObj)
                }

                if (node.clickable || node.editable || node.scrollable) {
                    clickableCount++
                    if (clickableArray.length() < MAX_CLICKABLE_NODES) {
                        val clickObj = JSONObject().apply {
                            put("index", node.index)
                            put("label", label)
                            put("type", node.className)
                            put("x", node.cx)
                            put("y", node.cy)
                            put("zone", node.zone)
                            if (node.viewId.isNotBlank()) put("id", node.viewId)
                            if (node.editable) put("editable", true)
                            if (node.scrollable) put("scrollable", true)
                        }
                        clickableArray.put(clickObj)
                    }
                }
            }
        }

        val summary = if (includeVisualContextDescription) {
            buildString {
                if (observation != null && observation.packageName.isNotBlank()) {
                    append("Foreground App: ").append(observation.packageName)
                    if (observation.windowTitle.isNotBlank()) {
                        append(" (").append(observation.windowTitle).append(")")
                    }
                    append(". ")
                }
                if (uiNodeCount > 0) {
                    append("Visible interactive elements: ").append(clickableCount)
                    append(", readable text items: ").append(textArray.length()).append(". ")
                }
                if (frame != null) {
                    append("Live screen captured: ${frame.width}x${frame.height} JPEG (${frame.byteCount / 1024} KB).")
                }
            }.trim()
        } else ""

        return FastVisionResult(
            requestedMode = requestedMode,
            resolvedMode = resolvedMode,
            latencyMs = latency,
            packageName = observation?.packageName.orEmpty(),
            windowTitle = observation?.windowTitle.orEmpty(),
            screenWidth = screenW,
            screenHeight = screenH,
            isKeyboardVisible = observation?.isKeyboardVisible ?: false,
            uiTreeAvailable = observation != null && observation.nodes.isNotEmpty(),
            uiNodeCount = uiNodeCount,
            clickableCount = clickableCount,
            textNodesJson = textArray,
            clickableElementsJson = clickableArray,
            imageAttached = frame != null,
            jpegBase64 = frame?.jpegBase64.orEmpty(),
            imageWidth = frame?.width ?: 0,
            imageHeight = frame?.height ?: 0,
            jpegBytes = frame?.byteCount ?: 0,
            visualSummary = summary,
            note = note
        )
    }
}
