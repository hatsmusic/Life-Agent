package me.botswork.cloudspace;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.UserManager;

public class AdminReceiver extends DeviceAdminReceiver {
    @Override
    public void onProfileProvisioningComplete(Context context, Intent intent) {
        DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        ComponentName admin = new ComponentName(context, AdminReceiver.class);
        try {
            dpm.setProfileName(admin, "云空间");
        } catch (Exception ignored) {}
        try {
            dpm.setProfileEnabled(admin);
        } catch (Exception ignored) {}
        // Allow launching the space copy of apps from the main space and vice versa.
        try {
            IntentFilter main = new IntentFilter(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            dpm.addCrossProfileIntentFilter(admin, main,
                    DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
                            | DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED);
            IntentFilter view = new IntentFilter(Intent.ACTION_VIEW);
            view.addCategory(Intent.CATEGORY_DEFAULT);
            view.addCategory(Intent.CATEGORY_BROWSABLE);
            view.addDataScheme("https");
            view.addDataScheme("http");
            dpm.addCrossProfileIntentFilter(admin, view,
                    DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
                            | DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED);
        } catch (Exception ignored) {}
        try {
            dpm.addUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY);
            dpm.clearUserRestriction(admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY);
        } catch (Exception ignored) {}
        Intent launch = new Intent(context, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(launch);
    }
}
