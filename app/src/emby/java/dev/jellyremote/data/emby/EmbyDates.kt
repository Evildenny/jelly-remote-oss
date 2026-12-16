package dev.jellyremote.data.emby

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/** Emby's dates ("2026-12-15T03:00:00.0000000Z") as the phone's local time, or null if unreadable. */
fun String.toLocalDateTime(): LocalDateTime? = runCatching {
    LocalDateTime.ofInstant(OffsetDateTime.parse(this).toInstant(), ZoneId.systemDefault())
}.getOrNull()

/** A local time as Emby's UTC query format. */
fun LocalDateTime.toEmbyDate(): String = atZone(ZoneId.systemDefault()).toInstant().toString()

/** For tests and callers holding an instant. */
fun Instant.toLocal(): LocalDateTime = LocalDateTime.ofInstant(this, ZoneId.systemDefault())
