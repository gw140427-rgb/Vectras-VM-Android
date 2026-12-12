package com.vectras.vm.manager;

import android.content.Context;
import android.util.Log;

import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.AppConfig;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.setupwizard.SetupFeatureCore;
import com.vectras.vm.utils.FileUtils;

import java.io.File;
import java.io.IOException;

/**
 * Default firmware handling (audit 44/45).
 *
 * Extraction is driven by the VM's own mode (architecture + UEFI flag + default-BIOS
 * flag), not by a mix of the global settings and the VM settings: the old OR/else-if
 * chain could skip the BIOS a VM was about to be started with. Every extract method
 * verifies the files it is responsible for and reports whether they are really there.
 *
 * The vars files in {@link AppConfig#basefiledir} are templates. Each VM gets its own
 * copy in its folder (see StartVM), and a UEFI reset has to delete that copy, never the
 * shared template.
 */
public class FirmwareManager {
    private static final String TAG = "FirmwareManager";

    private static final String[] VARS_FILE_NAMES = {
            "QEMU_VARS.img",
            "edk2-i386-vars.fd",
            "edk2-x86_64-vars.fd"
    };

    public static boolean isExistOne() {
        return FileUtils.isFileExists(AppConfig.basefiledir + "bios-vectras.bin") ||
                FileUtils.isFileExists(AppConfig.basefiledir + "QEMU_EFI.img") ||
                FileUtils.isFileExists(AppConfig.basefiledir + "QEMU_VARS.img") ||
                FileUtils.isFileExists(AppConfig.basefiledir + "RELEASEX64_OVMF.fd") ||
                FileUtils.isFileExists(AppConfig.basefiledir + "RELEASEX64_OVMF_VARS.fd");
    }

    /**
     * Extracts the firmware this VM will actually be started with.
     *
     * @return true when every required file exists afterwards (or the VM does not use
     * the default BIOS, so nothing is required)
     */
    public static boolean extract(Context context, DataMainRoms vmConfig) {
        if (context == null || vmConfig == null) return false;
        if (!vmConfig.isUseDefaultBios) return true;

        String arch = normalizeArch(vmConfig.itemArch);
        if (arch.isEmpty()) arch = normalizeArch(MainSettingsManager.getArch(context));
        return extract(context, arch, vmConfig.isUseUefi);
    }

    /**
     * Kept for the existing call in StartVM, which only reaches this point when the VM
     * uses the default BIOS and passes the VM's own UEFI flag. The architecture is the
     * one MainStartVM selected for this VM. The global useDefaultBios/getuseUEFI
     * settings no longer override the VM's mode.
     *
     * @return true when every required file exists afterwards
     */
    public static boolean extract(Context context, boolean isUseUefi) {
        if (context == null) return false;
        return extract(context, normalizeArch(MainSettingsManager.getArch(context)), isUseUefi);
    }

    /**
     * @return true when every firmware file required for this architecture/mode exists
     * (and is non-empty) after extraction
     */
    public static boolean extract(Context context, String arch, boolean isUseUefi) {
        if (context == null) return false;
        String normalizedArch = normalizeArch(arch);
        if (normalizedArch.isEmpty()) normalizedArch = MainSettingsManager.X86_64_ARCH;

        if (AppConfig.basefiledir == null || AppConfig.basefiledir.isEmpty()) {
            Log.e(TAG, "extract: basefiledir is not set yet");
            return false;
        }
        if (!FileUtils.createDirectory(AppConfig.basefiledir)) {
            Log.e(TAG, "extract: cannot create " + AppConfig.basefiledir);
            return false;
        }

        String[] requiredFiles;
        switch (normalizedArch) {
            case MainSettingsManager.ARM64_ARCH:
                // ARM64 always boots through UEFI pflash in StartVM.
                requiredFiles = new String[]{"QEMU_EFI.img", "QEMU_VARS.img"};
                break;
            case MainSettingsManager.PPC_ARCH:
                // There is no PPC firmware asset: QEMU loads it from the pc-bios folder
                // of the installed QEMU data. Report honestly whether it is there
                // instead of pretending an extraction happened.
                File pcBios = new File(AppConfig.basefiledir, "pc-bios");
                if (!pcBios.isDirectory())
                    Log.e(TAG, "extract: pc-bios folder is missing: " + pcBios.getAbsolutePath());
                return pcBios.isDirectory();
            case MainSettingsManager.I386_ARCH:
                requiredFiles = isUseUefi
                        ? new String[]{"edk2-i386-code.fd", "edk2-i386-vars.fd"}
                        : new String[]{"bios-vectras.bin"};
                break;
            case MainSettingsManager.X86_64_ARCH:
            default:
                requiredFiles = isUseUefi
                        ? new String[]{"edk2-x86_64-code.fd", "edk2-x86_64-vars.fd"}
                        : new String[]{"bios-vectras.bin"};
                break;
        }

        boolean allPresent = true;
        for (String fileName : requiredFiles) {
            if (!ensureAssetFile(context, fileName)) allPresent = false;
        }
        return allPresent;
    }

    private static boolean ensureAssetFile(Context context, String fileName) {
        File target = new File(AppConfig.basefiledir, fileName);
        if (target.isFile() && target.length() > 0) return true;

        boolean copied = SetupFeatureCore.copyAssetToFile(
                context, "firmware/" + fileName, target.getAbsolutePath());
        if (!copied || !target.isFile() || target.length() == 0) {
            Log.e(TAG, "ensureAssetFile: could not extract " + fileName);
            // Do not leave a partial template behind: the next start would copy it
            // into a VM folder as if it were a valid vars/code image.
            if (target.exists() && target.length() == 0) FileUtils.delete(target);
            return false;
        }
        return true;
    }

    private static String normalizeArch(String arch) {
        if (arch == null) return "";
        String value = arch.trim();
        if (value.equalsIgnoreCase(MainSettingsManager.ARM64_ARCH)) return MainSettingsManager.ARM64_ARCH;
        if (value.equalsIgnoreCase(MainSettingsManager.X86_64_ARCH)) return MainSettingsManager.X86_64_ARCH;
        if (value.equalsIgnoreCase(MainSettingsManager.I386_ARCH) || value.equalsIgnoreCase("i386"))
            return MainSettingsManager.I386_ARCH;
        if (value.equalsIgnoreCase(MainSettingsManager.PPC_ARCH) || value.equalsIgnoreCase("PowerPC"))
            return MainSettingsManager.PPC_ARCH;
        return "";
    }

    /**
     * Checks the folder that was actually passed in (audit 45: the argument used to be
     * ignored and the shared templates were checked instead, so the reset option showed
     * up for VMs that had no vars copy of their own).
     */
    public static boolean isAVarFileExist(String folderPath) {
        if (folderPath == null || folderPath.isEmpty()) return false;
        for (String fileName : VARS_FILE_NAMES) {
            if (new File(folderPath, fileName).isFile()) return true;
        }
        return false;
    }

    /**
     * Deletes the vars copies inside one VM folder, which is what a UEFI BIOS reset for
     * that VM means. The shared templates in basefiledir are refused: deleting them
     * would reset every future VM and leave this VM's copy untouched.
     *
     * @return true when no vars file remains in the folder
     */
    public static boolean erase(String folderPath) {
        if (folderPath == null || folderPath.isEmpty()) return false;

        try {
            if (AppConfig.basefiledir != null && !AppConfig.basefiledir.isEmpty()
                    && new File(folderPath).getCanonicalPath()
                            .equals(new File(AppConfig.basefiledir).getCanonicalPath())) {
                Log.w(TAG, "erase: refusing to delete the shared firmware templates");
                return false;
            }
        } catch (IOException e) {
            Log.e(TAG, "erase: ", e);
            return false;
        }

        boolean allGone = true;
        for (String fileName : VARS_FILE_NAMES) {
            File varsFile = new File(folderPath, fileName);
            if (varsFile.exists() && !FileUtils.delete(varsFile)) allGone = false;
            if (varsFile.exists()) allGone = false;
        }
        return allGone;
    }

    /**
     * Compatibility entry point for the existing reset button, which does not pass the
     * VM folder. It must not delete the shared templates (the old behaviour) and it must
     * not guess between several VMs: the reset option is only shown for a VM that has a
     * vars copy, so when exactly one VM folder holds one, that is the VM being reset.
     * With zero or several candidates nothing is deleted and the caller should switch
     * to {@link #erase(String)} with VmFileManager.getPath(vmID).
     *
     * @return true when a VM vars copy was erased
     */
    public static boolean erase() {
        File vmFolder = new File(AppConfig.vmFolder);
        File[] children = vmFolder.listFiles();
        if (children == null) return false;

        File candidate = null;
        for (File child : children) {
            if (!child.isDirectory()) continue;
            if (!isAVarFileExist(child.getAbsolutePath())) continue;
            if (candidate != null) {
                Log.w(TAG, "erase: several VMs have vars copies, refusing to guess; "
                        + "call erase(folderPath) for the selected VM");
                return false;
            }
            candidate = child;
        }

        if (candidate == null) return false;
        return erase(candidate.getAbsolutePath());
    }
}
