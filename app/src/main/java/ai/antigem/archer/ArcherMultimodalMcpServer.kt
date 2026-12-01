package ai.antigem.archer

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.util.Log
import ai.antigem.data.automation.AutomationAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/**
 * Lightweight local HTTP + JSON-RPC 2.0 MCP Server bound strictly to `127.0.0.1:1236`.
 *
 * Security Guarantees:
 * - Strictly bound to `InetAddress.getLoopbackAddress()` (`127.0.0.1`) on fixed port `1236`.
 * - Persists a cryptographically random 256-bit Bearer token in app-private `context.filesDir/mcp_token.txt`.
 * - Enforces constant-time `Authorization: Bearer <token>` validation on all MCP JSON-RPC requests.
 * - Rejects any HTTP request containing an `Origin` header (`403 Forbidden`) to prevent browser CSRF.
 * - Bounds header & body reads with socket timeouts so stalled local clients cannot block threads.
 */
object ArcherMultimodalMcpServer {

    private const val TAG = "ArcherMultimodalMcp"
    const val LOOPBACK_HOST = "127.0.0.1"
    const val MCP_PORT = 1240
    private const val TOKEN_FILE_NAME = "mcp_token.txt"
    private const val PROTOCOL_VERSION = "2024-11-05"
    private const val MAX_HEADER_BYTES = 16 * 1024
    private const val MAX_BODY_BYTES = 256 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val serverLock = Any()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var acceptJob: Job? = null

    @Volatile
    private var cachedToken: String = ""

    @Volatile
    private var appContextRef: Context? = null

    private val _state = MutableStateFlow(ArcherMcpServerState())
    val state: StateFlow<ArcherMcpServerState> = _state.asStateFlow()

    /**
     * Generates (if absent) and persists the private local Bearer token in `context.filesDir/mcp_token.txt`.
     * Never writes the token value to system logs.
     */
    fun getOrCreateBearerToken(context: Context): String {
        appContextRef = context.applicationContext
        val current = cachedToken
        if (current.length >= 32) return current

        synchronized(serverLock) {
            if (cachedToken.length >= 32) return cachedToken
            val tokenFile = File(context.applicationContext.filesDir, TOKEN_FILE_NAME)
            val existing = runCatching {
                if (tokenFile.exists()) tokenFile.readText(StandardCharsets.UTF_8).trim() else ""
            }.getOrDefault("")

            if (existing.length >= 32) {
                cachedToken = existing
                return existing
            }

            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            val generated = bytes.joinToString("") { "%02x".format(it) }
            runCatching {
                tokenFile.writeText(generated, StandardCharsets.UTF_8)
                tokenFile.setReadable(false, false)
                tokenFile.setReadable(true, true)
                tokenFile.setWritable(false, false)
                tokenFile.setWritable(true, true)
            }
            cachedToken = generated
            return generated
        }
    }

    /**
     * Starts the local MCP server strictly on `127.0.0.1:1236`.
     * Safe to call multiple times (idempotent if already running).
     */
    fun start(context: Context): Boolean {
        appContextRef = context.applicationContext
        val token = getOrCreateBearerToken(context)
        if (token.isBlank()) {
            Log.e(TAG, "Cannot start MCP server: failed to generate or load bearer token")
            return false
        }

        synchronized(serverLock) {
            if (_state.value.isRunning && serverSocket?.isClosed == false) {
                return true
            }

            try {
                val loopback = InetAddress.getByName(LOOPBACK_HOST)
                val socket = ServerSocket(MCP_PORT, 50, loopback)
                serverSocket = socket

                _state.update {
                    it.copy(
                        isRunning = true,
                        host = LOOPBACK_HOST,
                        port = MCP_PORT,
                        isPortBusy = false,
                        statusText = "Antigravity MCP Online: $LOOPBACK_HOST:$MCP_PORT",
                        lastError = ""
                    )
                }

                acceptJob?.cancel()
                acceptJob = scope.launch {
                    acceptLoop(socket, context.applicationContext)
                }
                Log.i(TAG, "ArcherMultimodalMcpServer started successfully on $LOOPBACK_HOST:$MCP_PORT")
                return true
            } catch (e: BindException) {
                Log.w(TAG, "Port $MCP_PORT already in use on $LOOPBACK_HOST: ${e.message}")
                _state.update {
                    it.copy(
                        isRunning = false,
                        isPortBusy = true,
                        statusText = "Port $MCP_PORT Busy",
                        lastError = e.message.orEmpty()
                    )
                }
                return false
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start ArcherMultimodalMcpServer: ${e.message}", e)
                _state.update {
                    it.copy(
                        isRunning = false,
                        statusText = "MCP Start Failed",
                        lastError = e.message.orEmpty()
                    )
                }
                return false
            }
        }
    }

    fun stop() {
        synchronized(serverLock) {
            acceptJob?.cancel()
            acceptJob = null
            try {
                serverSocket?.close()
            } catch (_: Exception) {}
            serverSocket = null
            _state.update {
                it.copy(
                    isRunning = false,
                    statusText = "Antigravity MCP Stopped"
                )
            }
        }
    }

    private suspend fun acceptLoop(server: ServerSocket, context: Context) {
        withContext(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val clientSocket: Socket = try {
                    server.accept()
                } catch (e: IOException) {
                    if (server.isClosed) break
                    continue
                }

                clientSocket.soTimeout = 10000
                launch(Dispatchers.IO) {
                    handleClientConnection(clientSocket, context)
                }
            }
        }
    }

    private data class ParsedHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray
    )

    private suspend fun handleClientConnection(socket: Socket, context: Context) {
        try {
            socket.use { s ->
                val input = BufferedInputStream(s.getInputStream())
                val output = s.getOutputStream()

                val req = readHttpRequest(input) ?: run {
                    writeHttpResponse(output, 400, "Bad Request", "text/plain", "Bad Request\n".toByteArray())
                    return
                }

                val cleanPath = req.path.substringBefore("?").trim()
                if (req.method.equals("GET", ignoreCase = true) && cleanPath == "/health") {
                    val healthJson = JSONObject().apply {
                        put("status", "ok")
                        put("port", MCP_PORT)
                        put("service", "archer-multimodal-mcp")
                        put("protocol", PROTOCOL_VERSION)
                    }.toString(2)
                    writeHttpResponse(output, 200, "OK", "application/json", healthJson.toByteArray(StandardCharsets.UTF_8))
                    return
                }

                if (req.headers.containsKey("origin")) {
                    Log.w(TAG, "Blocked request with Origin header to prevent CSRF: ${req.headers["origin"]}")
                    val csrfErr = JSONObject().put("error", "Cross-origin requests forbidden").toString()
                    writeHttpResponse(output, 403, "Forbidden", "application/json", csrfErr.toByteArray(StandardCharsets.UTF_8))
                    return
                }

                if (!req.method.equals("POST", ignoreCase = true)) {
                    val methodErr = JSONObject().put("error", "Use POST for MCP JSON-RPC 2.0 or GET /health").toString()
                    writeHttpResponse(output, 405, "Method Not Allowed", "application/json", methodErr.toByteArray(StandardCharsets.UTF_8))
                    return
                }

                if (cleanPath != "/" && cleanPath != "/mcp" && cleanPath != "/rpc") {
                    val notFound = JSONObject().put("error", "Endpoint not found: $cleanPath").toString()
                    writeHttpResponse(output, 404, "Not Found", "application/json", notFound.toByteArray(StandardCharsets.UTF_8))
                    return
                }

                val authHeader = req.headers["authorization"].orEmpty()
                if (!isValidBearerToken(authHeader, context)) {
                    val unauthJson = JSONObject().put("error", "Unauthorized: invalid Bearer token").toString()
                    writeHttpResponse(output, 401, "Unauthorized", "application/json", unauthJson.toByteArray(StandardCharsets.UTF_8))
                    return
                }

                val rawBodyString = String(req.body, StandardCharsets.UTF_8).trim()
                if (rawBodyString.isBlank() || !rawBodyString.startsWith("{")) {
                    val jsonRpcErr = jsonRpcError(null, -32700, "Parse error: expected JSON object").toString()
                    writeHttpResponse(output, 400, "Bad Request", "application/json", jsonRpcErr.toByteArray(StandardCharsets.UTF_8))
                    return
                }

                val requestJson = runCatching { JSONObject(rawBodyString) }.getOrNull() ?: run {
                    val jsonRpcErr = jsonRpcError(null, -32700, "Parse error: invalid JSON").toString()
                    writeHttpResponse(output, 400, "Bad Request", "application/json", jsonRpcErr.toByteArray(StandardCharsets.UTF_8))
                    return
                }

                val responseJson = handleJsonRpcRequest(requestJson, context)
                _state.update { it.copy(handledRequests = it.handledRequests + 1) }

                if (responseJson != null) {
                    val outBytes = responseJson.toString().toByteArray(StandardCharsets.UTF_8)
                    writeHttpResponse(output, 200, "OK", "application/json", outBytes)
                } else {
                    writeHttpResponse(output, 204, "No Content", "application/json", ByteArray(0))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Client connection error: ${e.message}")
        }
    }

    private fun isValidBearerToken(authHeader: String, context: Context): Boolean {
        if (!authHeader.startsWith("Bearer ", ignoreCase = true)) return false
        val tokenProvided = authHeader.substring(7).trim()
        val expectedToken = getOrCreateBearerToken(context)
        if (expectedToken.length < 32 || tokenProvided.length < 32) return false
        return MessageDigest.isEqual(
            tokenProvided.toByteArray(StandardCharsets.UTF_8),
            expectedToken.toByteArray(StandardCharsets.UTF_8)
        )
    }

    private suspend fun handleJsonRpcRequest(request: JSONObject, context: Context): JSONObject? {
        val jsonrpc = request.optString("jsonrpc", "2.0")
        val id = request.opt("id")
        val hasId = id != null && id != JSONObject.NULL
        val method = request.optString("method", "").trim()
        val params = request.optJSONObject("params") ?: JSONObject()

        return when (method) {
            "initialize" -> {
                val result = JSONObject().apply {
                    put("protocolVersion", PROTOCOL_VERSION)
                    put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                    put("serverInfo", JSONObject().put("name", "archer-multimodal-mcp").put("version", "1.0.0"))
                }
                jsonRpcResult(id, result)
            }

            "notifications/initialized" -> {
                if (hasId) jsonRpcResult(id, JSONObject()) else null
            }

            "ping" -> jsonRpcResult(id, JSONObject())

            "tools/list" -> jsonRpcResult(id, JSONObject().put("tools", buildToolsDeclaration()))

            "tools/call" -> {
                val toolName = params.optString("name", "").trim()
                val args = params.optJSONObject("arguments") ?: JSONObject()
                executeToolCall(id, toolName, args, context)
            }

            else -> {
                if (!hasId) null
                else jsonRpcError(id, -32601, "Method not found: $method")
            }
        }
    }

    private fun buildToolsDeclaration(): JSONArray = JSONArray().apply {
        put(
            JSONObject().apply {
                put("name", "multimodal_speak")
                put("description", "Speak a message naturally through Archer AI Multimodal Live voice (Bangla/English) while animating the 3D Holographic Globe.")
                put(
                    "inputSchema",
                    JSONObject().apply {
                        put("type", "object")
                        put("properties", JSONObject().put(
                            "message",
                            JSONObject().put("type", "string").put("description", "The message for Archer AI to speak aloud.")
                        ))
                        put("required", JSONArray().put("message"))
                    }
                )
            }
        )
        put(
            JSONObject().apply {
                put("name", "multimodal_speak_and_listen")
                put("description", "Speak a prompt through Archer AI Multimodal Live, keep the microphone open for the user's spoken reply, and return the captured reply transcript.")
                put(
                    "inputSchema",
                    JSONObject().apply {
                        put("type", "object")
                        put("properties", JSONObject().apply {
                            put("message", JSONObject().put("type", "string").put("description", "The prompt or question to speak aloud to the user."))
                            put("timeout_ms", JSONObject().put("type", "integer").put("description", "Optional reply wait timeout in milliseconds (default 20000).").put("default", 20000))
                        })
                        put("required", JSONArray().put("message"))
                    }
                )
            }
        )
        put(
            JSONObject().apply {
                put("name", "multimodal_see_screen")
                put("description", "Inspect the Android screen using FastVisionRouter: fast_ui_tree (sub-100ms Accessibility tree), live_screen (compact JPEG capture), or auto (UI tree first, auto-attaches JPEG if visual/WebView).")
                put(
                    "inputSchema",
                    JSONObject().apply {
                        put("type", "object")
                        put("properties", JSONObject().put(
                            "mode",
                            JSONObject().put("type", "string").put("enum", JSONArray().put("auto").put("fast_ui_tree").put("live_screen")).put("default", "auto")
                        ))
                    }
                )
            }
        )
        put(
            JSONObject().apply {
                put("name", "multimodal_live_status")
                put("description", "Report live readiness of MultimodalLiveService, PermanentScreenCaptureService, AccessibilityService, and this MCP server.")
                put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject()))
            }
        )
        put(
            JSONObject().apply {
                put("name", "get_archer_status")
                put("description", "Alias for multimodal_live_status: reports full engine status.")
                put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject()))
            }
        )
        put(
            JSONObject().apply {
                put("name", "android_ui_action")
                put("description", "Safely perform an Android UI action (tap, swipe, back, home, or launch_app) via AccessibilityService.")
                put(
                    "inputSchema",
                    JSONObject().apply {
                        put("type", "object")
                        put("properties", JSONObject().apply {
                            put("action", JSONObject().put("type", "string").put("enum", JSONArray().put("tap").put("swipe").put("back").put("home").put("launch_app")))
                            put("x", JSONObject().put("type", "integer").put("description", "Screen X coordinate for tap or swipe start."))
                            put("y", JSONObject().put("type", "integer").put("description", "Screen Y coordinate for tap or swipe start."))
                            put("end_x", JSONObject().put("type", "integer").put("description", "Screen X coordinate for swipe end."))
                            put("end_y", JSONObject().put("type", "integer").put("description", "Screen Y coordinate for swipe end."))
                            put("package_name", JSONObject().put("type", "string").put("description", "Package name to launch (for launch_app action)."))
                        })
                        put("required", JSONArray().put("action"))
                    }
                )
            }
        )
    }

    private suspend fun executeToolCall(
        id: Any?,
        toolName: String,
        args: JSONObject,
        context: Context
    ): JSONObject {
        return when (toolName) {
            "multimodal_speak" -> {
                val message = args.optString("message", "").trim()
                if (message.isBlank()) {
                    return jsonRpcError(id, -32602, "Invalid params: 'message' is required")
                }
                val ok = MultimodalAgentBridge.speakViaMultimodal(message)
                val payload = JSONObject().put("spoken", ok).put("message", message)
                mcpToolResult(id, text = payload.toString(), isError = !ok)
            }

            "multimodal_speak_and_listen" -> {
                val message = args.optString("message", "").trim()
                if (message.isBlank()) {
                    return jsonRpcError(id, -32602, "Invalid params: 'message' is required")
                }
                val timeoutMs = args.optLong("timeout_ms", 20000L).coerceIn(3000L, 120000L)
                val reply = MultimodalAgentBridge.speakAndListenViaMultimodal(message, timeoutMs)
                val timedOut = reply.startsWith("TIMEOUT:")
                val payload = JSONObject().put("prompt_spoken", message).put("user_reply", reply).put("timed_out", timedOut)
                mcpToolResult(id, text = payload.toString(), isError = false)
            }

            "multimodal_see_screen" -> {
                val mode = args.optString("mode", "auto")
                val vision = FastVisionRouter.captureScreen(modeRaw = mode, includeVisualContextDescription = true)
                val content = JSONArray().apply {
                    put(
                        JSONObject()
                            .put("type", "text")
                            .put("text", vision.toJson(includeBase64Field = true).toString())
                    )
                    if (vision.imageAttached && vision.jpegBase64.isNotBlank()) {
                        put(
                            JSONObject()
                                .put("type", "image")
                                .put("data", vision.jpegBase64)
                                .put("mimeType", "image/jpeg")
                        )
                    }
                }
                jsonRpcResult(id, JSONObject().put("content", content).put("isError", false))
            }

            "multimodal_live_status", "get_archer_status" -> {
                val statusJson = MultimodalAgentBridge.getLiveStatusJson()
                mcpToolResult(id, text = statusJson.toString(2), isError = false)
            }

            "android_ui_action" -> {
                val action = args.optString("action", "").trim().lowercase(Locale.ROOT)
                executeAndroidUiAction(id, context, action, args)
            }

            else -> {
                jsonRpcError(id, -32601, "Tool not found: $toolName")
            }
        }
    }

    private suspend fun executeAndroidUiAction(
        id: Any?,
        context: Context,
        action: String,
        args: JSONObject
    ): JSONObject {
        val resultJson = JSONObject().put("action", action)
        val svc = AutomationAccessibilityService.instance

        return when (action) {
            "tap" -> {
                val x = args.optInt("x", -1)
                val y = args.optInt("y", -1)
                if (x < 0 || y < 0) {
                    return jsonRpcError(id, -32602, "Invalid params: non-negative 'x' and 'y' are required for tap")
                }
                if (svc == null) {
                    return mcpToolResult(id, resultJson.put("ok", false).put("error", "Accessibility service is not active").toString(), isError = true)
                }
                val path = Path().apply { moveTo(x.toFloat(), y.toFloat()); lineTo(x.toFloat(), y.toFloat()) }
                val ok = svc.gesture(path, 50L)
                mcpToolResult(id, resultJson.put("ok", ok).put("x", x).put("y", y).toString(), isError = !ok)
            }

            "swipe" -> {
                val x = args.optInt("x", -1)
                val y = args.optInt("y", -1)
                val endX = args.optInt("end_x", -1)
                val endY = args.optInt("end_y", -1)
                if (x < 0 || y < 0 || endX < 0 || endY < 0) {
                    return jsonRpcError(id, -32602, "Invalid params: 'x', 'y', 'end_x', 'end_y' are required for swipe")
                }
                if (svc == null) {
                    return mcpToolResult(id, resultJson.put("ok", false).put("error", "Accessibility service is not active").toString(), isError = true)
                }
                val path = Path().apply { moveTo(x.toFloat(), y.toFloat()); lineTo(endX.toFloat(), endY.toFloat()) }
                val ok = svc.gesture(path, 300L)
                mcpToolResult(id, resultJson.put("ok", ok).put("x", x).put("y", y).put("end_x", endX).put("end_y", endY).toString(), isError = !ok)
            }

            "back" -> {
                if (svc == null) {
                    return mcpToolResult(id, resultJson.put("ok", false).put("error", "Accessibility service is not active").toString(), isError = true)
                }
                val ok = svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                mcpToolResult(id, resultJson.put("ok", ok).toString(), isError = !ok)
            }

            "home" -> {
                if (svc == null) {
                    return mcpToolResult(id, resultJson.put("ok", false).put("error", "Accessibility service is not active").toString(), isError = true)
                }
                val ok = svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                mcpToolResult(id, resultJson.put("ok", ok).toString(), isError = !ok)
            }

            "launch_app" -> {
                val pkg = args.optString("package_name", "").trim()
                if (pkg.isBlank()) {
                    return jsonRpcError(id, -32602, "Invalid params: 'package_name' is required for launch_app")
                }
                val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
                if (launchIntent == null) {
                    return mcpToolResult(id, resultJson.put("ok", false).put("error", "App not installed or not launchable: $pkg").toString(), isError = true)
                }
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val ok = runCatching { context.startActivity(launchIntent); true }.getOrDefault(false)
                mcpToolResult(id, resultJson.put("ok", ok).put("package_name", pkg).toString(), isError = !ok)
            }

            else -> jsonRpcError(id, -32602, "Unsupported android action: $action")
        }
    }

    private fun jsonRpcResult(id: Any?, result: JSONObject): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id ?: JSONObject.NULL)
        put("result", result)
    }

    private fun jsonRpcError(id: Any?, code: Int, message: String): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id ?: JSONObject.NULL)
        put("error", JSONObject().put("code", code).put("message", message))
    }

    private fun mcpToolResult(id: Any?, text: String, isError: Boolean): JSONObject {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", text))
        return jsonRpcResult(id, JSONObject().put("content", content).put("isError", isError))
    }

    private fun readHttpRequest(input: BufferedInputStream): ParsedHttpRequest? {
        val headerBytes = ByteArrayOutputStream()
        var matched = 0
        while (matched < 4 && headerBytes.size() < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) break
            headerBytes.write(b)
            if ((matched == 0 || matched == 2) && b == '\r'.code) matched++
            else if ((matched == 1 || matched == 3) && b == '\n'.code) matched++
            else matched = if (b == '\r'.code) 1 else 0
        }
        if (matched < 4) return null

        val headerText = String(headerBytes.toByteArray(), StandardCharsets.ISO_8859_1)
        val lines = headerText.split("\r\n")
        if (lines.isEmpty() || lines[0].isBlank()) return null

        val requestLineParts = lines[0].split(" ")
        if (requestLineParts.size < 2) return null
        val method = requestLineParts[0].trim().uppercase(Locale.ROOT)
        val path = requestLineParts[1].trim()

        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank()) break
            val colon = line.indexOf(':')
            if (colon > 0) {
                val key = line.substring(0, colon).trim().lowercase(Locale.ROOT)
                val value = line.substring(colon + 1).trim()
                headers[key] = value
            }
        }

        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        if (contentLength > MAX_BODY_BYTES) return null

        val body = ByteArray(contentLength)
        var totalRead = 0
        while (totalRead < contentLength) {
            val read = input.read(body, totalRead, contentLength - totalRead)
            if (read == -1) break
            totalRead += read
        }
        if (totalRead < contentLength) return null

        return ParsedHttpRequest(method = method, path = path, headers = headers, body = body)
    }

    private fun writeHttpResponse(
        output: java.io.OutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        body: ByteArray
    ) {
        val headers = buildString {
            append("HTTP/1.1 $statusCode $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("\r\n")
        }
        output.write(headers.toByteArray(StandardCharsets.ISO_8859_1))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }
}
