package app.jonaki.providers.chatgptplan

import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Listens on 127.0.0.1 for the one request the browser makes after sign-in.
 * OpenAI only redirects to this fixed loopback address (D-201), so the app
 * serves it itself. [close] stops a wait in [awaitCallbackUrl].
 */
class LoopbackCallback private constructor(private val serverSocket: ServerSocket) : Closeable {
    /**
     * Blocks until the browser asks for the callback path and returns the full
     * address it asked for. Other requests get a 404 and the wait goes on.
     */
    fun awaitCallbackUrl(): String {
        while (true) {
            serverSocket.accept().use { socket ->
                val target = requestTarget(socket) ?: return@use
                if (!target.startsWith(ChatGptSignIn.CALLBACK_PATH)) {
                    respond(socket, "404 Not Found", "Not found.")
                    return@use
                }
                respond(socket, "200 OK", DONE_PAGE)
                return "http://127.0.0.1:${ChatGptSignIn.CALLBACK_PORT}$target"
            }
        }
    }

    /** The port actually bound; differs from the requested one only when that was 0. */
    val port: Int
        get() = serverSocket.localPort

    override fun close() {
        serverSocket.close()
    }

    /** The path and query of a GET, or null for a connection that sends nothing (a browser's spare preconnect). */
    private fun requestTarget(socket: Socket): String? {
        socket.soTimeout = READ_TIMEOUT_MILLIS
        val requestLine = try {
            socket.getInputStream().bufferedReader(Charsets.US_ASCII).readLine()
        } catch (silent: SocketTimeoutException) {
            null
        }
        val parts = requestLine?.split(" ").orEmpty()
        if (parts.size < 2 || parts[0] != "GET") {
            return null
        }
        return parts[1]
    }

    private fun respond(socket: Socket, status: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val output = socket.getOutputStream()
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    companion object {
        private const val READ_TIMEOUT_MILLIS = 5_000
        private const val DONE_PAGE = "<!doctype html><meta name=viewport content=\"width=device-width\">" +
            "<title>Jonaki</title><p style=\"font:18px sans-serif;margin:2em\">Almost done. Go back to Jonaki to finish signing in.</p>"

        /** Throws [java.io.IOException] when the port is taken, for example by another app's sign-in. */
        fun open(port: Int = ChatGptSignIn.CALLBACK_PORT): LoopbackCallback {
            val serverSocket = ServerSocket()
            serverSocket.reuseAddress = true
            serverSocket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
            return LoopbackCallback(serverSocket)
        }
    }
}
