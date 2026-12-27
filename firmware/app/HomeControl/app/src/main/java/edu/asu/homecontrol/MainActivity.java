package edu.asu.homecontrol;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The only screen of the app. It draws what BoardController knows and passes taps to it.
 * It holds no state about the board, so closing or recreating it loses nothing.
 */
@SuppressLint({"MissingPermission", "SetTextI18n", "UseSwitchCompatOrMaterialCode"})
public class MainActivity extends Activity implements BoardController.Screen {

    private static final int REQ_PERMISSION = 1;
    private static final int REQ_ENABLE_BT = 2;
    private static final int LOG_ROWS = 50;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private BoardController board;
    private SharedPreferences prefs;

    private boolean updatingUi;          // true while the code (not the user) moves a switch
    private boolean pickDevice;          // show the list even if a device is remembered
    private DoorLog.Entry drawnTop;      // newest log entry on the screen
    private int drawnCount = -1;
    private AlertDialog alarmDialog;
    private AlertDialog intruderDialog;

    private View dotConn;
    private TextView txtConn, txtAlarm, txtIntruder, txtTemp, txtTempAge, txtLimit;
    private TextView txtDoor, txtDoorTime, txtLogTitle, txtLogEmpty, txtRaw;
    private EditText editLimit;
    private Button btnConnect, btnDevice, btnStatus;
    private LinearLayout logList;
    private TempChart chart;

    /** Every second: the "live" text under the temperature must change by itself. */
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            renderTemperature();
            ui.postDelayed(this, 1000);
        }
    };

    // ================================================================ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        if (getString(R.string.team_name).isEmpty()) {
            findViewById(R.id.txtTeam).setVisibility(View.GONE);
        }

        board = HomeApp.board(this);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);

        dotConn = findViewById(R.id.dotConn);
        txtConn = findViewById(R.id.txtConn);
        txtAlarm = findViewById(R.id.txtAlarm);
        txtIntruder = findViewById(R.id.txtIntruder);
        txtTemp = findViewById(R.id.txtTemp);
        txtTempAge = findViewById(R.id.txtTempAge);
        txtLimit = findViewById(R.id.txtLimit);
        txtDoor = findViewById(R.id.txtDoor);
        txtDoorTime = findViewById(R.id.txtDoorTime);
        txtLogTitle = findViewById(R.id.txtLogTitle);
        txtLogEmpty = findViewById(R.id.txtLogEmpty);
        txtRaw = findViewById(R.id.txtRaw);
        editLimit = findViewById(R.id.editLimit);
        btnConnect = findViewById(R.id.btnConnect);
        btnDevice = findViewById(R.id.btnDevice);
        btnStatus = findViewById(R.id.btnStatus);
        logList = findViewById(R.id.logList);
        chart = findViewById(R.id.chart);

        bindSwitch(R.id.swLamp, board.lamp);
        bindSwitch(R.id.swPlug, board.plug);
        bindSwitch(R.id.swArm, board.arm);

        btnConnect.setOnClickListener(v -> {
            if (board.state == BoardController.State.DISCONNECTED) {
                pickDevice = false;
                startConnectFlow();
            } else {
                board.disconnect();
            }
        });
        btnDevice.setOnClickListener(v -> {
            pickDevice = true;
            startConnectFlow();
        });
        btnStatus.setOnClickListener(v -> board.send("STATUS?"));
        txtIntruder.setOnClickListener(v -> board.arm.request(false));
        findViewById(R.id.btnSetLimit).setOnClickListener(v -> onSetLimit());
        findViewById(R.id.btnShareLog).setOnClickListener(v -> shareLog());
        findViewById(R.id.btnClearLog).setOnClickListener(v -> confirmClearLog());
        editLimit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                onSetLimit();
                return true;
            }
            return false;
        });
        if (savedInstanceState == null && board.limit != null) {
            editLimit.setText(String.valueOf(board.limit));
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        board.setScreen(this);
        ui.post(ticker);
    }

    @Override
    protected void onStop() {
        ui.removeCallbacks(ticker);
        board.clearScreen(this);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        dismiss(alarmDialog);
        dismiss(intruderDialog);
        super.onDestroy();
    }

    private void bindSwitch(int id, BoardController.Appliance a) {
        Switch sw = findViewById(id);
        sw.setSaveEnabled(false);        // the board knows the state, not the saved screen
        sw.setOnCheckedChangeListener((button, checked) -> {
            if (!updatingUi) {
                a.request(checked);
            }
        });
    }

    // ================================================================ connecting

    /** Permission -> Bluetooth on -> remembered or chosen device -> connect. */
    private void startConnectFlow() {
        Connector test = TestHook.connector(getIntent());
        if (test != null) {
            board.connect(test);
            return;
        }
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = (manager != null) ? manager.getAdapter() : null;
        if (adapter == null) {
            showMessage("This phone has no Bluetooth.");
            return;
        }
        if (!hasBluetoothPermission()) {
            List<String> wanted = new ArrayList<>();
            wanted.add(Manifest.permission.BLUETOOTH_CONNECT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                wanted.add(Manifest.permission.POST_NOTIFICATIONS);     // for background alerts
            }
            requestPermissions(wanted.toArray(new String[0]), REQ_PERMISSION);
            return;
        }
        if (!adapter.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE_BT);
            return;
        }

        List<BluetoothDevice> paired = pairedDevices(adapter);
        String last = prefs.getString("device", "");
        if (!pickDevice) {
            for (BluetoothDevice d : paired) {
                if (d.getAddress().equals(last)) {
                    board.connect(new BluetoothConnector(d));
                    return;
                }
            }
        }
        showDevicePicker(adapter, paired);
    }

    private boolean hasBluetoothPermission() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMISSION || results.length == 0) {
            return;                      // the request was interrupted
        }
        if (hasBluetoothPermission()) {
            startConnectFlow();
            return;
        }
        // After two refusals Android stops asking, so offer the settings page.
        new AlertDialog.Builder(this)
                .setTitle("Permission needed")
                .setMessage("Allow \"Nearby devices\" so the app can talk to the HC-05.")
                .setPositiveButton("Open settings", (d, w) -> startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null))))
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ENABLE_BT && resultCode == RESULT_OK) {
            startConnectFlow();
        }
    }

    /** Paired devices, with the ones named like an HC-05 first. */
    private static List<BluetoothDevice> pairedDevices(BluetoothAdapter adapter) {
        List<BluetoothDevice> sorted = new ArrayList<>();
        int hc = 0;
        for (BluetoothDevice d : adapter.getBondedDevices()) {
            String name = d.getName();
            if (name != null && name.toUpperCase(Locale.US).startsWith("HC")) {
                sorted.add(hc++, d);
            } else {
                sorted.add(d);
            }
        }
        return sorted;
    }

    private void showDevicePicker(BluetoothAdapter adapter, List<BluetoothDevice> devices) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setPositiveButton("Type address", (d, w) -> askAddress(adapter))
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Bluetooth settings",
                        (d, w) -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        if (devices.isEmpty()) {
            dialog.setTitle("No paired devices")
                    .setMessage("Pair the phone with the HC-05 first, in the phone's Bluetooth "
                            + "settings. The PIN is usually 1234 (or 0000).")
                    .show();
            return;
        }
        String[] labels = new String[devices.size()];
        for (int i = 0; i < labels.length; i++) {
            BluetoothDevice d = devices.get(i);
            labels[i] = (d.getName() != null ? d.getName() : "(no name)") + "\n" + d.getAddress();
        }
        dialog.setTitle("Choose the HC-05")
                .setItems(labels, (d, which) -> connectTo(devices.get(which)))
                .show();
    }

    private void connectTo(BluetoothDevice device) {
        prefs.edit().putString("device", device.getAddress()).apply();
        board.connect(new BluetoothConnector(device));
    }

    /**
     * For a module that the phone does not list because it sends no name.
     * Connecting to an unpaired address makes Android ask for the PIN.
     */
    private void askAddress(BluetoothAdapter adapter) {
        EditText input = new EditText(this);
        input.setHint("98:D3:31:00:00:00");
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("Bluetooth address of the HC-05")
                .setMessage("12 letters and digits. If Android asks for a PIN, use 1234 or 0000.")
                .setView(box)
                .setPositiveButton("Connect", (d, w) -> {
                    String hex = input.getText().toString().toUpperCase(Locale.US)
                            .replaceAll("[^0-9A-Z]", "");
                    String address = hex.replaceAll("(..)(?=.)", "$1:");
                    if (BluetoothAdapter.checkBluetoothAddress(address)) {
                        connectTo(adapter.getRemoteDevice(address));
                    } else {
                        showMessage("That is not a Bluetooth address");
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ================================================================ user actions

    private void onSetLimit() {
        int value;
        try {
            value = Integer.parseInt(editLimit.getText().toString().trim());
        } catch (NumberFormatException e) {
            editLimit.setError("Enter a whole number");
            return;
        }
        if (value < BoardController.LIMIT_MIN || value > BoardController.LIMIT_MAX) {
            editLimit.setError("Use " + BoardController.LIMIT_MIN + " to "
                    + BoardController.LIMIT_MAX);
            return;
        }
        editLimit.setError(null);
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(editLimit.getWindowToken(), 0);
        editLimit.clearFocus();
        board.setLimit(value);
    }

    private void shareLog() {
        if (board.doorLog.entries().isEmpty()) {
            showMessage("The door log is empty");
            return;
        }
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "Door log")
                .putExtra(Intent.EXTRA_TEXT, TextUtils.join("\n", board.doorLog.entries())),
                "Share the door log"));
    }

    private void confirmClearLog() {
        if (board.doorLog.entries().isEmpty()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Clear the door log?")
                .setMessage("All saved door events will be deleted.")
                .setPositiveButton("Clear", (d, w) -> {
                    board.doorLog.clear();
                    renderLog();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ================================================================ alerts

    @Override
    public void showMessage(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void showTemperatureAlert() {
        dismiss(alarmDialog);
        alarmDialog = new AlertDialog.Builder(this)
                .setTitle("Temperature alert")
                .setMessage("The room temperature is above the limit you set.")
                .setPositiveButton("OK", null)
                .show();
    }

    @Override
    public void showIntruderAlert() {
        dismiss(intruderDialog);
        intruderDialog = new AlertDialog.Builder(this)
                .setTitle("🚨 Intruder!")
                .setMessage("The door was opened while the alarm was armed. "
                        + "The siren is sounding on the board.")
                .setPositiveButton("Disarm", (d, w) -> board.arm.request(false))
                .setNegativeButton("Close", null)
                .show();
    }

    private static void dismiss(AlertDialog d) {
        if (d != null && d.isShowing()) {
            d.dismiss();
        }
    }

    // ================================================================ drawing

    @Override
    public void render() {
        boolean online = board.state == BoardController.State.CONNECTED;
        boolean offline = board.state == BoardController.State.DISCONNECTED;

        set(txtConn, board.stateText);
        dotConn.setBackgroundTintList(ColorStateList.valueOf(
                getColor(online ? R.color.ok : offline ? R.color.idle : R.color.warn)));
        set(btnConnect, online ? "Disconnect" : offline ? "Connect" : "Cancel");
        btnDevice.setVisibility(offline && prefs.contains("device") ? View.VISIBLE : View.GONE);
        btnStatus.setEnabled(online);

        updatingUi = true;
        renderSwitch(R.id.swLamp, R.id.txtLampState, board.lamp, "ON", "OFF", R.color.ok);
        renderSwitch(R.id.swPlug, R.id.txtPlugState, board.plug, "ON", "OFF", R.color.ok);
        renderSwitch(R.id.swArm, R.id.txtArmState, board.arm,
                "ARMED: opening the door sounds the siren", "Disarmed", R.color.bad);
        updatingUi = false;

        txtAlarm.setVisibility(board.alarm ? View.VISIBLE : View.GONE);
        txtIntruder.setVisibility(board.intruder ? View.VISIBLE : View.GONE);
        if (!board.alarm) {
            dismiss(alarmDialog);
        }
        if (!board.intruder) {
            dismiss(intruderDialog);
        }

        if (board.doorOpen == null) {
            set(txtDoor, "—");
            txtDoor.setTextColor(getColor(R.color.muted));
        } else {
            set(txtDoor, board.doorOpen ? "OPEN" : "CLOSED");
            txtDoor.setTextColor(getColor(board.doorOpen ? R.color.warn : R.color.ok));
        }
        set(txtDoorTime, board.doorNote);

        set(txtLimit, board.limit == null ? "Limit not set: the board starts at 30 °C"
                : "Limit " + board.limit + " °C: " + board.limitNote);
        chart.show(board.history, board.limit);
        renderTemperature();
        renderLog();
        set(txtRaw, board.rawText());
    }

    private void renderSwitch(int switchId, int labelId, BoardController.Appliance a,
                              String onText, String offText, int onColor) {
        Switch sw = findViewById(switchId);
        TextView label = findViewById(labelId);
        sw.setEnabled(board.state == BoardController.State.CONNECTED && !a.unsupported);
        sw.setChecked(a.shown());

        String text;
        int color = R.color.muted;
        if (a.unsupported) {
            text = "Not in this firmware (bonus part)";
        } else if (a.pending) {
            text = "Sending…";
        } else if (a.problem != null) {
            text = a.problem;
            color = R.color.bad;
        } else if (!a.known) {
            text = "—";
        } else {
            text = a.confirmed ? onText : offText;
            color = a.confirmed ? onColor : R.color.muted;
        }
        set(label, text);
        label.setTextColor(getColor(color));
    }

    private void renderTemperature() {
        long age = board.temperatureAge();
        boolean live = age >= 0 && age <= 2 && board.state == BoardController.State.CONNECTED;

        set(txtTemp, board.temperatureText());
        txtTemp.setTextColor(getColor(board.alarm ? R.color.bad
                : live ? R.color.text : R.color.muted));
        if (age < 0) {
            set(txtTempAge, "Waiting for data…");
            txtTempAge.setTextColor(getColor(R.color.muted));
        } else if (live) {
            set(txtTempAge, "Live · updated every second");
            txtTempAge.setTextColor(getColor(R.color.ok));
        } else {
            set(txtTempAge, "Last reading " + (age < 120 ? age + " s" : age / 60 + " min") + " ago");
            txtTempAge.setTextColor(getColor(R.color.warn));
        }
    }

    private void renderLog() {
        List<DoorLog.Entry> entries = board.doorLog.entries();
        DoorLog.Entry top = entries.isEmpty() ? null : entries.get(0);
        if (top == drawnTop && entries.size() == drawnCount) {
            return;                      // nothing new: keep the rows
        }
        drawnTop = top;
        drawnCount = entries.size();

        set(txtLogTitle, "DOOR LOG (" + drawnCount + ")");
        txtLogEmpty.setVisibility(drawnCount == 0 ? View.VISIBLE : View.GONE);
        logList.removeAllViews();
        for (int i = 0; i < Math.min(drawnCount, LOG_ROWS); i++) {
            DoorLog.Entry e = entries.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setPadding(0, dp(6), 0, dp(6));

            TextView what = new TextView(this);
            what.setText(e.open ? "OPEN" : "CLOSED");
            what.setTypeface(Typeface.DEFAULT_BOLD);
            what.setTextColor(getColor(e.open ? R.color.warn : R.color.ok));
            what.setTextSize(15);
            row.addView(what, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView when = new TextView(this);
            when.setText(e.time);
            when.setTextColor(getColor(R.color.text));
            when.setTextSize(15);
            row.addView(when);
            logList.addView(row);
        }
        if (drawnCount > LOG_ROWS) {
            TextView more = new TextView(this);
            more.setText("Showing the newest " + LOG_ROWS + ". Share sends all " + drawnCount + ".");
            more.setTextColor(getColor(R.color.muted));
            logList.addView(more);
        }
    }

    /** Same text again would redraw and make screen readers speak every second. */
    private static void set(TextView view, String text) {
        if (!text.contentEquals(view.getText())) {
            view.setText(text);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
