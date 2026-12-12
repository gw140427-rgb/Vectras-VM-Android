package com.vectras.vm.creator.utils;

import android.app.Activity;
import android.content.Context;

import com.vectras.vm.R;
import com.vectras.vm.creator.configs.ListManager;
import com.vectras.vm.utils.UniversalPickerDialog;

import java.util.ArrayList;
import java.util.HashMap;

public class VMCreatorSelector {
    private static final String TAG = "VMCreatorSelector";

    /**
     * Saved selections can outlive the list they were picked from (imported or edited configs,
     * lists that shrink between versions), so every getter clamps the index instead of letting
     * {@code list.get(position)} crash. An empty list yields an empty map, which callers already
     * treat as "no value".
     */
    private static HashMap<String, Object> clampedGet(ArrayList<HashMap<String, Object>> list, int position) {
        if (list == null || list.isEmpty()) return new HashMap<>();
        return list.get(position < 0 ? 0 : Math.min(position, list.size() - 1));
    }

    public static void cpu(Activity activity, String arch, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.cpus(activity, arch), position, callback, activity.getString(R.string.processor));
    }

    public static HashMap<String, Object> getCpu(Context context, String arch, int position) {
        return clampedGet(ListManager.cpus(context, arch), position);
    }

    public static void cpuCore(Activity activity, String arch, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.cores(arch), position, callback, activity.getString(R.string.core));
    }

    public static int getCpuCorePosition(int core) {
        if (core > 8) return 7;
        if (core > 2) return core - 2;
        return core - 1;
    }

    /**
     * Position of the closest core count in the picker for this architecture. Used by the creator
     * defaults, where the old fixed table stopped working once the picker grew past 8 cores.
     */
    public static int getCpuCorePosition(String arch, int core) {
        ArrayList<HashMap<String, Object>> list = ListManager.cores(arch);
        int position = 0;

        for (int i = 0; i < list.size(); i++) {
            try {
                int value = Integer.parseInt(String.valueOf(list.get(i).get("value")));
                position = i;
                if (value >= core) return i;
            } catch (NumberFormatException ignored) {
                // Ignore a malformed entry instead of failing to open the creator.
            }
        }

        return position;
    }

    public static HashMap<String, Object> getCpuCore(String arch, int position) {
        return clampedGet(ListManager.cores(arch), position);
    }

    public static void cpuThread(Activity activity, String arch, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.threads(arch), position, callback, activity.getString(R.string.thread));
    }

    public static HashMap<String, Object> getMachine(Context context, String arch, int position) {
        return clampedGet(ListManager.machines(context, arch), position);
    }

    public static void machine(Activity activity, String arch, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.machines(activity, arch), position, callback, activity.getString(R.string.machine));
    }

    public static void memory(Activity activity, String arch, int position, boolean markSelected, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.memoryCapacity(activity, arch), position, callback, activity.getString(R.string.memory_capacity_mb), markSelected);
    }

    public static void graphicsCard(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.graphicCards(activity), position, callback, activity.getString(R.string.cards));
    }

    public static HashMap<String, Object> getGraphicsCard(Context context, int position) {
        return clampedGet(ListManager.graphicCards(context), position);
    }

    public static void networkCard(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.networkCards(activity), position, callback, activity.getString(R.string.cards));
    }

    public static HashMap<String, Object> getNetworkCard(Context context, int position) {
        return clampedGet(ListManager.networkCards(context), position);
    }

    public static void mouse(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.mouseTypes(activity), position, callback, activity.getString(R.string.types));
    }

    public static HashMap<String, Object> getMouse(Context context, int position) {
        return clampedGet(ListManager.mouseTypes(context), position);
    }

    public static void keyboard(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.keyboardTypes(activity), position, callback, activity.getString(R.string.types));
    }

    public static HashMap<String, Object> getKeyboard(Context context, int position) {
        return clampedGet(ListManager.keyboardTypes(context), position);
    }

    public static void soundCard(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.soundCards(activity), position, callback, activity.getString(R.string.cards));
    }

    public static HashMap<String, Object> getSoundCard(Context context, int position) {
        return clampedGet(ListManager.soundCards(context), position);
    }

    public static HashMap<String, Object> getBootFrom(Context context, int position) {
        return clampedGet(ListManager.bootFrom(context), position);
    }

    public static void bootFrom(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.bootFrom(activity), position, callback, activity.getString(R.string.boot_from));
    }

    public static void accel(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, ListManager.accelTypes(activity), position, callback, activity.getString(R.string.types));
    }

    public static HashMap<String, Object> getAccel(Context context, int position) {
        return clampedGet(ListManager.accelTypes(context), position);
    }

    public static void showDialog(Activity activity, ArrayList<HashMap<String, Object>> list, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback, String title) {
        UniversalPickerDialog.show(activity, list, position, callback, title);
    }

    public static void showDialog(Activity activity, ArrayList<HashMap<String, Object>> list, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback, String title, boolean markSelected) {
        UniversalPickerDialog.show(activity, list, position, callback, title, markSelected);
    }
}
