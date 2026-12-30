package com.mediakaki;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;

/**
 * The permanent notification that hides and shows the widget, and the one that announces an update.
 */
public class Notice extends BroadcastReceiver {
    private static final String TOGGLE = "com.mediakaki.TOGGLE";
    private static final String RESTORE = "com.mediakaki.RESTORE";
    private static final String CLOSE = "com.mediakaki.CLOSE";
    private static final String CHANNEL = "widget";
    private static final int ID = 1, UPDATE_ID = 2;
    private static final String UPDATES = "updates";
    private static final String LATER = "com.mediakaki.LATER";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (LATER.equals(intent.getAction())) {
            Updater.of(context).later();
            return;
        }
        if (CLOSE.equals(intent.getAction())) {
            // The same as Stop in the app: off until the app is opened again.
            Settings.of(context).edit().putBoolean(Settings.STOPPED, true).apply();
            remove(context);
            removeUpdate(context);
            return;
        }
        if (TOGGLE.equals(intent.getAction())) {
            SharedPreferences p = Settings.of(context);
            p.edit().putBoolean(Settings.SHOW, !p.getBoolean(Settings.SHOW, true)).apply();
        }
        // Also when swiped away, which Android allows even for an ongoing notification.
        post(context);
    }

    /** Puts it up, or brings it up to date. */
    static void post(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        // Without access, or once stopped, there is no widget to control.
        if (!MediaListener.allowed(context)
                || Settings.of(context).getBoolean(Settings.STOPPED, false)) {
            manager.cancel(ID);
            return;
        }
        // Low importance: no sound and no pop-up.
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "MediaKaki control",
                NotificationManager.IMPORTANCE_LOW));
        boolean shown = Settings.of(context).getBoolean(Settings.SHOW, true);
        PendingIntent toggle = broadcast(context, TOGGLE);
        manager.notify(ID, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notice)
                .setContentTitle(shown ? "MediaKaki On" : "MediaKaki Hidden")
                .setContentText(shown ? "Shows while media plays. Tap to hide." : "Tap to show.")
                .setContentIntent(toggle)
                .setDeleteIntent(broadcast(context, RESTORE))
                .addAction(action(context, shown ? "Hide" : "Show", toggle))
                .addAction(action(context, "Settings", app(context, 0, null)))
                .addAction(action(context, "Close", broadcast(context, CLOSE)))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .build());
    }

    private static Notification.Action action(Context context, String label, PendingIntent intent) {
        return new Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_notice), label, intent).build();
    }

    static void remove(Context context) {
        context.getSystemService(NotificationManager.class).cancel(ID);
    }

    /** Pops up once, without a sound, and stays in the shade. False if it may not be shown. */
    static boolean postUpdate(Context context, String version) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()
                || Settings.of(context).getBoolean(Settings.STOPPED, false)) {
            return false;
        }
        // High importance is what makes it pop up.
        NotificationChannel channel = new NotificationChannel(UPDATES, "Updates",
                NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(null, null);
        channel.enableVibration(false);
        manager.createNotificationChannel(channel);
        Icon icon = Icon.createWithResource(context, R.drawable.ic_notice);
        manager.notify(UPDATE_ID, new Notification.Builder(context, UPDATES)
                .setSmallIcon(R.drawable.ic_notice)
                .setContentTitle("MediaKaki " + version + " is available")
                .setContentText("Tap to see the update.")
                .setContentIntent(app(context, 0, null))
                .addAction(new Notification.Action.Builder(icon, "Update",
                        app(context, 1, MainActivity.UPDATE)).build())
                .addAction(new Notification.Action.Builder(icon, "Later",
                        broadcast(context, LATER)).build())
                .setAutoCancel(true)
                .build());
        return true;
    }

    static void removeUpdate(Context context) {
        context.getSystemService(NotificationManager.class).cancel(UPDATE_ID);
    }

    /** Opens the app. */
    private static PendingIntent app(Context context, int request, String action) {
        return PendingIntent.getActivity(context, request,
                new Intent(context, MainActivity.class).setAction(action)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent broadcast(Context context, String action) {
        return PendingIntent.getBroadcast(context, 0,
                new Intent(context, Notice.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
