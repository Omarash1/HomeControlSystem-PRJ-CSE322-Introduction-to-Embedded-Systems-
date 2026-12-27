package edu.asu.homecontrol;

import android.app.Application;
import android.content.Context;

/** Holds the one BoardController, so the link outlives the screen. */
public class HomeApp extends Application {

    private BoardController board;

    @Override
    public void onCreate() {
        super.onCreate();
        Alerts.createChannels(this);
        board = new BoardController(this);
    }

    static BoardController board(Context context) {
        return ((HomeApp) context.getApplicationContext()).board;
    }
}
