package dev.flapbot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock

/** Captures the screen, runs the detector and taps through TapService. */
class BotService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var statusHandler: Handler? = null

    @Volatile private var frames = 0
    @Volatile private var birdFrames = 0
    @Volatile private var gapFrames = 0
    @Volatile private var taps = 0
    @Volatile private var error: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification("Запуск..."))
        cleanup()
        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        try {
            start(code, data)
        } catch (e: Exception) {
            error = e.javaClass.simpleName + ": " + e.message
            update()
        }
        return START_NOT_STICKY
    }

    private fun start(code: Int, data: Intent) {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        projection = proj
        val t = HandlerThread("flapbot").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        proj.registerCallback(object : MediaProjection.Callback() {}, handler)

        val dm = resources.displayMetrics
        val w = dm.widthPixels / 6
        val h = dm.heightPixels / 6
        val ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = ir
        display = proj.createVirtualDisplay("flapbot", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, handler)

        BotLog.clear()
        BotLog.add("build 17 margin=${Presets.WINTER.margin} interval=${BotSettings.intervalMs}")
        val preset = Presets.WINTER
        val brain = Brain(preset.margin)
        val startAt = SystemClock.uptimeMillis() + 3000   // time to switch to the game
        var lastSeen = SystemClock.uptimeMillis()
        var lastRestartTap = 0L
        var lastTapAt = startAt
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val fracs = floatArrayOf(0.78f, 0.5f, 0.9f, 0.65f, 0.4f)
        var tryIdx = 0
        val rnd = java.util.Random()

        ir.setOnImageAvailableListener({ r ->
            try {
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val now = SystemClock.uptimeMillis()
                    if (now < startAt) return@setOnImageAvailableListener
                    frames++
                    val plane = img.planes[0]
                    val t0 = System.nanoTime()
                    val frame = Detector.analyze(plane.buffer, w, h, plane.rowStride, plane.pixelStride, preset)
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    if (frame.bird != null) {
                        birdFrames++
                        if (frame.gap != null) gapFrames++
                        lastSeen = now
                        // tap when the brain says so, or at least every 2 s so the game starts from its idle screen
                        val flap = brain.decide(frame, h, now)
                        val keep = now - lastTapAt > 2000
                        var tapInfo = ""
                        if (flap || keep) {
                            lastTapAt = now; taps++
                            if (flap) {
                                // vary the spot and the press time a little, like a finger does
                                val fxf = 0.45f + 0.10f * rnd.nextFloat()
                                val fyf = 0.24f + 0.08f * rnd.nextFloat()
                                val dur = 70L + rnd.nextInt(41)
                                tapInfo = " @%.2f,%.2f %dms".format(fxf, fyf, dur)
                                TapService.instance?.tap(dm.widthPixels * fxf, dm.heightPixels * fyf, dur)
                            } else if (brain.frozenMs(now) > 1500) {
                                // bird frozen: probably game over, try different spots for a "play again" button
                                tryIdx++
                                TapService.instance?.tap(cx, dm.heightPixels * fracs[tryIdx % fracs.size])
                            } else TapService.instance?.tap(cx, cy)
                        }
                        if (flap || keep || frames % 2 == 0) BotLog.add("${now % 100000} h=$h ms=$ms ${brain.dbg}${if (flap) " TAP$tapInfo" else if (keep) " KEEP" else ""}")
                    } else if (frames % 2 == 0) { BotLog.add("${now % 100000} no bird") }
                    if (frame.bird == null && now - lastSeen > 2000 && now - lastRestartTap > 1500) {
                        // no bird for a while: probably a game-over or start screen
                        lastRestartTap = now
                        lastTapAt = now
                        taps++
                        TapService.instance?.tap(cx, cy)
                    }
                } finally { img.close() }
            } catch (e: Exception) {
                error = e.javaClass.simpleName + ": " + e.message
            }
        }, handler)

        statusHandler = Handler(mainLooper).also { sh ->
            sh.post(object : Runnable {
                override fun run() { update(); sh.postDelayed(this, 1000) }
            })
        }
    }

    private fun update() {
        val tapSvc = if (TapService.instance == null) "служба нажатий ВЫКЛ" else "служба нажатий вкл"
        val text = error ?: "кадров $frames, птица в $birdFrames, проём в $gapFrames, нажатий $taps, $tapSvc"
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(1, notification(text))
    }

    private fun cleanup() {
        statusHandler?.removeCallbacksAndMessages(null); statusHandler = null
        try { reader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { display?.release() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        try { thread?.quitSafely() } catch (_: Exception) {}
        display = null; reader = null; projection = null; thread = null
        frames = 0; birdFrames = 0; gapFrames = 0; taps = 0; error = null
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("bot", "FlapBot", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, "bot")
            .setContentTitle("FlapBot играет")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
    }
}
