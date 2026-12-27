package edu.asu.homecontrol;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** Sound, vibration and notifications. */
final class Alerts {

    static final String CHANNEL_LINK = "link";
    private static final String CHANNEL_ALERT = "alert";
    private static final int ID_TEMPERATURE = 2;
    private static final int ID_INTRUDER = 3;

    private Alerts() {
    }

    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager m = manager(c);
        m.createNotificationChannel(new NotificationChannel(CHANNEL_LINK,
                "Connection to the board", NotificationManager.IMPORTANCE_LOW));
        m.createNotificationChannel(new NotificationChannel(CHANNEL_ALERT,
                "Temperature and door alerts", NotificationManager.IMPORTANCE_HIGH));
    }

    static void notifyTemperature(Context c, String temperature) {
        show(c, ID_TEMPERATURE, "Temperature alert",
                temperature + " is above the limit you set");
    }

    static void notifyIntruder(Context c) {
        show(c, ID_INTRUDER, "Intruder!", "The door was opened while the alarm was armed");
    }

    static void cancelTemperature(Context c) {
        manager(c).cancel(ID_TEMPERATURE);
    }

    static void cancelIntruder(Context c) {
        manager(c).cancel(ID_INTRUDER);
    }

    static void cancelAlerts(Context c) {
        cancelTemperature(c);
        cancelIntruder(c);
    }

    private static void show(Context c, int id, String title, String text) {
        // Without the notification permission Android drops this; the sound still plays.
        manager(c).notify(id, builder(c, CHANNEL_ALERT)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build());
    }

    /** A notification that opens the app when tapped. */
    @SuppressWarnings("deprecation")
    static Notification.Builder builder(Context c, String channel) {
        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(c, channel)
                : new Notification.Builder(c).setPriority(CHANNEL_ALERT.equals(channel)
                        ? Notification.PRIORITY_HIGH : Notification.PRIORITY_LOW);
        Intent open = new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return b.setSmallIcon(R.drawable.ic_home)
                .setColor(c.getColor(R.color.primary))
                .setContentIntent(PendingIntent.getActivity(c, 0, open,
                        PendingIntent.FLAG_IMMUTABLE));
    }

    /** Beeps and vibrates once. */
    @SuppressWarnings("deprecation")
    static void signal(Context c, long vibrateMs) {
        try {
            ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_ALARM, 80);
            tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700);
            new Handler(Looper.getMainLooper()).postDelayed(tone::release, 1000);
        } catch (RuntimeException ignored) {
            // some phones refuse; the banner and the popup are enough
        }
        Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(vibrateMs, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            v.vibrate(vibrateMs);
        }
    }

    static NotificationManager manager(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }
}
