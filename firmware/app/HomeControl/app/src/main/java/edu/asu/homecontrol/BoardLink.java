package edu.asu.homecontrol;

import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sends and receives text lines ending in '\n'.
 *
 * - connect() opens the link on a background thread, then reads lines from it.
 * - send() writes one line on a background thread and adds the '\n'.
 * - Every callback arrives on the main thread, and callbacks of an old link are dropped.
 */
final class BoardLink {

    interface Listener {
        void onConnected();

        void onConnectFailed();

        void onConnectionLost();

        void onLine(String line);
    }

    private static final int MAX_LINE = 128;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final Object lock = new Object();
    private final Listener listener;

    private Connector connector;        // the current link, also while it is still opening
    private OutputStream out;           // null until connected
    /** Bumped on every connect/disconnect so callbacks from an old link are ignored. */
    private int generation;

    BoardLink(Listener listener) {
        this.listener = listener;
    }

    void connect(Connector c) {
        int gen;
        synchronized (lock) {
            closeLocked();
            connector = c;
            gen = ++generation;
        }
        new Thread(() -> run(c, gen), "board-link").start();
    }

    /** Closes the link, or cancels a connect in progress. Sends no callback. */
    void disconnect() {
        synchronized (lock) {
            generation++;
            closeLocked();
        }
    }

    /** Sends one line. Returns false if not connected. */
    boolean send(String line) {
        OutputStream o;
        int gen;
        synchronized (lock) {
            if (out == null) {
                return false;
            }
            o = out;
            gen = generation;
        }
        writer.execute(() -> {
            try {
                o.write((line + "\n").getBytes(StandardCharsets.US_ASCII));
                o.flush();
            } catch (IOException e) {
                lost(gen);
            }
        });
        return true;
    }

    private void run(Connector c, int gen) {
        InputStream in;
        try {
            c.open();
            in = c.input();
            OutputStream o = c.output();
            synchronized (lock) {
                if (gen != generation) {        // cancelled while connecting
                    c.close();
                    return;
                }
                out = o;
            }
        } catch (IOException | RuntimeException e) {
            c.close();
            post(gen, listener::onConnectFailed);
            return;
        }
        post(gen, listener::onConnected);
        readLines(in, gen);
        lost(gen);
    }

    /** Returns when the link breaks or is closed. */
    private void readLines(InputStream in, int gen) {
        byte[] buf = new byte[256];
        StringBuilder current = new StringBuilder();
        try {
            int n;
            while ((n = in.read(buf)) >= 0) {
                for (int i = 0; i < n; i++) {
                    char c = (char) (buf[i] & 0xFF);
                    if (c == '\n') {
                        String line = current.toString().trim();
                        current.setLength(0);
                        if (!line.isEmpty()) {
                            post(gen, () -> listener.onLine(line));
                        }
                    } else if (current.length() < MAX_LINE) {
                        current.append(c);
                    }
                }
            }
        } catch (IOException ignored) {
            // link broken or closed
        }
    }

    private void lost(int gen) {
        synchronized (lock) {
            if (gen != generation || out == null) {
                return;                 // old link, or already reported
            }
            closeLocked();
        }
        post(gen, listener::onConnectionLost);
    }

    /** Runs r on the main thread, but only if no newer connect/disconnect happened. */
    private void post(int gen, Runnable r) {
        ui.post(() -> {
            synchronized (lock) {
                if (gen != generation) {
                    return;
                }
            }
            r.run();
        });
    }

    private void closeLocked() {
        out = null;
        if (connector != null) {
            connector.close();
            connector = null;
        }
    }
}
