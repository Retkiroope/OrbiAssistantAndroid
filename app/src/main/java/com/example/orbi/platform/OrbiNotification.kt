package com.example.orbi.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.example.MainActivity
import com.example.R
import com.example.orbi.core.Lang

object OrbiNotification {
    const val CHANNEL_ID = "orbi_live_alerts_high"
    const val NOTIFICATION_ID = 888

    private val handler = Handler(Looper.getMainLooper())
    private var clearRunnable: Runnable? = null

    private fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Orbi Live Alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Live status and quick reply alerts for Orbi assistant"
                    setShowBadge(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun buildNotification(
        ctx: Context,
        text: String,
        lang: Lang = Lang.EN,
        isInteractive: Boolean = false,
    ): Notification {
        createChannel(ctx)
        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val openPi = PendingIntent.getActivity(
            ctx,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("ORBI")
            .setContentText(text)
            .setOngoing(!isInteractive)
            .setCategory(if (isInteractive) NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(0)
            .setSound(null)
            .setSilent(true)
            .setContentIntent(openPi)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (isInteractive) {
            val remoteInput = RemoteInput.Builder(OrbiReplyReceiver.KEY_TEXT_REPLY)
                .setLabel(lang.t("Reply to Orbi…", "Vastaa Orbille…"))
                .build()

            val replyIntent = Intent(ctx, OrbiReplyReceiver::class.java).apply {
                action = OrbiReplyReceiver.ACTION_REPLY
            }
            val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val replyPi = PendingIntent.getBroadcast(ctx, 1, replyIntent, replyFlags)

            val replyAction = NotificationCompat.Action.Builder(
                R.mipmap.ic_launcher,
                lang.t("Reply", "Vastaa"),
                replyPi,
            ).addRemoteInput(remoteInput).build()

            val dismissIntent = Intent(ctx, OrbiReplyReceiver::class.java).apply {
                action = OrbiReplyReceiver.ACTION_DISMISS
            }
            val dismissPi = PendingIntent.getBroadcast(
                ctx,
                2,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val dismissAction = NotificationCompat.Action.Builder(
                R.mipmap.ic_launcher,
                lang.t("Dismiss", "Sulje"),
                dismissPi,
            ).build()

            builder.addAction(replyAction)
            builder.addAction(dismissAction)
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }

        return builder.build()
    }

    fun show(ctx: Context, text: String, lang: Lang = Lang.EN) {
        clearRunnable?.let { handler.removeCallbacks(it); clearRunnable = null }
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification(ctx, text, lang, isInteractive = false)) }
    }

    fun showAnswer(
        ctx: Context,
        text: String,
        lang: Lang = Lang.EN,
        isInteractive: Boolean = true,
        autoClearMs: Long = 0L,
    ) {
        clearRunnable?.let { handler.removeCallbacks(it); clearRunnable = null }
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIFICATION_ID, buildNotification(ctx, text, lang, isInteractive = isInteractive)) }

        if (autoClearMs > 0L) {
            val r = Runnable { clear(ctx) }
            clearRunnable = r
            handler.postDelayed(r, autoClearMs)
        }
    }

    fun clear(ctx: Context) {
        clearRunnable?.let { handler.removeCallbacks(it); clearRunnable = null }
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.cancel(NOTIFICATION_ID) }
    }
}
