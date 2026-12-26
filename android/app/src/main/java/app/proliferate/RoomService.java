// Proliferate fork (0.7.0): a room with friends stays connected in the background. GPL-3.0-or-later; see NOTICE.md.
package app.proliferate;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

/**
 * Android freezes or ends an app soon after another one is in front, and the host's phone runs the game for everyone.
 * While a room is open (or a friend's room is joined) this service shows a notification, which keeps the app running;
 * it does nothing else. Off with the room, and when the app is swiped away.
 */
public final class RoomService extends Service {
    private static final String CHANNEL = "room";
    /** A room forgotten overnight does not drain the battery: after this the phone may sleep again. */
    private static final long AWAKE_MS = 6L * 60 * 60 * 1000;

    private PowerManager.WakeLock awake;

    // Android ends an app that asks for such a service and stops it before it has shown its notification: then it stops
    // itself in onStartCommand. All of this on the main thread.
    private static boolean wanted, up;

    static void set(Context ctx, boolean on) {
        Intent i = new Intent(ctx, RoomService.class);
        wanted = on;
        try {
            if (on) ctx.startForegroundService(i);
            else if (up) ctx.stopService(i);
        } catch (RuntimeException e) {   // not allowed from the background: the room works, only without this protection
            Log.w(Engine.TAG, "room notification: " + e);
        }
    }

    static void again(Context ctx) { if (wanted) set(ctx, true); }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.room_channel), NotificationManager.IMPORTANCE_LOW));
        PendingIntent back = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_room)
                .setContentTitle(getString(R.string.room_open)).setContentText(getString(R.string.room_open_text))
                .setContentIntent(back).setOngoing(true).setShowWhen(false).build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);
        if (awake == null) {
            awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "proliferate:room");
            awake.setReferenceCounted(false);
        }
        awake.acquire(AWAKE_MS);
        up = true;
        if (!wanted) stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent root) {   // swiped away: the player is done
        stopSelf();
    }

    @Override
    public void onDestroy() {
        up = false;
        if (awake != null && awake.isHeld()) awake.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
