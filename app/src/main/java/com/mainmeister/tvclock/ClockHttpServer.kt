package com.mainmeister.tvclock

import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class StatusSnapshot(
    val visible: Boolean,
    val overlayEnabled: Boolean,
    val hasOverlayPermission: Boolean,
    val autoStartOnBoot: Boolean,
    val apiEnabled: Boolean,
    val apiPort: Int,
    val position: String,
    val posTop: Boolean,
    val posBottom: Boolean,
    val posLeft: Boolean,
    val posRight: Boolean,
    val posCenter: Boolean,
    val fontSizeSp: Int,
    val opacityPercent: Int,
    val marginDp: Int,
    val textColor: String,
    val textColorName: String,
    val dropShadow: Boolean
)

data class ConfigUpdate(
    val overlayEnabled: Boolean? = null,
    val autoStartOnBoot: Boolean? = null,
    val apiEnabled: Boolean? = null,
    val togglePosition: PositionKey? = null,
    val position: String? = null,
    val posTop: Boolean? = null,
    val posBottom: Boolean? = null,
    val posLeft: Boolean? = null,
    val posRight: Boolean? = null,
    val posCenter: Boolean? = null,
    val fontSizeSp: Int? = null,
    val opacityPercent: Int? = null,
    val marginDp: Int? = null,
    val textColorArgb: Int? = null,
    val dropShadow: Boolean? = null
) {
    fun isEmpty(): Boolean {
        return overlayEnabled == null &&
            autoStartOnBoot == null &&
            apiEnabled == null &&
            togglePosition == null &&
            position == null &&
            posTop == null &&
            posBottom == null &&
            posLeft == null &&
            posRight == null &&
            posCenter == null &&
            fontSizeSp == null &&
            opacityPercent == null &&
            marginDp == null &&
            textColorArgb == null &&
            dropShadow == null
    }
}

sealed class ConfigApplyResult {
    data class Success(val status: StatusSnapshot) : ConfigApplyResult()
    data class Forbidden(val message: String) : ConfigApplyResult()
    data class BadRequest(val message: String) : ConfigApplyResult()
}

class ClockHttpServer(
    private val port: Int,
    private val getStatus: () -> StatusSnapshot,
    private val setOverlayVisible: (Boolean) -> StatusSnapshot,
    private val toggleOverlayVisible: () -> StatusSnapshot,
    private val applyConfig: (ConfigUpdate) -> ConfigApplyResult
) {
    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null

    @Synchronized
    fun start() {
        if (running) return
        val socket = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
        serverSocket = socket
        running = true
        val pool = Executors.newCachedThreadPool()
        executor = pool
        pool.execute { acceptLoop(socket, pool) }
    }

    @Synchronized
    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        executor?.shutdownNow()
        executor = null
    }

    private fun acceptLoop(socket: ServerSocket, pool: ExecutorService) {
        while (running && !socket.isClosed) {
            try {
                val client = socket.accept()
                pool.execute { handleClient(client) }
            } catch (_: SocketException) {
                break
            } catch (_: Exception) {
                if (!running) break
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            socket.soTimeout = 5000
            try {
                val input = BufferedInputStream(socket.getInputStream())
                val requestLine = readHeaderLine(input) ?: return

                var contentLength = 0
                while (true) {
                    val header = readHeaderLine(input) ?: break
                    if (header.isEmpty()) break
                    val colonIndex = header.indexOf(':')
                    if (colonIndex > 0) {
                        val name = header.substring(0, colonIndex).trim()
                        if (name.equals("Content-Length", ignoreCase = true)) {
                            val parsed = header.substring(colonIndex + 1).trim().toIntOrNull()
                            if (parsed == null || parsed < 0) {
                                writeError(socket, 400, "Bad Request", "Invalid Content-Length header")
                                return
                            }
                            contentLength = parsed
                        }
                    }
                }

                if (contentLength > MAX_BODY_BYTES) {
                    writeError(socket, 413, "Payload Too Large", "Request body exceeds $MAX_BODY_BYTES bytes")
                    return
                }

                val body = if (contentLength > 0) {
                    readExactBytes(input, contentLength)?.toString(StandardCharsets.UTF_8) ?: run {
                        writeError(socket, 400, "Bad Request", "Incomplete request body")
                        return
                    }
                } else {
                    ""
                }

                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0)?.uppercase(Locale.US) ?: "GET"
                val rawPath = parts.getOrNull(1) ?: "/"
                val path = rawPath.substringBefore('?')
                val query = rawPath.substringAfter('?', "")

                if (method == "OPTIONS") {
                    writeResponse(socket, 204, "No Content", "text/plain; charset=utf-8", "")
                    return
                }

                if (method != "GET" && method != "POST") {
                    writeError(socket, 405, "Method Not Allowed", "Method not allowed")
                    return
                }

                when (path) {
                    "/", "/index.html" -> {
                        writeResponse(socket, 200, "OK", "text/html; charset=utf-8", buildHtmlPage())
                    }
                    "/status" -> {
                        val status = getStatus()
                        writeJson(socket, 200, "OK", statusToJson(status))
                    }
                    "/toggle" -> {
                        val before = getStatus()
                        if (!before.visible && !before.hasOverlayPermission) {
                            writeError(socket, 403, "Forbidden", "Overlay permission not granted")
                        } else {
                            val after = toggleOverlayVisible()
                            writeJson(socket, 200, "OK", statusToJson(after))
                        }
                    }
                    "/on" -> {
                        val before = getStatus()
                        if (!before.hasOverlayPermission) {
                            writeError(socket, 403, "Forbidden", "Overlay permission not granted")
                        } else {
                            val after = setOverlayVisible(true)
                            writeJson(socket, 200, "OK", statusToJson(after))
                        }
                    }
                    "/off" -> {
                        val after = setOverlayVisible(false)
                        writeJson(socket, 200, "OK", statusToJson(after))
                    }
                    "/config" -> {
                        handleConfigRequest(socket, method, query, body)
                    }
                    else -> {
                        writeError(socket, 404, "Not Found", "Not found")
                    }
                }
            } catch (e: Exception) {
                try {
                    writeError(socket, 500, "Internal Server Error", e.message ?: "Internal server error")
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun handleConfigRequest(
        socket: Socket,
        method: String,
        query: String,
        body: String
    ) {
        val update = try {
            parseConfigUpdate(query, body)
        } catch (e: IllegalArgumentException) {
            writeError(socket, 400, "Bad Request", e.message ?: "Invalid configuration request")
            return
        }

        if (method == "GET" && update.isEmpty()) {
            writeJson(socket, 200, "OK", statusToJson(getStatus()))
            return
        }

        if (update.isEmpty()) {
            writeError(socket, 400, "Bad Request", "No configuration parameters provided")
            return
        }

        when (val result = applyConfig(update)) {
            is ConfigApplyResult.Success -> writeJson(socket, 200, "OK", statusToJson(result.status))
            is ConfigApplyResult.Forbidden -> writeError(socket, 403, "Forbidden", result.message)
            is ConfigApplyResult.BadRequest -> writeError(socket, 400, "Bad Request", result.message)
        }
    }

    private fun parseConfigUpdate(query: String, body: String): ConfigUpdate {
        val values = linkedMapOf<String, Any?>()

        if (query.isNotEmpty()) {
            for (pair in query.split('&')) {
                if (pair.isEmpty()) continue
                val eqIndex = pair.indexOf('=')
                val rawKey = if (eqIndex >= 0) pair.substring(0, eqIndex) else pair
                val rawVal = if (eqIndex >= 0) pair.substring(eqIndex + 1) else ""
                val key = URLDecoder.decode(rawKey, "UTF-8").trim()
                val value = URLDecoder.decode(rawVal, "UTF-8").trim()
                if (key.isNotEmpty()) {
                    values[key] = value
                }
            }
        }

        val trimmedBody = body.trim()
        if (trimmedBody.isNotEmpty()) {
            val json = try {
                JSONObject(trimmedBody)
            } catch (e: JSONException) {
                throw IllegalArgumentException("Invalid JSON body: ${e.message}")
            }
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                values[key] = json.get(key)
            }
        }

        var overlayEnabled: Boolean? = null
        var autoStartOnBoot: Boolean? = null
        var apiEnabled: Boolean? = null
        var togglePosition: PositionKey? = null
        var position: String? = null
        var posTop: Boolean? = null
        var posBottom: Boolean? = null
        var posLeft: Boolean? = null
        var posRight: Boolean? = null
        var posCenter: Boolean? = null
        var fontSizeSp: Int? = null
        var opacityPercent: Int? = null
        var marginDp: Int? = null
        var textColorArgb: Int? = null
        var dropShadow: Boolean? = null

        for ((key, rawValue) in values) {
            when (key) {
                "overlayEnabled", "visible" -> overlayEnabled = parseBoolean(key, rawValue)
                "autoStartOnBoot" -> autoStartOnBoot = parseBoolean(key, rawValue)
                "apiEnabled" -> apiEnabled = parseBoolean(key, rawValue)
                "togglePosition" -> {
                    val str = rawValue?.toString() ?: ""
                    togglePosition = ClockPrefs.parsePositionKey(str)
                        ?: throw IllegalArgumentException("Invalid togglePosition: $str")
                }
                "position" -> {
                    val str = rawValue?.toString()?.trim().orEmpty()
                    if (str.isEmpty()) {
                        throw IllegalArgumentException("Invalid position: empty")
                    }
                    position = str
                }
                "posTop" -> posTop = parseBoolean(key, rawValue)
                "posBottom" -> posBottom = parseBoolean(key, rawValue)
                "posLeft" -> posLeft = parseBoolean(key, rawValue)
                "posRight" -> posRight = parseBoolean(key, rawValue)
                "posCenter" -> posCenter = parseBoolean(key, rawValue)
                "fontSizeSp" -> fontSizeSp = parseInt(key, rawValue)
                "opacityPercent" -> opacityPercent = parseInt(key, rawValue)
                "marginDp" -> marginDp = parseInt(key, rawValue)
                "textColor" -> {
                    val str = rawValue?.toString() ?: ""
                    textColorArgb = ClockPrefs.parseColor(str)
                        ?: throw IllegalArgumentException("Invalid textColor: $str")
                }
                "dropShadow" -> dropShadow = parseBoolean(key, rawValue)
                else -> throw IllegalArgumentException("Unknown parameter: $key")
            }
        }

        return ConfigUpdate(
            overlayEnabled = overlayEnabled,
            autoStartOnBoot = autoStartOnBoot,
            apiEnabled = apiEnabled,
            togglePosition = togglePosition,
            position = position,
            posTop = posTop,
            posBottom = posBottom,
            posLeft = posLeft,
            posRight = posRight,
            posCenter = posCenter,
            fontSizeSp = fontSizeSp,
            opacityPercent = opacityPercent,
            marginDp = marginDp,
            textColorArgb = textColorArgb,
            dropShadow = dropShadow
        )
    }

    private fun parseBoolean(key: String, rawValue: Any?): Boolean {
        return when (rawValue) {
            is Boolean -> rawValue
            is Number -> when (rawValue.toInt()) {
                1 -> true
                0 -> false
                else -> throw IllegalArgumentException("Invalid boolean for $key: $rawValue")
            }
            is String -> when (rawValue.trim().lowercase(Locale.US)) {
                "true", "1", "on", "yes" -> true
                "false", "0", "off", "no" -> false
                else -> throw IllegalArgumentException("Invalid boolean for $key: $rawValue")
            }
            else -> throw IllegalArgumentException("Invalid boolean for $key: $rawValue")
        }
    }

    private fun parseInt(key: String, rawValue: Any?): Int {
        return when (rawValue) {
            is Number -> rawValue.toInt()
            is String -> rawValue.trim().toIntOrNull()
                ?: throw IllegalArgumentException("Invalid integer for $key: $rawValue")
            else -> throw IllegalArgumentException("Invalid integer for $key: $rawValue")
        }
    }

    private fun readHeaderLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var sawAny = false
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (sawAny) out.toString(StandardCharsets.UTF_8.name()) else null
            }
            sawAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                out.write(b)
            }
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    private fun readExactBytes(input: BufferedInputStream, length: Int): ByteArray? {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buffer, offset, length - offset)
            if (read == -1) return null
            offset += read
        }
        return buffer
    }

    private fun statusToJson(status: StatusSnapshot): String {
        return JSONObject().apply {
            put("visible", status.visible)
            put("overlayEnabled", status.overlayEnabled)
            put("hasOverlayPermission", status.hasOverlayPermission)
            put("autoStartOnBoot", status.autoStartOnBoot)
            put("apiEnabled", status.apiEnabled)
            put("apiPort", status.apiPort)
            put("position", status.position)
            put("posTop", status.posTop)
            put("posBottom", status.posBottom)
            put("posLeft", status.posLeft)
            put("posRight", status.posRight)
            put("posCenter", status.posCenter)
            put("fontSizeSp", status.fontSizeSp)
            put("opacityPercent", status.opacityPercent)
            put("marginDp", status.marginDp)
            put("textColor", status.textColor)
            put("textColorName", status.textColorName)
            put("dropShadow", status.dropShadow)
        }.toString()
    }

    private fun writeError(socket: Socket, code: Int, reason: String, message: String) {
        val json = JSONObject().put("error", message).toString()
        writeJson(socket, code, reason, json)
    }

    private fun writeJson(socket: Socket, code: Int, reason: String, body: String) {
        writeResponse(socket, code, reason, "application/json; charset=utf-8", body)
    }

    private fun writeResponse(
        socket: Socket,
        code: Int,
        reason: String,
        contentType: String,
        body: String
    ) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(StandardCharsets.UTF_8))
        if (bodyBytes.isNotEmpty()) {
            out.write(bodyBytes)
        }
        out.flush()
    }

    private fun buildHtmlPage(): String {
        val presetButtonsHtml = ClockPrefs.COLOR_PRESETS.joinToString("\n        ") { preset ->
            """<button type="button" class="chip color-chip" data-color="${preset.hex}" onclick="setColor('${preset.hex}')"><span class="swatch" style="background:${preset.hex};"></span>${preset.name}</button>"""
        }

        return """
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>TV Clock Overlay</title>
<style>
  :root { color-scheme: dark; }
  * { box-sizing: border-box; }
  body {
    margin: 0;
    font-family: system-ui, -apple-system, sans-serif;
    background: #12151c;
    color: #f5f7fa;
    min-height: 100vh;
    padding: 20px;
  }
  .container {
    width: 100%;
    max-width: 560px;
    margin: 0 auto;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }
  .card {
    background: #1e222a;
    border: 1px solid #2e3440;
    border-radius: 16px;
    padding: 20px;
    box-shadow: 0 10px 28px rgba(0,0,0,0.35);
  }
  h1 { margin: 0 0 4px; font-size: 22px; }
  h2 { margin: 0; font-size: 16px; font-weight: 700; }
  .sub { color: #b0b8c4; font-size: 14px; margin: 0 0 16px; }
  .card-head {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: 12px;
    gap: 8px;
  }
  .status-box {
    background: #161920;
    border-radius: 12px;
    padding: 14px 16px;
    margin-bottom: 14px;
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 12px;
  }
  .badge {
    padding: 6px 14px;
    border-radius: 999px;
    font-weight: 700;
    font-size: 14px;
    flex-shrink: 0;
  }
  .badge.on { background: #1b5e20; color: #a5d6a7; }
  .badge.off { background: #3b2a2a; color: #ef9a9a; }
  .perm-warn {
    display: none;
    background: #33221c;
    border: 1px solid #6d4c41;
    color: #ffccbc;
    border-radius: 10px;
    padding: 10px 12px;
    font-size: 13px;
    margin-bottom: 14px;
  }
  .perm-warn code {
    margin-top: 6px;
    font-size: 12px;
  }
  button {
    border: 0;
    border-radius: 10px;
    padding: 12px 14px;
    font-size: 15px;
    font-weight: 600;
    cursor: pointer;
    color: #f5f7fa;
    background: #2b3240;
    transition: background 0.15s, border-color 0.15s, transform 0.05s;
  }
  button:active { transform: scale(0.98); }
  .btn-toggle { width: 100%; background: #1976d2; padding: 14px; font-size: 16px; margin-bottom: 10px; }
  .btn-toggle:hover { background: #1e88e5; }
  .row { display: flex; gap: 10px; }
  .row > button { flex: 1; }
  .btn-on { background: #2e7d32; }
  .btn-off { background: #455a64; }
  .resolved { color: #64b5f6; font-size: 14px; font-weight: 600; }
  .chip-grid {
    display: grid;
    grid-template-columns: repeat(5, 1fr);
    gap: 8px;
  }
  .color-grid {
    display: grid;
    grid-template-columns: repeat(3, 1fr);
    gap: 8px;
    margin-bottom: 12px;
  }
  .chip {
    background: #161920;
    border: 1px solid #2e3440;
    padding: 10px 8px;
    font-size: 14px;
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
  }
  .chip.active {
    background: #1d3557;
    border-color: #64b5f6;
    color: #ffffff;
  }
  .swatch {
    width: 12px;
    height: 12px;
    border-radius: 50%;
    border: 1px solid rgba(255,255,255,0.35);
    display: inline-block;
    flex-shrink: 0;
  }
  .control-block {
    padding: 10px 0;
    border-top: 1px solid #272c36;
  }
  .control-block:first-of-type { border-top: 0; padding-top: 0; }
  .control-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    margin-bottom: 8px;
  }
  .control-label { font-size: 14px; color: #cfd8dc; font-weight: 600; }
  .stepper {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  .step-btn {
    width: 40px;
    padding: 7px 0;
    font-size: 16px;
    background: #2b3240;
  }
  .step-val {
    min-width: 64px;
    text-align: center;
    font-size: 14px;
    font-weight: 600;
    color: #f5f7fa;
  }
  input[type="range"] {
    width: 100%;
    accent-color: #64b5f6;
    cursor: pointer;
  }
  .custom-color-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 10px;
    margin-bottom: 12px;
  }
  .custom-color-right {
    display: flex;
    align-items: center;
    gap: 8px;
  }
  input[type="color"] {
    width: 42px;
    height: 32px;
    border: 1px solid #2e3440;
    border-radius: 8px;
    background: #161920;
    padding: 2px;
    cursor: pointer;
  }
  .toggle-btn {
    width: 100%;
    text-align: left;
    display: flex;
    justify-content: space-between;
    align-items: center;
    background: #161920;
    border: 1px solid #2e3440;
    padding: 12px 14px;
  }
  .toggle-btn.active {
    background: #1b3a2b;
    border-color: #66bb6a;
  }
  .toggle-pill {
    font-size: 12px;
    font-weight: 700;
    padding: 3px 9px;
    border-radius: 999px;
    background: #2e3440;
    color: #cfd8dc;
  }
  .toggle-btn.active .toggle-pill {
    background: #2e7d32;
    color: #e8f5e9;
  }
  .stack { display: flex; flex-direction: column; gap: 10px; }
  .hint { font-size: 12px; color: #90a4ae; margin-top: 8px; }
  .err { color: #ffab91; font-size: 13px; min-height: 18px; }
  code {
    display: block;
    margin-top: 6px;
    background: #12151c;
    padding: 9px 10px;
    border-radius: 8px;
    font-size: 12px;
    color: #81d4fa;
    overflow-x: auto;
    white-space: nowrap;
  }
  @media (max-width: 480px) {
    body { padding: 12px; }
    .chip-grid { grid-template-columns: repeat(3, 1fr); }
    .color-grid { grid-template-columns: repeat(2, 1fr); }
  }
</style>
</head>
<body>
  <div class="container">
    <div class="card">
      <h1>TV Clock Overlay</h1>
      <p class="sub">Remote configuration &amp; control for Google TV</p>
      <div class="status-box">
        <div>
          <div style="font-size:13px;color:#b0b8c4;">Overlay Status</div>
          <div id="pos" style="font-size:14px;margin-top:4px;color:#cfd8dc;">Position: --</div>
        </div>
        <span id="badge" class="badge off">...</span>
      </div>
      <div id="permWarn" class="perm-warn">
        Overlay permission is not granted on the TV. Run via ADB:
        <code>adb shell appops set com.mainmeister.tvclock SYSTEM_ALERT_WINDOW allow</code>
      </div>
      <button type="button" class="btn-toggle" onclick="callApi('/toggle','POST')">Toggle Clock</button>
      <div class="row">
        <button type="button" class="btn-on" onclick="callApi('/on','POST')">Turn ON</button>
        <button type="button" class="btn-off" onclick="callApi('/off','POST')">Turn OFF</button>
      </div>
      <div id="err" class="err" style="margin-top:10px;"></div>
    </div>

    <div class="card">
      <div class="card-head">
        <h2>Clock Position</h2>
        <span id="posResolved" class="resolved">Resolved: --</span>
      </div>
      <div class="chip-grid">
        <button type="button" id="chipTop" class="chip" onclick="togglePos('top')">Top</button>
        <button type="button" id="chipBottom" class="chip" onclick="togglePos('bottom')">Bottom</button>
        <button type="button" id="chipLeft" class="chip" onclick="togglePos('left')">Left</button>
        <button type="button" id="chipRight" class="chip" onclick="togglePos('right')">Right</button>
        <button type="button" id="chipCenter" class="chip" onclick="togglePos('center')">Center</button>
      </div>
      <div class="hint">Combine selectors freely (e.g., Top + Center, Top + Right, or Center alone).</div>
    </div>

    <div class="card">
      <div class="card-head">
        <h2>Appearance</h2>
      </div>

      <div class="control-block">
        <div class="control-row">
          <span class="control-label">Font Size</span>
          <div class="stepper">
            <button type="button" class="step-btn" onclick="stepField('fontSizeSp', -4, ${ClockPrefs.MIN_FONT_SIZE_SP}, ${ClockPrefs.MAX_FONT_SIZE_SP})">-</button>
            <span id="fontVal" class="step-val">-- sp</span>
            <button type="button" class="step-btn" onclick="stepField('fontSizeSp', 4, ${ClockPrefs.MIN_FONT_SIZE_SP}, ${ClockPrefs.MAX_FONT_SIZE_SP})">+</button>
          </div>
        </div>
        <input id="fontRange" type="range" min="${ClockPrefs.MIN_FONT_SIZE_SP}" max="${ClockPrefs.MAX_FONT_SIZE_SP}" step="1"
          oninput="previewRange('fontVal', this.value, ' sp'); debounceUpdate('fontSizeSp', Number(this.value))"
          onchange="updateConfig({fontSizeSp: Number(this.value)})">
      </div>

      <div class="control-block">
        <div class="control-row">
          <span class="control-label">Opacity</span>
          <div class="stepper">
            <button type="button" class="step-btn" onclick="stepField('opacityPercent', -10, ${ClockPrefs.MIN_OPACITY_PERCENT}, ${ClockPrefs.MAX_OPACITY_PERCENT})">-</button>
            <span id="opacityVal" class="step-val">--%</span>
            <button type="button" class="step-btn" onclick="stepField('opacityPercent', 10, ${ClockPrefs.MIN_OPACITY_PERCENT}, ${ClockPrefs.MAX_OPACITY_PERCENT})">+</button>
          </div>
        </div>
        <input id="opacityRange" type="range" min="${ClockPrefs.MIN_OPACITY_PERCENT}" max="${ClockPrefs.MAX_OPACITY_PERCENT}" step="1"
          oninput="previewRange('opacityVal', this.value, '%'); debounceUpdate('opacityPercent', Number(this.value))"
          onchange="updateConfig({opacityPercent: Number(this.value)})">
      </div>

      <div class="control-block">
        <div class="control-row">
          <span class="control-label">Edge Margin</span>
          <div class="stepper">
            <button type="button" class="step-btn" onclick="stepField('marginDp', -8, ${ClockPrefs.MIN_MARGIN_DP}, ${ClockPrefs.MAX_MARGIN_DP})">-</button>
            <span id="marginVal" class="step-val">-- dp</span>
            <button type="button" class="step-btn" onclick="stepField('marginDp', 8, ${ClockPrefs.MIN_MARGIN_DP}, ${ClockPrefs.MAX_MARGIN_DP})">+</button>
          </div>
        </div>
        <input id="marginRange" type="range" min="${ClockPrefs.MIN_MARGIN_DP}" max="${ClockPrefs.MAX_MARGIN_DP}" step="1"
          oninput="previewRange('marginVal', this.value, ' dp'); debounceUpdate('marginDp', Number(this.value))"
          onchange="updateConfig({marginDp: Number(this.value)})">
      </div>

      <div class="control-block">
        <div class="control-row">
          <span class="control-label">Text Color</span>
          <span id="colorLabel" class="hint" style="margin:0;">--</span>
        </div>
        <div class="color-grid">
          $presetButtonsHtml
        </div>
        <div class="custom-color-row">
          <span class="control-label" style="font-size:13px;color:#b0b8c4;">Custom Color</span>
          <div class="custom-color-right">
            <span id="customHex" style="font-size:13px;color:#cfd8dc;">#FFFFFF</span>
            <input id="colorPicker" type="color" value="#FFFFFF" onchange="setColor(this.value)">
          </div>
        </div>
        <button type="button" id="btnShadow" class="toggle-btn" onclick="toggleBool('dropShadow')">
          <span>Drop Shadow</span>
          <span id="shadowPill" class="toggle-pill">--</span>
        </button>
      </div>
    </div>

    <div class="card">
      <div class="card-head">
        <h2>System &amp; Startup</h2>
      </div>
      <div class="stack">
        <button type="button" id="btnBoot" class="toggle-btn" onclick="toggleBool('autoStartOnBoot')">
          <span>Auto-Start on TV Boot</span>
          <span id="bootPill" class="toggle-pill">--</span>
        </button>
        <button type="button" id="btnApi" class="toggle-btn" onclick="toggleRemoteApi()">
          <span>Remote API</span>
          <span id="apiPill" class="toggle-pill">--</span>
        </button>
      </div>
      <div class="hint">Disabling Remote API stops this web server until re-enabled from the TV settings screen.</div>
    </div>

    <div class="card">
      <div class="card-head">
        <h2>Command Line / API</h2>
      </div>
      <code id="curlToggle">curl http://TV_IP:$port/toggle</code>
      <code id="curlStatus">curl http://TV_IP:$port/status</code>
      <code id="curlConfig">curl -X POST http://TV_IP:$port/config -d '{"position":"Top-Right","fontSizeSp":40}'</code>
    </div>
  </div>
<script>
const badge = document.getElementById('badge');
const posEl = document.getElementById('pos');
const posResolved = document.getElementById('posResolved');
const permWarn = document.getElementById('permWarn');
const errEl = document.getElementById('err');
const fontRange = document.getElementById('fontRange');
const opacityRange = document.getElementById('opacityRange');
const marginRange = document.getElementById('marginRange');
const colorPicker = document.getElementById('colorPicker');

document.getElementById('curlToggle').textContent = 'curl ' + location.origin + '/toggle';
document.getElementById('curlStatus').textContent = 'curl ' + location.origin + '/status';
document.getElementById('curlConfig').textContent =
  "curl -X POST " + location.origin + "/config -d '{\"position\":\"Top-Right\",\"fontSizeSp\":40}'";

let currentState = null;
const debounceTimers = {};

function render(s) {
  currentState = s;
  errEl.textContent = '';

  badge.textContent = s.visible ? 'ON' : 'OFF';
  badge.className = 'badge ' + (s.visible ? 'on' : 'off');
  posEl.textContent = 'Position: ' + s.position + (s.hasOverlayPermission ? '' : ' (No permission)');
  posResolved.textContent = 'Resolved: ' + s.position;
  permWarn.style.display = s.hasOverlayPermission ? 'none' : 'block';

  document.getElementById('chipTop').classList.toggle('active', !!s.posTop);
  document.getElementById('chipBottom').classList.toggle('active', !!s.posBottom);
  document.getElementById('chipLeft').classList.toggle('active', !!s.posLeft);
  document.getElementById('chipRight').classList.toggle('active', !!s.posRight);
  document.getElementById('chipCenter').classList.toggle('active', !!s.posCenter);

  document.getElementById('fontVal').textContent = s.fontSizeSp + ' sp';
  fontRange.value = s.fontSizeSp;

  document.getElementById('opacityVal').textContent = s.opacityPercent + '%';
  opacityRange.value = s.opacityPercent;

  document.getElementById('marginVal').textContent = s.marginDp + ' dp';
  marginRange.value = s.marginDp;

  const hex = (s.textColor || '#FFFFFF').toUpperCase();
  document.getElementById('colorLabel').textContent = (s.textColorName || 'Custom') + ' (' + hex + ')';
  document.getElementById('customHex').textContent = hex;
  colorPicker.value = hex;
  document.querySelectorAll('.color-chip').forEach((btn) => {
    btn.classList.toggle('active', (btn.dataset.color || '').toUpperCase() === hex);
  });

  setToggleUi('btnShadow', 'shadowPill', !!s.dropShadow);
  setToggleUi('btnBoot', 'bootPill', !!s.autoStartOnBoot);
  setToggleUi('btnApi', 'apiPill', !!s.apiEnabled);
}

function setToggleUi(btnId, pillId, on) {
  const btn = document.getElementById(btnId);
  const pill = document.getElementById(pillId);
  btn.classList.toggle('active', on);
  pill.textContent = on ? 'ON' : 'OFF';
}

function previewRange(labelId, val, suffix) {
  document.getElementById(labelId).textContent = val + suffix;
}

function debounceUpdate(key, value) {
  clearTimeout(debounceTimers[key]);
  debounceTimers[key] = setTimeout(() => {
    updateConfig({ [key]: value });
  }, 150);
}

function stepField(key, delta, min, max) {
  if (!currentState) return;
  const next = Math.max(min, Math.min(max, Number(currentState[key]) + delta));
  updateConfig({ [key]: next });
}

function togglePos(which) {
  updateConfig({ togglePosition: which });
}

function setColor(hex) {
  updateConfig({ textColor: hex });
}

function toggleBool(key) {
  if (!currentState) return;
  updateConfig({ [key]: !currentState[key] });
}

function toggleRemoteApi() {
  if (!currentState) return;
  if (currentState.apiEnabled) {
    const ok = confirm('Turn OFF Remote API? This web page will disconnect until you re-enable Remote API on the TV.');
    if (!ok) return;
  }
  updateConfig({ apiEnabled: !currentState.apiEnabled });
}

async function updateConfig(patch) {
  try {
    const res = await fetch('/config', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(patch)
    });
    const data = await res.json();
    if (!res.ok) {
      errEl.textContent = data.error || ('HTTP ' + res.status);
      return;
    }
    render(data);
    if (patch.apiEnabled === false) {
      errEl.textContent = 'Remote API disabled. Re-enable it from the TV settings screen to reconnect.';
    }
  } catch (e) {
    errEl.textContent = 'Connection error: ' + e.message;
  }
}

async function callApi(path, method) {
  try {
    const res = await fetch(path, { method: method || 'GET' });
    const data = await res.json();
    if (!res.ok) {
      errEl.textContent = data.error || ('HTTP ' + res.status);
      return;
    }
    render(data);
  } catch (e) {
    errEl.textContent = 'Connection error: ' + e.message;
  }
}

callApi('/status', 'GET');
</script>
</body>
</html>
""".trimIndent()
    }

    companion object {
        private const val MAX_BODY_BYTES = 65536

        fun getLocalIpv4Address(): String? {
            return try {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
                var fallback: String? = null
                for (ni in interfaces) {
                    if (!ni.isUp || ni.isLoopback) continue
                    val addrs = ni.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val host = addr.hostAddress ?: continue
                            if (addr.isSiteLocalAddress) return host
                            if (fallback == null) fallback = host
                        }
                    }
                }
                fallback
            } catch (_: Exception) {
                null
            }
        }
    }
}
