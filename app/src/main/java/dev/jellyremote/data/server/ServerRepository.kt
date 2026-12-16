package dev.jellyremote.data.server

import dev.jellyremote.util.suspendRunCatching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

data class MediaServer(
    val id: String?,
    val name: String,
    /** Base URL, e.g. `http://192.168.1.20:8096`. */
    val address: String,
    val version: String? = null,
)

class ServerNotFoundException(val input: String) :
    Exception("No ${dev.jellyremote.ServerBrand.NAME} server found at \"$input\".")

interface ServerRepository {
    /**
     * Emits each server found on the LAN, through both UDP broadcast (port 7359) and an HTTP sweep of the
     * phone's subnet. The same server can be emitted more than once (same id, different address).
     * Completes after several seconds.
     */
    fun discoverLocalServers(): Flow<MediaServer>

    /**
     * Turns user input such as `192.168.1.20`, `jellyfin.local:8096` or `https://media.example.com`
     * into a reachable server, trying common schemes and ports.
     */
    suspend fun resolveAddress(input: String): Result<MediaServer>
}
