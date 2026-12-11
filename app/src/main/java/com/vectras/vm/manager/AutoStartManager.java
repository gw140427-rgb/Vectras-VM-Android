package com.vectras.vm.manager;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.vm.VMManager;
import com.vectras.vm.main.core.MainStartVM;
import com.vectras.vm.main.vms.DataMainRoms;

/**
 * Remembers which VM should boot when NeoVM opens.
 *
 * Only one VM can be the automatic one, so it is kept as a single id in the app preferences
 * instead of a flag per VM: turning it on for one VM turns it off for every other one.
 */
public class AutoStartManager {

    public static final String TAG = "AutoStartManager";
    private static final String PREFS_NAME = "neovm_power_features";
    private static final String KEY_AUTO_START_VM = "auto_start_vm_id";
    private static final long START_DELAY_MS = 1200;

    /** Guards a single automatic launch per app process, so a resumed screen cannot boot twice. */
    private static boolean launchAttempted = false;

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @NonNull
    public static String getAutoStartVmId(@NonNull Context context) {
        try {
            String value = prefs(context).getString(KEY_AUTO_START_VM, "");
            return value == null ? "" : value;
        } catch (Exception e) {
            Log.e(TAG, "getAutoStartVmId: " + e.getMessage());
            return "";
        }
    }

    public static boolean isAutoStart(@NonNull Context context, @Nullable String vmId) {
        if (vmId == null || vmId.isEmpty()) return false;
        return vmId.equals(getAutoStartVmId(context));
    }

    public static void setAutoStart(@NonNull Context context, @NonNull String vmId) {
        if (vmId.isEmpty()) return;
        prefs(context).edit().putString(KEY_AUTO_START_VM, vmId).apply();
    }

    public static void clearAutoStart(@NonNull Context context) {
        prefs(context).edit().remove(KEY_AUTO_START_VM).apply();
    }

    /** Turns automatic boot on for this VM, or off when it is already the automatic one. */
    public static boolean toggle(@NonNull Context context, @NonNull String vmId) {
        if (isAutoStart(context, vmId)) {
            clearAutoStart(context);
            return false;
        }

        setAutoStart(context, vmId);
        return true;
    }

    /**
     * Boots the configured VM once per process. Safe to call from every resume: the first call
     * wins and later ones return immediately.
     */
    public static void maybeAutoStart(@NonNull Activity activity) {
        if (launchAttempted) return;
        launchAttempted = true;

        if (activity.isFinishing() || activity.isDestroyed()) return;

        String vmId = getAutoStartVmId(activity);
        if (vmId.isEmpty()) return;

        DataMainRoms config = VMManager.getVMConfigById(vmId);
        if (config == null) {
            // The VM was deleted (or its data was reset) while automatic boot was on.
            Log.i(TAG, "maybeAutoStart: " + vmId + " is gone, turning automatic boot off.");
            clearAutoStart(activity);
            return;
        }

        if (VMManager.isVMRunning(activity, vmId)) {
            Log.i(TAG, "maybeAutoStart: the VM is already running.");
            return;
        }

        if (VMManager.isAnyVMRunning(activity)) {
            Log.i(TAG, "maybeAutoStart: another VM is already running, skipping the automatic boot.");
            return;
        }

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            MainStartVM.startNow(activity, config);
        }, START_DELAY_MS);
    }
}
