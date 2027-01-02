package com.example.healthjournal.wear.workout

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.healthjournal.wear.R

interface WorkoutOngoingController {
    fun show()
    fun cancel()
}

class NoOpWorkoutOngoingController : WorkoutOngoingController {
    override fun show() = Unit
    override fun cancel() = Unit
}

class AndroidWorkoutOngoingController(context: Context) : WorkoutOngoingController {
    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    override fun show() {
        val nm = manager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    appContext.getString(R.string.wear_workout_ongoing_channel),
                    NotificationManager.IMPORTANCE_LOW
                )
                nm.createNotificationChannel(channel)
            }
            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(appContext.getString(R.string.wear_workout_ongoing_title))
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .build()
            nm.notify(NOTIFICATION_ID, notification)
        }
    }

    override fun cancel() {
        runCatching { manager?.cancel(NOTIFICATION_ID) }
    }

    companion object {
        private const val CHANNEL_ID = "hj_wear_workout_ongoing"
        private const val NOTIFICATION_ID = 4101
    }
}
