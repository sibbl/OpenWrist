package io.github.datend3nker.openwrist.install

import android.net.Network
import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.fdroid.IndexFile
import org.fdroid.download.DownloadRequest
import org.fdroid.download.HttpDownloaderV2
import org.fdroid.download.HttpManager
import org.fdroid.download.Mirror
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import javax.net.SocketFactory

class WifiHttpEngineFactoryTest {
    @Test
    fun `F-Droid downloader uses Wi-Fi DNS and socket factory for APK bytes`() {
        val bytes = "test APK contents".toByteArray()
        val address = InetAddress.getLoopbackAddress()
        val server = HttpServer.create(InetSocketAddress(address, 0), 0)
        server.createContext("/repo/test.apk") { exchange ->
            exchange.responseHeaders.add("Content-Length", bytes.size.toString())
            if (exchange.requestMethod == "HEAD") {
                exchange.sendResponseHeaders(200, -1)
            } else {
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            exchange.close()
        }
        val network = mockk<Network>()
        val sockets = mockk<SocketFactory>()
        every { sockets.createSocket() } answers { Socket() }
        every { network.socketFactory } returns sockets
        every { network.getAllByName("nas.local") } returns arrayOf(address)
        val indexFile = mockk<IndexFile>()
        every { indexFile.name } returns "/test.apk"
        every { indexFile.size } returns bytes.size.toLong()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        every { indexFile.sha256 } returns hash
        every { indexFile.ipfsCidV1 } returns null
        val file = File.createTempFile("wifi-apk", ".apk")
        file.delete()
        server.start()
        try {
            WifiHttpEngineFactory(network).use { engine ->
                val httpManager = HttpManager(userAgent = "OpenWrist test", httpClientEngineFactory = engine)
                val request = DownloadRequest(indexFile, listOf(Mirror("http://nas.local:${server.address.port}/repo")))
                val downloader = HttpDownloaderV2(httpManager, request, file)
                try {
                    downloader.download()
                    assertArrayEquals(bytes, file.readBytes())
                    verify(atLeast = 1) { network.socketFactory }
                    verify(atLeast = 1) { sockets.createSocket() }
                    verify(atLeast = 1) { network.getAllByName("nas.local") }
                } finally {
                    downloader.close()
                }
            }
        } finally {
            file.delete()
            server.stop(0)
        }
    }
}
