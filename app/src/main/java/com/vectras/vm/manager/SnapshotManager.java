package com.vectras.vm.manager;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.qemu.Config;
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

    /** A disk can hold internal snapshots only when its format is qcow2. */
    public static boolean isQcow2(@Nullable String path) {
        if (path == null || path.trim().isEmpty()) return false;
        File file = new File(path);
        if (!file.isFile()) return false;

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
            // Reading can fail on a content uri that only the distro can see; fall back to the name.
            return file.getName().toLowerCase(Locale.ROOT).endsWith(".qcow2");
        }
    }

    /** The main disk decides: QEMU needs every writable disk to be qcow2 for an internal snapshot. */
    public static boolean isSupported(@Nullable DataMainRoms config) {
        if (config == null) return false;

        if (!isQcow2(config.itemPath)) return false;
        if (config.hd1 != null && !config.hd1.isEmpty() && !isQcow2(config.hd1)) return false;

        return true;
    }

    public static boolean isRunning() {
        return !Config.vmID.isEmpty() && VMManager.isVMRunning(Config.vmID);
    }

    /**
     * The QMP socket is per VM, so a snapshot command only reaches the VM it names. Checking the
     * global {@link Config#vmID} reported another running VM as this one and then sent savevm,
     * info snapshots and delvm to that other VM.
     */
    public static boolean isRunning(@Nullable String vmId) {
        if (vmId == null || vmId.trim().isEmpty()) return isRunning();
        return VMManager.isVMRunning(vmId);
    }

    /**
     * Saves the running VM state. Returns null on success, otherwise the error QEMU gave.
     */
    @Nullable
    public static String save(@NonNull String tag) {
        String safeTag = normalizeTag(tag);
        String response = QmpSender.send("savevm " + safeTag);
        if (QmpSender.isSuccess(response)) return null;

        Log.e(TAG, "save: " + response);
        return response.trim();
    }

    /**
     * Lists the snapshots present on the disks. Returns null when the VM is not running or the
     * command failed.
     */
    @Nullable
    public static ArrayList<Snapshot> list() {
        String response = QmpSender.send("info snapshots");
        if (response == null || QmpSender.SEND_FAILED_MESSAGE.equals(response)) return null;
        if (response.trim().isEmpty()) return new ArrayList<>();

        ArrayList<Snapshot> result = new ArrayList<>();
        String[] lines = response.split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.startsWith("List of snapshots")) continue;
            if (trimmed.startsWith("ID")) continue;
            if (trimmed.startsWith("There is no snapshot")) continue;
            if (trimmed.startsWith("--")) continue;

            String[] parts = trimmed.split("\\s+");
            if (parts.length < 2) continue;

            String id = parts[0];
            String tag = parts[1];
            if (tag.isEmpty()) continue;

            result.add(new Snapshot(id, tag, trimmed));
        }
        return result;
    }

    /** Returns null on success, otherwise the error QEMU gave. */
    @Nullable
    public static String delete(@NonNull String tag) {
        String response = QmpSender.send("delvm " + normalizeTag(tag));
        if (QmpSender.isSuccess(response)) return null;

        Log.e(TAG, "delete: " + response);
        return response.trim();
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
     * True when the log line at the end of this file still exists, used only for the UI note.
     */
    public static boolean hasDiskFile(@Nullable String path) {
        return path != null && !path.isEmpty() && FileUtils.isFileExists(path);
    }
}
