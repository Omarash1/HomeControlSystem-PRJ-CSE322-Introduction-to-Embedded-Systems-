package edu.asu.homecontrol;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * Everything the app knows about the board, and all protocol handling.
 * It lives as long as the app process, so the door log, the alerts and the link
 * keep working when the screen is off or the activity is closed.
 *
 * Protocol (from the project description), ASCII lines ending in '\n':
 *   App -> board : LAMP:1/0   PLUG:1/0   LIMIT:n   STATUS?
 *   Board -> app : TEMP:27.5  DOOR:OPEN/CLOSED  ALARM:1/0  ACK:<command>
 *   Reply to STATUS? : LAMP:x, PLUG:x, DOOR:..., TEMP:..., ALARM:x (one per line)
 *   The TA's firmware also answers bad commands with ERR:<line>.
 *
 * Bonus (build guide section 14), door alarm with a buzzer:
 *   App -> board : ARM:1 / ARM:0      Board -> app : ACK:ARM:1 / ACK:ARM:0
 *   The TA's firmware without the bonus answers ERR:ARM:0. The app then turns the
 *   alarm switch off quietly instead of showing an error.
 *
 * All methods run on the main thread.
 */
final class BoardController implements BoardLink.Listener {

    enum State { DISCONNECTED, CONNECTING, RECONNECTING, CONNECTED }

    /** The visible screen. */
    interface Screen {
        /** Something changed: draw the current values again. */
        void render();

        void showMessage(String text);

        void showTemperatureAlert();

        void showIntruderAlert();
    }

    /** How long to wait for ACK before putting a switch back. */
    private static final long ACK_TIMEOUT_MS = 2500;
    private static final long RECONNECT_DELAY_MS = 3000;
    private static final int RECONNECT_TRIES = 40;
    /** The board talks every second, so a longer silence means it was off. */
    private static final long SILENT_MS = 3500;
    private static final int RAW_LINES = 40;
    static final int HISTORY = 60;
    /** Lowest and highest limit the app accepts (the LM35 range is -55..150 °C). */
    static final int LIMIT_MIN = -55;
    static final int LIMIT_MAX = 150;

    final DoorLog doorLog;
    final Appliance lamp = new Appliance("LAMP");
    final Appliance plug = new Appliance("PLUG");
    final Appliance arm = new Appliance("ARM");
    /** Last temperatures in °C, oldest first. */
    final ArrayDeque<Float> history = new ArrayDeque<>();

    State state = State.DISCONNECTED;
    String stateText = "Not connected";
    Float temperature;                  // null = none yet
    Boolean doorOpen;                   // null = unknown since connecting
    String doorNote = "No change seen yet";
    Integer limit;                      // the limit the user chose, null = never set
    String limitNote;
    boolean alarm;
    boolean intruder;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final BoardLink link = new BoardLink(this);
    private final ArrayDeque<String> rawLines = new ArrayDeque<>();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private Screen screen;              // null while the app is in the background
    private Connector connector;
    private String boardName = "";
    private int reconnectTry;
    private Boolean doorBeforeDrop;
    private boolean lastRawWasTemp;
    private long lastTempAt;            // SystemClock time of the last TEMP line
    private long lastLineAt;            // SystemClock time of the last line, or of connecting
    private long syncedAt;              // SystemClock time of the last syncBoard()
    private String lastLine = "";
    private boolean boardRestarted;     // seen, but its state was not asked for yet

    private final Runnable reconnect = () -> link.connect(connector = connector.again());
    private final Runnable limitTimeout = () -> {
        limitNote = "No reply from the board";
        changed();
    };

    BoardController(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        doorLog = new DoorLog(context);
        if (prefs.contains("limit")) {
            limit = prefs.getInt("limit", 0);
            limitNote = "sent when you connect";
        }
    }

    void setScreen(Screen s) {
        screen = s;
        if (s != null) {
            Alerts.cancelAlerts(context);       // the screen shows the banners instead
            s.render();
        }
    }

    /** Removes the screen, unless a newer one already took its place. */
    void clearScreen(Screen s) {
        if (screen == s) {
            screen = null;
        }
    }

    // ================================================================ connecting

    void connect(Connector c) {
        stopTimers();
        connector = c;
        boardName = c.label();
        reconnectTry = 0;
        setState(State.CONNECTING, "Connecting to " + boardName + "…");
        LinkService.start(context);
        link.connect(c);
    }

    /** The user tapped Disconnect or Cancel. */
    void disconnect() {
        link.disconnect();
        addRaw("-- disconnected");
        goOffline("Disconnected");
    }

    @Override
    public void onConnected() {
        boolean again = (state == State.RECONNECTING);
        boolean rearm = again && arm.confirmed;
        reconnectTry = 0;
        doorBeforeDrop = again ? doorOpen : null;
        doorOpen = null;
        lastLineAt = SystemClock.elapsedRealtime();
        lastLine = "";
        boardRestarted = false;
        addRaw("-- connected to " + boardName);
        setState(State.CONNECTED, "Connected to " + boardName);

        syncBoard();
        // Bonus: STATUS? does not report the door alarm, so set it. A new connection starts
        // disarmed. After a short drop, keep it armed as the user left it.
        if (!arm.unsupported) {
            send(rearm ? "ARM:1" : "ARM:0");
        }
    }

    /** Puts the board in step with the app: the saved limit, then the full state. */
    private void syncBoard() {
        boardRestarted = false;
        syncedAt = SystemClock.elapsedRealtime();
        // Keep the board's limit equal to the one shown in the app.
        if (limit != null) {
            sendLimit();
        }
        // Ask for everything: lamp, plug, door, temperature and alarm.
        send("STATUS?");
    }

    @Override
    public void onConnectFailed() {
        if (state == State.RECONNECTING) {
            retryLater();
            return;
        }
        addRaw("-- could not connect");
        goOffline("Could not connect. Is the board powered and in range?");
    }

    @Override
    public void onConnectionLost() {
        addRaw("-- connection lost");
        message("Bluetooth connection lost");
        stopTimers();
        lamp.reset();
        plug.reset();
        arm.reset();
        retryLater();
    }

    private void retryLater() {
        if (++reconnectTry > RECONNECT_TRIES) {
            goOffline("Connection lost. Tap Connect to try again.");
            return;
        }
        setState(State.RECONNECTING, "Connection lost. Reconnecting…");
        handler.postDelayed(reconnect, RECONNECT_DELAY_MS);
    }

    private void goOffline(String text) {
        stopTimers();
        for (Appliance a : new Appliance[]{lamp, plug, arm}) {
            a.reset();
            a.confirmed = false;
            a.unsupported = false;
        }
        alarm = false;
        intruder = false;
        doorOpen = null;
        doorNote = "Connect to see the door";
        if (limit != null) {
            limitNote = "sent when you connect";
        }
        Alerts.cancelAlerts(context);
        LinkService.stop(context);
        setState(State.DISCONNECTED, text);
    }

    private void stopTimers() {
        handler.removeCallbacks(reconnect);
        handler.removeCallbacks(limitTimeout);
        for (Appliance a : new Appliance[]{lamp, plug, arm}) {
            handler.removeCallbacks(a.timeout);
        }
    }

    private void setState(State newState, String text) {
        state = newState;
        stateText = text;
        changed();
    }

    // ================================================================ receiving

    @Override
    public void onLine(String line) {
        addRaw("← " + line);
        checkRestart(line);
        Boolean bit;

        if (line.startsWith("ACK:")) {
            handleAck(line.substring(4));
        } else if (line.startsWith("ERR:")) {
            handleError(line.substring(4));
        } else if (line.startsWith("TEMP:")) {
            handleTemperature(line.substring(5));
        } else if (line.equals("DOOR:OPEN")) {
            handleDoor(true);
        } else if (line.equals("DOOR:CLOSED")) {
            handleDoor(false);
        } else if ((bit = bit(line, "ALARM:")) != null) {
            handleAlarm(bit);
        } else if ((bit = bit(line, "LAMP:")) != null) {      // part of the STATUS? reply
            lamp.report(bit);
        } else if ((bit = bit(line, "PLUG:")) != null) {      // part of the STATUS? reply
            plug.report(bit);
        }
        // anything else is ignored
        changed();
    }

    /**
     * Unplugging only the USB cable restarts the board, but not the HC-05, so the Bluetooth
     * link never drops. The board is then back with the relays OFF, the limit at 30 and the
     * door alarm disarmed. Two signs show it:
     *   - it was silent, although it normally sends TEMP every second
     *   - it sent the door state again without a change, which it does only when it starts
     *     (and in the STATUS? reply, right after PLUG)
     * We ask for the state at the next TEMP, because before it the board has no reading yet.
     */
    private void checkRestart(String line) {
        long now = SystemClock.elapsedRealtime();
        boolean sameDoor = doorOpen != null
                && line.equals(doorOpen ? "DOOR:OPEN" : "DOOR:CLOSED");
        if (now - lastLineAt > SILENT_MS || (sameDoor && !lastLine.startsWith("PLUG:"))) {
            boardRestarted = true;
        }
        lastLineAt = now;
        lastLine = line;

        if (!line.startsWith("TEMP:")) {
            return;
        }
        if (boardRestarted) {
            addRaw("-- the board restarted, asking for its state");
            message("The board restarted, checking its state");
            syncBoard();
            if (arm.confirmed) {
                send("ARM:1");            // keep the door alarm as the user left it
            }
        } else if (!lamp.known && now - syncedAt > ACK_TIMEOUT_MS) {
            syncBoard();                  // the first STATUS? was never answered
        }
    }

    private void handleAck(String command) {
        Boolean bit;
        if ((bit = bit(command, "LAMP:")) != null) {
            lamp.report(bit);
        } else if ((bit = bit(command, "PLUG:")) != null) {
            plug.report(bit);
        } else if ((bit = bit(command, "ARM:")) != null) {
            arm.report(bit);
            if (!bit) {
                intruder = false;         // disarming stops the siren and clears the banner
                Alerts.cancelIntruder(context);
            }
        } else if (limit != null && command.equals("LIMIT:" + limit)) {
            handler.removeCallbacks(limitTimeout);
            limitNote = "✓ confirmed by the board";
        }
    }

    private void handleError(String command) {
        if (command.startsWith("ARM")) {
            arm.reject();
            arm.confirmed = false;
            arm.unsupported = true;       // firmware without the bonus: not a fault
            return;
        }
        if (command.startsWith("LAMP")) {
            lamp.reject();
        } else if (command.startsWith("PLUG")) {
            plug.reject();
        } else if (command.startsWith("LIMIT")) {
            handler.removeCallbacks(limitTimeout);
            limitNote = "rejected by the board";
        }
        message("Board rejected: " + command);
    }

    private void handleTemperature(String text) {
        float value;
        try {
            value = Float.parseFloat(text.trim());
        } catch (NumberFormatException e) {
            return;                       // damaged line
        }
        temperature = value;
        lastTempAt = SystemClock.elapsedRealtime();
        history.addLast(value);
        if (history.size() > HISTORY) {
            history.removeFirst();
        }
    }

    private void handleDoor(boolean open) {
        if (doorOpen == null) {
            // The first DOOR line after connecting only tells the current state. We do not
            // know when it changed, so it is not logged.
            boolean moved = doorBeforeDrop != null && doorBeforeDrop != open;
            doorNote = moved ? "Changed while disconnected" : "Current state from the board";
            if (moved && open && arm.confirmed) {
                startIntruder();
            }
        } else if (doorOpen != open) {
            doorNote = (open ? "Opened" : "Closed") + " at " + doorLog.add(open);
            if (open && arm.confirmed) {
                startIntruder();
            }
        }
        doorOpen = open;
    }

    private void handleAlarm(boolean on) {
        boolean started = on && !alarm;
        alarm = on;
        if (started) {
            Alerts.signal(context, 500);
            if (screen != null) {
                screen.showTemperatureAlert();
            } else {
                Alerts.notifyTemperature(context, temperatureText());
            }
        } else if (!on) {
            Alerts.cancelTemperature(context);
        }
    }

    /** Bonus: the door opened while armed (the board sounds the siren). */
    private void startIntruder() {
        intruder = true;
        Alerts.signal(context, 1000);
        if (screen != null) {
            screen.showIntruderAlert();
        } else {
            Alerts.notifyIntruder(context);
        }
    }

    /** "LAMP:1" with prefix "LAMP:" gives true, "LAMP:0" gives false, anything else null. */
    private static Boolean bit(String text, String prefix) {
        if (text.equals(prefix + "1")) return Boolean.TRUE;
        if (text.equals(prefix + "0")) return Boolean.FALSE;
        return null;
    }

    // ================================================================ sending

    boolean send(String command) {
        if (!link.send(command)) {
            message("Not connected to the board");
            return false;
        }
        addRaw("→ " + command);
        changed();
        return true;
    }

    /** Saves the limit, and sends it now or at the next connect. */
    void setLimit(int value) {
        limit = value;
        prefs.edit().putInt("limit", value).apply();
        if (state == State.CONNECTED) {
            sendLimit();
        } else {
            limitNote = "sent when you connect";
        }
        changed();
    }

    private void sendLimit() {
        if (send("LIMIT:" + limit)) {
            limitNote = "waiting for the board…";
            handler.removeCallbacks(limitTimeout);
            handler.postDelayed(limitTimeout, ACK_TIMEOUT_MS);
        }
    }

    // ================================================================ text for the screen

    String temperatureText() {
        return (temperature == null) ? "--.- °C"
                : String.format(Locale.US, "%.1f °C", temperature);
    }

    /** Seconds since the last reading, or -1 if there was none. */
    long temperatureAge() {
        return (temperature == null) ? -1
                : (SystemClock.elapsedRealtime() - lastTempAt) / 1000;
    }

    String rawText() {
        return rawLines.isEmpty() ? "(nothing yet)" : TextUtils.join("\n", rawLines);
    }

    /** Repeated TEMP lines replace each other, so they do not push the other messages out. */
    private void addRaw(String text) {
        boolean isTemp = text.startsWith("← TEMP:");
        if (isTemp && lastRawWasTemp) {
            rawLines.removeLast();
        }
        lastRawWasTemp = isTemp;
        rawLines.addLast(clock.format(new Date()) + "  " + text);
        if (rawLines.size() > RAW_LINES) {
            rawLines.removeFirst();
        }
    }

    private void message(String text) {
        if (screen != null) {
            screen.showMessage(text);
        }
    }

    private void changed() {
        if (screen != null) {
            screen.render();
        }
        LinkService.update(context, this);
    }

    // ================================================================ lamp / plug / alarm

    /**
     * One switch that sends KEY:1 / KEY:0. It only "sticks" when the board confirms
     * with ACK. If no ACK arrives, or the board answers ERR, the switch goes back to
     * the last confirmed state.
     */
    final class Appliance {
        final String key;
        boolean confirmed;              // last state reported by the board
        boolean known;                  // false until the board reported it
        boolean pending;                // waiting for ACK
        boolean requested;              // what we asked for, while pending
        boolean unsupported;            // the firmware does not know this command
        String problem;                 // null = none

        final Runnable timeout = () -> {
            pending = false;
            problem = "No reply from the board";
            send("STATUS?");            // ask what the real state is
            changed();
        };

        Appliance(String key) {
            this.key = key;
        }

        /** What the switch should show now. */
        boolean shown() {
            return pending ? requested : confirmed;
        }

        void request(boolean on) {
            if (!send(key + ":" + (on ? 1 : 0))) {
                changed();              // puts the switch back
                return;
            }
            pending = true;
            requested = on;
            problem = null;
            handler.removeCallbacks(timeout);
            handler.postDelayed(timeout, ACK_TIMEOUT_MS);
            changed();
        }

        /** The board told us the state (ACK, or part of the STATUS? reply). */
        void report(boolean on) {
            confirmed = on;
            known = true;
            if (pending && on != requested) {
                return;                 // answer to an older tap, ours is still coming
            }
            if (pending) {
                problem = null;
            }
            pending = false;
            handler.removeCallbacks(timeout);
        }

        void reject() {
            pending = false;
            problem = "Rejected by the board";
            handler.removeCallbacks(timeout);
        }

        /** The link is gone: the state is unknown until the board reports again. */
        void reset() {
            pending = false;
            known = false;
            problem = null;
            handler.removeCallbacks(timeout);
        }
    }
}
