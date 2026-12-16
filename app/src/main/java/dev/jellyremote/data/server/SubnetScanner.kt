package dev.jellyremote.data.server

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import dev.jellyremote.ServerBrand
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds Jellyfin servers by asking every host on the phone's Wi-Fi subnet for `/System/Info/Public`.
 *
 * UDP discovery misses servers in Docker (bridge networking drops broadcasts) and servers on
 * non-default ports, such as the TrueNAS Jellyfin app on 30013. This catches both.
 */
@Singleton
class SubnetScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val probeDispatcher = Dispatchers.IO.limitedParallelism(MAX_CONCURRENT_PROBES)

    fun scan(): Flow<MediaServer> = channelFlow {
        val hosts = localSubnetHosts()
        for (host in hosts) {
            for (port in PORTS) {
                launch(probeDispatcher) {
                    probe("http://$host:$port")?.let { send(it) }
                }
            }
        }
    }

    /** Returns the server at [baseUrl] if it answers like Jellyfin, else null. */
    suspend fun verify(baseUrl: String): MediaServer? = withContext(probeDispatcher) { probe(baseUrl) }

    private fun probe(baseUrl: String): MediaServer? {
        val connection = try {
            URL("${baseUrl.trimEnd('/')}/System/Info/Public").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            return null
        }
        return try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val id = json.optString("Id")
            if (id.isBlank() || !ServerBrand.isThisServer(json.optString("ProductName"))) return null
            MediaServer(
                id = id,
                name = json.optString("ServerName").ifBlank { baseUrl },
                address = baseUrl.trimEnd('/'),
                version = json.optString("Version").ifBlank { null },
            )
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** Every other IPv4 address on the current Wi-Fi/Ethernet network, at most a /24's worth. */
    private fun localSubnetHosts(): List<String> {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val network = connectivity.activeNetwork ?: return emptyList()
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return emptyList()
        val onLan = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!onLan) return emptyList() // Never sweep a mobile carrier's network.

        val linkProperties = connectivity.getLinkProperties(network) ?: return emptyList()
        return linkProperties.linkAddresses
            .mapNotNull { link ->
                val address = link.address as? Inet4Address ?: return@mapNotNull null
                if (address.isLoopbackAddress || address.isLinkLocalAddress) null else address to link.prefixLength
            }
            .flatMap { (address, prefix) -> hostsInSubnet(address, prefix) }
            .distinct()
    }

    internal companion object {
        /** The server's default port, and the TrueNAS SCALE app's default. */
        val PORTS = ServerBrand.DEFAULT_PORTS
        const val CONNECT_TIMEOUT_MS = 600
        const val READ_TIMEOUT_MS = 1_500
        const val MAX_CONCURRENT_PROBES = 64

        /** Host addresses in [address]'s subnet, excluding itself. Subnets wider than /24 are narrowed to its /24. */
        fun hostsInSubnet(address: Inet4Address, prefixLength: Int): List<String> {
            val prefix = prefixLength.coerceAtLeast(24)
            if (prefix > 30) return emptyList()
            val ip = address.address.fold(0) { acc, byte -> (acc shl 8) or (byte.toInt() and 0xFF) }
            val mask = -1 shl (32 - prefix)
            val networkAddress = ip and mask
            val broadcast = networkAddress or mask.inv()
            return ((networkAddress + 1) until broadcast)
                .filter { it != ip }
                .map { host -> (0..3).joinToString(".") { i -> ((host shr (24 - 8 * i)) and 0xFF).toString() } }
        }
    }
}
