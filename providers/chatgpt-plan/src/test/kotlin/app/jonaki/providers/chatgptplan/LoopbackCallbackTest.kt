package app.jonaki.providers.chatgptplan

import java.net.Socket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopbackCallbackTest {
    @Test
    fun answersOtherPathsWith404AndReturnsTheCallback() {
        LoopbackCallback.open(port = 0).use { callback ->
            var favicon = ""
            var page = ""
            val browser = thread {
                favicon = get(callback.port, "/favicon.ico")
                page = get(callback.port, "/auth/callback?code=c&state=s")
            }
            val url = callback.awaitCallbackUrl()
            browser.join()
            assertEquals("http://127.0.0.1:1455/auth/callback?code=c&state=s", url)
            assertTrue(favicon.startsWith("HTTP/1.1 404"))
            assertTrue(page.startsWith("HTTP/1.1 200"))
        }
    }

    private fun get(port: Int, target: String): String =
        Socket("127.0.0.1", port).use { socket ->
            socket.getOutputStream().write("GET $target HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
            socket.getInputStream().bufferedReader().readText()
        }
}
