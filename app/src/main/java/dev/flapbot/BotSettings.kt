package dev.flapbot

import android.content.Context

/** Settings the user can change in the app while the bot runs. */
object BotSettings {
    /** Minimum time between two flaps, in milliseconds. */
    @Volatile var intervalMs = 900L

    fun load(ctx: Context) {
        intervalMs = ctx.getSharedPreferences("flapbot", Context.MODE_PRIVATE).getLong("intervalMs", 900L)
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences("flapbot", Context.MODE_PRIVATE).edit().putLong("intervalMs", intervalMs).apply()
    }
}
