package com.mediakaki;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.service.notification.NotificationListenerService;

/** Hears how an update went, and brings the widget back once this app has been replaced. */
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
        } else {
            Updater.of(context).result(intent);
        }
    }
}
