package com.vectras.qemu.utils;

import static android.content.Context.ACTIVITY_SERVICE;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

import com.vectras.vm.utils.TextUtils;

public class RamInfo {
    // A guest with less than this is not usable, and QEMU rejects 0/negative
    // memory sizes, so every path below is clamped to at least this much.
    private static final int MIN_MEMORY_MB = 128;
    private static final int DEFAULT_MEMORY_MB = 256;

    public static int safeLongToInt(long l) {
        if (l < Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        if (l > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) l;
    }

    private static int clampMemory(long memoryMb, long totalMemMb) {
        long max = totalMemMb > 0 ? totalMemMb : DEFAULT_MEMORY_MB;
        long min = Math.min(MIN_MEMORY_MB, max);
        if (memoryMb < min) {
            return safeLongToInt(min);
        }
        if (memoryMb > max) {
            return safeLongToInt(max);
        }
        return safeLongToInt(memoryMb);
    }

    public static long totalMemoryMb(Activity activity) {
        ActivityManager activityManager = (ActivityManager) activity.getSystemService(ACTIVITY_SERVICE);
        if (activityManager == null) return DEFAULT_MEMORY_MB;
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        activityManager.getMemoryInfo(mi);
        return mi.totalMem / 1048576L;
    }

    public static int vectrasMemory(Activity activity) {
        ActivityManager activityManager = (ActivityManager) activity.getSystemService(ACTIVITY_SERVICE);
        if (activityManager == null) {
            return DEFAULT_MEMORY_MB;
        }
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        activityManager.getMemoryInfo(mi);
        long freeMem = mi.availMem / 1048576L;
        long totalMem = mi.totalMem / 1048576L;
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);

        String memoryPref;
        try {
            memoryPref = prefs.getString("memory", String.valueOf(DEFAULT_MEMORY_MB));
        } catch (ClassCastException e) {
            // Older builds stored this preference as an int.
            memoryPref = String.valueOf(prefs.getInt("memory", DEFAULT_MEMORY_MB));
            prefs.edit().putString("memory", memoryPref).apply();
        }
        if (memoryPref == null) {
            memoryPref = String.valueOf(DEFAULT_MEMORY_MB);
        }
        memoryPref = memoryPref.trim();

        if (prefs.getBoolean("customMemory", false) && TextUtils.isNumberOnly(memoryPref)) {
            long customMem;
            try {
                customMem = Long.parseLong(memoryPref);
            } catch (NumberFormatException e) {
                // All digits but too large for a long: treat it like any other
                // over-total value instead of crashing.
                int fallback = clampMemory(totalMem / 2, totalMem);
                prefs.edit().putString("memory", String.valueOf(fallback)).apply();
                return fallback;
            }
            if (totalMem > 0 && customMem > totalMem) {
                int fallback = clampMemory(totalMem / 2, totalMem);
                prefs.edit().putString("memory", String.valueOf(fallback)).apply();
                return fallback;
            }
            // Covers "0" and other too-small values as well.
            return clampMemory(customMem, totalMem);
        }

        // Keep 100MB of headroom for Android, but never return 0 or negative
        // when free RAM is low.
        return clampMemory(freeMem - 100, totalMem);
    }
}
