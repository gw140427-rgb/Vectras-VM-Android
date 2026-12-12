package com.vectras.vm.manager;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.vectras.qemu.Config;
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

    public static void showSnapshotDialog(@NonNull Activity activity, @NonNull DataMainRoms config) {
        if (!SnapshotManager.isSupported(config)) {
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

        if (!SnapshotManager.isRunning(config.vmID)) {
            String message = activity.getString(R.string.snapshot_only_while_running);
            if (SnapshotManager.isBootSnapshotSet(config)) {
                message += "\n\n" + activity.getString(R.string.snapshot_boot_tag, config.bootSnapshot);
                DialogUtils.twoDialog(activity,
                        activity.getString(R.string.quick_snapshot),
                        message,
                        activity.getString(R.string.snapshot_boot_disabled),
                        activity.getString(R.string.cancel),
                        true,
                        R.drawable.save_24px,
                        true,
                        () -> {
                            config.bootSnapshot = "";
                            VMManager.replaceToVMList(-1, config.vmID, config);
                            Toast.makeText(activity, R.string.done, Toast.LENGTH_SHORT).show();
                        },
                        null,
                        null);
            } else {
                DialogUtils.oneDialog(activity, activity.getString(R.string.quick_snapshot), message, R.drawable.save_24px);
            }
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
        runAsync(activity, () -> SnapshotManager.save(SnapshotManager.QUICK_TAG), (error, failed) -> {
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
                    activity.getString(R.string.quick_snapshot_note),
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
        runAsync(activity, SnapshotManager::list,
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
                activity.getString(R.string.quick_snapshot_note),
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
                () -> runAsync(activity, () -> SnapshotManager.delete(tag), (error, failed) -> {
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
                        config.bootSnapshot = "";
                        VMManager.replaceToVMList(-1, config.vmID, config);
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

    public static void showSshDialog(@NonNull Activity activity, @NonNull DataMainRoms config) {
        int port = SshManager.getPortForUi(activity, config);
        String command = SshManager.buildCommand(port, SshManager.DEFAULT_USER);

        String message = activity.getString(config.sshForward ? R.string.ssh_forwarding_on : R.string.ssh_forwarding_off)
                + "\n\n" + command
                + "\n\n" + activity.getString(R.string.ssh_forwarding_note);

        DialogUtils.threeDialog(activity,
                activity.getString(R.string.ssh_forwarding),
                message,
                activity.getString(config.sshForward ? R.string.turn_off : R.string.turn_on),
                activity.getString(R.string.copy),
                activity.getString(R.string.ssh_open_terminal),
                true,
                R.drawable.terminal_24px,
                true,
                () -> {
                    boolean enable = !config.sshForward;
                    boolean isRunning = VMManager.isVMRunning(config.vmID);

                    // Probing the port opens sockets, so it cannot run on the UI thread.
                    runAsync(activity, () -> SshManager.resolvePort(port), (resolvedPort, failed) -> {
                        int resolved = failed || resolvedPort == null ? port : resolvedPort;
                        SshManager.saveConfig(config, enable, resolved);

                        String toast = enable
                                ? activity.getString(R.string.ssh_forwarding_on) + " · " + resolved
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
                    });
                },
                () -> SshManager.copyCommand(activity, port, SshManager.DEFAULT_USER),
                () -> SshManager.openInApp(activity, port, SshManager.DEFAULT_USER),
                null);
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
