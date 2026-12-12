package com.vectras.vm.manager;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.qemu.Config;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.qemu.utils.QmpClient;
import com.vectras.vm.VMManager;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.utils.FileUtils;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Locale;

/**
 * QEMU internal snapshots (savevm / loadvm / delvm) on qcow2 disks.
 *
 * Saving and listing needs a running VM because the commands are sent over QMP. Loading a snapshot
 * at boot is a command line option, so it goes through {@link DataMainRoms#bootSnapshot} and
 * {@link com.vectras.vm.StartVM}.
 *
 * Every command names its VM: the QMP socket is per VM, and going through the global
 * {@link Config#vmID} sent savevm/delvm to whichever VM happened to be running.
 */
public class SnapshotManager {

    public static final String TAG = "SnapshotManager";
    public static final String QUICK_TAG = "neovm-quick";
    private static final byte[] QCOW2_MAGIC = {'Q', 'F', 'I', (byte) 0xfb};

    public static class Snapshot {
        public final String id;
        public final String tag;
        public final String info;

        Snapshot(String id, String tag, String info) {
            this.id = id;
            this.tag = tag;
            this.info = info;
        }
    }

    /**
     * A disk can hold internal snapshots only when its format is qcow2. The file header decides
     * whenever the file can be read; the name is only a fallback for paths that are not plain
     * files here (a content URI the distro resolves), never an override for a readable file
     * whose header says otherwise.
     */
    public static boolean isQcow2(@Nullable String path) {
        if (path == null || path.trim().isEmpty()) return false;
        String trimmed = path.trim();
        File file = new File(trimmed);

        if (!file.isFile()) {
            // A missing plain file is not a qcow2 disk. A content URI is not a file at all from
            // here, so its name is the only evidence available.
            return trimmed.contains("://") && hasQcow2Name(trimmed);
        }

        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            if (raf.length() < QCOW2_MAGIC.length) return false;
            byte[] magic = new byte[QCOW2_MAGIC.length];
            raf.readFully(magic);
            for (int i = 0; i < QCOW2_MAGIC.length; i++) {
                if (magic[i] != QCOW2_MAGIC[i]) return false;
            }
            return true;
        } catch (Exception e) {
            Log.d(TAG, "isQcow2: " + e.getMessage());
            return hasQcow2Name(trimmed);
        }
    }

    private static boolean hasQcow2Name(@NonNull String path) {
        String name = path.toLowerCase(Locale.ROOT);
        int query = name.indexOf('?');
        if (query >= 0) name = name.substring(0, query);
        int fragment = name.indexOf('#');
        if (fragment >= 0) name = name.substring(0, fragment);
        return name.endsWith(".qcow2");
    }

    private static boolean isSet(@Nullable String path) {
        return path != null && !path.trim().isEmpty();
    }

    /**
     * QEMU refuses savevm unless every writable block device can hold a snapshot, so checking
     * only the main disk reported support for VMs that then failed at save time. Read-only
     * CD-ROM images do not block it and are not checked. Drives added through the free-form
     * extra parameters cannot be seen from the config and are not checked either; a save that
     * QEMU rejects for one of those is still reported as a failure by {@link #save}.
     */
    public static boolean isSupported(@Nullable DataMainRoms config) {
        if (config == null) return false;

        if (!isQcow2(config.itemPath)) return false;
        if (isSet(config.hd1) && !isQcow2(config.hd1)) return false;

        // Floppy images are attached writable and are raw.
        if (isSet(config.fda) || isSet(config.fdb)) return false;

        // The shared folder is a writable fat: raw drive.
        if (config.sharedFolder) return false;

        // UEFI variables live on a writable raw pflash drive. ARM64 always gets one with the
        // default BIOS; x86 only in UEFI mode. PPC has no pflash vars drive here.
        if (config.isUseDefaultBios) {
            String arch = config.itemArch == null ? "" : config.itemArch.trim();
            if (MainSettingsManager.ARM64_ARCH.equals(arch)) return false;
            if (config.isUseUefi && !MainSettingsManager.PPC_ARCH.equals(arch)) return false;
        }

        return true;
    }

    public static boolean isRunning() {
        return !Config.vmID.isEmpty() && VMManager.isVMRunning(Config.vmID);
    }

    /**
     * True when this VM's QMP socket exists. An empty vmId is not "the running VM": falling back
     * to the global {@link Config#vmID} is what applied snapshots to the wrong VM.
     */
    public static boolean isRunning(@Nullable String vmId) {
        if (vmId == null || vmId.trim().isEmpty()) return false;
        return VMManager.isVMRunning(vmId);
    }

    /**
     * A snapshot command may only run against a named, running VM. In external QMP mode there is
     * no local socket file to check, so {@link QmpSender} guards the VM identity there instead.
     */
    private static boolean canCommand(@Nullable String vmId) {
        if (vmId == null || vmId.trim().isEmpty()) return false;
        return QmpClient.allow_external || isRunning(vmId);
    }

    /**
     * Saves the running VM state. Returns null on success, otherwise the error QEMU gave.
     * Success is only reported once the tag shows up in {@code info snapshots}: savevm answering
     * with an empty return, or not answering at all, used to be reported as a saved snapshot and
     * then wired up as the boot snapshot of a VM that had nothing to load.
     */
    @Nullable
    public static String save(@NonNull String tag, @Nullable String vmId) {
        if (!canCommand(vmId)) return QmpSender.SEND_FAILED_MESSAGE.trim();

        String safeTag = normalizeTag(tag);
        String response = QmpSender.send("savevm " + safeTag, vmId);
        if (!QmpSender.isSuccess(response)) {
            Log.e(TAG, "save: " + response);
            return response.trim();
        }

        ArrayList<Snapshot> snapshots = list(vmId);
        if (snapshots != null) {
            for (Snapshot snapshot : snapshots) {
                if (safeTag.equals(snapshot.tag)) return null;
            }
        }

        Log.e(TAG, "save: tag " + safeTag + " not present after savevm");
        return QmpSender.SEND_FAILED_MESSAGE.trim();
    }

    /** Kept for existing callers; new code should name the VM. */
    @Nullable
    public static String save(@NonNull String tag) {
        return save(tag, Config.vmID);
    }

    /**
     * Lists the snapshots present on the disks. Returns null when the VM is not running or the
     * command failed; an empty list means QEMU answered and there really are none. An error line
     * or an empty reply is a failure, not a snapshot row and not an empty list.
     */
    @Nullable
    public static ArrayList<Snapshot> list(@Nullable String vmId) {
        if (!canCommand(vmId)) return null;

        String response = QmpSender.send("info snapshots", vmId);
        if (response == null || response.trim().isEmpty()) return null;
        if (QmpSender.SEND_FAILED_MESSAGE.trim().equals(response.trim())) return null;

        ArrayList<Snapshot> result = new ArrayList<>();
        boolean sawNoSnapshot = false;
        boolean sawUnparsedLine = false;
        String[] lines = response.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.startsWith("List of snapshots")) continue;
            if (trimmed.startsWith("ID")) continue;
            if (trimmed.startsWith("--")) continue;
            if (trimmed.startsWith("There is no snapshot")) {
                sawNoSnapshot = true;
                continue;
            }
            // The human monitor reports failures as "Error: ..." text inside a successful QMP
            // return, so it has to be recognised here rather than parsed as a snapshot.
            if (trimmed.startsWith("Error")) return null;

            String[] parts = trimmed.split("\\s+");
            if (parts.length < 2 || !parts[0].matches("\\d+")) {
                sawUnparsedLine = true;
                continue;
            }

            String id = parts[0];
            String tag = parts[1];
            if (tag.isEmpty()) {
                sawUnparsedLine = true;
                continue;
            }

            result.add(new Snapshot(id, tag, trimmed));
        }

        if (result.isEmpty() && sawUnparsedLine && !sawNoSnapshot) return null;
        return result;
    }

    /** Kept for existing callers; new code should name the VM. */
    @Nullable
    public static ArrayList<Snapshot> list() {
        return list(Config.vmID);
    }

    /** Returns null on success, otherwise the error QEMU gave. */
    @Nullable
    public static String delete(@NonNull String tag, @Nullable String vmId) {
        if (!canCommand(vmId)) return QmpSender.SEND_FAILED_MESSAGE.trim();

        String response = QmpSender.send("delvm " + normalizeTag(tag), vmId);
        if (QmpSender.isSuccess(response)) return null;

        Log.e(TAG, "delete: " + response);
        return response.trim();
    }

    /** Kept for existing callers; new code should name the VM. */
    @Nullable
    public static String delete(@NonNull String tag) {
        return delete(tag, Config.vmID);
    }

    @NonNull
    public static String normalizeTag(@Nullable String tag) {
        String value = tag == null ? "" : tag.trim();
        if (value.isEmpty()) return QUICK_TAG;
        // The tag is sent through the human monitor, which splits on whitespace and honours quotes,
        // so only characters a snapshot name may contain are kept.
        value = value.replaceAll("[^A-Za-z0-9._-]", "-");
        value = value.replaceAll("-{2,}", "-");
        if (value.replace("-", "").isEmpty()) return QUICK_TAG;
        return value;
    }

    public static boolean isBootSnapshotSet(@Nullable DataMainRoms config) {
        return config != null && config.bootSnapshot != null && !config.bootSnapshot.trim().isEmpty();
    }

    /**
     * One-shot boot snapshot: clears and persists {@link DataMainRoms#bootSnapshot} and returns
     * the tag that was set, or null when none was. The boot path calls this only after the VM
     * has actually started with {@code -loadvm}, so the snapshot loads once and the following
     * boots start normally. Calling it before QEMU is up would drop the snapshot load on a
     * failed start; leaving it armed until the start is confirmed keeps it available for a
     * retry instead.
     */
    @Nullable
    public static String consumeBootSnapshot(@Nullable DataMainRoms config) {
        if (!isBootSnapshotSet(config)) return null;
        String tag = normalizeTag(config.bootSnapshot);
        config.bootSnapshot = "";
        VMManager.replaceToVMList(-1, config.vmID, config);
        return tag;
    }

    /** Turns the boot snapshot off and persists it, whatever the disk format or run state. */
    public static void clearBootSnapshot(@Nullable DataMainRoms config) {
        if (config == null) return;
        config.bootSnapshot = "";
        VMManager.replaceToVMList(-1, config.vmID, config);
    }

    /**
     * True when the log line at the end of this file still exists, used only for the UI note.
     */
    public static boolean hasDiskFile(@Nullable String path) {
        return path != null && !path.isEmpty() && FileUtils.isFileExists(path);
    }
}
