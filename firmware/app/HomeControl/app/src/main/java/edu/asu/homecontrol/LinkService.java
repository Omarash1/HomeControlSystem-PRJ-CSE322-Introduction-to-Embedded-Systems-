package edu.asu.homecontrol;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps the app running while it is connected, with a small permanent notification.
 * Without it Android freezes an app in the background, and door events and alerts
 * would be missed. All the work is in BoardController; this class only shows its state.
 */
public class LinkService extends Service {

    private static final int ID = 1;
    private static final String ACTION_DISCONNECT = "edu.asu.homecontrol.DISCONNECT";

    private static boolean running;
    private static String shownText = "";

    /** Called while the app is on the screen, so a normal startService is allowed. */
    static void start(Context c) {
        try {
            c.startService(new Intent(c, LinkService.class));
        } catch (RuntimeException ignored) {
            // the link still works while the app is open
        }
    }

    static void stop(Context c) {
        running = false;                // a late update must not bring the notification back
        c.stopService(new Intent(c, LinkService.class));
    }

    /** Refreshes the notification, only when its text really changed. */
    static void update(Context c, BoardController board) {
        if (running && !text(board).equals(shownText)) {
            Alerts.manager(c).notify(ID, build(c, board));
        }
    }

    private static String text(BoardController b) {
        if (b.state != BoardController.State.CONNECTED) {
            return b.stateText;
        }
        // Whole degrees, so the notification does not change every second.
        String t = (b.temperature == null) ? "" : Math.round(b.temperature) + " °C";
        String d = (b.doorOpen == null) ? "" : (b.doorOpen ? "Door open" : "Door closed");
        return t + (t.isEmpty() || d.isEmpty() ? "" : " · ") + d;
    }

    private static Notification build(Context c, BoardController board) {
        shownText = text(board);
        PendingIntent disconnect = PendingIntent.getService(c, 1,
                new Intent(c, LinkService.class).setAction(ACTION_DISCONNECT),
                PendingIntent.FLAG_IMMUTABLE);
        return Alerts.builder(c, Alerts.CHANNEL_LINK)
                .setContentTitle("Home Control")
                .setContentText(shownText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, "Disconnect", disconnect).build())
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        BoardController board = HomeApp.board(this);
        if (intent != null && ACTION_DISCONNECT.equals(intent.getAction())) {
            board.disconnect();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (board.state == BoardController.State.DISCONNECTED) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(ID, build(this, board),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(ID, build(this, board));
            }
            running = true;
        } catch (RuntimeException e) {
            stopSelf();                 // not allowed: keep working while the app is open
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
