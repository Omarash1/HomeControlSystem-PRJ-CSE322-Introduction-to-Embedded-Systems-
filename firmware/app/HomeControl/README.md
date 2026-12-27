# Home Control: Android app

Android app for the CSE322 Home Appliances Control project. It talks to the
TM4C123 board through the HC-05 Bluetooth module, using the protocol in the
project description.

| Requirement | In the app |
|---|---|
| R1 Lamp on/off | Lamp switch sends `LAMP:1` / `LAMP:0`. It stays on only after `ACK:LAMP:x` |
| R2 Plug on/off | Plug switch sends `PLUG:1` / `PLUG:0`, same ACK rule |
| R3 Door status | Shows `DOOR:OPEN` / `DOOR:CLOSED` |
| R4 Temperature | Shows `TEMP:xx.x`, a chart of the last 60 readings, and says "Live" or how old the reading is |
| R5 Limit + alert | Limit box sends `LIMIT:n`; `ALARM:1` shows a red banner, a popup, a beep and a vibration |
| R6 Door log | Every door change received is saved with the phone's time, kept after closing the app. **Share** sends it as text |
| Bonus: door alarm | "Alarm armed" switch sends `ARM:1` / `ARM:0` (sticks only on `ACK:ARM:x`). `DOOR:OPEN` while armed shows the Intruder banner and popup. With the TA's firmware (no bonus) the board answers `ERR:ARM:0` and the app disables this switch |

How it behaves:

- After connecting it sends the saved `LIMIT:n`, then `STATUS?`, then `ARM:0`.
- It remembers the last device: **Connect** goes straight to it, and
  **Use another device** shows the list again.
- If the link drops it retries every 3 s, up to 40 times. **Cancel** stops it.
  After such a drop an armed alarm is armed again.
- If only the board restarts (USB unplugged), the Bluetooth link stays up. The app notices
  it when the board is silent for more than 3.5 s, or when it sends the door state again
  without a change. It then sends the limit and `STATUS?` again, and `ARM:1` if the alarm
  was armed. The relays stay OFF after a restart until the user switches them on.
- While connected it runs a small foreground service with a notification, so the
  door log and the alerts keep working with the screen off.
- Door changes that happen while the link is down cannot be logged: the board does
  not store them. The app then says "Changed while disconnected".
- The **Messages** box shows every line sent (→) and received (←).

## Files

```
app/src/main/java/edu/asu/homecontrol/
    MainActivity.java        the screen: draws the state, passes taps on
    BoardController.java     all protocol handling and state; lives as long as the app
    BoardLink.java           reads and writes text lines on background threads
    Connector.java           what BoardLink needs from a connection
    BluetoothConnector.java  HC-05 connection (classic Bluetooth, SPP)
    LinkService.java         keeps the app alive in the background
    Alerts.java              sound, vibration, notifications
    DoorLog.java             saves door events with the phone time
    TempChart.java           the temperature chart
app/src/main/res/layout/activity_main.xml   the screen layout
app/src/debug/               test connection over TCP, only in the debug build
```

No external libraries are used: only the standard Android SDK.

## Build the APK

1. Copy this `HomeControl` folder to a short path, e.g. `C:\Projects\HomeControl`.
2. Android Studio: **File > Open**, select the folder, **Trust project**, wait for the Gradle sync.
   It uses Gradle 9.1.0, Android Gradle plugin 8.13.2 and SDK platform 36.
3. Build the `release` variant. The file is `app\build\outputs\apk\release\app-release.apk`.

The release build is signed with the debug key of the laptop that built it. An APK from
another laptop has another key: uninstall the old app first (this deletes its door log).

## Install on the phone

- Send the APK to the phone, tap it, and allow "install unknown apps" when asked.
- Or plug the phone in with USB debugging on and run `adb install -r app-release.apk`.

Needs Android 7.0 or newer. iPhones cannot connect to the HC-05.

## Use it

1. Pair the phone with the HC-05 in the phone's Bluetooth settings (PIN `1234` or `0000`).
   It shows as "paired" there, not "connected": that is normal.
2. Open the app, tap **Connect**, allow "Nearby devices" and notifications, choose the HC-05.
   If the module has no name, the phone may hide it. Then choose **Type address** and enter its
   Bluetooth address; Android asks for the PIN.
3. The switches, door and temperature fill in by themselves.
