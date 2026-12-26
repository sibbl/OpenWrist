package io.github.datend3nker.openwrist.install

import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.fdroid.download.DownloaderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ApkDownloadRouteTest {
    private val defaultFactory = mockk<DownloaderFactory>()
    private val wifiFactory = mockk<DownloaderFactory>()
    private var acquired = 0
    private var released = 0
    private val wifi =
        object : WifiDownloadFactory {
            override suspend fun <T> withFactory(download: suspend (DownloaderFactory) -> T): T {
                acquired++
                try {
                    return download(wifiFactory)
                } finally {
                    released++
                }
            }
        }
    private val route = ApkDownloadRoute(defaultFactory, wifi)

    @Test
    fun `private repo uses scoped Wi-Fi for APK transfer`() =
        runBlocking {
            val result =
                route.withFactory("http://192.168.42.10:8080/fdroid/repo") {
                    assertSame(wifiFactory, it)
                    assertEquals(1, acquired)
                    assertEquals(0, released)
                    "downloaded"
                }
            assertEquals("downloaded", result)
            assertEquals(1, released)
        }

    @Test
    fun `public repo retains the default network`() =
        runBlocking {
            route.withFactory("https://f-droid.org/repo") { assertSame(defaultFactory, it) }
            assertEquals(0, acquired)
            assertEquals(0, released)
        }

    @Test
    fun `failed local transfer releases Wi-Fi without falling back`() =
        runBlocking {
            val failure = runCatching { route.withFactory("https://nas.local/repo") { error("failed") } }
            assertEquals("failed", failure.exceptionOrNull()?.message)
            assertEquals(1, acquired)
            assertEquals(1, released)
        }

    @Test
    fun `unavailable Wi-Fi does not retry through default network`() =
        runBlocking {
            val failure =
                runCatching {
                    ApkDownloadRoute(defaultFactory, UnavailableWifi).withFactory("https://nas.local/repo") {
                        error("must not download without Wi-Fi")
                    }
                }
            assertEquals(WifiUnavailableException::class, failure.exceptionOrNull()!!::class)
        }
}

private object UnavailableWifi : WifiDownloadFactory {
    override suspend fun <T> withFactory(download: suspend (DownloaderFactory) -> T): T = unavailable()

    private fun unavailable(): Nothing = throw WifiUnavailableException()
}
