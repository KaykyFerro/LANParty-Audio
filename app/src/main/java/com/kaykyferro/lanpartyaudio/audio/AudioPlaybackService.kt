package com.kaykyferro.lanpartyaudio.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.util.Log
import com.kaykyferro.lanpartyaudio.party.LivePartyHost
import com.kaykyferro.lanpartyaudio.party.PartySession
import java.util.concurrent.atomic.AtomicBoolean

class AudioPlaybackService : Service() {
    private var liveHost: LivePartyHost? = null
    private var projection: MediaProjection? = null
    private val stopping = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START_CAPTURE) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        PartySession.publishHostingStatus(false, "Preparando captura do áudio reproduzido no aparelho. Microfone não é usado.")
        startCaptureForeground()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val message = "Captura de áudio interno requer Android 10 ou superior."
            updateNotification(message)
            PartySession.stopHosting(message)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        try {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            val projectionData = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
            } ?: error("Autorização de captura não recebida.")

            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mediaProjection = manager.getMediaProjection(resultCode, projectionData)
                ?: error("O Android não forneceu a sessão de captura.")
            projection = mediaProjection

            mediaProjection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopCapture(stopProjection = false)
                }
            }, Handler(mainLooper))

            val host = LivePartyHost(this, mediaProjection)
            host.start()
            liveHost = host
            updateNotification("Captura de playback ativa • aguardando áudio interno")
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar captura de playback", e)
            val message = "Falha ao iniciar captura do áudio do aparelho: ${e.message ?: "erro desconhecido"}"
            updateNotification(message)
            stopCapture(statusMessage = message)
        }

        return START_NOT_STICKY
    }

    private fun startCaptureForeground() {
        val notification = buildNotification("Preparando captura de áudio interno")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "LanParty • Transmissão", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("LanParty • áudio interno")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun stopCapture(
        stopProjection: Boolean = true,
        statusMessage: String = "Transmissão encerrada."
    ) {
        if (!stopping.compareAndSet(false, true)) return
        try { liveHost?.close() } catch (_: Exception) {}
        liveHost = null
        if (stopProjection) {
            try { projection?.stop() } catch (_: Exception) {}
        }
        projection = null
        PartySession.stopHosting(statusMessage)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        try { liveHost?.close() } catch (_: Exception) {}
        liveHost = null
        projection = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START_CAPTURE = "com.kaykyferro.lanpartyaudio.START_CAPTURE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        private const val CHANNEL = "lanparty-capture"
        private const val NOTIFICATION_ID = 4101
        private const val TAG = "LanPartyCapture"
    }
}
