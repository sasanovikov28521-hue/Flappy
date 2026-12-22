package dev.flapbot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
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
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        startForeground(1, notification())
        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data") ?: run { stopSelf(); return START_NOT_STICKY }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(code, data)
        projection = proj
        thread = HandlerThread("flapbot").also { it.start() }
        val handler = Handler(thread!!.looper)
        proj.registerCallback(object : MediaProjection.Callback() {}, handler)

        val dm = resources.displayMetrics
        val scale = 4
        val w = dm.widthPixels / scale
        val h = dm.heightPixels / scale
        val ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = ir
        proj.createVirtualDisplay("flapbot", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.surface, null, handler)

        val preset = Presets.WINTER
        val brain = Brain(preset.margin)
        val startAt = SystemClock.uptimeMillis() + 3000   // time to switch to the game
        var lastSeen = SystemClock.uptimeMillis()
        var lastRestartTap = 0L
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f

        ir.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.uptimeMillis()
                if (now < startAt) return@setOnImageAvailableListener
                val plane = img.planes[0]
                val frame = Detector.analyze(plane.buffer, w, h, plane.rowStride, plane.pixelStride, preset)
                if (frame.bird != null) {
                    lastSeen = now
                    if (brain.decide(frame, h, now)) TapService.instance?.tap(cx, cy)
                } else if (now - lastSeen > 2000 && now - lastRestartTap > 1500) {
                    // no bird on screen for a while: probably a game-over or start screen
                    lastRestartTap = now
                    TapService.instance?.tap(cx, cy)
                }
            } finally { img.close() }
        }, handler)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        reader?.close(); projection?.stop(); thread?.quitSafely()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("bot", "FlapBot", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, "bot")
            .setContentTitle("FlapBot играет")
            .setContentText("Откройте приложение, чтобы остановить")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
    }

    companion object { const val ACTION_STOP = "dev.flapbot.STOP" }
}
