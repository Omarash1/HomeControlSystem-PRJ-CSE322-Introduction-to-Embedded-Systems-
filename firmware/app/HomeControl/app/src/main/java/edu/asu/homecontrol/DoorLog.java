package edu.asu.homecontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Door opening/closing history, saved on the phone so it survives closing the app.
 * Each event is stamped with the phone's clock (as the project spec asks).
 * Newest event first.
 */
final class DoorLog {

    /** One saved event. */
    static final class Entry {
        final String time;
        final boolean open;

        Entry(String time, boolean open) {
            this.time = time;
            this.open = open;
        }

        @Override
        public String toString() {
            return time + " " + (open ? "OPEN" : "CLOSED");
        }
    }

    private static final String KEY = "entries";
    private static final int MAX_ENTRIES = 500;

    private final SharedPreferences prefs;
    private final List<Entry> entries = new ArrayList<>();
    // Locale.US: an Arabic phone would otherwise save the time in Arabic digits.
    private final SimpleDateFormat format =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    DoorLog(Context context) {
        prefs = context.getSharedPreferences("door_log", Context.MODE_PRIVATE);
        for (String line : prefs.getString(KEY, "").split("\n")) {
            int bar = line.lastIndexOf('|');
            if (bar > 0) {
                entries.add(new Entry(line.substring(0, bar), line.endsWith("|OPEN")));
            }
        }
    }

    /** Adds an event with the current phone time and returns that time as text. */
    String add(boolean open) {
        String time = format.format(new Date());
        entries.add(0, new Entry(time, open));
        if (entries.size() > MAX_ENTRIES) {
            entries.remove(entries.size() - 1);
        }
        save();
        return time;
    }

    List<Entry> entries() {
        return Collections.unmodifiableList(entries);
    }

    void clear() {
        entries.clear();
        save();
    }

    private void save() {
        List<String> lines = new ArrayList<>();
        for (Entry e : entries) {
            lines.add(e.time + "|" + (e.open ? "OPEN" : "CLOSED"));
        }
        prefs.edit().putString(KEY, TextUtils.join("\n", lines)).apply();
    }
}
