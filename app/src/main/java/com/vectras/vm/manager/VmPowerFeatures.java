package com.vectras.vm.manager;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.vectras.qemu.Config;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.R;
import com.vectras.vm.VMManager;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.UniversalPickerDialog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.Callable;

/**
 * The dialogs behind the power features (snapshot, automatic boot, SSH, crash diagnosis). They are
 * shared between the stopped VM options sheet and the running VM controller so both entry points
 * behave the same.
 */
public class VmPowerFeatures {

    /**
     * Note appended wherever a boot snapshot is shown. The boot path consumes it once the VM
     * has actually started with it (see {@link SnapshotManager#consumeBootSnapshot}), so it
     * loads on the next boot only and is then cleared automatically instead of rolling the VM
     * back on every boot.
     */
    private static final String BOOT_SNAPSHOT_ONE_SHOT_NOTE =
            "\n\nThe snapshot is loaded once, on the next boot only. After that boot starts, "
                    + "this setting is cleared automatically.";

    private static String bootSnapshotWarning(@NonNull Activity activity, @NonNull DataMainRoms config) {
        return "\n\n" + activity.getString(R.string.snapshot_boot_tag, config.bootSnapshot)
                + BOOT_SNAPSHOT_ONE_SHOT_NOTE;
    }

    public static void showSnapshotDialog(@NonNull Activity activity, @NonNull DataMainRoms config) {
        boolean supported = SnapshotManager.isSupported(config);
        boolean running = SnapshotManager.isRunning(config.vmID);

        // Turning a boot snapshot off must always be reachable. It used to sit behind the
        // qcow2 check, so a VM whose disk stopped qualifying kept its one-shot snapshot armed
        // with no way to disarm it from here.
        if (SnapshotManager.isBootSnapshotSet(config) && (!supported || !running)) {
            String message = activity.getString(supported
                    ? R.string.snapshot_only_while_running
                    : R.string.snapshot_requires_qcow2);
            message += bootSnapshotWarning(activity, config);
            DialogUtils.twoDialog(activity,
                    activity.getString(R.string.quick_snapshot),
                    message,
                    activity.getString(R.string.snapshot_boot_disabled),
                    activity.getString(R.string.cancel),
                    true,
                    R.drawable.save_24px,
                    true,
                    () -> {
                        SnapshotManager.clearBootSnapshot(config);
                        Toast.makeText(activity, R.string.done, Toast.LENGTH_SHORT).show();
                    },
                    null,
                    null);
            return;
        }

        if (!supported) {
            DialogUtils.oneDialog(
                    activity,
                    activity.getString(R.string.quick_snapshot),
                    activity.getString(R.string.snapshot_requires_qcow2),
                    activity.getString(R.string.ok),
                    true,
                    R.drawable.warning_48px,
                    true,
                    null,
                    null);
            return;
        }

        if (!running) {
            DialogUtils.oneDialog(activity, activity.getString(R.string.quick_snapshot),
                    activity.getString(R.string.snapshot_only_while_running), R.drawable.save_24px);
            return;
        }

        if (SnapshotManager.isBootSnapshotSet(config)) {
            DialogUtils.threeDialog(activity,
                    activity.getString(R.string.quick_snapshot),
                    activity.getString(R.string.quick_snapshot_note) + bootSnapshotWarning(activity, config),
                    activity.getString(R.string.snapshot_save_now),
                    activity.getString(R.string.snapshot_list),
                    activity.getString(R.string.snapshot_boot_disabled),
                    true,
                    R.drawable.save_24px,
                    true,
                    () -> saveQuickSnapshot(activity, config),
                    () -> showSnapshotList(activity, config),
                    () -> {
                        SnapshotManager.clearBootSnapshot(config);
                        Toast.makeText(activity, R.string.done, Toast.LENGTH_SHORT).show();
                    },
                    null);
            return;
        }

        DialogUtils.twoDialog(activity,
                activity.getString(R.string.quick_snapshot),
                activity.getString(R.string.quick_snapshot_note),
                activity.getString(R.string.snapshot_save_now),
                activity.getString(R.string.snapshot_list),
                true,
                R.drawable.save_24px,
                true,
                () -> saveQuickSnapshot(activity, config),
                () -> showSnapshotList(activity, config),
                null);
    }

    /** Runs a QMP call away from the UI thread; it opens a socket and waits for QEMU to answer. */
    private static <T> void runAsync(@NonNull Activity activity, @NonNull Callable<T> work,
                                     @NonNull SnapshotCallback<T> callback) {
        new Thread(() -> {
            T value = null;
            boolean failed = false;
            try {
                value = work.call();
            } catch (Exception e) {
                failed = true;
            }

            T finalValue = value;
            boolean finalFailed = failed;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                callback.onDone(finalValue, finalFailed);
            });
        }).start();
    }

    private interface SnapshotCallback<T> {
        void onDone(T value, boolean failed);
    }

    private static void saveQuickSnapshot(@NonNull Activity activity, @NonNull DataMainRoms config) {
        runAsync(activity, () -> SnapshotManager.save(SnapshotManager.QUICK_TAG, config.vmID), (error, failed) -> {
            if (failed) {
                DialogUtils.oneDialog(activity,
                        activity.getString(R.string.snapshot_save_failed),
                        activity.getString(R.string.snapshot_list_failed),
                        R.drawable.error_96px);
                return;
            }

            if (error != null) {
                DialogUtils.oneDialog(activity,
                        activity.getString(R.string.snapshot_save_failed),
                        error,
                        R.drawable.error_96px);
                return;
            }

            DialogUtils.twoDialog(activity,
                    activity.getString(R.string.snapshot_saved),
                    activity.getString(R.string.quick_snapshot_note) + BOOT_SNAPSHOT_ONE_SHOT_NOTE,
                    activity.getString(R.string.snapshot_boot_enabled),
                    activity.getString(R.string.close),
                    true,
                    R.drawable.check_24px,
                    true,
                    () -> {
                        config.bootSnapshot = SnapshotManager.QUICK_TAG;
                        VMManager.replaceToVMList(-1, config.vmID, config);
                        Toast.makeText(activity, R.string.done, Toast.LENGTH_SHORT).show();
                    },
                    null,
                    null);
        });
    }

    private static void showSnapshotList(@NonNull Activity activity, @NonNull DataMainRoms config) {
        runAsync(activity, () -> SnapshotManager.list(config.vmID),
                (ArrayList<SnapshotManager.Snapshot> snapshots, boolean failed) ->
                        showSnapshotListResult(activity, config, failed ? null : snapshots));
    }

    private static void showSnapshotListResult(@NonNull Activity activity, @NonNull DataMainRoms config,
                                               ArrayList<SnapshotManager.Snapshot> snapshots) {
        if (snapshots == null) {
            DialogUtils.oneDialog(activity,
                    activity.getString(R.string.quick_snapshot),
                    activity.getString(R.string.snapshot_list_failed),
                    R.drawable.error_96px);
            return;
        }

        if (snapshots.isEmpty()) {
            DialogUtils.oneDialog(activity,
                    activity.getString(R.string.snapshot_list),
                    activity.getString(R.string.snapshot_none),
                    R.drawable.save_24px);
            return;
        }

        ArrayList<HashMap<String, Object>> items = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < snapshots.size(); i++) {
            HashMap<String, Object> item = new HashMap<>();
            item.put("name", snapshots.get(i).tag);
            item.put("value", snapshots.get(i).tag);
            items.add(item);
            if (snapshots.get(i).tag.equals(config.bootSnapshot)) selected = i;
        }

        int finalSelected = selected;
        UniversalPickerDialog.show(activity, items, finalSelected, (position, name, value) ->
                showSnapshotActions(activity, config, value), activity.getString(R.string.snapshot_list));
    }

    private static void showSnapshotActions(@NonNull Activity activity, @NonNull DataMainRoms config, @NonNull String tag) {
        DialogUtils.threeDialog(activity,
                tag,
                activity.getString(R.string.quick_snapshot_note) + BOOT_SNAPSHOT_ONE_SHOT_NOTE,
                activity.getString(R.string.snapshot_boot_enabled),
                activity.getString(R.string.snapshot_delete),
                activity.getString(R.string.close),
                true,
                R.drawable.save_24px,
                true,
                () -> {
                    config.bootSnapshot = tag;
                    VMManager.replaceToVMList(-1, config.vmID, config);
                    Toast.makeText(activity, R.string.done, Toast.LENGTH_SHORT).show();
                },
                () -> runAsync(activity, () -> SnapshotManager.delete(tag, config.vmID), (error, failed) -> {
                    if (failed) {
                        DialogUtils.oneDialog(activity, activity.getString(R.string.snapshot_delete),
                                activity.getString(R.string.snapshot_list_failed), R.drawable.error_96px);
                        return;
                    }
                    if (error != null) {
                        DialogUtils.oneDialog(activity, activity.getString(R.string.snapshot_delete), error, R.drawable.error_96px);
                        return;
                    }
                    if (tag.equals(config.bootSnapshot)) {
                        SnapshotManager.clearBootSnapshot(config);
                    }
                    Toast.makeText(activity, R.string.snapshot_deleted, Toast.LENGTH_SHORT).show();
                }),
                null,
                null);
    }

    public static void showAutoStartDialog(@NonNull Activity activity, @NonNull DataMainRoms config) {
        boolean enabled = AutoStartManager.isAutoStart(activity, config.vmID);

        DialogUtils.twoDialog(activity,
                activity.getString(R.string.auto_start_vm),
                activity.getString(R.string.auto_start_vm_note),
                activity.getString(enabled ? R.string.auto_start_disabled_button : R.string.auto_start_enabled_button),
                activity.getString(R.string.cancel),
                true,
                R.drawable.power_settings_new_24px,
                true,
                () -> {
                    boolean nowEnabled = AutoStartManager.toggle(activity, config.vmID);
                    Toast.makeText(activity,
                            nowEnabled ? R.string.auto_start_enabled : R.string.auto_start_disabled,
                            Toast.LENGTH_SHORT).show();
                },
                null,
                null);
    }

    /**
     * Index 0 of the network card list is "None". Without a card the QEMU command line gets no
     * netdev at all, so hostfwd silently does not exist while the UI said SSH was on.
     */
    private static boolean hasNetworkCard(@NonNull DataMainRoms config) {
        return config.networkCard > 0;
    }

    /** Default card to offer when SSH is turned on for a VM with no network card. */
    private static int defaultNetworkCard(@NonNull DataMainRoms config) {
        // ListManager.networkCards order: 3 = Intel E1000, 17 = virtio-net-pci (ARM64).
        return MainSettingsManager.ARM64_ARCH.equals(config.itemArch) ? 17 : 3;
    }

    public static void showSshDialog(@NonNull Activity activity, @NonNull DataMainRoms config) {
        int port = SshManager.getPortForUi(activity, config);
        String command = SshManager.buildCommand(port, SshManager.DEFAULT_USER);

        String message = activity.getString(config.sshForward ? R.string.ssh_forwarding_on : R.string.ssh_forwarding_off)
                + "\n\n" + command
                + "\n\n" + activity.getString(R.string.ssh_forwarding_note);
        if (!hasNetworkCard(config)) {
            message += "\n\nThis VM has no network card, so SSH forwarding cannot work until one is selected.";
        }

        DialogUtils.threeDialog(activity,
                activity.getString(R.string.ssh_forwarding),
                message,
                activity.getString(config.sshForward ? R.string.turn_off : R.string.turn_on),
                activity.getString(R.string.copy),
                activity.getString(R.string.ssh_open_terminal),
                true,
                R.drawable.terminal_24px,
                true,
                () -> toggleSsh(activity, config, port),
                () -> SshManager.copyCommand(activity, port, SshManager.DEFAULT_USER),
                () -> SshManager.openInApp(activity, port, SshManager.DEFAULT_USER),
                null);
    }

    private static void toggleSsh(@NonNull Activity activity, @NonNull DataMainRoms config, int port) {
        boolean enable = !config.sshForward;

        if (enable && !hasNetworkCard(config)) {
            DialogUtils.twoDialog(activity,
                    activity.getString(R.string.ssh_forwarding),
                    "This VM has no network card, so there is nothing to forward SSH through. "
                            + "Select a default network card and turn SSH forwarding on?",
                    activity.getString(R.string.turn_on),
                    activity.getString(R.string.cancel),
                    true,
                    R.drawable.warning_48px,
                    true,
                    () -> {
                        config.networkCard = defaultNetworkCard(config);
                        applySshToggle(activity, config, port, true);
                    },
                    null,
                    null);
            return;
        }

        applySshToggle(activity, config, port, enable);
    }

    private static void applySshToggle(@NonNull Activity activity, @NonNull DataMainRoms config,
                                       int port, boolean enable) {
        boolean isRunning = VMManager.isVMRunning(config.vmID);

        // Never re-resolve the port of a running VM: its own forwarding rule occupies the port,
        // so probing reported it as taken and saved port+1 on every toggle. Turning SSH off
        // also keeps the configured port for the next time.
        if (!enable || isRunning) {
            SshManager.saveConfig(config, enable, port);
            showSshToggleResult(activity, enable, port, isRunning);
            return;
        }

        // Probing the port opens sockets, so it cannot run on the UI thread.
        runAsync(activity, () -> SshManager.resolvePort(port), (resolvedPort, failed) -> {
            int resolved = failed || resolvedPort == null ? -1 : resolvedPort;
            if (resolved <= 0) {
                // No free port: keep SSH off instead of saving it as on with an unusable port.
                SshManager.saveConfig(config, false, resolved);
                DialogUtils.oneDialog(activity,
                        activity.getString(R.string.ssh_forwarding),
                        "No free port was found near " + port + ", so SSH forwarding stays off.",
                        R.drawable.warning_48px);
                return;
            }

            SshManager.saveConfig(config, true, resolved);
            showSshToggleResult(activity, true, resolved, false);
        });
    }

    private static void showSshToggleResult(@NonNull Activity activity, boolean enable,
                                            int port, boolean isRunning) {
        String toast = enable
                ? activity.getString(R.string.ssh_forwarding_on) + " \u00b7 " + port
                : activity.getString(R.string.ssh_forwarding_off);
        Toast.makeText(activity, toast, Toast.LENGTH_SHORT).show();

        // The forwarding rule lives in the QEMU command line of the running VM, so a
        // change is only in effect after the next boot. Saying so avoids reporting a
        // setting as active while the old rule is still the one being used.
        if (isRunning) {
            DialogUtils.oneDialog(activity,
                    activity.getString(R.string.ssh_forwarding),
                    activity.getString(R.string.ssh_forwarding_restart_required),
                    R.drawable.warning_48px);
        }
    }

    public static void showDiagnosisDialog(@NonNull Activity activity, @NonNull DataMainRoms config) {
        String log = "";
        try {
            String logPath = VmFileManager.getLog(activity, config.vmID);
            if (FileUtils.isFileExists(logPath)) log = FileUtils.readAFile(logPath);
        } catch (Exception ignored) {
            // A missing or unreadable log is reported below, it must not close the dialog path.
        }

        if (log.trim().isEmpty()) {
            DialogUtils.oneDialog(activity,
                    activity.getString(R.string.qemu_diagnosis),
                    activity.getString(R.string.qemu_diagnosis_no_log),
                    R.drawable.round_terminal_24);
            return;
        }

        // Only the log of this VM is read, so the global error flag of another VM says nothing here.
        int status = Config.vmID.equals(config.vmID) && VMManager.isQemuStopedWithError ? 1 : 0;
        String summary = QemuDiagnostics.summarize(activity, log, status);
        if (summary.trim().isEmpty()) summary = activity.getString(R.string.qemu_diagnosis_no_cause);

        final String finalSummary = summary;

        DialogUtils.twoDialog(activity,
                activity.getString(R.string.qemu_diagnosis),
                summary,
                activity.getString(R.string.copy),
                activity.getString(R.string.close),
                true,
                R.drawable.round_terminal_24,
                true,
                () -> com.vectras.vm.utils.ClipboardUltils.copyToClipboard(activity, finalSummary),
                null,
                null);
    }

    /** Small helper used by the SSH dialog when a custom user name is needed later. */
    @NonNull
    public static EditText createPortField(@NonNull Context context, int port) {
        EditText editText = new EditText(context);
        editText.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        editText.setText(String.valueOf(port));
        editText.setSelection(editText.getText().length());
        editText.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        editText.setVisibility(View.VISIBLE);
        return editText;
    }
}
