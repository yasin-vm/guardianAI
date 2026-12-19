package com.guardianai.app.data

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

fun formatLocalTimestamp(
    timestamp: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val instant = try {
        Instant.parse(timestamp)
    } catch (_: DateTimeParseException) {
        try {
            OffsetDateTime.parse(timestamp).toInstant()
        } catch (_: DateTimeParseException) {
            return "Unknown time"
        }
    }
    return DateTimeFormatter.ofPattern("d MMM, h:mm a", locale)
        .withZone(zoneId)
        .format(instant)
}
