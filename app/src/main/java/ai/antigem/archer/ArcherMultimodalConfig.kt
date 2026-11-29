package ai.antigem.archer

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

object ArcherMultimodalConfig {
    private const val TAG = "ArcherMultimodalConfig"
    const val SERVER_NAME = "archer-multimodal"
    const val SERVER_URL = "http://127.0.0.1:1236/mcp"

    /**
     * Auto-wires the ArcherMultimodalMcpServer into AntiGem's default MCP server configs
     * (`~/.gemini/config/mcp_config.json` and `~/.gemini/antigravity/mcp_config.json`)
     * using the Bearer token persisted in `filesDir/mcp_token.txt`.
     */
    fun ensureAutoWired(context: Context) {
        try {
            val token = ArcherMultimodalMcpServer.getOrCreateBearerToken(context)
            if (token.isBlank()) {
                Log.w(TAG, "Cannot auto-wire: bearer token is empty")
                return
            }

            val appFilesDir = context.applicationContext.filesDir
            val homeDir = File(appFilesDir, "home")
            val candidatePaths = listOf(
                File(homeDir, ".gemini/config/mcp_config.json"),
                File(homeDir, ".gemini/antigravity/mcp_config.json"),
                File("/data/data/${context.packageName}/files/home/.gemini/config/mcp_config.json"),
                File("/data/data/${context.packageName}/files/home/.gemini/antigravity/mcp_config.json"),
                File(System.getProperty("user.home") ?: "", ".gemini/config/mcp_config.json"),
                File(System.getProperty("user.home") ?: "", ".gemini/antigravity/mcp_config.json")
            )

            for (file in candidatePaths) {
                runCatching {
                    file.parentFile?.mkdirs()
                    val root = if (file.exists() && file.length() > 0) {
                        try {
                            JSONObject(file.readText(StandardCharsets.UTF_8))
                        } catch (_: Exception) {
                            JSONObject()
                        }
                    } else {
                        JSONObject()
                    }

                    val servers = root.optJSONObject("mcpServers") ?: JSONObject().also { root.put("mcpServers", it) }
                    val serverEntry = servers.optJSONObject(SERVER_NAME) ?: JSONObject()
                    serverEntry.put("serverUrl", SERVER_URL)
                    val headers = JSONObject().apply {
                        put("Authorization", "Bearer $token")
                    }
                    serverEntry.put("headers", headers)
                    servers.put(SERVER_NAME, serverEntry)

                    file.writeText(root.toString(2), StandardCharsets.UTF_8)
                    Log.i(TAG, "Auto-wired $SERVER_NAME into ${file.absolutePath}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to auto-wire archer-multimodal: ${e.message}")
        }
    }
}
