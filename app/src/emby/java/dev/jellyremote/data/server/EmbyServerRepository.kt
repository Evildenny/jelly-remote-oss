package dev.jellyremote.data.server

import android.util.Log
import dev.jellyremote.ServerBrand
import dev.jellyremote.data.emby.EmbyClient
import dev.jellyremote.data.emby.EmbyDiscoveryReply
import dev.jellyremote.data.emby.EmbySystemInfo
import dev.jellyremote.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.serializer
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EmbyServerRepository @Inject constructor(
    private val client: EmbyClient,
    private val subnetScanner: SubnetScanner,
) : ServerRepository {

    override fun discoverLocalServers(): Flow<MediaServer> = merge(
        udpDiscovery()
            .flowOn(Dispatchers.IO)
            // A server in Docker advertises its container address, which the phone can't reach.
            // Only keep answers whose address actually works; the subnet sweep finds the rest.
            .mapNotNull { address -> subnetScanner.verify(address) },
        subnetScanner.scan(),
    )

    /** Emby answers a "who is EmbyServer?" broadcast on UDP 7359 with its address. */
    private fun udpDiscovery(): Flow<String> = flow {
        val socket = DatagramSocket().apply {
            broadcast = true
            soTimeout = UDP_RECEIVE_TIMEOUT_MS
        }
        socket.use {
            val message = "who is EmbyServer?".toByteArray()
            runCatching {
                socket.send(DatagramPacket(message, message.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT))
            }.onFailure { Log.w(TAG, "Discovery broadcast failed", it); return@flow }
            val deadline = System.currentTimeMillis() + UDP_LISTEN_MS
            val buffer = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val text = String(packet.data, 0, packet.length)
                runCatching { client.decode(serializer<EmbyDiscoveryReply>(), text) }
                    .getOrNull()?.address?.let { emit(it.trimEnd('/')) }
            }
        }
    }

    override suspend fun resolveAddress(input: String): Result<MediaServer> = suspendRunCatching {
        val trimmed = input.trim().trimEnd('/')
        val candidates = addressCandidates(trimmed)
        // Try them all at once; the first candidate (in preference order) that answers wins.
        val found = coroutineScope {
            candidates.map { address ->
                async(Dispatchers.IO) { withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { probe(address) } }
            }.awaitAll()
        }
        found.firstOrNull { it != null } ?: throw ServerNotFoundException(trimmed)
    }

    private fun probe(address: String): MediaServer? = runCatching {
        val info = client.get<EmbySystemInfo>("System/Info/Public", base = address)
        if (info.id.isNullOrBlank() || !ServerBrand.isThisServer(info.productName)) return null
        MediaServer(id = info.id, name = info.serverName ?: address, address = address, version = info.version)
    }.getOrNull()

    /**
     * What the user might have meant: as typed if it has a scheme and port; otherwise https, then http
     * on Emby's ports. Each also with Emby's `/emby` path, which reverse proxies often use.
     */
    private fun addressCandidates(input: String): List<String> {
        val uri = runCatching { URI(if ("://" in input) input else "http://$input") }.getOrNull()
            ?: return listOf(input)
        val host = uri.host ?: return listOf(input)
        val hostPart = if (':' in host) "[$host]" else host
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val hasScheme = "://" in input
        val bases = buildList {
            when {
                uri.port != -1 -> add("${uri.scheme}://$hostPart:${uri.port}")
                hasScheme -> add("${uri.scheme}://$hostPart")
                else -> {
                    // HTTPS first: a server that answers both ways is used the safe way.
                    add("https://$hostPart:$HTTPS_PORT")
                    add("https://$hostPart")
                    ServerBrand.DEFAULT_PORTS.forEach { add("http://$hostPart:$it") }
                    add("http://$hostPart")
                }
            }
        }
        return bases.flatMap { base ->
            if (path.isNotEmpty()) listOf(base + path) else listOf(base, "$base/emby")
        }.distinct()
    }

    private companion object {
        const val TAG = "EmbyServers"
        const val DISCOVERY_PORT = 7359
        const val UDP_RECEIVE_TIMEOUT_MS = 500
        const val UDP_LISTEN_MS = 3_000L
        const val RESOLVE_TIMEOUT_MS = 8_000L
        const val HTTPS_PORT = 8920
    }
}
