package dev.flapbot

import java.nio.ByteBuffer

fun interface PixelTest { fun test(r: Int, g: Int, b: Int): Boolean }

/** Color rules for one game look. Edit or add presets to match your game. */
class Preset(
    val name: String,
    val isBird: PixelTest,   // a color that appears only on the bird (here: the red hat)
    val isCap: PixelTest,    // the bright rim at the open end of each pipe
    val birdMinY: Float,       // ignore bird-colored pixels above this fraction of height (menu icons)
    val birdDx: Float,         // body center relative to the bird-colored blob, fraction of width
    val birdDy: Float,         // same, fraction of height
    val margin: Float,         // aim this far above the gap floor, fraction of height
)

object Presets {
    // Winter game: blue bird in a red Santa hat, icy cyan pipes with bright white-cyan rims.
    val WINTER = Preset(
        "winter",
        isBird = PixelTest { r, g, b -> r > 190 && g < 110 && b < 110 },
        isCap = PixelTest { r, g, b -> r >= 125 && g >= 215 && b >= 230 },
        birdMinY = 0.16f, birdDx = 0.04f, birdDy = 0.018f, margin = 0.11f,
    )
}

data class Bird(val x: Float, val y: Float, val r: Float)
data class Gap(val left: Int, val right: Int, val top: Int, val bottom: Int)
data class Frame(val bird: Bird?, val gap: Gap?)

object Detector {
    private class Cap(var l: Int, var r: Int, val y0: Int, var y1: Int)

    fun analyze(buf: ByteBuffer, w: Int, h: Int, rowStride: Int, pixStride: Int, p: Preset): Frame {
        var bx = 0.0; var by = 0.0; var bn = 0
        val minRun = (w * 0.10).toInt()
        val minY = (h * p.birdMinY).toInt()
        val caps = ArrayList<Cap>()
        for (y in 0 until h) {
            val rowOff = y * rowStride
            var runStart = -1
            var lastCap = -10
            for (x in 0 until w) {
                val o = rowOff + x * pixStride
                val r = buf.get(o).toInt() and 0xFF
                val g = buf.get(o + 1).toInt() and 0xFF
                val b = buf.get(o + 2).toInt() and 0xFF
                if (y >= minY && p.isBird.test(r, g, b)) { bx += x; by += y; bn++ }
                if (p.isCap.test(r, g, b)) {
                    if (runStart < 0) runStart = x
                    lastCap = x
                } else if (runStart >= 0 && x - lastCap > 3) {   // tolerate small holes (snowflakes)
                    if (lastCap - runStart + 1 >= minRun) addRun(caps, runStart, lastCap, y, w)
                    runStart = -1
                }
            }
            if (runStart >= 0 && lastCap - runStart + 1 >= minRun) addRun(caps, runStart, lastCap, y, w)
        }
        if (bn < 8) return Frame(null, null)
        val bird = Bird((bx / bn + p.birdDx * w).toFloat(), (by / bn + p.birdDy * h).toFloat(), w * 0.05f)

        val real = caps.filter { it.y1 - it.y0 >= h * 0.008 }
        // pair an upper and a lower rim with the same x; take the nearest pipe the bird has not passed
        var best: Gap? = null
        for (up in real) {
            for (low in real) {
                if (low.y0 <= up.y1 || kotlin.math.abs(low.l - up.l) > w * 0.04) continue
                if (up.r < bird.x - bird.r) continue
                val g = Gap(up.l, up.r, up.y1, low.y0)
                if (best == null || g.left < best.left || (g.left == best.left && g.bottom - g.top < best.bottom - best.top)) best = g
            }
        }
        return Frame(bird, best)
    }

    private fun addRun(caps: ArrayList<Cap>, l: Int, r: Int, y: Int, w: Int) {
        for (c in caps) {
            if (kotlin.math.abs(c.l - l) < w * 0.04 && y - c.y1 <= 4) { c.y1 = y; c.r = maxOf(c.r, r); return }
        }
        caps.add(Cap(l, r, y, y))
    }
}

/** Decides when to flap. Tune margin and lead if the bot flaps too early or late. */
class Brain(private val margin: Float = 0.14f, private val lead: Float = 4f) {
    private var prevY = Float.NaN
    private var prevT = 0L
    private var lastFlap = 0L
    private var heldBottom = Float.NaN
    var dbg = ""
    private var heldTop = Float.NaN
    private var lastMove = 0L
    fun frozenMs(now: Long) = if (lastMove == 0L) 0L else now - lastMove
    private var heldAt = 0L

    fun decide(f: Frame, h: Int, nowMs: Long): Boolean {
        val bird = f.bird ?: return false
        val y = bird.y
        if (lastMove == 0L || (!prevY.isNaN() && kotlin.math.abs(y - prevY) > 1.5f)) lastMove = nowMs
        var vy = 0f
        if (!prevY.isNaN() && nowMs > prevT) vy = (bird.y - prevY) / (nowMs - prevT) * (1000f / 60f)
        prevY = bird.y; prevT = nowMs
        if (f.gap != null) { heldBottom = f.gap.bottom.toFloat(); heldTop = f.gap.top.toFloat(); heldAt = nowMs }
        // pipes keep their height while scrolling, so reuse the last gap for a moment if it is not seen
        val bottom = if (f.gap != null) f.gap.bottom.toFloat()
            else if (!heldBottom.isNaN() && nowMs - heldAt < 700) heldBottom else Float.NaN
        val target = if (bottom.isNaN()) h * 0.45f else bottom - margin * h
        val predicted = bird.y + vy * lead
        dbg = "y=${bird.y.toInt()} vy=${"%.1f".format(vy)} tg=${target.toInt()} gap=${if (bottom.isNaN()) "-" else bottom.toInt()}"
        // ceiling guard: a flap lifts the bird about 7% of the screen, so do not flap if that would hit the top rim
        val top = if (!bottom.isNaN() && !heldTop.isNaN()) heldTop else Float.NaN
        val safeTop = top.isNaN() || y - 0.075f * h > top + 0.045f * h
        val flap = safeTop && predicted > target && vy > -0.002f * h && nowMs - lastFlap > BotSettings.intervalMs
        if (flap) lastFlap = nowMs
        return flap
    }
}
