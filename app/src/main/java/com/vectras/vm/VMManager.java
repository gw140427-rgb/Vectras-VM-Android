package com.vectras.vm;

import static com.vectras.vm.utils.FileUtils.isFileExists;

import static java.lang.Thread.sleep;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import com.vectras.qemu.Config;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.qemu.utils.QmpClient;
import com.vectras.vm.main.MainActivity;
import com.vectras.vm.main.core.MainStartVM;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.manager.QmpSender;
import com.vectras.vm.manager.TpmManager;
import com.vectras.vm.manager.VmFileManager;
import com.vectras.vm.manager.VmActions;
import com.vectras.vm.settings.X11DisplaySettingsActivity;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.JSONUtils;
import com.vectras.vm.utils.ProgressDialog;
import com.vectras.vm.utils.TextUtils;
import com.vectras.vterm.Terminal2;

import org.jetbrains.annotations.Contract;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.PropertyPermission;
import java.util.Random;

public class VMManager {

    public static final String TAG = "VMManager";
    public static String pendingDeviceID = "";
    public static String generatedVMId = "";
    public static int restoredVMs = 0;
    public static boolean isKeptSomeFiles = false;
    public static boolean isQemuStopedWithError = false;
    public static boolean isTryAgain = false;
    public static String latestUnsafeCommandReason = "";
    public static String lastQemuCommand = "";

    public static DataMainRoms getVMConfig(int position) {
        // Returns null when there is no readable configuration at that position, so callers can
        // stop instead of editing an unrelated (or stale) VM.
        try {
            JsonArray arr = JsonParser.parseString(FileUtils.readAFile(AppConfig.romsdatajson)).getAsJsonArray();
            if (arr.isEmpty()) return null;
            if (position < 0 || position >= arr.size()) {
                Log.e(TAG, "getVMConfig: position " + position + " is out of range (" + arr.size() + " VMs).");
                return null;
            }
            return new Gson().fromJson(arr.get(position), DataMainRoms.class);
        } catch (Exception e) {
            Log.e(TAG, "getVMConfig: ", e);
            return null;
        }
    }

    public static DataMainRoms getVMConfigById(String vmId) {
        if (vmId == null || vmId.isEmpty()) return null;

        try {
            String content = FileUtils.readAFile(AppConfig.romsdatajson);
            if (!JSONUtils.isValidFromString(content)) return null;

            ArrayList<DataMainRoms> vmList = new Gson().fromJson(content,
                    new TypeToken<ArrayList<DataMainRoms>>() {}.getType());
            if (vmList == null) return null;

            for (DataMainRoms vm : vmList) {
                if (vm != null && vmId.equals(vm.vmID)) return vm;
            }
        } catch (Exception e) {
            Log.e(TAG, "getVMConfigById: " + e.getMessage());
        }

        return null;
    }

    public static boolean isVMExist(String vmId) {
        String vmJsonListContent = FileUtils.readAFile(AppConfig.romsdatajson);

        if (!JSONUtils.isValidFromString(vmJsonListContent) || vmId.isEmpty()) return false;

        ArrayList<HashMap<String, Object>> vmList;

        try {
            vmList = new Gson().fromJson(vmJsonListContent, new TypeToken<ArrayList<HashMap<String, Object>>>() {
            }.getType());
        } catch (JsonSyntaxException e) {
            return JSONUtils.isValidFromFile(VmFileManager.getConfigFile(vmId));
        }

        if (vmList == null) return false;

        for (int _repeat = 0; _repeat < vmList.size(); _repeat++) {
            if (vmList.get(_repeat).containsKey("vmID")
                    && Objects.requireNonNull(vmList.get(_repeat).get("vmID")).toString().equals(vmId)) {
                Log.i(TAG, "isVMExist: " + vmId + " - YES.");
                return true;
            }
        }

        Log.i(TAG, "isVMExist: " + vmId + " - NO.");
        return false;
    }


    private static boolean listContainsVmId(ArrayList<HashMap<String, Object>> vmList, String vmId) {
        if (vmList == null || vmId == null || vmId.isEmpty()) return false;
        for (HashMap<String, Object> item : vmList) {
            if (item != null && item.get("vmID") != null
                    && vmId.equals(item.get("vmID").toString())) return true;
        }
        return false;
    }

    private static boolean listContainsVmIdData(ArrayList<DataMainRoms> vmList, String vmId) {
        if (vmList == null || vmId == null || vmId.isEmpty()) return false;
        for (DataMainRoms item : vmList) {
            if (item != null && vmId.equals(item.vmID)) return true;
        }
        return false;
    }

    /** Current index of a VM in the stored list, or -1. Identity is the vmID, never a
     *  remembered position: the list can change while a dialog or editor is open. */
    public static int indexOfVmId(String vmId) {
        if (vmId == null || vmId.isEmpty()) return -1;
        try {
            JsonArray arr = JsonParser.parseString(FileUtils.readAFile(AppConfig.romsdatajson)).getAsJsonArray();
            for (int i = 0; i < arr.size(); i++) {
                if (arr.get(i).isJsonObject()) {
                    JsonObject obj = arr.get(i).getAsJsonObject();
                    if (obj.has("vmID") && !obj.get("vmID").isJsonNull()
                            && vmId.equals(obj.get("vmID").getAsString())) return i;
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "indexOfVmId: unreadable VM list", e);
        }
        return -1;
    }

    public static synchronized boolean addToVMList(String vmConfigJson, String vmID) {
        String vmListJson = FileUtils.readAFile(AppConfig.romsdatajson);
        if (!JSONUtils.isValidFromString(vmListJson) || !JSONUtils.isValidFromString(vmConfigJson))
            return false;

        ArrayList<HashMap<String, Object>> vmList = new Gson().fromJson(vmListJson, new TypeToken<ArrayList<HashMap<String, Object>>>() {
        }.getType());

        if (vmList == null) return false;

        HashMap<String, Object> vmConfigMap = new Gson().fromJson(vmConfigJson, new TypeToken<HashMap<String, Object>>() {
        }.getType());

        if (!vmID.isEmpty()) {
            generatedVMId = vmID;
            vmConfigMap.put("vmID", generatedVMId);
        }

        String newVmId = vmConfigMap.get("vmID") == null ? "" : vmConfigMap.get("vmID").toString();
        if (newVmId.isEmpty() || listContainsVmId(vmList, newVmId)) {
            // Two list entries with one vmID share one folder, QMP socket and temp dir:
            // deleting or starting one corrupts the other. Refuse the duplicate add.
            Log.e(TAG, "addToVMList: duplicate or empty vmID refused: " + newVmId);
            return false;
        }

        vmList.add(0, vmConfigMap);
        return writeToVMList(new Gson().toJson(vmList)) &&
                writeToVMConfig(newVmId, new Gson().toJson(vmConfigMap));
    }

    public static synchronized boolean addToVMList(DataMainRoms vmConfig, String vmID) {
        String vmListJson = FileUtils.readAFile(AppConfig.romsdatajson);
        if (!JSONUtils.isValidFromString(vmListJson)) return false;

        ArrayList<DataMainRoms> vmList = new Gson().fromJson(vmListJson,
                new TypeToken<ArrayList<DataMainRoms>>() {}.getType());

        if (vmList == null) return false;

        if (!vmID.isEmpty()) {
            generatedVMId = vmID;
            vmConfig.vmID = generatedVMId;
        }

        if (vmConfig.vmID == null || vmConfig.vmID.isEmpty()
                || listContainsVmIdData(vmList, vmConfig.vmID)) {
            Log.e(TAG, "addToVMList: duplicate or empty vmID refused: " + vmConfig.vmID);
            return false;
        }

        vmList.add(0, vmConfig);
        return writeToVMList(new Gson().toJson(vmList)) &&
                writeToVMConfig(vmConfig.vmID, new Gson().toJson(vmConfig));
    }

    public static synchronized boolean addToVMList(HashMap<String, Object> vmConfigMap, String vmID) {
        String vmListJson = FileUtils.readAFile(AppConfig.romsdatajson);
        if (!JSONUtils.isValidFromString(vmListJson)) return false;

        ArrayList<HashMap<String, Object>> vmList = new Gson().fromJson(vmListJson, new TypeToken<ArrayList<HashMap<String, Object>>>() {
        }.getType());

        if (vmList == null) return false;

        if (!vmID.isEmpty()) {
            generatedVMId = vmID;
            vmConfigMap.put("vmID", generatedVMId);
        }

        String newVmId = vmConfigMap.get("vmID") == null ? "" : vmConfigMap.get("vmID").toString();
        if (newVmId.isEmpty() || listContainsVmId(vmList, newVmId)) {
            // Two list entries with one vmID share one folder, QMP socket and temp dir:
            // deleting or starting one corrupts the other. Refuse the duplicate add.
            Log.e(TAG, "addToVMList: duplicate or empty vmID refused: " + newVmId);
            return false;
        }

        vmList.add(0, vmConfigMap);
        return writeToVMList(new Gson().toJson(vmList)) &&
                writeToVMConfig(newVmId, new Gson().toJson(vmConfigMap));
    }

    public static synchronized boolean replaceToVMList(int postion, String vmId, String vmConfigJson) {
        String vmListJson = FileUtils.readAFile(AppConfig.romsdatajson);
        if (!JSONUtils.isValidFromString(vmListJson) || !JSONUtils.isValidFromString(vmConfigJson))
            return false;

        int finalPosition = postion;
        ArrayList<HashMap<String, Object>> vmList = new Gson().fromJson(vmListJson, new TypeToken<ArrayList<HashMap<String, Object>>>() {
        }.getType());

        if (vmList == null) return false;

        HashMap<String, Object> vmConfigMap = new Gson().fromJson(vmConfigJson, new TypeToken<HashMap<String, Object>>() {
        }.getType());

        String targetVmId = !vmId.isEmpty() ? vmId
                : (vmConfigMap.get("vmID") == null ? "" : vmConfigMap.get("vmID").toString());
        boolean positionMatches = postion >= 0 && postion < vmList.size()
                && (targetVmId.isEmpty()
                || targetVmId.equals(String.valueOf(vmList.get(postion).get("vmID"))));
        if (!positionMatches) {
            finalPosition = -1;
            for (int _repeat = 0; _repeat < vmList.size(); _repeat++) {
                if (vmList.get(_repeat) != null
                        && targetVmId.equals(String.valueOf(vmList.get(_repeat).get("vmID")))) {
                    finalPosition = _repeat;
                    break;
                }
            }
        }

        if (finalPosition >= 0 && finalPosition < vmList.size()) {
            vmList.set(finalPosition, vmConfigMap);
        } else {
            return false;
        }

        return writeToVMList(new Gson().toJson(vmList)) &&
                writeToVMConfig(Objects.requireNonNull(vmConfigMap.get("vmID")).toString(), new Gson().toJson(vmConfigMap));
    }

    public static synchronized boolean replaceToVMList(int position, String vmId, DataMainRoms vmConfig) {
        String vmListJson = FileUtils.readAFile(AppConfig.romsdatajson);
        if (!JSONUtils.isValidFromString(vmListJson)) return false;

        Gson gson = new Gson();
        int finalPosition = position;

        ArrayList<DataMainRoms> vmList = gson.fromJson(vmListJson,
                new TypeToken<ArrayList<DataMainRoms>>() {}.getType());

        if (vmList == null) return false;

        String targetVmId = !vmId.isEmpty() ? vmId
                : (vmConfig.vmID == null ? "" : vmConfig.vmID);
        boolean positionMatches = position >= 0 && position < vmList.size()
                && vmList.get(position) != null
                && (targetVmId.isEmpty() || targetVmId.equals(vmList.get(position).vmID));
        if (!positionMatches) {
            finalPosition = -1;
            for (int i = 0; i < vmList.size(); i++) {
                DataMainRoms item = vmList.get(i);
                if (item != null && targetVmId.equals(item.vmID)) {
                    finalPosition = i;
                    break;
                }
            }
        }

        if (finalPosition >= 0 && finalPosition < vmList.size()) {
            vmList.set(finalPosition, vmConfig);
        } else {
            return false;
        }

        return writeToVMList(gson.toJson(vmList)) &&
                writeToVMConfig(vmConfig.vmID, gson.toJson(vmConfig));
    }

    public static synchronized boolean replaceToVMList(int postion, String vmId, HashMap<String, Object> vmConfigMap) {
        String vmListJson = FileUtils.readAFile(AppConfig.romsdatajson);
        if (!JSONUtils.isValidFromString(vmListJson)) return false;

        int finalPosition = postion;
        ArrayList<HashMap<String, Object>> vmList = new Gson().fromJson(vmListJson, new TypeToken<ArrayList<HashMap<String, Object>>>() {
        }.getType());

        if (vmList == null) return false;

        String targetVmId = !vmId.isEmpty() ? vmId
                : (vmConfigMap.get("vmID") == null ? "" : vmConfigMap.get("vmID").toString());
        boolean positionMatches = postion >= 0 && postion < vmList.size()
                && (targetVmId.isEmpty()
                || targetVmId.equals(String.valueOf(vmList.get(postion).get("vmID"))));
        if (!positionMatches) {
            finalPosition = -1;
            for (int _repeat = 0; _repeat < vmList.size(); _repeat++) {
                if (vmList.get(_repeat) != null
                        && targetVmId.equals(String.valueOf(vmList.get(_repeat).get("vmID")))) {
                    finalPosition = _repeat;
                    break;
                }
            }
        }

        if (finalPosition >= 0 && finalPosition < vmList.size()) {
            vmList.set(finalPosition, vmConfigMap);
        } else {
            return false;
        }

        return writeToVMList(new Gson().toJson(vmList)) &&
                writeToVMConfig(Objects.requireNonNull(vmConfigMap.get("vmID")).toString(), new Gson().toJson(vmConfigMap));
    }

    public static boolean writeToVMList(String content) {
        return FileUtils.writeToFile(AppConfig.maindirpath, "roms-data.json", content);
    }

    public static boolean writeToVMConfig(String vmID, String content) {
        return FileUtils.writeToFile(AppConfig.maindirpath + "/roms/" + vmID, "rom-data.json", content.replace("\\u003d", "=")) &&
                FileUtils.writeToFile(AppConfig.maindirpath + "/roms/" + vmID, "vmID.txt", vmID);
        // TODO: vmID.txt can be removed, it is being retained for backward compatibility.
    }

    public static boolean addVM(HashMap<String, Object> vmConfigMap, int position) {
        return position == -1 ? addToVMList(vmConfigMap, Objects.requireNonNull(vmConfigMap.get("vmID")).toString()) : replaceToVMList(position, "", vmConfigMap);
    }

    public static boolean addVM(DataMainRoms vmConfig, int position) {
        return position == -1 ? addToVMList(vmConfig, vmConfig.vmID) : replaceToVMList(position, "", vmConfig);
    }

    public static boolean isVMHidden(String vmPath) {
        return new File(vmPath).getName().startsWith("_");
    }

    public static boolean hideVM(String vmId) {
        if (vmId == null || vmId.isEmpty() || vmId.startsWith("_")
                || vmId.contains("/") || vmId.contains("\\")
                || ".".equals(vmId) || "..".equals(vmId)) return false;
        // quickGetPath, not getPath: getPath creates the folder, so hiding a missing VM
        // used to "succeed" by renaming a brand new empty folder.
        File source = new File(VmFileManager.quickGetPath(vmId));
        File target = new File(VmFileManager.quickGetPathHide(vmId));
        if (!source.isDirectory() || target.exists()) return false;
        return FileUtils.rename(source.getAbsolutePath(), "_" + vmId);
    }

    public static boolean unHideVM(String vmPath) {
        if (vmPath == null || vmPath.isEmpty()) return false;
        File source = new File(vmPath);
        String hiddenName = source.getName();
        if (!source.isDirectory() || !hiddenName.startsWith("_")) return false;
        // Strip exactly the one leading underscore that hideVM added; removing every
        // underscore renamed the VM to a different id than its config carries.
        String restoredName = hiddenName.substring(1);
        if (restoredName.isEmpty() || ".".equals(restoredName) || "..".equals(restoredName))
            return false;
        File parent = source.getParentFile();
        if (parent == null) return false;
        if (new File(parent, restoredName).exists()) return false;
        return FileUtils.rename(vmPath, restoredName);
    }


    public static boolean createNewVM(String name, String thumbnail, String drive, String arch, String cdrom, String params, String vmID, int port) {
        HashMap<String, Object> vmConfigMap = new HashMap<>();
        vmConfigMap.put("imgName", name);
        vmConfigMap.put("imgIcon", thumbnail);
        vmConfigMap.put("imgPath", drive);
        vmConfigMap.put("imgCdrom", cdrom);
        vmConfigMap.put("imgExtra", params);
        vmConfigMap.put("imgArch", arch);
        vmConfigMap.put("vmID", vmID);
        vmConfigMap.put("qmpPort", port);

        return addToVMList(vmConfigMap, vmID);
    }

    public static boolean editVM(String name, String thumbnail, String drive, String arch, String cdrom, String params, int position) {
        ArrayList<HashMap<String, Object>> vmList;

        vmList = new Gson().fromJson(FileUtils.readAFile(AppConfig.romsdatajson), new TypeToken<ArrayList<HashMap<String, Object>>>() {
        }.getType());

        HashMap<String, Object> vmConfigMap = new HashMap<>();
        vmConfigMap.put("imgName", name);
        vmConfigMap.put("imgIcon", thumbnail);
        vmConfigMap.put("imgPath", drive);
        vmConfigMap.put("imgCdrom", cdrom);
        vmConfigMap.put("imgExtra", params);
        vmConfigMap.put("imgArch", arch);
        if (!vmList.isEmpty() && vmList.get(position).containsKey("qmpPort")) {
            vmConfigMap.put("qmpPort", vmList.get(position).get("qmpPort"));
        } else {
            vmConfigMap.put("qmpPort", startRandomPort());
        }

        if (!vmList.isEmpty() && vmList.get(position).containsKey("vmID")) {
            vmConfigMap.put("vmID", Objects.requireNonNull(vmList.get(position).get("vmID")).toString());
        } else {
            vmConfigMap.put("vmID", idGenerator());
        }

        return replaceToVMList(position, "", vmConfigMap);
    }

    public static void deleteVMDialog(String _vmName, int _position, Activity _activity) {
        // Identity is captured now and re-resolved on confirm: if the list changes
        // while this dialog is open, the remembered position may hold another VM.
        DataMainRoms target = getVMConfig(_position);
        final String targetVmId = target == null ? "" : target.vmID;
        DialogUtils.threeDialog(_activity, _activity.getString(R.string.remove) + " " + _vmName, _activity.getString(R.string.remove_vm_content), _activity.getString(R.string.remove_and_do_not_keep_files), _activity.getString(R.string.remove_but_keep_files), _activity.getString(R.string.cancel), true, R.drawable.delete_24px, true,
                () -> {
                    ProgressDialog progressDialog = new ProgressDialog(_activity);
                    progressDialog.setText(_activity.getString(R.string.just_a_moment));
                    progressDialog.show();

                    new Thread(() -> {
                        isKeptSomeFiles = false;
                        boolean result = deleteVmById(_activity, targetVmId, false);
                        _activity.runOnUiThread(() -> new Handler(Looper.getMainLooper()).postDelayed(() -> {
                            progressDialog.reset();
                            MainActivity.refeshVMListNow();
                            if (!result) {
                                DialogUtils.oopsDialog(_activity, _activity.getString(R.string.an_error_occurred_while_deleting_the_vm));
                            } else if (isKeptSomeFiles) {
                                DialogUtils.oneDialog(_activity, _activity.getString(R.string.done), _activity.getString(R.string.the_vm_files_were_retained_because_they_are_still_being_used_elsewhere), R.drawable.check_24px);
                            }
                        }, 500));
                    }).start();
                },
                () -> {
                    ProgressDialog progressDialog = new ProgressDialog(_activity);
                    progressDialog.setText(_activity.getString(R.string.just_a_moment));
                    progressDialog.show();

                    new Thread(() -> {
                        boolean result = deleteVmById(_activity, targetVmId, true);
                        _activity.runOnUiThread(() -> new Handler(Looper.getMainLooper()).postDelayed(() -> {
                            progressDialog.reset();
                            MainActivity.refeshVMListNow();
                            if (!result)
                                DialogUtils.oopsDialog(_activity, _activity.getString(R.string.an_error_occurred_while_deleting_the_vm));
                        }, 500));
                    }).start();
                },
                null,
                null);
    }

    public static synchronized boolean deleteVm(Context context, int position, boolean isKeepFiles) {
        if (context == null || !JSONUtils.isValidVmList()) return false;
        isKeptSomeFiles = false;

        String vmList;
        String vmId;
        try {
            vmList = FileUtils.readFromFile(context, new File(AppConfig.maindirpath + "roms-data.json"));
            JsonArray arr = JsonParser.parseString(vmList).getAsJsonArray();
            if (position < 0 || position > arr.size() - 1) return false;
            JsonObject obj = arr.get(position).getAsJsonObject();
            vmId = (obj != null && obj.has("vmID") && !obj.get("vmID").isJsonNull())
                    ? obj.get("vmID").getAsString() : null;
            arr.remove(position);
            vmList = new Gson().toJson(arr);
        } catch (Exception e) {
            Log.e(TAG, "deleteVm: unreadable VM list", e);
            return false;
        }

        if (vmId == null || vmId.isEmpty()) return false;

        // Audit 15: only the VM being deleted is shut down, and only when it is actually
        // running. QmpSender/QmpClient address the socket through the global
        // Config.vmID, so it is pointed at the target for the shutdown and always
        // restored in finally. Deletion waits for the process to really exit; on
        // timeout nothing is deleted and the list entry stays.
        try {
            if (isVMRunning(context, vmId)) {
                QmpSender.shutdown(vmId);

                long deadline = System.currentTimeMillis() + 15_000;
                while (isVMRunning(context, vmId)) {
                    if (System.currentTimeMillis() >= deadline) {
                        Log.e(TAG, "deleteVm: " + vmId + " did not stop in time, "
                                + "aborting the deletion");
                        return false;
                    }
                    try {
                        Thread.sleep(250);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        Log.e(TAG, "deleteVm: interrupted while waiting for " + vmId);
                        return false;
                    }
                }
            }

            boolean isCompleted;
            if (isKeepFiles) {
                isCompleted = hideVM(vmId);
                if (isCompleted && isVmFilesInUse(vmId, vmList)) {
                    vmList = VmFileManager.replaceToHide(vmId, vmList);
                }
            } else {
                if (isVmFilesInUse(vmId, vmList)) {
                    isKeptSomeFiles = true;
                    isCompleted = hideVM(vmId);
                    if (isCompleted)
                        vmList = VmFileManager.replaceToHide(vmId, vmList);
                } else {
                    isCompleted = VmFileManager.delete(context, vmId);
                }
            }

            if (!isCompleted) return false;
            return FileUtils.writeToFile(AppConfig.maindirpath, "roms-data.json", vmList);
        } catch (Exception e) {
            Log.e(TAG, "deleteVm: ", e);
            return false;
        }
    }

    public static synchronized boolean deleteVmById(Context context, String vmId, boolean isKeepFiles) {
        int position = indexOfVmId(vmId);
        if (position < 0) {
            Log.e(TAG, "deleteVmById: VM no longer in list: " + vmId);
            return false;
        }
        return deleteVm(context, position, isKeepFiles);
    }

    public static synchronized boolean deleteVmInList(Context context, int position) {
        if (context == null || !JSONUtils.isValidVmList()) return false;
        try {
            String vmList = FileUtils.readFromFile(context, new File(AppConfig.maindirpath + "roms-data.json"));
            JsonArray arr = JsonParser.parseString(vmList).getAsJsonArray();
            if (position < 0 || position > arr.size() - 1) return false;
            // This path exists for broken (null / id-less) entries only. If a valid VM
            // has moved into this position since the tap, deleting it would be wrong.
            if (arr.get(position).isJsonObject()) {
                JsonObject obj = arr.get(position).getAsJsonObject();
                if (obj.has("vmID") && !obj.get("vmID").isJsonNull()
                        && !obj.get("vmID").getAsString().isEmpty()) {
                    Log.e(TAG, "deleteVmInList: position " + position
                            + " now holds a valid VM, refusing");
                    return false;
                }
            }
            arr.remove(position);

            // Audit 49: save the list with the entry removed, not the original text,
            // otherwise the VM reappears on the next start.
            return FileUtils.writeToFile(AppConfig.maindirpath, "roms-data.json",
                    new Gson().toJson(arr));
        } catch (Exception e) {
            Log.e(TAG, "deleteVmInList: unreadable VM list", e);
            return false;
        }
    }

    public static synchronized int restoreAll() {
        if (!JSONUtils.isValidVmList()) return 0;
        JsonArray arr = JsonParser.parseString(FileUtils.readAFile(AppConfig.romsdatajson)).getAsJsonArray();
        File[] vmFolders = new File(AppConfig.vmFolder).listFiles();
        if (vmFolders == null) return 0;
        List<String> restoredVms = new ArrayList<>();
        for (File f : vmFolders) {
            if (isVMHidden(f.getAbsolutePath()) && isFileExists(f.getAbsolutePath() + "/rom-data.json")) {
                String vmConfig = FileUtils.readAFile(f.getAbsolutePath() + "/rom-data.json");
                if (JSONUtils.isValidFromString(vmConfig)) {
                    // Only list the VM again when its folder really came back under the
                    // original name (one leading underscore stripped, nothing more).
                    String restoredId = f.getName().substring(1);
                    boolean alreadyListed = false;
                    for (int i = 0; i < arr.size(); i++) {
                        if (arr.get(i).isJsonObject()) {
                            JsonObject obj = arr.get(i).getAsJsonObject();
                            if (obj.has("vmID") && !obj.get("vmID").isJsonNull()
                                    && restoredId.equals(obj.get("vmID").getAsString())) {
                                alreadyListed = true;
                                break;
                            }
                        }
                    }
                    if (alreadyListed) continue;
                    if (!unHideVM(f.getAbsolutePath())) continue;
                    arr.add(JsonParser.parseString(vmConfig));
                    restoredVms.add(f.getName().substring(1));
                }
            }
        }

        String finalvmList = new Gson().toJson(arr);

        for (int i = 0; i < restoredVms.size(); i++) {
            if (finalvmList.contains(VmFileManager.getPathHide(restoredVms.get(i)))) {
                finalvmList = VmFileManager.replaceToShow(restoredVms.get(i), finalvmList);
            }
        }

        FileUtils.writeToFile(AppConfig.maindirpath, "roms-data.json", finalvmList);
        return restoredVms.size();
    }

    public static int cleanUp() {
        int cleared = 0;
        String vmList = FileUtils.readAFile(AppConfig.romsdatajson);
        File[] vmFolders = new File(AppConfig.vmFolder).listFiles();
        if (vmFolders == null) return 0;
        for (File f : vmFolders) {
            if (!isVmFilesInUse(f.getName(), vmList)) {
                if (isVMHidden(f.getAbsolutePath())) {
                    FileUtils.delete(new File(f.getAbsolutePath()));
                    cleared++;
                } else if (!isFileExists(f.getAbsolutePath() + "/rom-data.json")) {
                    FileUtils.moveToFolder(f.getAbsolutePath(), AppConfig.recyclebin);
                    cleared++;
                }
            }
        }
        return cleared;
    }

    public static boolean isVmFilesInUse(String vmId) {
        return isVmFilesInUse(vmId, FileUtils.readAFile(AppConfig.romsdatajson));
    }

    public static boolean isVmFilesInUse(String vmId, String vmList) {
        File[] files = new File(VmFileManager.quickGetPath(vmId)).listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (vmList.contains(f.getAbsolutePath())) {
                return true;
            }
        }
        return false;
    }

    public static int moveAllBrokenVMRecycleBin() {
        if (!isFileExists(AppConfig.vmFolder)) return 0;
        int moved = 0;
        FileUtils.createDirectory(AppConfig.recyclebin);
        String vmList = FileUtils.readAFile(AppConfig.romsdatajson);
        if (!vmList.isEmpty()) {
            File[] vmFolders = new File(AppConfig.vmFolder).listFiles();
            if (vmFolders == null) return 0;
            for (File f : vmFolders) {
                if (!vmList.contains(f.getName())) {
                    FileUtils.moveToFolder(f.getAbsolutePath(), AppConfig.recyclebin);
                    moved++;
                }
            }
        }
        return moved;
    }

    public static String idGenerator() {
        // Keep generating until the id is unused both as a folder and in the list;
        // two retries could still hand back a colliding id.
        for (int attempt = 0; attempt < 100; attempt++) {
            String _result = startRamdomVMID();
            if (!isFileExists(AppConfig.maindirpath + "/roms/" + _result)
                    && !isFileExists(AppConfig.maindirpath + "/roms/_" + _result)
                    && indexOfVmId(_result) < 0) {
                return _result;
            }
        }
        return startRamdomVMID() + System.nanoTime();
    }

    @NonNull
    public static String startRamdomVMID() {
        Random random = new java.security.SecureRandom();
        StringBuilder result = new StringBuilder();

        for (int i = 0; i < 10; i++) {
            result.append(random.nextInt(2) > 0 ? TextUtils.randomALetter() : String.valueOf(random.nextInt(10)));
        }

        long millis = System.currentTimeMillis();
        long days = millis / 1000 / 60 / 60 / 24;

        return result.toString() + days;
    }

    // TODO: This can be removed because QMP currently uses sockets instead of open ports.
    @Deprecated
    public static int startRandomPort() {
        int _result;
        Random _random = new Random();
        int _min = 10000;
        int _max = 65535;
        _result = _random.nextInt(_max - _min + 1) + _min;

        if (isFileExists(AppConfig.romsdatajson) || FileUtils.canRead(AppConfig.romsdatajson)) {
            if (FileUtils.readAFile(AppConfig.romsdatajson).contains("\"qmpPort\":" + _result)) {
                _result = _random.nextInt(_max - _min + 1) + _min;
            }
            if (FileUtils.readAFile(AppConfig.romsdatajson).contains("\"qmpPort\":" + _result)) {
                _result = _random.nextInt(_max - _min + 1) + _min;
            }
        } else {
            _result = 8080;
        }

        return _result;
    }

    public static void startFixRomsDataJson() {
        int _startRepeat = 0;
        String tempRomData;
        JsonArray arr = new JsonArray();
        restoredVMs = 0;
        ArrayList<String> _filelist = new ArrayList<>();
        FileUtils.getAListOfAllFilesAndFoldersInADirectory(AppConfig.vmFolder, _filelist);
        if (!_filelist.isEmpty()) {
            for (int _repeat = 0; _repeat < _filelist.size(); _repeat++) {
                if (_startRepeat < _filelist.size()) {
                    if (isFileExists(_filelist.get(_startRepeat) + "/vmID.txt")) {
                        if (isFileExists(_filelist.get(_startRepeat) + "/rom-data.json")) {
                            tempRomData = FileUtils.readAFile(_filelist.get(_startRepeat) + "/rom-data.json");
                            if (JSONUtils.isValidFromString(tempRomData)) {
                                arr.add(JsonParser.parseString(tempRomData));
                                restoredVMs++;
                            }
                        }
                    }

                    _startRepeat++;
                    if (_startRepeat == _filelist.size()) {
                        FileUtils.writeToFile(AppConfig.maindirpath, "roms-data.json", restoredVMs > 0 ? arr.toString() : "[]");
                    }
                }
            }

        }
    }

    public static String getVMLogFilePath(Context context, String vmID) {
        File cachePathFile = context.getExternalCacheDir();
        if (cachePathFile == null) return "/tmp/" + vmID + ".log";
        String cachePath = cachePathFile.getAbsolutePath();
        FileUtils.createDirectory(cachePath + "/logs");
        return cachePath + "/logs/" + vmID + ".log";
    }

    public static String quickScanDiskFileInFolder(@NonNull String _foderpath) {
        if (!_foderpath.isEmpty()) {
            int _startRepeat = 0;
            ArrayList<String> _filelist = new ArrayList<>();
            FileUtils.getAListOfAllFilesAndFoldersInADirectory(_foderpath, _filelist);
            if (!_filelist.isEmpty()) {
                for (int _repeat = 0; _repeat < _filelist.size(); _repeat++) {
                    if (_startRepeat < _filelist.size()) {
                        if (isADiskFile(_filelist.get(_startRepeat))) {
                            return _filelist.get(_startRepeat);
                        }
                    }
                    _startRepeat++;
                }
            }
        }
        return "";
    }

    public static boolean isADiskFile(@NonNull String _filepath) {
        if (_filepath.contains(".")) {
            String _getFileName = Objects.requireNonNull(Uri.parse(_filepath).getLastPathSegment()).toLowerCase();
            String _getFileFormat = _getFileName.substring(_getFileName.lastIndexOf(".") + 1);
            return "qcow2,img,vhd,vhdx,vdi,qcow,vmdk,vpc".contains(_getFileFormat);
        }
        return false;
    }

    public static String quickScanISOFileInFolder(@NonNull String _foderpath) {
        if (!_foderpath.isEmpty()) {
            int _startRepeat = 0;
            ArrayList<String> _filelist = new ArrayList<>();
            FileUtils.getAListOfAllFilesAndFoldersInADirectory(_foderpath, _filelist);
            if (!_filelist.isEmpty()) {
                for (int _repeat = 0; _repeat < _filelist.size(); _repeat++) {
                    if (_startRepeat < _filelist.size()) {
                        if (isAISOFile(_filelist.get(_startRepeat))) {
                            return _filelist.get(_startRepeat);
                        }
                    }
                    _startRepeat++;
                }
            }
        }
        return "";
    }

    public static boolean isAISOFile(@NonNull String _filepath) {
        if (_filepath.contains(".")) {
            String _getFileName = Objects.requireNonNull(Uri.parse(_filepath).getLastPathSegment()).toLowerCase();
            String _getFileFormat = _getFileName.substring(_getFileName.lastIndexOf(".") + 1);
            return "iso".contains(_getFileFormat);
        }
        return false;
    }

    public static void setArch(@NonNull String _arch, Activity _activity) {
        switch (_arch) {
            // Rom store use "i386"
            case MainSettingsManager.I386_ARCH, "i386":
                MainSettingsManager.setArchI386(_activity);
                break;
            case MainSettingsManager.ARM64_ARCH:
                MainSettingsManager.setArchArm64(_activity);
                break;
            // Rom store use "PowerPC"
            case MainSettingsManager.PPC_ARCH, "PowerPC":
                MainSettingsManager.setArchPpc(_activity);
                break;
            default:
                MainSettingsManager.setArchX86_64(_activity);
                break;
        }
    }

    public static boolean isExecutedCommandError(@NonNull String _command, String _result, Context _activity) {
        if (!_command.contains("qemu-system")) {
            isQemuStopedWithError = false;
            return false;
        }

        if (_command.contains("qemu-system") && _result.contains("Killed")) {
            isQemuStopedWithError = true;
            return true;
        }
        //Error code: PROOT_IS_MISSING_0
        if (_result.contains("proot\": error=2,")) {
            DialogUtils.twoDialog(_activity, _activity.getResources().getString(R.string.problem_has_been_detected), _activity.getResources().getString(R.string.error_PROOT_IS_MISSING_0), _activity.getString(R.string.continuetext), _activity.getString(R.string.cancel), true, R.drawable.build_24px, true,
                    () -> {
                        MainActivity.isActivate = false;
                        FileUtils.delete(_activity.getFilesDir().getAbsolutePath() + "/data");
                        FileUtils.delete(_activity.getFilesDir().getAbsolutePath() + "/distro");
                        FileUtils.delete(_activity.getFilesDir().getAbsolutePath() + "/usr");
                        Intent intent = new Intent();
                        intent.setClass(_activity, SplashActivity.class);
                        _activity.startActivity(intent);
                    },
                    null, null);
            isQemuStopedWithError = true;
        } else if (_result.contains(") exists") && _result.contains("drive with bus")) {
            //Error code: DRIVE_INDEX_0_EXISTS
            DialogUtils.oneDialog(_activity, _activity.getString(R.string.problem_has_been_detected), _activity.getString(R.string.error_DRIVE_INDEX_0_EXISTS) + "\n\n" + _result, R.drawable.hard_drive_24px);
            isQemuStopedWithError = true;
        } else if (_result.contains("gtk initialization failed") || _result.contains("x11 not available")) {
            //Error code: X11_NOT_AVAILABLE
            DialogUtils.twoDialog(_activity, _activity.getString(R.string.problem_has_been_detected), _activity.getString(R.string.error_X11_NOT_AVAILABLE), _activity.getString(R.string.switch_to_vnc), _activity.getString(R.string.cancel), true, R.drawable.cast_24px, true,
                    () -> {
                        MainSettingsManager.setVmUi(_activity, "VNC");
                        DialogUtils.oneDialog(_activity, _activity.getString(R.string.done), _activity.getString(R.string.switched_to_VNC), R.drawable.check_24px);
                    },
                    null, null);
            isQemuStopedWithError = true;
        } else if (_result.contains("Couldn't connect to XServer")) {
            if (isTryAgain) {
                DialogUtils.oneDialog(_activity, _activity.getString(R.string.problem_has_been_detected), _activity.getString(R.string.x11_display_cannot_be_used_at_this_time_content) + "\n\n" + _result, R.drawable.cast_warning_24px);
                _activity.stopService(new Intent(_activity, MainService.class));
                isQemuStopedWithError = true;
                isTryAgain = false;
            } else {
                MainStartVM.startTryAgain(_activity);
                isTryAgain = true;
            }
        } else if (_result.contains("opengl is not available")) {
            DialogUtils.twoDialog(_activity, _activity.getResources().getString(R.string.problem_has_been_detected), _activity.getResources().getString(R.string.qemu_opengl_is_not_available_content) + "\n\n" + _result, _activity.getString(R.string.go_to_settings), _activity.getString(R.string.close), true, R.drawable.desktop_24px, true,
                    () -> _activity.startActivity(new Intent(_activity, X11DisplaySettingsActivity.class)),
                    null, null);
            isQemuStopedWithError = true;
        } else if (_result.contains("No such file or directory")) {
            //Error code: NO_SUCH_FILE_OR_DIRECTORY
            DialogUtils.oneDialog(_activity, _activity.getString(R.string.problem_has_been_detected), _activity.getString(R.string.error_NO_SUCH_FILE_OR_DIRECTORY) + "\n\n" + _result, R.drawable.file_copy_24px);
            _activity.stopService(new Intent(_activity, MainService.class));
            isQemuStopedWithError = true;
        } else if (_result.contains("another process using")) {
            //Error code: ANOTHER_PROCESS_USING_IMAGE
            DialogUtils.oneDialog(_activity, _activity.getString(R.string.problem_has_been_detected), _activity.getString(R.string.error_ANOTHER_PROCESS_USING_IMAGE) + "\n\n" + _result, R.drawable.file_copy_24px);
            _activity.stopService(new Intent(_activity, MainService.class));
            isQemuStopedWithError = true;
        } else if (_result.contains("mesapt: invalid sdl display")) {
            DialogUtils.twoDialog(_activity,
                    _activity.getResources().getString(R.string.problem_has_been_detected),
                    _activity.getResources().getString(R.string.you_need_to_switch_to_sdl_to_use_3dfx),
                    _activity.getString(R.string.go_to_settings),
                    _activity.getString(R.string.close),
                    true,
                    R.drawable.desktop_24px,
                    true,
                    () -> {
                        Intent intent = new Intent();
                        intent.setClass(_activity, X11DisplaySettingsActivity.class);
                        _activity.startActivity(intent);
                    },
                    null, null);
            return false;
        } else if (!_result.contains(MainStartVM.TAG_FINISHED_WITHOUT_ERROR)) {
            //Error code: UNKNOW_ERROR
            DialogUtils.oneDialog(_activity, _activity.getString(R.string.problem_has_been_detected), _activity.getString(R.string.vm_could_not_be_run_content) + "\n\n" + _result, R.drawable.error_96px);
            _activity.stopService(new Intent(_activity, MainService.class));
            isQemuStopedWithError = true;
        } else {
            isQemuStopedWithError = false;
        }

        if (isQemuStopedWithError) {
            MainStartVM.dismissDialog();
        }

        return isQemuStopedWithError;
    }

    public static boolean isRomsDataJsonValid(Boolean _needfix, Activity _context) {
        if (isFileExists(AppConfig.romsdatajson)) {
            if (!JSONUtils.isValidVmList()) {
                if (_needfix) {
                    DialogUtils.twoDialog(_context, _context.getString(R.string.problem_has_been_detected), _context.getString(R.string.need_fix_json_before_create), _context.getString(R.string.continuetext), _context.getString(R.string.cancel), true, R.drawable.build_24px, true,
                            () -> {
                                // move() aborts when the backup name is taken, so fall
                                // back to a timestamped backup instead of losing the
                                // broken list file to the overwrite below.
                                if (!FileUtils.move(AppConfig.maindirpath + "roms-data.json", AppConfig.maindirpath + "roms-data.old.json")) {
                                    FileUtils.move(AppConfig.maindirpath + "roms-data.json",
                                            AppConfig.maindirpath + "roms-data.old." + System.currentTimeMillis() + ".json");
                                }
                                FileUtils.writeToFile(AppConfig.maindirpath, "roms-data.json", "[]");
                                startFixRomsDataJson();
                                fixRomsDataJsonResult(_context);
                            },
                            null, null);
                }
                return false;
            } else {
                return true;
            }
        } else {
            FileUtils.writeToFile(AppConfig.maindirpath, "roms-data.json", "[]");
            return true;
        }
    }

    public static void fixRomsDataJsonResult(Activity _context) {
        DialogUtils.oneDialog(
                _context,
                _context.getString(R.string.done),
                restoredVMs == 0 ? _context.getString(R.string.roms_data_json_fixed_unsuccessfully) : _context.getString(R.string.roms_data_json_fixed_successfully),
                R.drawable.error_96px
        );
        MainActivity.refeshVMListNow();
        moveAllBrokenVMRecycleBin();
    }

    /**
     * Screens a QEMU command line that came from outside the app (an intent extra or a stored
     * command) before it is handed to the shell that runs the VM.
     */
    public static boolean isthiscommandsafe(@NonNull String _command, Context _context) {
        Log.d("VMManager.isthiscommandsafe", _command);

        if (!_command.startsWith("qemu")) {
            latestUnsafeCommandReason = _context.getString(R.string.not_the_command_to_run_qemu);
            return false;
        }

        if (_command.contains("&")) {
            latestUnsafeCommandReason = _context.getString(R.string.command_are_not_allowed_to_contain_amp);
            return false;
        }

        if (_command.contains("\n") || _command.contains("\r")) {
            latestUnsafeCommandReason = _context.getString(R.string.command_are_not_allowed_to_contain_multiple_lines);
            return false;
        }

        if (_command.contains(";")) {
            latestUnsafeCommandReason = _context.getString(R.string.command_are_not_allowed_to_contain_semicolons);
            return false;
        }

        if (_command.contains("|")) {
            latestUnsafeCommandReason = _context.getString(R.string.command_are_not_allowed_to_contain_vertical_bars);
            return false;
        }

        // Command substitution and redirection were not covered before, so "$(...)", a backtick or
        // "> /some/file" went straight through this check and ran in the shell.
        if (_command.contains("$") || _command.contains("`")
                || _command.contains(">") || _command.contains("<")) {
            latestUnsafeCommandReason = _context.getString(R.string.command_are_not_allowed_to_contain_shell_syntax);
            return false;
        }

        return true;
    }

    public static boolean isthiscommandsafeimg(@NonNull String _command, Context _context) {
        // This is unnecessary because the Android filesystem only counts the space used within the .img file.
//        if (!_command.contains("qcow2")) {
//            String _getsize = _command.trim().substring(_command.lastIndexOf(" ") + 1);
//            if (_getsize.toLowerCase().endsWith("t") || _getsize.toLowerCase().endsWith("p") || _getsize.toLowerCase().endsWith("e")) {
//                latestUnsafeCommandReason = _context.getString(R.string.size_too_large_try_qcow2_format);
//                return false;
//            }
//            if (_getsize.toLowerCase().endsWith("g")) {
//                if (_getsize.length() <= 2) {
//                    return true;
//                } else {
//                    latestUnsafeCommandReason = _context.getString(R.string.size_too_large_try_qcow2_format);
//                    return false;
//                }
//            }
//            if (_getsize.toLowerCase().endsWith("m")) {
//                if (_getsize.length() <= 4) {
//                    return true;
//                } else {
//                    latestUnsafeCommandReason = _context.getString(R.string.size_too_large_try_qcow2_format);
//                    return false;
//                }
//            }
//            if (_getsize.toLowerCase().endsWith("k")) {
//                if (_getsize.length() <= 8) {
//                    return true;
//                } else {
//                    latestUnsafeCommandReason = _context.getString(R.string.size_too_large_try_qcow2_format);
//                    return false;
//                }
//            }
//        }
        return true;
    }

    public static boolean isVMRunning(Context context, String vmID) {
        if (context == null || vmID == null || vmID.isEmpty()) return false;
        String result = new Terminal2(context).executeOnThisThread("ps -e");
        if (result != null && result.contains(" -qmp unix:" + Config.getLocalQMPSocketPath(vmID))) {
            Log.d("VMManager.isThisVMRunning", "Yes.\n\n" + result);
            return true;
        } else {
            Log.d("VMManager.isThisVMRunning", "No.\n\n" + result);
            return false;
        }
    }

    public static boolean isVMRunning(String vmID) {
        if (vmID == null || vmID.isEmpty()) return false;
        File qmpSocket = new File(Config.getLocalQMPSocketPath(vmID));
        boolean exists = qmpSocket.exists();
        Log.d("VMManager.isThisVMRunning", exists ? "Yes" : "No");
        return exists;
    }

    /** True when any QEMU process is alive, used before an automatic boot. */
    public static boolean isAnyVMRunning(Context context) {
        try {
            String result = new Terminal2(context).executeOnThisThread("ps -e");
            return result != null && result.contains("qemu-system-");
        } catch (Exception e) {
            Log.d(TAG, "isAnyVMRunning: " + e.getMessage());
            return false;
        }
    }

    public static boolean isHaveADisk(String env) {
        return env.contains("-drive ") || env.contains("-hda ") || env.contains("-hdb ") || env.contains("-cdrom ") || env.contains("-fda ") || env.contains("-fdb ");
    }

    public static void setIconWithName(ImageView imageview, String name) {
        String itemName = name.toLowerCase();
        if (itemName.contains("linux") || itemName.contains("ubuntu") || itemName.contains("debian") || itemName.contains("arch") || itemName.contains("kali")) {
            imageview.setImageResource(R.drawable.linux);
        } else if (itemName.contains("windows")) {
            imageview.setImageResource(R.drawable.windows);
        } else if (itemName.contains("macos") || itemName.contains("mac os")) {
            imageview.setImageResource(R.drawable.macos);
        } else if (itemName.contains("android")) {
            imageview.setImageResource(R.drawable.android);
        } else {
            imageview.setImageResource(R.drawable.ic_computer_180dp_with_padding);
        }
    }

    public static void showPowerDialogOptions(Activity activity) {
        DialogUtils.threeDialog(activity, activity.getString(R.string.power), activity.getString(R.string.shutdown_or_reset_content), activity.getString(R.string.shutdown), activity.getString(R.string.reset), activity.getString(R.string.power), true, R.drawable.power_settings_new_24px, true,
                QmpSender::quickShutdown, QmpSender::quickReset, VMManager::pressPowerButton, null);
    }

    public static void requestKillAllQemuProcess(Activity activity, Runnable runnable) {
        DialogUtils.twoDialog(activity, activity.getString(R.string.do_you_want_to_kill_all_qemu_processes), activity.getString(R.string.all_running_vms_will_be_forcibly_shut_down), activity.getString(R.string.kill_all), activity.getString(R.string.cancel), true, R.drawable.power_settings_new_24px, true,
                () -> {
            ProgressDialog progressDialog = new ProgressDialog(activity);
            progressDialog.setText(activity.getString(R.string.shutting_down));
            progressDialog.show();
            new Thread(() -> {
                killallqemuprocesses(activity);
                activity.runOnUiThread(() -> {
                    progressDialog.reset();
                    if (runnable != null) runnable.run();
                });
            }).start();
                }, null, null);
    }

    public static void killallqemuprocesses(Context context) {
        if (context == null) context = VectrasApp.getApp();
        if (context == null) return;

        new Terminal2(context).executeOnThisThread("pkill -15 -f qemu-system-; sleep 1; pkill -9 -f qemu-system-");
        // The TPM daemon (when the build has one) outlives QEMU otherwise and keeps its socket busy.
        TpmManager.stop(context);
    }

    public static String startMigrate() {
        return startMigrate(Config.vmID);
    }

    public static String startMigrate(String vmID) {
        if (vmID == null || vmID.isEmpty()) return "";
        return sendQMPCommand("migrate \\\"exec:cat > " + VmFileManager.getSnapshotBin(vmID) + "\\\"", vmID);
    }

    public static Boolean[] getMigrateStatus() {
        return getMigrateStatus(Config.vmID);
    }

    public static Boolean[] getMigrateStatus(String vmId) {
        Boolean[] result = new Boolean[2];
        String response = QmpClient.sendCommand("{\"execute\": \"query-migrate\"}", vmId);

        result[0] = response != null && response.contains("\"status\": \"completed\"");
        result[1] = response != null && response.contains("\"status\": \"failed\"");
        return result;
    }

    public static String loadMigrate() {
        return loadMigrate(Config.vmID);
    }

    /**
     * Audit 41: the migration helpers take the VM id explicitly so every caller checks,
     * loads and deletes the snapshot of the same VM instead of whichever id the global
     * Config.vmID happens to hold. The no-argument forms remain for existing callers
     * and delegate with Config.vmID.
     */
    public static String loadMigrate(String vmID) {
        if (vmID == null || vmID.isEmpty()) return "";
        return sendQMPCommand("migrate_incoming \\\"exec:cat " + VmFileManager.getSnapshotBin(vmID) + "\\\"", vmID);
    }

    public static boolean isNeedLoadMigrate() {
        return isNeedLoadMigrate(Config.vmID);
    }

    public static boolean isNeedLoadMigrate(String vmID) {
        if (vmID == null || vmID.isEmpty()) return false;
        return isFileExists(VmFileManager.getSnapshotBin(vmID));
    }

    public static boolean deleteMigrate() {
        return deleteMigrate(Config.vmID);
    }

    public static boolean deleteMigrate(String vmID) {
        if (vmID == null || vmID.isEmpty()) return false;
        // The compiled ACPI tables live in the VM's temp folder, not in its own folder, so the old
        // paths deleted nothing and left the stale files behind.
        Context context = VectrasApp.getContext();
        if (context != null) {
            FileUtils.delete(VmFileManager.getCompiledBatteryAcpi(context, vmID));
            FileUtils.delete(VmFileManager.getCompiledWifiCardAcpi(context, vmID));
        }
        return FileUtils.delete(new File(VmFileManager.getSnapshotBin(vmID)));
    }

    public static boolean hideMigrateFile() {
        return hideMigrateFile(Config.vmID);
    }

    public static boolean hideMigrateFile(String vmID) {
        if (vmID == null || vmID.isEmpty()) return false;
        return FileUtils.move(AppConfig.vmFolder + vmID + "/snapshot.bin",
                AppConfig.vmFolder + vmID + "/snapshot.bin.bak");
    }

    public static boolean restoreMigrateFile() {
        return restoreMigrateFile(Config.vmID);
    }

    public static boolean restoreMigrateFile(String vmID) {
        if (vmID == null || vmID.isEmpty()) return false;
        return FileUtils.move(AppConfig.vmFolder + vmID + "/snapshot.bin.bak",
                AppConfig.vmFolder + vmID + "/snapshot.bin");
    }

    public static void showPauseDialog(Activity _activity, String vmId) {
        DialogUtils.twoDialog(
                _activity,
                _activity.getString(R.string.pause),
                _activity.getString(R.string.pause_vm_note),
                _activity.getString(R.string.pause),
                _activity.getString(R.string.cancel),
                true,
                R.drawable.pause_24px,
                true,
                () -> {
                    ProgressDialog progressDialog = new ProgressDialog(_activity);
                    progressDialog.setText(_activity.getString(R.string.pausing_vm_note));
                    progressDialog.setFixTextColor(true);
                    progressDialog.show();
                    new Thread(() -> {
                        VmActions.takeScreenshot(_activity, vmId, false);
                        QmpSender.pause(vmId);

                        String migrateResult = startMigrate(vmId);

                        if (migrateResult == null || !migrateResult.contains("terminal does not allow synchronous migration, continuing detached")) {
                            QmpSender.resume(vmId);
                            _activity.runOnUiThread(() -> {
                                DialogUtils.oopsDialog(_activity, _activity.getString(R.string.vm_state_save_failed_note));
                                progressDialog.reset();
                            });
                            Log.e(TAG, "Pause VM failed.");
                            return;
                        }

                        Boolean[] result = getMigrateStatus(vmId);

                        while (!result[0] && !result[1]) {
                            try {
                                sleep(1000);
                            } catch (Exception ignored) {

                            }
                            result = getMigrateStatus(vmId);
                        }

                        if (result[1]) {
                            QmpSender.resume(vmId);
                            _activity.runOnUiThread(() -> DialogUtils.oopsDialog(_activity, _activity.getString(R.string.vm_state_save_failed_note)));
                        } else {
                            FileUtils.copyFile(VmFileManager.getCompiledBatteryAcpi(_activity, vmId), VmFileManager.getPath(vmId));
                            FileUtils.copyFile(VmFileManager.getCompiledWifiCardAcpi(_activity, vmId), VmFileManager.getPath(vmId));

                            QmpSender.quickShutdown(vmId);
                        }

                        _activity.runOnUiThread(progressDialog::reset);
                    }).start();
                },
                null,
                null);
    }

    public static void pressPowerButton() {
        pressPowerButton(Config.vmID);
    }

    public static void pressPowerButton(String vmId) {
        new Thread(() -> QmpClient.sendCommand("{ \"execute\": \"system_powerdown\" }", vmId)).start();
    }

    public static void sendLeftMouseKey() {
        pressAKey("left");
    }

    public static void sendRightMouseKey() {
        pressAKey("right");
    }

    public static void sendMiddleMouseKey() {
        pressAKey("middle");
    }

    public static void sendSuperKey() {
        keyDown("KEY_LEFTMETA");
    }

    public static void sendHoldSuperKey() {
        keyDown("KEY_LEFTMETA");
    }

    public static void sendReleaseSuperKey() {
        keyUp("KEY_LEFTMETA");
    }

    public static void pressAKey(String key) {
        new Thread(() -> {
            try {
                keyDown(key);
                sleep(50);
                keyUp(key);
            } catch (InterruptedException e) {
                Log.d(TAG, "pressAKey: " + e.getMessage());
            }
        }).start();
    }

    public static void keyDown(String key) {
        QmpClient.sendCommand(sendKeyCommand(key, true));
    }

    public static void keyUp(String key) {
        QmpClient.sendCommand(sendKeyCommand(key, false));
    }

    public static String sendKeyCommand(String key, Boolean isDown) {
        return "{" +
                "  \"execute\": \"input-send-event\"," +
                "  \"arguments\": {" +
                "    \"events\": [" +
                "      {" +
                "        \"type\": \"btn\"," +
                "        \"data\": {" +
                "          \"button\": \"" + key + "\"," +
                "          \"down\": " + (isDown ? "true" : "false") +
                "        }" +
                "      }" +
                "    ]" +
                "  }" +
                "}";
    }

    public static void setVNCPasswordWithDelay(String _password) {
        new Thread(() -> {
            try {
                sleep(1000);
                setVNCPassword(_password);
            } catch (InterruptedException e) {
                Log.d(TAG, "setVNCPasswordWithDelay: " + e.getMessage());
            }
        }).start();
    }

    public static void setVNCPassword(String _password) {
        String _result = QmpClient.sendCommand(changeVNCPasswordQMPCommand(_password));
        if (isQMPCommandSuccess(_result)) {
            Log.d(TAG, "setVNCPassword: Success");
        } else {
            Log.d(TAG, "setVNCPassword: Failed");
        }
    }

    @NonNull
    @Contract(pure = true)
    public static String changeRemovableDevicesQMPCommand(String _device, String _filepath) {
        return "{ \n" +
                "  \"execute\": \"blockdev-change-medium\", \n" +
                "  \"arguments\": { \n" +
                "    \"device\": \"" + _device + "\", \n" +
                "    \"filename\": \"" + _filepath + "\", \n" +
                "    \"format\": \"raw\" \n" +
                "  } \n" +
                "}";
    }


    @NonNull
    @Contract(pure = true)
    public static String ejectRemovableDevicesQMPCommand(String _device) {
        return "{ \"execute\": \"eject\", \"arguments\": { \"device\": \"" + _device + "\" } }";
    }

    public static String getAllDevicesInQemu() {
        return QmpClient.sendCommand("{ \"execute\": \"query-block\" }");
    }

    public static String changeVNCPasswordQMPCommand(String _password) {
        return "{ \"execute\": \"change-vnc-password\", \"arguments\": { \"password\": \"" + _password + "\" } }";
    }

    public static boolean isQMPCommandSuccess(String _result) {
        if (_result == null) return false;

        Log.d("VMManager", "isQMPCommandSuccess: " + _result);
        return _result.contains("\"return\": {}");
    }

    public static String sendQMPCommand(String command) {
        return sendQMPCommand(command, Config.vmID);
    }

    public static String sendQMPCommand(String command, String vmId) {
        return QmpClient.sendCommand("{\n" +
                "    \"execute\": \"human-monitor-command\",\n" +
                "    \"arguments\": {\n" +
                "        \"command-line\": \"" + command + "\"\n" +
                "    }\n" +
                "}", vmId);
    }

    @Contract(pure = true)
    public static boolean isUsingQemuARM(@NonNull String _qemuCommand) {
        return _qemuCommand.contains("qemu-system-a");
    }

    @Contract(pure = true)
    public static boolean isUsingQemuPowerPC(@NonNull String _qemuCommand) {
        return _qemuCommand.contains("qemu-system-p");
    }

    public static boolean isUsingQ35(@NonNull String _qemuCommand) {
        return _qemuCommand.contains("-M q35")
                || _qemuCommand.contains("-machine q35")
                || _qemuCommand.contains("-M pc-q35")
                || _qemuCommand.contains("-machine pc-q35");
    }

    public static boolean isNeedUseVirtualMouse() {
        return lastQemuCommand.contains("-vga qxl") ||
                lastQemuCommand.contains("-vga virtio") ||
                lastQemuCommand.contains("-device qxl-vga") ||
                lastQemuCommand.contains("-device virtio-vga") ||
                lastQemuCommand.contains("-device virtio-gpu");
    }

    public static String addAudioDevSdl(String env) {
        final String audioDevParam = ",audiodev=defaultaudiodev -audiodev sdl,id=defaultaudiodev ";
        String result = env;
        if (env.startsWith("-device hda-duplex ") || env.contains(" -device hda-duplex ") || env.endsWith(" -device hda-duplex")) {
            result = result.replaceFirst(" -device hda-duplex", " -device hda-duplex" + audioDevParam);
        } else if (env.startsWith("-device cs4231a ") || env.contains(" -device cs4231a ") || env.endsWith(" -device cs4231a")) {
            result = result.replaceFirst(" -device cs4231a", " -device cs4231a" + audioDevParam);
        } else if (env.startsWith("-device ac97 ") || env.contains(" -device ac97 ") || env.endsWith(" -device ac97")) {
            result = result.replaceFirst(" -device ac97", " -device ac97" + audioDevParam);
        } else if (env.startsWith("-device es1370 ") || env.contains(" -device es1370 ") || env.endsWith(" -device es1370")) {
            result = result.replaceFirst(" -device es1370", " -device es1370" + audioDevParam);
        } else if (env.startsWith("-device sb16 ") || env.contains(" -device sb16 ") || env.endsWith(" -device sb16")) {
            result = result.replaceFirst(" -device sb16", " -device sb16" + audioDevParam);
        } else if (env.startsWith("-device adlib ") || env.contains(" -device adlib ") || env.endsWith(" -device adlib")) {
            result = result.replaceFirst(" -device adlib", " -device adlib" + audioDevParam);
        }
        return result;
    }

    public static String addAudioDevWav(String vmID, String env) {
        final String audioDevParam = ",audiodev=audiodev" + System.currentTimeMillis() + " -audiodev wav,id=audiodev" + System.currentTimeMillis() + ",out.frequency=48000,path=" + VmFileManager.getAudioRaw(VectrasApp.getContext(), vmID);
        String result = env;
        if (env.startsWith("-device hda-duplex ") || env.contains(" -device hda-duplex ") || env.endsWith(" -device hda-duplex")) {
            result = result.replaceFirst(" -device hda-duplex", " -device hda-duplex" + audioDevParam);
        } else if (env.startsWith("-device cs4231a ") || env.contains(" -device cs4231a ") || env.endsWith(" -device cs4231a")) {
            result = result.replaceFirst(" -device cs4231a", " -device cs4231a" + audioDevParam);
        } else if (env.startsWith("-device ac97 ") || env.contains(" -device ac97 ") || env.endsWith(" -device ac97")) {
            result = result.replaceFirst(" -device ac97", " -device ac97" + audioDevParam);
        } else if (env.startsWith("-device es1370 ") || env.contains(" -device es1370 ") || env.endsWith(" -device es1370")) {
            result = result.replaceFirst(" -device es1370", " -device es1370" + audioDevParam);
        } else if (env.startsWith("-device sb16 ") || env.contains(" -device sb16 ") || env.endsWith(" -device sb16")) {
            result = result.replaceFirst(" -device sb16", " -device sb16" + audioDevParam);
        } else if (env.startsWith("-device adlib ") || env.contains(" -device adlib ") || env.endsWith(" -device adlib")) {
            result = result.replaceFirst(" -device adlib", " -device adlib" + audioDevParam);
        }
        return result;
    }
}
