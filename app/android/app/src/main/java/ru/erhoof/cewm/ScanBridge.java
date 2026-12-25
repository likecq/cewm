package ru.erhoof.cewm;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** Host-side scan result queue. Native code polls take(); the camera UI calls offer(). */
public final class ScanBridge {
    private static String pending;
    private static boolean opening;

    private ScanBridge() {}

    public static synchronized void offer(String text) {
        if (text != null && !text.isEmpty()) pending = text;
        opening = false;
    }

    public static synchronized String take() {
        String s = pending;
        pending = null;
        return s;
    }

    public static void open() {
        final Activity a = MainActivity.instance;
        if (a == null) return;
        a.runOnUiThread(() -> {
            synchronized (ScanBridge.class) {
                if (opening) return;
                opening = true;
            }
            if (Build.VERSION.SDK_INT >= 23 &&
                    a.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[]{android.Manifest.permission.CAMERA}, MainActivity.REQ_CAMERA);
                return;
            }
            a.startActivity(new Intent(a, ScanActivity.class));
        });
    }

    public static void onPermission(boolean granted) {
        final Activity a = MainActivity.instance;
        if (!granted || a == null) {
            synchronized (ScanBridge.class) { opening = false; }
            return;
        }
        a.runOnUiThread(() -> a.startActivity(new Intent(a, ScanActivity.class)));
    }

    public static void cancelOpen() {
        synchronized (ScanBridge.class) { opening = false; }
    }
}
