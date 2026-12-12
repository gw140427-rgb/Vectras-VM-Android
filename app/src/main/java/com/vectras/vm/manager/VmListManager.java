package com.vectras.vm.manager;

import android.content.Context;
import android.util.Log;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.vectras.qemu.Config;
import com.vectras.vm.AppConfig;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.UniversalPickerDialog;

import java.io.File;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class VmListManager {
    private static final String TAG = "VmListManager";

    public static ArrayList<HashMap<String, Object>> getAllVmForPickRunningNoVncSocketOnly(Context context) {
        ArrayList<HashMap<String, Object>> listVm = getAllVmForPickRunningOnly(context);
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();

        for (int i = 0; i < listVm.size(); i++) {
            String vmId = valueOf(listVm.get(i));
            if (vmId != null && !FileUtils.isFileExists(Config.getLocalVNCSocketPath(vmId))) {
                list.add(listVm.get(i));
            }
        }

        return list;
    }

    public static ArrayList<HashMap<String, Object>> getAllVmForPickRunningVncSocketOnly(Context context) {
        ArrayList<HashMap<String, Object>> listVm = getAllVmForPickRunningOnly(context);
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();

        for (int i = 0; i < listVm.size(); i++) {
            String vmId = valueOf(listVm.get(i));
            if (vmId != null && FileUtils.isFileExists(Config.getLocalVNCSocketPath(vmId))) {
                list.add(listVm.get(i));
            }
        }

        return list;
    }

    public static ArrayList<HashMap<String, Object>> getAllVmForPickRunningOnly(Context context) {
        ArrayList<HashMap<String, Object>> listVm = getAllVmForPick(context);
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();

        for (int i = 0; i < listVm.size(); i++) {
            String vmId = valueOf(listVm.get(i));
            if (vmId != null && FileUtils.isFileExists(Config.getLocalQMPSocketPath(vmId))) {
                list.add(listVm.get(i));
            }
        }

        return list;
    }

    private static String valueOf(HashMap<String, Object> item) {
        if (item == null) return null;
        Object value = item.get("value");
        return value == null ? null : value.toString();
    }

    public static ArrayList<HashMap<String, Object>> getAllVmForPick(Context context) {
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();

        List<DataMainRoms> data = getAllVm(context);

        for (int i = 0; i < data.size(); i++) {
            DataMainRoms vm = data.get(i);
            if (vm == null || vm.vmID == null || vm.vmID.isEmpty()) continue;
            UniversalPickerDialog.putToList(list,
                    vm.itemName == null ? vm.vmID : vm.itemName, vm.vmID);
        }

        return list;
    }

    /**
     * Audit 27: a missing, empty or corrupted roms-data.json used to crash the caller
     * (Gson returns null for empty input, and FileUtils.readFromFile returns "error" for
     * a missing file, which is not valid JSON). Every unreadable state is an empty list.
     */
    public static List<DataMainRoms> getAllVm(Context context) {
        ArrayList<DataMainRoms> result = new ArrayList<>();
        if (context == null) return result;

        try {
            File listFile = new File(AppConfig.romsdatajson);
            if (!listFile.isFile() || listFile.length() == 0) return result;

            String json = FileUtils.readFromFile(context, listFile);
            if (json == null || json.trim().isEmpty() || "error".equals(json.trim()))
                return result;

            Gson gson = new Gson();
            Type listType = new TypeToken<List<DataMainRoms>>() {}.getType();
            List<DataMainRoms> data = gson.fromJson(json, listType);
            if (data == null) return result;

            for (DataMainRoms vm : data) {
                if (vm != null) result.add(vm);
            }
            return result;
        } catch (Exception e) {
            Log.e(TAG, "getAllVm: unreadable VM list, returning an empty list", e);
            return result;
        }
    }
}
