package com.baotube.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.net.wifi.WifiManager
import android.content.Context
import java.net.HttpURLConnection
import java.net.URL

/**
 * Foreground service kiểu mediaPlayback:
 *  - giữ tiến trình sống khi tắt màn hình / chuyển app (phát nền)
 *  - hiện thông báo điều khiển: tiêu đề, ảnh thumbnail, nút phát/tạm dừng
 * WebView vẫn nằm trong MainActivity; service chỉ đọc trạng thái từ [Media] và gửi lệnh ngược lại.
 */
class PlaybackService : Service() {

    companion object {
        const val ACTION_UPDATE = "com.baotube.app.action.UPDATE"
        const val ACTION_TOGGLE = "com.baotube.app.action.TOGGLE"
        const val ACTION_STOP = "com.baotube.app.action.STOP"
        const val ACTION_NEXT = "com.baotube.app.action.NEXT"
        const val ACTION_PREV = "com.baotube.app.action.PREV"
        private const val CHANNEL = "baotube_playback"
        private const val NOTIF_ID = 1001
        private const val IDLE_STOP_MS = 5 * 60 * 1000L
    }

    private lateinit var session: MediaSession
    private lateinit var nm: NotificationManager
    private val handler = Handler(Looper.getMainLooper())

    private var art: Bitmap? = null
    private var artKey = ""
    private var focusReq: AudioFocusRequest? = null
    private var pausedByFocus = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val idleStop = Runnable { shutdown() }

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) }
        )
        session = MediaSession(this, "BaoTube").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { Media.send("play") }
                override fun onPause() { Media.send("pause") }
                override fun onSeekTo(pos: Long) { Media.send("seek:" + (pos / 1000.0)) }
                override fun onSkipToNext() { Media.send("next") }
                override fun onSkipToPrevious() { Media.send("prev") }
            })
            isActive = true
        }
        Media.serviceRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> Media.send(if (Media.playing) "pause" else "play")
            ACTION_NEXT -> Media.send("next")
            ACTION_PREV -> Media.send("prev")
            ACTION_STOP -> {
                Media.send("pause")
                shutdown()
                return START_NOT_STICKY
            }
        }
        refresh()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        shutdown()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        releaseFocus()
        releaseLocks()
        session.isActive = false
        session.release()
        Media.serviceRunning = false
        super.onDestroy()
    }

    private fun shutdown() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Dựng lại thông báo + MediaSession theo trạng thái hiện tại. */
    private fun refresh() {
        val n = buildNotification()
        updateSession()
        updateFocus()
        updateLocks()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (e: Exception) {
            // Không được phép vào foreground (ví dụ app đang ở nền): vẫn cập nhật thông báo thường.
            nm.notify(NOTIF_ID, n)
        }
        handler.removeCallbacks(idleStop)
        if (!Media.playing) handler.postDelayed(idleStop, IDLE_STOP_MS)
        loadArt()
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode,
            Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggle = Notification.Action.Builder(
            Icon.createWithResource(this, if (Media.playing) R.drawable.ic_pause else R.drawable.ic_play),
            getString(if (Media.playing) R.string.notif_pause else R.string.notif_play),
            serviceIntent(ACTION_TOGGLE, 1)
        ).build()
        val prev = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_prev), "Bài trước", serviceIntent(ACTION_PREV, 3)
        ).build()
        val next = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_next), "Bài sau", serviceIntent(ACTION_NEXT, 4)
        ).build()
        val close = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_close),
            getString(R.string.notif_close),
            serviceIntent(ACTION_STOP, 2)
        ).build()

        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_play)
            .setContentTitle(Media.title.ifEmpty { getString(R.string.app_name) })
            .setContentText(Media.artist)
            .setContentIntent(open)
            .setDeleteIntent(serviceIntent(ACTION_STOP, 2))
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(Media.playing)
            .addAction(prev)
            .addAction(toggle)
            .addAction(next)
            .addAction(close)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        art?.let { b.setLargeIcon(it) }
        return b.build()
    }

    private fun updateSession() {
        val md = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, Media.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, Media.artist)
        if (Media.durMs > 0) md.putLong(MediaMetadata.METADATA_KEY_DURATION, Media.durMs)
        art?.let { md.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        session.setMetadata(md.build())

        val state = if (Media.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
                )
                .setState(state, Media.posMs, if (Media.playing) 1f else 0f)
                .build()
        )
    }

    /** Tải ảnh thumbnail (một lần cho mỗi video) rồi vẽ lại thông báo. */
    private fun loadArt() {
        val id = Media.videoId
        val url = when {
            id.isNotEmpty() -> "https://i.ytimg.com/vi/$id/mqdefault.jpg"
            Media.artUrl.isNotEmpty() -> Media.artUrl
            else -> return
        }
        if (url == artKey) return
        artKey = url
        Thread {
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                val bmp = c.inputStream.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) {
                    handler.post {
                        if (artKey == url) {
                            art = bmp
                            refresh()
                        }
                    }
                }
            } catch (e: Exception) {
                // Không có ảnh thì thôi, thông báo vẫn hoạt động.
            }
        }.start()
    }

    private fun updateFocus() {
        val am = getSystemService(AudioManager::class.java)
        if (Media.playing) {
            pausedByFocus = false
            if (focusReq == null) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build()
                    )
                    .setOnAudioFocusChangeListener { change ->
                        when (change) {
                            AudioManager.AUDIOFOCUS_LOSS,
                            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                                if (Media.playing) {
                                    pausedByFocus = true
                                    Media.send("pause")
                                }
                            }
                            AudioManager.AUDIOFOCUS_GAIN -> {
                                if (pausedByFocus) {
                                    pausedByFocus = false
                                    Media.send("play")
                                }
                            }
                        }
                    }
                    .build()
                focusReq = req
                am.requestAudioFocus(req)
            }
        } else if (!pausedByFocus) {
            releaseFocus()
        }
    }

    /** Giữ CPU và Wi-Fi thức khi tắt màn hình để luồng phát không bị ngắt. */
    @Suppress("DEPRECATION")
    private fun updateLocks() {
        try {
            if (Media.playing) {
                if (wakeLock == null) {
                    val pm = getSystemService(PowerManager::class.java)
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BaoTube:playback")
                        .apply { setReferenceCounted(false) }
                }
                if (wakeLock?.isHeld != true) wakeLock?.acquire(4 * 60 * 60 * 1000L)
                if (wifiLock == null) {
                    val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "BaoTube:wifi")
                        .apply { setReferenceCounted(false) }
                }
                if (wifiLock?.isHeld != true) wifiLock?.acquire()
            } else {
                releaseLocks()
            }
        } catch (e: Exception) {
            // thiếu quyền hoặc thiết bị không có Wi-Fi: bỏ qua
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (e: Exception) {
        }
    }

    private fun releaseFocus() {
        val req = focusReq ?: return
        getSystemService(AudioManager::class.java).abandonAudioFocusRequest(req)
        focusReq = null
    }
}
