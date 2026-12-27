package edu.asu.homecontrol;

import android.content.Intent;

/** The real app has no test connection. See the version in src/debug. */
final class TestHook {

    private TestHook() {
    }

    static Connector connector(Intent intent) {
        return null;
    }
}
