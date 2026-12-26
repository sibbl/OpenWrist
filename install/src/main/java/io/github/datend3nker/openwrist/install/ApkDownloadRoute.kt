package io.github.datend3nker.openwrist.install

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import io.github.datend3nker.openwrist.repo.RepoDownloaderFactory
import io.github.datend3nker.openwrist.repo.isLocalRepository
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.engine.okhttp.OkHttpConfig
import kotlinx.coroutines.CompletableDeferred
import okhttp3.Dns
import org.fdroid.download.DownloaderFactory
import org.fdroid.download.HttpManager
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** Public repositories keep the normal network; local APKs need a direct Wi-Fi route. */
internal class ApkDownloadRoute(
    private val defaultFactory: DownloaderFactory,
    private val wifi: WifiDownloadFactory,
) {
    suspend fun <T> withFactory(
        address: String,
        download: suspend (DownloaderFactory) -> T,
    ): T = if (isLocalRepository(address)) wifi.withFactory(download) else download(defaultFactory)
}

internal interface WifiDownloadFactory {
    suspend fun <T> withFactory(download: suspend (DownloaderFactory) -> T): T
}

internal class WifiUnavailableException : IOException("No Wi-Fi network available")

/** Request Wi-Fi for the download's lifetime, without binding the entire app to it. */
internal class AndroidWifiDownloadFactory(
    private val context: Context,
    private val userAgent: String,
) : WifiDownloadFactory {
    override suspend fun <T> withFactory(download: suspend (DownloaderFactory) -> T): T {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: throw WifiUnavailableException()
        val available = CompletableDeferred<Network>()
        val callback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    available.complete(network)
                }

                override fun onUnavailable() {
                    available.completeExceptionally(WifiUnavailableException())
                }
            }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        manager.requestNetwork(request, callback, WIFI_TIMEOUT_MS)
        try {
            val network = available.await()
            Log.i(TAG, "Wi-Fi acquired for local APK download")
            WifiHttpEngineFactory(network).use { engine ->
                // The F-Droid downloader still chooses mirrors and checks the signed hash.
                val httpManager = HttpManager(userAgent = userAgent, httpClientEngineFactory = engine)
                return download(RepoDownloaderFactory(httpManager))
            }
        } finally {
            // The platform may already have removed a request after onUnavailable().
            try {
                manager.unregisterNetworkCallback(callback)
            } catch (_: IllegalArgumentException) {
                // Not registered anymore.
            }
        }
    }

    private companion object {
        const val WIFI_TIMEOUT_MS = 15_000
        const val TAG = "WifiApkDownload"
    }
}

/**
 * A separate engine ensures the APK's DNS and sockets both use the same Wi-Fi network.
 * Other repositories, icons and background refreshes retain their normal network.
 */
internal class WifiHttpEngineFactory(
    private val network: Network,
) : HttpClientEngineFactory<OkHttpConfig>,
    Closeable {
    private val engines = CopyOnWriteArrayList<HttpClientEngine>()

    override fun create(block: OkHttpConfig.() -> Unit): HttpClientEngine =
        OkHttp
            .create {
                block()
                config {
                    socketFactory(network.socketFactory)
                    dns(Dns { hostname -> network.getAllByName(hostname).toList() })
                }
            }.also { engines.add(it) }

    override fun close() {
        engines.forEach { it.close() }
        engines.clear()
    }
}
