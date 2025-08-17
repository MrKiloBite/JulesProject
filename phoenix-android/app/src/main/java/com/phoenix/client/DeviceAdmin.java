package com.phoenix.client;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

public class DeviceAdmin extends DeviceAdminReceiver {

    @Override
    public void onEnabled(Context context, Intent intent) {
        super.onEnabled(context, intent);
        // Called when the device admin is enabled.
    }

    @Override
    public CharSequence onDisableRequested(Context context, Intent intent) {
        // Called when the user tries to disable the device admin.
        // You can return a message to the user here.
        return "Disabling this will prevent remote support from functioning.";
    }

    @Override
    public void onDisabled(Context context, Intent intent) {
        super.onDisabled(context, intent);
        // Called when the device admin is disabled.
    }
}
