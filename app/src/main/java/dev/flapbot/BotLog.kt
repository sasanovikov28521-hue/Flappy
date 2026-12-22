package dev.flapbot

/** Small in-memory log of what the bot saw and did, so it can be copied and shared. */
object BotLog {
    private val lines = ArrayDeque<String>()
    @Synchronized fun add(s: String) { lines.addLast(s); while (lines.size > 300) lines.removeFirst() }
    @Synchronized fun clear() = lines.clear()
    @Synchronized fun dump(last: Int = 300): String = lines.toList().takeLast(last).joinToString("\n")
}
