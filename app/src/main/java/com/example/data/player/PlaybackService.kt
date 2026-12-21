package com.example.data.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    companion object {
        private const val TAG = "PlaybackService"
        const val NOTIFICATION_CHANNEL_ID = "music_playback_channel"
    }

    override fun onCreate() {
        Log.d(TAG, "onCreate: PlaybackService is being created")
        super.onCreate()
        createNotificationChannel()

        val playerManager = PlayerManager.getInstance(this)
        val player = playerManager.getExoPlayer()
        if (player != null) {
            try {
                val intent = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )

                val sessionCallback = object : MediaSession.Callback {
                    override fun onConnect(
                        session: MediaSession,
                        controller: MediaSession.ControllerInfo
                    ): MediaSession.ConnectionResult {
                        val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                            .add(Player.COMMAND_PLAY_PAUSE)
                            .add(Player.COMMAND_SEEK_TO_NEXT)
                            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                            .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                            .build()
                        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                            .setAvailableSessionCommands(sessionCommands.build())
                            .setAvailablePlayerCommands(playerCommands)
                            .build()
                    }
                }

                Log.d(TAG, "onCreate: Initializing MediaSession Builder")
                val session = MediaSession.Builder(this, player)
                    .setSessionActivity(pendingIntent)
                    .setCallback(sessionCallback)
                    .build()

                mediaSession = session

                // Explicitly add session so MediaSessionService manages foreground state & notification
                addSession(session)
                Log.d(TAG, "onCreate: MediaSession created, attached to player, and successfully added to service")
            } catch (e: Exception) {
                Log.e(TAG, "onCreate: Failed to create and register MediaSession in PlaybackService", e)
            }
        } else {
            Log.e(TAG, "onCreate: Failed to retrieve ExoPlayer from PlayerManager")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Music Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Media playback controls and information"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        Log.d(TAG, "onGetSession: Controller connected. Caller Package = ${controllerInfo.packageName}, InterfaceVersion = ${controllerInfo.interfaceVersion}")
        return mediaSession
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        Log.d(TAG, "onUpdateNotification: Preparing to publish/update notification. isPlaying = ${session.player.isPlaying}, playbackState = ${session.player.playbackState}, startInForegroundRequired = $startInForegroundRequired")
        try {
            super.onUpdateNotification(session, startInForegroundRequired)
            Log.d(TAG, "onUpdateNotification: MediaStyle notification published successfully")
        } catch (e: Exception) {
            Log.e(TAG, "onUpdateNotification: Failed to display/update playback notification", e)
        }
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy: PlaybackService is being destroyed")
        mediaSession?.run {
            Log.d(TAG, "onDestroy: Removing session from MediaSessionService list and releasing it")
            removeSession(this)
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}
