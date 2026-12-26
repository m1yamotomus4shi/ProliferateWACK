// Proliferate fork (0.7.0): installs a new version of this app. GPL-3.0-or-later; see NOTICE.md.
package app.proliferate;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.function.Consumer;

/**
 * Hands a downloaded and checked .apk (AppUpdate) to Android. Android asks the player, checks that it is signed with the same
 * key as the installed app, ends this app and replaces it. The player's files stay.
 */
final class AppInstaller {
    private AppInstaller() {}

    private static final String ACTION = "app.proliferate.INSTALL_RESULT";
    private static BroadcastReceiver receiver;

    /** notDone(why): it was not installed; null = the player said no. */
    static void install(Activity a, File apk, Consumer<String> notDone) {
        new Thread(() -> {
            PackageInstaller pi = a.getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(a.getPackageName());
                p.setSize(apk.length());
                id = pi.createSession(p);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("app", 0, apk.length())) {
                        byte[] b = new byte[1 << 16];
                        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                        s.fsync(out);
                    }
                    listen(a, notDone);
                    // mutable: Android adds the result to it. Only this app's own receiver can get it
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    s.commit(PendingIntent.getBroadcast(a, id, new Intent(ACTION).setPackage(a.getPackageName()), flags).getIntentSender());
                }
            } catch (IOException | RuntimeException e) {
                Log.w(Engine.TAG, "install", e);
                if (id >= 0) try { pi.abandonSession(id); } catch (RuntimeException gone) { /* over already */ }
                notDone.accept(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }, "app-install").start();
    }

    @SuppressWarnings("deprecation")
    private static synchronized void listen(Activity a, Consumer<String> notDone) {
        Context app = a.getApplicationContext();
        if (receiver != null) app.unregisterReceiver(receiver);
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    try {
                        if (ask != null) a.startActivity(ask);
                    } catch (RuntimeException e) {
                        notDone.accept("Android could not ask you.");
                    }
                } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                    notDone.accept(null);
                } else if (status != PackageInstaller.STATUS_SUCCESS) {
                    notDone.accept(status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INVALID
                            ? "it isn't signed like the app you have." : status == PackageInstaller.STATUS_FAILURE_STORAGE ? "your phone's storage is full."
                            : String.valueOf(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)));
                }
            }
        };
        IntentFilter f = new IntentFilter(ACTION);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(receiver, f);   // the intent names this package, and only Android's installer holds it
    }
}
