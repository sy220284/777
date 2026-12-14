package com.labteto.dshmobile.local.tools

import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LocalMcpOAuthCallbackTest {
    @Test
    fun cancellingWhileBrowserIsConnectedClosesTheAcceptedSocket() = runBlocking {
        LocalMcpOAuthCoordinator.CallbackListener().use { listener ->
            val callback = async(start = CoroutineStart.UNDISPATCHED) { listener.await("state") }
            Socket("127.0.0.1", URI(listener.redirectUri).port).use { browser ->
                // Browsers can establish a connection before sending the callback.
                browser.soTimeout = 250
                assertThrows(SocketTimeoutException::class.java) { browser.getInputStream().read() }
                callback.cancelAndJoin()
                browser.soTimeout = 2_000
                val eof = try { browser.getInputStream().read() } catch (_: SocketException) { -1 }
                assertEquals(-1, eof)
            }
        }
    }
}
