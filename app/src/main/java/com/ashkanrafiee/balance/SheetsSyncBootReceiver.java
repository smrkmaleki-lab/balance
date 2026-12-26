package com.ashkanrafiee.balance;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Re-arm the SMS content observer after Android reboots or updates the app. */
public final class SheetsSyncBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) ||
            Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) SheetsSync.schedule(context,true);
    }
}
