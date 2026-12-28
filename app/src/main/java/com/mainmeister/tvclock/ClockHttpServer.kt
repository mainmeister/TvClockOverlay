package com.mainmeister.tvclock

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class StatusSnapshot(
    val visible: Boolean,
    val hasOverlayPermission: Boolean,
    val position: String,
    val apiPort: Int
)

class ClockHttpServer(
    private val port: Int,
    private val getStatus: () -> StatusSnapshot,
    private val setOverlayVisible: (Boolean) -> StatusSnapshot,
    private val toggleOverlayVisible: () -> StatusSnapshot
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
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            while (true) {
                val header = reader.readLine() ?: break
                if (header.isEmpty()) break
            }

            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase() ?: "GET"
            val rawPath = parts.getOrNull(1) ?: "/"
            val path = rawPath.substringBefore('?')

            if (method == "OPTIONS") {
                writeResponse(socket, 204, "No Content", "text/plain; charset=utf-8", "")
                return
            }

            if (method != "GET" && method != "POST") {
                writeJson(socket, 405, "Method Not Allowed", """{"error":"Method not allowed"}""")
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
                        writeJson(socket, 403, "Forbidden", """{"error":"Overlay permission not granted"}""")
                    } else {
                        val after = toggleOverlayVisible()
                        writeJson(socket, 200, "OK", statusToJson(after))
                    }
                }
                "/on" -> {
                    val before = getStatus()
                    if (!before.hasOverlayPermission) {
                        writeJson(socket, 403, "Forbidden", """{"error":"Overlay permission not granted"}""")
                    } else {
                        val after = setOverlayVisible(true)
                        writeJson(socket, 200, "OK", statusToJson(after))
                    }
                }
                "/off" -> {
                    val after = setOverlayVisible(false)
                    writeJson(socket, 200, "OK", statusToJson(after))
                }
                else -> {
                    writeJson(socket, 404, "Not Found", """{"error":"Not found"}""")
                }
            }
        }
    }

    private fun statusToJson(status: StatusSnapshot): String {
        val escapedPos = status.position.replace("\\", "\\\\").replace("\"", "\\\"")
        return """{"visible":${status.visible},"hasOverlayPermission":${status.hasOverlayPermission},"position":"$escapedPos","apiPort":${status.apiPort}}"""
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
        return """
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>TV Clock Overlay</title>
<style>
  :root { color-scheme: dark; }
  body {
    margin: 0;
    font-family: system-ui, -apple-system, sans-serif;
    background: #12151c;
    color: #f5f7fa;
    min-height: 100vh;
    display: flex;
    align-items: center;
    justify-content: center;
    padding: 20px;
    box-sizing: border-box;
  }
  .card {
    width: 100%;
    max-width: 420px;
    background: #1e222a;
    border: 1px solid #2e3440;
    border-radius: 16px;
    padding: 24px;
    box-shadow: 0 12px 32px rgba(0,0,0,0.4);
  }
  h1 { margin: 0 0 6px; font-size: 22px; }
  .sub { color: #b0b8c4; font-size: 14px; margin: 0 0 20px; }
  .status-box {
    background: #161920;
    border-radius: 12px;
    padding: 16px;
    margin-bottom: 18px;
    display: flex;
    justify-content: space-between;
    align-items: center;
  }
  .badge {
    padding: 6px 14px;
    border-radius: 999px;
    font-weight: 700;
    font-size: 14px;
  }
  .badge.on { background: #1b5e20; color: #a5d6a7; }
  .badge.off { background: #3b2a2a; color: #ef9a9a; }
  button {
    width: 100%;
    border: 0;
    border-radius: 12px;
    padding: 16px;
    font-size: 17px;
    font-weight: 600;
    cursor: pointer;
    color: #fff;
  }
  .btn-toggle { background: #1976d2; margin-bottom: 12px; }
  .btn-toggle:active { background: #1565c0; }
  .row { display: flex; gap: 10px; }
  .btn-on { background: #2e7d32; }
  .btn-off { background: #455a64; }
  .meta { margin-top: 16px; font-size: 13px; color: #90a4ae; }
  code {
    display: block;
    margin-top: 8px;
    background: #12151c;
    padding: 10px;
    border-radius: 8px;
    font-size: 12px;
    color: #81d4fa;
    overflow-x: auto;
  }
</style>
</head>
<body>
  <div class="card">
    <h1>TV Clock Overlay</h1>
    <p class="sub">Remote control for your Google TV clock</p>
    <div class="status-box">
      <div>
        <div style="font-size:13px;color:#b0b8c4;">Overlay Status</div>
        <div id="pos" style="font-size:14px;margin-top:4px;color:#cfd8dc;">Position: --</div>
      </div>
      <span id="badge" class="badge off">...</span>
    </div>
    <button class="btn-toggle" onclick="callApi('/toggle','POST')">Toggle Clock</button>
    <div class="row">
      <button class="btn-on" onclick="callApi('/on','POST')">Turn ON</button>
      <button class="btn-off" onclick="callApi('/off','POST')">Turn OFF</button>
    </div>
    <div class="meta">
      <div id="err" style="color:#ffab91;margin-bottom:6px;"></div>
      Command line:
      <code id="curlCmd">curl http://TV_IP:$port/toggle</code>
    </div>
  </div>
<script>
const badge = document.getElementById('badge');
const pos = document.getElementById('pos');
const err = document.getElementById('err');
document.getElementById('curlCmd').textContent = 'curl ' + location.origin + '/toggle';

function render(s) {
  err.textContent = '';
  badge.textContent = s.visible ? 'ON' : 'OFF';
  badge.className = 'badge ' + (s.visible ? 'on' : 'off');
  pos.textContent = 'Position: ' + s.position + (s.hasOverlayPermission ? '' : ' (No permission)');
}

async function callApi(path, method) {
  try {
    const res = await fetch(path, { method: method || 'GET' });
    const data = await res.json();
    if (!res.ok) {
      err.textContent = data.error || ('HTTP ' + res.status);
      return;
    }
    render(data);
  } catch (e) {
    err.textContent = 'Connection error: ' + e.message;
  }
}

callApi('/status', 'GET');
</script>
</body>
</html>
""".trimIndent()
    }

    companion object {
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
