package dev.jellyremote.data.server
import dev.jellyremote.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.Jellyfin
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class JellyfinServerRepository @Inject constructor(
    private val jellyfin: Jellyfin,
    private val subnetScanner: SubnetScanner,
) : ServerRepository {

    override fun discoverLocalServers(): Flow<MediaServer> = merge(
        jellyfin.discovery.discoverLocalServers()
            .flowOn(Dispatchers.IO)
            // A server in Docker advertises its container address, which the phone can't reach.
            // Only keep answers whose address actually works; the subnet sweep finds the rest.
            .mapNotNull { subnetScanner.verify(it.address) },
        subnetScanner.scan(),
    )

    override suspend fun resolveAddress(input: String): Result<MediaServer> = suspendRunCatching {
        val trimmed = input.trim()
        val candidates = withContext(Dispatchers.IO) {
            jellyfin.discovery.getRecommendedServers(addressCandidates(trimmed))
        }
        // Score enum is declared best-first (GREAT, GOOD, OK, BAD); break ties on latency.
        val best = candidates
            .filter { it.systemInfo.isSuccess }
            .minWithOrNull(compareBy({ it.score.ordinal }, { it.responseTime }))
            ?: throw ServerNotFoundException(trimmed)
        val info = best.systemInfo.getOrThrow()
        MediaServer(
            id = info.id,
            name = info.serverName ?: best.address,
            address = best.address,
            version = info.version,
        )
    }

    /** The SDK's usual guesses (http/https, ports 8096/8920), plus TrueNAS's 30013 when no port was typed. */
    private fun addressCandidates(input: String): Collection<String> {
        val candidates = jellyfin.discovery.getAddressCandidates(input).toMutableList()
        val host = runCatching {
            val uri = URI(if ("://" in input) input else "http://$input")
            uri.host?.takeIf { uri.port == -1 }
        }.getOrNull()
        if (host != null) candidates += "http://$host:$TRUENAS_APP_PORT"
        return candidates
    }

    private companion object {
        const val TRUENAS_APP_PORT = 30013
    }
}
