package edu.asu.homecontrol;

import android.content.Intent;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Debug build only: connects to a simulated board over TCP, for tests on the emulator
 * (which has no HC-05). Start the app with:
 *   adb shell am start -n edu.asu.homecontrol/.MainActivity --es tcp 10.0.2.2:5555
 */
final class TestHook {

    private TestHook() {
    }

    static Connector connector(Intent intent) {
        String target = (intent != null) ? intent.getStringExtra("tcp") : null;
        return (target != null) ? new TcpConnector(target) : null;
    }

    private static final class TcpConnector implements Connector {
        private final String target;
        private final Socket socket = new Socket();

        TcpConnector(String target) {
            this.target = target;
        }

        @Override
        public String label() {
            return "simulated board";
        }

        @Override
        public void open() throws IOException {
            int colon = target.lastIndexOf(':');
            socket.connect(new InetSocketAddress(target.substring(0, colon),
                    Integer.parseInt(target.substring(colon + 1))), 5000);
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
            try {
                socket.close();
            } catch (IOException ignored) {
                // nothing to do
            }
        }

        @Override
        public Connector again() {
            return new TcpConnector(target);
        }
    }
}
