package com.example.ava.support

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** The bundled wake word assets (the tests run in the module directory, or in the repository root). */
fun wakeWordAssetDir(): File =
    listOf(File("src/main/assets/wakeWords"), File("app/src/main/assets/wakeWords")).first { it.isDirectory }

/**
 * A minimal local HTTP/1.1 server as the media server of ioBroker.assistant (unit tests compile against android.jar,
 * so no `com.sun.net.httpserver`): serves [files] by exact path (`/wakeword/<id>.json`, `/wakeword/<id>.tflite`),
 * 404 otherwise, one request per connection. [requests] lists the request targets asked for.
 */
class WakeWordServer(private val files: Map<String, ByteArray>) : AutoCloseable {
    val requests = CopyOnWriteArrayList<String>()
    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())

    init {
        thread(isDaemon = true, name = "WakeWordServer") {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (e: SocketException) {
                    break
                }
                client.use { c ->
                    val reader = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val target = reader.readLine()?.split(" ")?.getOrNull(1) ?: return@use
                    while (!reader.readLine().isNullOrEmpty()) Unit // headers
                    requests += target
                    val body = files[target.substringBefore('?')]
                    val out = c.getOutputStream()
                    val head = if (body == null) "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n"
                    else "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${body.size}\r\n"
                    out.write("${head}Connection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                    if (body != null) out.write(body)
                    out.flush()
                }
            }
        }
    }

    fun url(path: String) = "http://127.0.0.1:${socket.localPort}$path"

    override fun close() = socket.close()
}
