package com.mediakaki;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.service.notification.NotificationListenerService;

/** Hears how an update went, and brings the widget back once this app has been replaced; after
 *  an update from inside the app, its screen too. */
public class Installed extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            Notice.removeUpdate(context);
            Notice.post(context);
            if (MediaListener.allowed(context)) {
                NotificationListenerService.requestRebind(
                        new ComponentName(context, MediaListener.class));
            }
            reopen(context);
        } else {
            Updater.of(context).result(intent);
        }
    }

    /**
     * Only if this app installed the update itself. Android lets an app that may draw over others
     * open a screen from the background.
     */
    private static void reopen(Context context) {
        String installer = context.getPackageManager()
                .getInstallerPackageName(context.getPackageName());
        if (context.getPackageName().equals(installer)) {
            context.startActivity(new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
}
