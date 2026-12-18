package com.vectras.vm.manager;

import android.content.Context;
import android.util.Log;

import com.vectras.qemu.Config;
import com.vectras.vm.AppConfig;
import com.vectras.vm.utils.FileUtils;

import java.io.File;
import java.util.ArrayList;

public class VmFileManager {
    private static final String TAG = "VmFileManager";
    public static final String CONFIG_FILE_NAME = "rom-data.json";
    public static final String THUMBNAIL_FILE_NAME = "thumbnail.png";
    public static final String SCREENSHOT_PPM_FILE_NAME = "screenshot.ppm";
    public static final String SCREENSHOT_PNG_FILE_NAME = "screenshot.png";
    public static final String AUDIO_STREAM_FILE_NAME = "audio.raw";
    public static final String SNAPSHOT_SH_FILE_NAME = "snapshot.sh";
    public static final String SNAPSHOT_BIN_FILE_NAME = "snapshot.bin";
    public static final String CREATE_COMMAND_CONFIG_FILE_NAME = "cqcm.json";
    public static final String COMPILED_BATERRY_ACPI_FILE_NAME = "battery.aml";
    public static final String COMPILED_WIFI_CARD_ACPI_FILE_NAME = "wifi.aml";
    public static final String LOG_FILE_NAME = "vm.log";
    public static final String TEXT_MARK_VM_PATH = "OhnoIjustrealizeditsmidnightandIstillhavetodothis";
    public static final String TEXT_MARK_EXTERNAL_DATA_PATH = "%external_data%";
    public static final String TEXT_MARK_VM_TEMP_PATH = "%vm_temp%";
    public static final String HIDE_VM_SUFFIX = "_";
    public static final String PENDING_DELETE_SUFFIX = "_delete_";
    public static final String PENDING_ADD_SUFFIX = "_add_";
    public static final String OPTICAL_DISC_0 = "OpticalDisc0.iso";
    public static final String OPTICAL_DISC_1 = "OpticalDisc1.iso";


    public static boolean hide(String vmId) {
        if (!isValidVmId(vmId) || vmId.startsWith(HIDE_VM_SUFFIX)) return false;
        File source = new File(quickGetPath(vmId));
        File target = new File(quickGetPathHide(vmId));
        if (!source.isDirectory() || target.exists()) return false;
        return FileUtils.rename(source.getAbsolutePath(), HIDE_VM_SUFFIX + vmId);
    }

    public static String replaceToHide(String vmId, String content) {
        return content.replace(quickGetPath(vmId), quickGetPathHide(vmId));
    }

    public static String replaceToShow(String vmId, String content) {
        String finalVmId = vmId;
        if (finalVmId.startsWith(HIDE_VM_SUFFIX))
            finalVmId = vmId.substring(1);

        return content.replace(quickGetPathHide(finalVmId), quickGetPath(finalVmId));
    }

    public static boolean visible(String vmId) {
        if (!isValidVmId(vmId)) return false;
        String visibleId = vmId.startsWith(HIDE_VM_SUFFIX) ? vmId.substring(1) : vmId;
        if (!isValidVmId(visibleId)) return false;
        File source = new File(quickGetPathHide(visibleId));
        File target = new File(quickGetPath(visibleId));
        if (!source.isDirectory() || target.exists()) return false;
        return FileUtils.rename(source.getAbsolutePath(), visibleId);
    }

    private static boolean isValidVmId(String vmId) {
        return vmId != null && !vmId.isEmpty()
                && !vmId.contains("/") && !vmId.contains("\\")
                && !".".equals(vmId) && !"..".equals(vmId);
    }

    public static boolean mark(String filePath, String mark) {
        if (filePath == null || mark == null || mark.isEmpty()) return false;
        File source = new File(filePath);
        if (!source.exists() || source.getName().startsWith(mark)) return false;
        String parent = source.getParent();
        if (parent == null) return false;
        // A mark left behind by an earlier session must not make this mark fail: a failed
        // mark leaves the old file at the plain name, which the pending copy then cannot take.
        File target = FileUtils.freeFileInFolder(new File(parent), mark + source.getName());
        return FileUtils.move(filePath, target.getAbsolutePath());
    }

    public static boolean unMark(String filePath, String mark) {
        if (filePath == null || mark == null || mark.isEmpty()) return false;
        File source = new File(filePath);
        // Only strip the mark when it is really there: blindly cutting mark.length()
        // characters renamed files that were never marked.
        if (!source.exists() || !source.getName().startsWith(mark)) return false;
        String fileName = source.getName().substring(mark.length());
        if (fileName.isEmpty()) return false;
        String parent = source.getParent();
        if (parent == null) return false;
        File target = new File(parent, fileName);
        if (target.exists()) return false;
        return FileUtils.move(filePath, target.getAbsolutePath());
    }

    public static void unMarkAll(String vmId, String mark) {
        ArrayList<String> fileList = new ArrayList<>();
        FileUtils.getAListOfAllFilesAndFoldersInADirectory(quickGetPath(vmId), fileList);
        for (int position = 0; position < fileList.size(); position++) {
            if (new File(fileList.get(position)).getName().startsWith(mark))
                unMark(fileList.get(position), mark);
        }
    }

    public static void removeAllMarkFiles(String vmId, String mark) {
        ArrayList<String> fileList = new ArrayList<>();
        FileUtils.getAListOfAllFilesAndFoldersInADirectory(quickGetPath(vmId), fileList);
        for (int position = 0; position < fileList.size(); position++) {
            if (new File(fileList.get(position)).getName().startsWith(mark))
                FileUtils.delete(fileList.get(position));
        }
    }

    /**
     * Startup cleanup (audit 17). Only items the app itself created as temporary are
     * removed: leftover quick_run_ folders and per-VM cache temp folders. Empty VM
     * folders/files are left alone (an empty folder can be a VM whose disk lives
     * elsewhere), and the temp folder of a VM that is still running is never touched,
     * because QEMU may be using its ACPI tables, audio stream or screenshot files.
     */
    public static void quickCleanUp(Context context) {
        if (context == null) return;

        ArrayList<String> fileList = new ArrayList<>();
        FileUtils.getAListOfAllFilesAndFoldersInADirectory(AppConfig.vmFolder, fileList);
        for (int position = 0; position < fileList.size(); position++) {
            File item = new File(fileList.get(position));
            String name = item.getName();
            boolean isAppTemp = name.startsWith("quick_run_")
                    || name.startsWith(".neovm-extract-");
            if (isAppTemp && item.isDirectory() && !isVmRunning(name)) {
                FileUtils.delete(item);
            }
        }

        removeStaleTemp(context);
    }

    private static boolean isVmRunning(String vmId) {
        return vmId != null && !vmId.isEmpty()
                && FileUtils.isFileExists(Config.getLocalQMPSocketPath(vmId));
    }

    /**
     * Deletes stale per-VM temp folders from both cache locations. The temp root
     * itself and the folder of any running VM are kept; removeTemp(context, "")
     * used to delete the whole root, running VMs included.
     */
    private static void removeStaleTemp(Context context) {
        ArrayList<File> tempRoots = new ArrayList<>();
        File externalCacheDir = context.getExternalCacheDir();
        if (externalCacheDir != null) tempRoots.add(new File(externalCacheDir, "temp"));
        if (context.getCacheDir() != null) tempRoots.add(new File(context.getCacheDir(), "temp"));

        ArrayList<String> seenRoots = new ArrayList<>();
        for (File tempRoot : tempRoots) {
            try {
                String canonical = tempRoot.getCanonicalPath();
                if (seenRoots.contains(canonical)) continue;
                seenRoots.add(canonical);
            } catch (Exception ignored) {
                continue;
            }

            File[] children = tempRoot.listFiles();
            if (children == null) continue;
            for (File child : children) {
                if (isVmRunning(child.getName())) continue;
                FileUtils.delete(child);
            }
        }
    }

    public static boolean isInUse(String vmId) {
        if (!FileUtils.isFileExists(quickGetPath(vmId))) return true;
        return !FileUtils.isEmpty(quickGetPath(vmId));
    }

    public static String getPath(String vmId, String childFilePath) {
        return new File(getPath(vmId), childFilePath).getAbsolutePath();
    }

    public static String getPath(String vmId) {
        if (!isValidVmId(vmId)) throw new IllegalArgumentException("Invalid VM id");
        String path = new File(AppConfig.vmFolder, vmId).getAbsolutePath();
        FileUtils.createDirectory(path);
        return path + "/";
    }

    public static String getPathHide(String vmId) {
        String path = new File(AppConfig.vmFolder, HIDE_VM_SUFFIX + vmId).getAbsolutePath();
        return path + "/";
    }

    public static String quickGetPath(String vmId) {
        if (!isValidVmId(vmId)) return new File(AppConfig.vmFolder, ".invalid").getAbsolutePath();
        return new File(AppConfig.vmFolder, vmId).getAbsolutePath();
    }

    public static String quickGetPathHide(String vmId) {
        return new File(AppConfig.vmFolder, HIDE_VM_SUFFIX + vmId).getAbsolutePath();
    }

    public static boolean delete(Context context, String vmId) {
        if (!isValidVmId(vmId)) return false;
        VmFileManager.removeTemp(context, vmId);
        return FileUtils.delete(getPath(vmId));
    }

    public static boolean markPendingDelete(String filePath) {
        return mark(filePath, PENDING_DELETE_SUFFIX);
    }

    public static boolean unMarkPendingDelete(String filePath) {
        return unMark(filePath, PENDING_DELETE_SUFFIX);
    }

    public static void unMarkAllPendingDelete(String vmId) {
        unMarkAll(vmId, PENDING_DELETE_SUFFIX);
    }

    public static void removeAllPendingDeleteMarkFiles(String vmId) {
        removeAllMarkFiles(vmId, PENDING_DELETE_SUFFIX);
    }

    public static boolean markPendingAdd(String filePath) {
        return mark(filePath, PENDING_ADD_SUFFIX);
    }

    public static boolean unMarkPendingAdd(String filePath) {
        return unMark(filePath, PENDING_ADD_SUFFIX);
    }

    public static void unMarkAllPendingAdd(String vmId) {
        unMarkAll(vmId, PENDING_ADD_SUFFIX);
    }

    public static void removeAllPendingAddMarkFiles(String vmId) {
        removeAllMarkFiles(vmId, PENDING_ADD_SUFFIX);
    }

    public static String getTempPath(Context context, String vmId, String childFilePath) {
        return new File(getTempPath(context, vmId), childFilePath).getAbsolutePath();
    }

    public static String getTempPath(Context context, String vmId) {
        File externalCacheDir = context.getExternalCacheDir();
        String cachePath = externalCacheDir != null ? externalCacheDir.getAbsolutePath() : context.getCacheDir().getAbsolutePath();

        String path = new File(cachePath, "temp/" + vmId).getAbsolutePath();
        FileUtils.createDirectory(path);
        return path + "/";
    }

    public static String getInternalTempPath(Context context, String vmId, String childFilePath) {
        return new File(getInternalTempPath(context, vmId), childFilePath).getAbsolutePath();
    }

    public static String getInternalTempPath(Context context, String vmId) {
        String path = new File(context.getCacheDir().getAbsolutePath(), "temp/" + vmId).getAbsolutePath();
        FileUtils.createDirectory(path);
        return path + "/";
    }

    public static boolean removeTemp(Context context, String vmId, String childFilePath) {
        // Both locations must be cleaned: "delete(a) || delete(b)" short-circuited
        // (deleting a missing file also returns true), so the internal copy survived
        // forever and could shadow the real file later.
        boolean external = FileUtils.delete(new File(getTempPath(context, vmId, childFilePath)));
        boolean internal = FileUtils.delete(new File(getInternalTempPath(context, vmId, childFilePath)));
        return external && internal;
    }

    public static boolean removeTemp(Context context, String vmId) {
        boolean external = FileUtils.delete(getTempPath(context, vmId));
        boolean internal = FileUtils.delete(getInternalTempPath(context, vmId));
        return external && internal;
    }

    public static boolean isConfigFileExists(String vmId) {
        return FileUtils.isFileExists(getConfigFile(vmId));
    }

    public static String getConfigFile(String vmId) {
        Log.d(TAG, VmFileManager.getPath(vmId, CONFIG_FILE_NAME));
        return VmFileManager.getPath(vmId, CONFIG_FILE_NAME);
    }

    public static String getThumbnail(String vmId) {
        return VmFileManager.getPath(vmId, THUMBNAIL_FILE_NAME);
    }

    public static String getOpticalDisk0(String vmId) {
        return VmFileManager.getPath(vmId, OPTICAL_DISC_0);
    }

    public static String getOpticalDisk1(String vmId) {
        return VmFileManager.getPath(vmId, OPTICAL_DISC_1);
    }

    public static String getScreenshotPpm(Context context, String vmId) {
        return VmFileManager.getTempPath(context, vmId, SCREENSHOT_PPM_FILE_NAME);
    }

    // Find the location of the ppm file if getExternalCacheDir() is null.
    public static String findScreenshotPpm(Context context, String vmId) {
        String ppmFilePath = VmFileManager.getInternalTempPath(context, vmId, SCREENSHOT_PPM_FILE_NAME);
        if (FileUtils.isFileExists(ppmFilePath)) return ppmFilePath;
        return VmFileManager.getScreenshotPpm(context, vmId);
    }

    public static boolean removeScreenshotPpm(Context context, String vmId) {
        return VmFileManager.removeTemp(context, vmId, SCREENSHOT_PPM_FILE_NAME);
    }

    public static boolean isScreenshotPngExists(String vmId) {
        return FileUtils.isFileExists(getScreenshotPng(vmId));
    }

    public static String getScreenshotPng(String vmId) {
        return VmFileManager.getPath(vmId, SCREENSHOT_PNG_FILE_NAME);
    }

    public static String getAudioRaw(Context context, String vmId) {
        return VmFileManager.getTempPath(context, vmId, AUDIO_STREAM_FILE_NAME);
    }

    // The reader must open exactly the file QEMU writes (getAudioRaw). Preferring a
    // leftover internal-cache copy made playback read a stale file and stay silent.
    public static String findAudioRaw(Context context, String vmId) {
        return VmFileManager.getAudioRaw(context, vmId);
    }

    public static String getCompiledBatteryAcpi(Context context, String vmId) {
        return VmFileManager.getTempPath(context, vmId, COMPILED_BATERRY_ACPI_FILE_NAME);
    }

    // Find the location of the aml file if getExternalCacheDir() is null.
    public static String findCompiledBatteryAcpi(Context context, String vmId) {
        String acpiFilePath = VmFileManager.getInternalTempPath(context, vmId, COMPILED_BATERRY_ACPI_FILE_NAME);
        if (FileUtils.isFileExists(acpiFilePath)) return acpiFilePath;
        // This used to fall back to the audio file, so battery emulation handed QEMU a path to
        // audio.raw as its ACPI table.
        return VmFileManager.getCompiledBatteryAcpi(context, vmId);
    }

    public static String getCompiledWifiCardAcpi(Context context, String vmId) {
        return VmFileManager.getTempPath(context, vmId, COMPILED_WIFI_CARD_ACPI_FILE_NAME);
    }

    // Find the location of the aml file if getExternalCacheDir() is null.
    public static String findCompiledWifiCardAcpi(Context context, String vmId) {
        String acpiFilePath = VmFileManager.getInternalTempPath(context, vmId, COMPILED_WIFI_CARD_ACPI_FILE_NAME);
        if (FileUtils.isFileExists(acpiFilePath)) return acpiFilePath;
        return VmFileManager.getCompiledWifiCardAcpi(context, vmId);
    }

    public static boolean removeAudioRaw(Context context, String vmId) {
        return VmFileManager.removeTemp(context, vmId, AUDIO_STREAM_FILE_NAME);
    }

    public static boolean isSnapshotShExists(String vmId) {
        return FileUtils.isFileExists(getSnapshotSh(vmId));
    }

    public static String getSnapshotSh(String vmId) {
        return VmFileManager.getPath(vmId, SNAPSHOT_SH_FILE_NAME);
    }

    public static boolean isSnapshotBinExists(String vmId) {
        return FileUtils.isFileExists(getSnapshotBin(vmId));
    }

    public static String getSnapshotBin(String vmId) {
        return VmFileManager.getPath(vmId, SNAPSHOT_BIN_FILE_NAME);
    }

    public static String getLog(Context context, String vmId) {
        return VmFileManager.getTempPath(context, vmId, LOG_FILE_NAME);
    }

    public static boolean isCreateCommandConfigFileExists(String vmId) {
        return FileUtils.isFileExists(getCreateCommandConfigFile(vmId));
    }

    public static String getCreateCommandConfigFile(String vmId) {
        return VmFileManager.getPath(vmId, CREATE_COMMAND_CONFIG_FILE_NAME);
    }

    public static String textMarkToPath(Context context, String vmId, String content) {
        return content.replace(TEXT_MARK_VM_PATH, getPath(vmId))
                .replace(TEXT_MARK_VM_TEMP_PATH, getTempPath(context, vmId))
                .replace(TEXT_MARK_EXTERNAL_DATA_PATH, AppConfig.datadirpath(context) + "/");
    }

    public static String pathToTextMark(Context context, String vmId, String content) {
        return content.replace(getPath(vmId), TEXT_MARK_VM_PATH)
                .replace(getTempPath(context, vmId), TEXT_MARK_VM_TEMP_PATH)
                .replace(AppConfig.datadirpath(context) + "/", TEXT_MARK_EXTERNAL_DATA_PATH);
    }
}
