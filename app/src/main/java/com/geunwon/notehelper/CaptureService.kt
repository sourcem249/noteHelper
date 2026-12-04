package com.geunwon.notehelper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min

/** 화면을 작게 캡처해서 Detector 로 분석하고, 필요하면 TapService 로 누른다. */
class CaptureService : Service() {

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "stop"
        @Volatile var running = false
        val detector = Detector()
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var lastUi = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY
        Prefs.init(this)
        startForegroundNow()

        val code = intent.getIntExtra(EXTRA_CODE, 0)
        val data: Intent? = readData(intent)
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val proj = mpm.getMediaProjection(code, data)
        if (proj == null) { stopSelf(); return START_NOT_STICKY }
        projection = proj

        val t = HandlerThread("capture").apply { start() }
        thread = t
        val handler = Handler(t.looper)
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        // 게임이 가로 화면이므로 항상 가로 비율로 캡처
        val pt = Point()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealSize(pt)
        val longSide = max(pt.x, pt.y)
        val shortSide = min(pt.x, pt.y)
        val w = 480
        val h = (480f * shortSide / longSide).toInt()

        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        r.setOnImageAvailableListener({ ir ->
            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (TapService.autoOn) {
                    val plane = img.planes[0]
                    val now = SystemClock.uptimeMillis()
                    val tap = detector.process(plane.buffer, plane.rowStride, plane.pixelStride, w, h, now)
                    if (tap) TapService.instance?.tapButton()
                    if (now - lastUi > 500) { lastUi = now; TapService.instance?.showStatus(detector.lastStatus) }
                } else {
                    detector.reset()
                }
            } catch (e: Throwable) {
            } finally {
                img.close()
            }
        }, handler)

        val dpi = max(1, resources.displayMetrics.densityDpi * w / longSide)
        display = proj.createVirtualDisplay(
            "note-capture", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            r.surface, null, handler
        )
        running = true
        TapService.instance?.refreshOverlay()
        return START_NOT_STICKY
    }

    private fun readData(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Intent>(EXTRA_DATA)
        }
    }

    private fun startForegroundNow() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("cap", "노트 감지", NotificationManager.IMPORTANCE_LOW)
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "cap")
            .setContentTitle("노트 도우미 작동 중")
            .setContentText("화면의 노트를 감지하고 있어요")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(Notification.Action.Builder(null, "중지", stopPi).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, n)
        }
    }

    override fun onDestroy() {
        running = false
        TapService.autoOn = false
        display?.release(); display = null
        reader?.close(); reader = null
        projection?.stop(); projection = null
        thread?.quitSafely(); thread = null
        detector.reset()
        TapService.instance?.refreshOverlay()
        super.onDestroy()
    }
}
