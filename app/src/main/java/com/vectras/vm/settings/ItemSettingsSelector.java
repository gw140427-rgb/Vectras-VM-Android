package com.vectras.vm.settings;

import android.app.Activity;
import android.content.Context;

import com.vectras.vm.R;
import com.vectras.vm.utils.DeviceUtils;
import com.vectras.vm.utils.UniversalPickerDialog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Objects;

public class ItemSettingsSelector {
    public static void vncRefreshRate(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        ArrayList<HashMap<String, Object>> list = vncRefreshRate(activity);
        // The device-filtered list can be shorter than the full list the
        // position came from (e.g. a 120Hz setting opened on a 60Hz device),
        // and callers may pass a Hz value instead of a position.
        int clampedPosition = position >= 20
                ? getVncRefreshRatePosition(activity, position)
                : Math.max(0, Math.min(list.size() - 1, position));
        showDialog(activity, list, clampedPosition, callback, activity.getString(R.string.refresh_rate));
    }

    public static HashMap<String, Object> getVncRefreshRate(int position) {
        ArrayList<HashMap<String, Object>> list = vncRefreshRate();
        return list.get(clampVncRefreshRatePosition(list, position));
    }

    public static String getVncRefreshRateValue(int position) {
        ArrayList<HashMap<String, Object>> list = vncRefreshRate();
        return Objects.requireNonNull(list.get(clampVncRefreshRatePosition(list, position)).get("value")).toString();
    }

    // Accepts either a list position or a Hz value (>= 20) and always returns
    // a position that exists in the given list.
    private static int clampVncRefreshRatePosition(ArrayList<HashMap<String, Object>> list, int positionOrHz) {
        if (positionOrHz >= 20) {
            int clamped = 0;
            for (int i = 0; i < list.size(); i++) {
                int rate = Integer.parseInt(Objects.requireNonNull(list.get(i).get("value")).toString());
                if (positionOrHz >= rate) {
                    clamped = i;
                }
            }
            return clamped;
        }
        return Math.max(0, Math.min(list.size() - 1, positionOrHz));
    }

    // Position of a stored Hz value in this device's picker list, clamped to
    // the fastest rate the device actually supports.
    public static int getVncRefreshRatePosition(Activity activity, int hz) {
        return clampVncRefreshRatePosition(vncRefreshRate(activity), hz);
    }

    // Stored Hz clamped to what this device supports, for display.
    public static int clampVncRefreshRateHz(Activity activity, int hz) {
        ArrayList<HashMap<String, Object>> list = vncRefreshRate(activity);
        int position = clampVncRefreshRatePosition(list, hz);
        return Integer.parseInt(Objects.requireNonNull(list.get(position).get("value")).toString());
    }

    public static void language(Activity activity, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback) {
        showDialog(activity, language(activity), position, callback, activity.getString(R.string.language));
    }

    public static void showDialog(Activity activity, ArrayList<HashMap<String, Object>> list, int position, UniversalPickerDialog.UniversalPickerDialogCallback callback, String title) {
        UniversalPickerDialog.show(activity, list, position, callback, title);
    }

    public static ArrayList<HashMap<String, Object>> vncRefreshRate(Activity activity) {
        int max = DeviceUtils.getMaxRefreshRate(activity);
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();
        UniversalPickerDialog.putToList(list, "20", "20");
        UniversalPickerDialog.putToList(list, "25", "25");
        UniversalPickerDialog.putToList(list, "30", "30");
        UniversalPickerDialog.putToList(list, "45", "45");
        UniversalPickerDialog.putToList(list, "60", "60");
        if (max >= 75) UniversalPickerDialog.putToList(list, "75", "75");
        if (max >= 90) UniversalPickerDialog.putToList(list, "90", "90");
        if (max >= 120) UniversalPickerDialog.putToList(list, "120", "120");
        return list;
    }

    public static ArrayList<HashMap<String, Object>> vncRefreshRate() {
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();
        UniversalPickerDialog.putToList(list, "20", "20");
        UniversalPickerDialog.putToList(list, "25", "25");
        UniversalPickerDialog.putToList(list, "30", "30");
        UniversalPickerDialog.putToList(list, "45", "45");
        UniversalPickerDialog.putToList(list, "60", "60");
        UniversalPickerDialog.putToList(list, "75", "75");
        UniversalPickerDialog.putToList(list, "90", "90");
        UniversalPickerDialog.putToList(list, "120", "120");
        return list;
    }

    public static ArrayList<HashMap<String, Object>> language(Context context) {
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();
        UniversalPickerDialog.putToList(list, context.getString(R.string.system), "");
        UniversalPickerDialog.putToList(list, "English", "en");
        UniversalPickerDialog.putToList(list, "中文", "zh");
        UniversalPickerDialog.putToList(list, "русский", "ru");
        UniversalPickerDialog.putToList(list, "Tiếng Việt", "vi");
        UniversalPickerDialog.putToList(list, "한국어", "ko");
        UniversalPickerDialog.putToList(list, "العربية", "ar");
UniversalPickerDialog.putToList(list, "Português (Brasil)", "pt-BR");
        UniversalPickerDialog.putToList(list, "Português (Portugal)", "pt-PT");
        return list;
    }

    public static int getLanguagePosition(Context context, String languageCode) {
        ArrayList<HashMap<String, Object>> list = language(context);
        for (int i = 0; i < list.size(); i++) {
            if (Objects.requireNonNull(list.get(i).get("value")).toString().equals(languageCode)) {
                return i;
            }
        }
        return 0;
    }
}
