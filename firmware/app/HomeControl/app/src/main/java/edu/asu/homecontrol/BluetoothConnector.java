package edu.asu.homecontrol;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/**
 * Classic Bluetooth (SPP) connection to the HC-05.
 * The caller must already hold the BLUETOOTH_CONNECT permission (Android 12+).
 */
@SuppressLint("MissingPermission")
final class BluetoothConnector implements Connector {

    /** Standard Serial Port Profile UUID, used by the HC-05. */
    private static final UUID SPP_UUID =
            UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private final BluetoothDevice device;
    private final Object lock = new Object();
    private BluetoothSocket socket;
    private boolean closed;

    BluetoothConnector(BluetoothDevice device) {
        this.device = device;
    }

    @Override
    public String label() {
        String name = device.getName();
        return (name != null) ? name : device.getAddress();
    }

    /** Tries the normal SPP socket, then two fallbacks that some HC-05 modules need. */
    @Override
    public void open() throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            BluetoothSocket s;
            try {
                s = create(attempt);
            } catch (ReflectiveOperationException e) {
                continue;                       // fallback not available on this phone
            }
            synchronized (lock) {
                if (closed) {
                    closeQuietly(s);
                    throw new IOException("cancelled");
                }
                socket = s;                     // lets close() stop a blocked connect()
            }
            try {
                s.connect();
                return;
            } catch (IOException e) {
                closeQuietly(s);
                last = e;
            }
        }
        throw (last != null) ? last : new IOException("no Bluetooth socket");
    }

    private BluetoothSocket create(int attempt)
            throws IOException, ReflectiveOperationException {
        switch (attempt) {
            case 0:
                return device.createRfcommSocketToServiceRecord(SPP_UUID);
            case 1:
                return device.createInsecureRfcommSocketToServiceRecord(SPP_UUID);
            default:
                return (BluetoothSocket) device.getClass()
                        .getMethod("createRfcommSocket", int.class).invoke(device, 1);
        }
    }

    @Override
    public InputStream input() throws IOException {
        return socket.getInputStream();
    }

    @Override
    public OutputStream output() throws IOException {
        return socket.getOutputStream();
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            closeQuietly(socket);
        }
    }

    @Override
    public Connector again() {
        return new BluetoothConnector(device);
    }

    private static void closeQuietly(BluetoothSocket s) {
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // nothing to do
            }
        }
    }
}
