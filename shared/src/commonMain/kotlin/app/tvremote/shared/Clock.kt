package app.tvremote.shared

/** Wall-clock time now, in milliseconds since 1970. */
internal expect fun nowMillis(): Long

/** [millis] as a short local time of day in the phone's own format ("9:41 PM" or "21:41"). */
internal expect fun localTime(millis: Long): String
