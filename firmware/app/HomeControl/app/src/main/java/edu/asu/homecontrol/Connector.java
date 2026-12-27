package edu.asu.homecontrol;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Something BoardLink can open and talk through. The real app always uses
 * {@link BluetoothConnector}; the debug build can also use a TCP one for testing.
 */
interface Connector {
    /** Name shown to the user, e.g. "HC-05". */
    String label();

    /** Opens the connection. Blocks, so it is only called on a background thread. */
    void open() throws IOException;

    InputStream input() throws IOException;

    OutputStream output() throws IOException;

    /** Closes the connection. Also makes a blocked open() or read() stop. */
    void close();

    /** A new, unopened copy for the next attempt. */
    Connector again();
}
