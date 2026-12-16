package dev.jellyremote.util

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge

/**
 * Emits immediately, then every [intervalMillis], plus whenever [manual] emits.
 * Collected through `stateIn(WhileSubscribed)`, polling stops while the screen is in the background.
 *
 * Stop-gap until the WebSocket-driven session updates land.
 */
fun pollingTicks(intervalMillis: Long, manual: Flow<Unit>): Flow<Unit> = merge(
    flow {
        while (true) {
            emit(Unit)
            delay(intervalMillis)
        }
    },
    manual,
).conflate()
