package com.vectras.vm.main.core;

import static android.os.Build.VERSION.SDK_INT;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import com.vectras.qemu.Config;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.qemu.MainVNCActivity;
import com.vectras.vm.MainService;
import com.vectras.vm.R;
import com.vectras.vm.StartVM;
import com.vectras.vm.VMManager;
import com.vectras.vm.crashtracker.CrashTrackerUtils;
import com.vectras.vm.logger.VectrasStatus;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.manager.QmpSender;
import com.vectras.vm.manager.VmFileManager;
import com.vectras.vm.manager.VmAudioManager;
import com.vectras.vm.settings.ExternalVNCSettingsActivity;
import com.vectras.vm.utils.DeviceUtils;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.NetworkUtils;
import com.vectras.vm.utils.PackageUtils;
import com.vectras.vm.utils.ServiceUtils;

import java.io.File;

public class MainStartVM {
    public static final String TAG = "HomeStartVM";
    public static final String TAG_FINISHED_WITHOUT_ERROR = "This VM has shut down.";
    public static boolean skipIDEwithARM64DialogInStartVM = false;
    public static boolean breakNow = false;
    public static final Handler handlerForLaunch = new Handler(Looper.getMainLooper());
    public static Runnable tickForLaunch = null;

    public static boolean forceDisableMigrate = false;
    public static String lastVMName = "";
    public static String lastEnv = "";
    public static String lastVMID = "";
    public static String lastThumbnailFile = "";
    public static String pendingVMName = "";
    public static String pendingEnv = "";
    public static String pendingVMID = "";
    public static String pendingThumbnailFile = "";
    public static boolean isLaunchFromPending = false;
    public static String runCommandFormat = "%s";
    // Set only for the xterm launch: the command is wrapped in startVm() once the real
    // env is known, so it can be shell-quoted as one argument instead of interpolated
    // into a double-quoted bash -c string.
    private static String xtermLogFilePath = null;

    private static StartVmDialog dialog;

    public static final int PENDDING_EMPTY = -1;

    public static final int STARTED_VM = 0;
    public static final int STARTED_VM_READY_RUNNING = 1;

    public static final int ERROR_VM = 10;
    public static final int ERROR_BREAK = 11;
    public static final int ERROR_INVALID_VM_ID = 12;
    public static final int ERROR_MAKE_TEMP_FOLDER = 13;
    public static final int ERROR_UNSAFE_COMMAND = 14;
    public static final int ERROR_ACCEL = 15;
    public static final int ERROR_VNC_TCP_PORT = 16;
    public static final int ERROR_SHARED_FOLDER = 17;
    public static final int ERROR_RESUME = 18;
    public static final int ERROR_EMPTY_ENV = 19;
    public static final int ERROR_LAUNCH_TIMEOUT = 20;

    // Upper bounds so a QEMU that dies silently, or a migration that never finishes,
    // cannot leave the launch dialog spinning forever.
    private static final long LAUNCH_TIMEOUT_MS = 120_000;
    private static final long MIGRATE_TIMEOUT_MS = 120_000;

    public interface MainStartVMCallback {
        void onStarted(int statusCode, String message);
        void onError(int errorCode, String message);
    }

    public static void startNow(Activity activity, DataMainRoms vmConfig) {
        breakNow = false;

        // Fix the vmID before the env is generated: the QMP socket path baked into the
        // env and the socket the launch tick waits for must be the same one.
        if (vmConfig.vmID == null || vmConfig.vmID.isEmpty()) {
            vmConfig.vmID = VMManager.startRamdomVMID();
        }
        Config.vmID = vmConfig.vmID;

        VMManager.setArch(vmConfig.itemArch, activity);

        if (
                MainSettingsManager.getVmUi(activity).equals("VNC") ||
                        (MainSettingsManager.getVmUi(activity).equals("X11") && !DisplaySystem.isUseBuiltInX11())
        ) {
            showDialog(activity, vmConfig.vmID, vmConfig.itemName, vmConfig.itemIcon, activity.getString(R.string.preparing));
        }

        new Thread(() -> {
            try {
                if (!VMManager.isVMRunning(activity, vmConfig.vmID)) {
                    try {
                        VmFileManager.removeTemp(activity, vmConfig.vmID);
                    } catch (SecurityException e) {
                        VMManager.isQemuStopedWithError = true;

                        if (
                                activity != null &&
                                        !activity.isFinishing() &&
                                        !activity.isDestroyed()
                        )
                            activity.runOnUiThread(() -> {
                                dismissDialog();
                                CrashTrackerUtils.showCoreFeatureErrorDialog(activity, e);
                            });
                        return;
                    }
                }

                // TPM is prepared inside StartVM.env(), which only adds the TPM arguments
                // when prepare() succeeds; preparing here as well would restart swtpm.
                String env = StartVM.env(activity, vmConfig);

                if ((env == null || env.trim().isEmpty()) && !VMManager.isVMRunning(activity, vmConfig.vmID)) {
                    showStartError(activity, "The QEMU command could not be generated.");
                    return;
                }

                activity.runOnUiThread(() -> startNow(activity, vmConfig.itemName, env, vmConfig.vmID, vmConfig.itemIcon, dialog));
            } catch (Exception e) {
                Log.e(TAG, "startNow: failed to prepare the VM command", e);
                showStartError(activity, e.getMessage());
            }
        }).start();
    }

    /** Clears the launch dialog and tells the user why the VM did not start. */
    private static void showStartError(Activity activity, String message) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            dismissDialog();
            return;
        }
        activity.runOnUiThread(() -> {
            dismissDialog();
            DialogUtils.oneDialog(
                    activity,
                    activity.getString(R.string.problem_has_been_detected),
                    message == null || message.isEmpty()
                            ? activity.getString(R.string.an_error_occurred_while_creating_the_virtual_drive)
                            : message,
                    R.drawable.warning_48px
            );
        });
    }

    public static void startNow(
            Context context,
            String vmName,
            String env,
            String vmID,
            String thumbnailFile,
            StartVmDialog dialog
    ) {
        startNow(context, vmName, env, vmID, thumbnailFile, dialog, null);
    }

    public static void startNow(
            Context context,
            String vmName,
            String env,
            String vmID,
            String thumbnailFile,
            StartVmDialog dialog,
            MainStartVMCallback callback
    ) {

        if (breakNow) {
            breakNow = false;
            if (callback != null) callback.onError(PENDDING_EMPTY, "");
            return;
        }

        // Do not reset when continuing to run on the built-in X11 screen.
        if (!isLaunchFromPending) setDefault();

        // The env was generated for Config.vmID; inventing a fresh ID here would make
        // the launch tick wait for a different QMP socket than QEMU actually opens.
        String finalvmID = (vmID == null || vmID.isEmpty()) ? Config.vmID : vmID;
        if (finalvmID == null || finalvmID.isEmpty()) {
            dismissDialog();
            if (callback != null) callback.onError(ERROR_INVALID_VM_ID, "");
            return;
        }
        Config.vmID = finalvmID;

        if (isLaunchFromPending) {
            isLaunchFromPending = false;
            if (pendingVMID.isEmpty()) {
                if (callback != null) callback.onError(ERROR_INVALID_VM_ID, "");
                return;
            }
            pendingVMID = "";
        } else {
            if (MainSettingsManager.getVmUi(context).equals("X11") && !DisplaySystem.isUseBuiltInX11()) {
                if (!PackageUtils.isInstalled("com.termux.x11", context)) {
                    DialogUtils.needInstallTermuxX11(context);
                    return;
                }
            }
            
            lastVMName = vmName;
            lastEnv = env;
            lastVMID = finalvmID;
            lastThumbnailFile = thumbnailFile;

            if (MainSettingsManager.getVmUi(context).equals("X11") && !VMManager.isVMRunning(context, finalvmID)) {
                if (MainSettingsManager.getRunQemuWithXterm(context)) {
                    // Wrapped in startVm(), where the env can be shell-quoted as a whole.
                    xtermLogFilePath = VmFileManager.getLog(context, finalvmID);
                } else {
                    // The terminal already runs a shell; bash -c "<env>" only re-parsed
                    // the command and let $(...) or quotes in paths break out of it.
                    xtermLogFilePath = null;
                }
                runCommandFormat = "%s";

                if (DisplaySystem.isUseBuiltInX11()) {
                    pendingVMName = vmName;
                    pendingEnv = env;
                    pendingVMID = finalvmID;
                    pendingThumbnailFile = thumbnailFile;
                    DisplaySystem.launch(context);
                    return;
                }
            }
        }

        breakNow = false;

        if (VMManager.isVMRunning(context, finalvmID)) {
            dismissDialog();

            Toast.makeText(context, context.getString(R.string.this_vm_is_already_running), Toast.LENGTH_LONG).show();
            DisplaySystem.launch(context);
            if (
                    !MainSettingsManager.getVmUi(context).equals("VNC") &&
                            !DisplaySystem.isUseBuiltInX11()
            )
                VmAudioManager.stream(finalvmID);

            if (callback != null) callback.onStarted(STARTED_VM_READY_RUNNING, "");
            return;
        }

        if (env == null || env.trim().isEmpty()) {
            dismissDialog();
            DialogUtils.oneDialog(
                    context,
                    context.getString(R.string.problem_has_been_detected),
                    "The QEMU command could not be generated.",
                    R.drawable.warning_48px
            );
            if (callback != null) callback.onError(ERROR_EMPTY_ENV, "");
            return;
        }

        // Place it here to avoid freezing when the dialog box appears upon returning to the virtual machine.
        // The context is not always an Activity (a VM can be launched from a service or an application context),
        // so never cast it blindly: a bad cast crashed the start of the VM.
        if (context instanceof Activity activity &&
                (dialog == null || !dialog.isShowing()))
            showDialog(activity, finalvmID, vmName, thumbnailFile, null);

        File romDir = new File(Config.getCacheDir() + "/" + finalvmID);
        if (!romDir.exists()) {
            if (!romDir.mkdirs()) {
                DialogUtils.oneDialog(
                        context,
                        context.getString(R.string.problem_has_been_detected),
                        context.getString(R.string.vm_cache_dir_failed_to_create_content),
                        R.drawable.warning_48px
                );

                dismissDialog();
                if (callback != null) callback.onError(ERROR_MAKE_TEMP_FOLDER, "");
                return;
            }
        }

        if (!VMManager.isthiscommandsafe(env, context.getApplicationContext())) {
            DialogUtils.oneDialog(
                    context,
                    context.getString(R.string.problem_has_been_detected),
                    context.getString(R.string.harmful_command_was_detected) + " " + context.getResources().getString(R.string.reason) + ": " + VMManager.latestUnsafeCommandReason,
                    R.drawable.verified_user_24px
            );

            dismissDialog();
            if (callback != null) callback.onError(ERROR_UNSAFE_COMMAND, "");
            return;
        }

        if (!DeviceUtils.is64bit()) {
            if (env.contains("tcg,thread=multi")) {
                StartVmDialog finalDialog1 = dialog;
                DialogUtils.twoDialog(context, context.getResources().getString(R.string.problem_has_been_detected), context.getResources().getString(R.string.can_not_use_mttcg), context.getString(R.string.ok), context.getString(R.string.cancel), true, R.drawable.warning_48px, true,
                        () -> startNow(context, vmName, env.replace("tcg,thread=multi", "tcg,thread=single"), finalvmID, thumbnailFile, finalDialog1), null, null);

                dismissDialog();
                if (callback != null) callback.onError(ERROR_ACCEL, "");
                return;
            }
        }

        if (MainSettingsManager.getVncExternal(context) &&
                NetworkUtils.isPortOpen("localhost", getExternalVncPort(context), 500)) {
            DialogUtils.twoDialog(context, context.getString(R.string.problem_has_been_detected),
                    context.getString(R.string.the_vnc_server_port_you_set_is_currently_in_use_by_other),
                    context.getString(R.string.go_to_settings),
                    context.getString(R.string.close),
                    true, R.drawable.warning_48px, true,
                    () -> context.startActivity(new Intent(context, ExternalVNCSettingsActivity.class)),
                    null,
                    null);

            dismissDialog();
            if (callback != null) callback.onError(ERROR_VNC_TCP_PORT, "");
            return;
        }

        new Thread(() -> {
            boolean isExceeded = env.contains(FileUtils.getExternalFilesDirectory(context).getPath() + "/SharedFolder") && FileUtils.getFolderSize(FileUtils.getExternalFilesDirectory(context).getPath() + "/SharedFolder") * Math.pow(10, -6) > 516;

            new Handler(Looper.getMainLooper()).post(() -> {
                if (isExceeded) {
                    DialogUtils.twoDialog(
                            context,
                            context.getString(R.string.problem_has_been_detected),
                            context.getString(R.string.shared_folder_is_too_large_content),
                            context.getString(R.string.open_shared_folder),
                            context.getString(R.string.close),
                            true,
                            R.drawable.warning_48px,
                            true,
                            () -> FileUtils.openFolder(context, FileUtils.getExternalFilesDirectory(context).getPath() + "/SharedFolder"),
                            null,
                            null
                    );

                    dismissDialog();
                    if (callback != null) callback.onError(ERROR_SHARED_FOLDER, "");
                    return;
                }

                VMManager.lastQemuCommand = env;

                if (breakNow) {
                    dismissDialog();
                    if (callback != null) callback.onError(ERROR_BREAK, "");
                    return;
                }

                startVm(context, vmName, env, finalvmID, thumbnailFile, callback);
            });
        }).start();
    }

    public static void startVm(
            Context context,
            String vmName,
            String env,
            String vmID,
            String thumbnailFile,
            MainStartVMCallback callback
    ) {
        if (vmID == null || vmID.isEmpty()) {
            dismissDialog();
            if (callback != null) callback.onError(ERROR_INVALID_VM_ID, "");
            return;
        }
        if (env == null || env.trim().isEmpty()) {
            dismissDialog();
            if (callback != null) callback.onError(ERROR_EMPTY_ENV, "");
            return;
        }
        Config.vmID = vmID;

        VMManager.isQemuStopedWithError = false;

        // A QMP socket left over from a previous run must not be read as "this QEMU is
        // up"; delete it before starting so only the new process can create it.
        File staleQmpSocket = new File(Config.getLocalQMPSocketPath(vmID));
        if (staleQmpSocket.exists() && !staleQmpSocket.delete()) {
            Log.w(TAG, "startVm: could not delete stale QMP socket " + staleQmpSocket.getAbsolutePath());
        }

        String cleanUpCommand = " && echo '" + TAG_FINISHED_WITHOUT_ERROR + "'"
                + "\nrm -rf " + shellQuote(Config.getCacheVMPath(vmID))
                + "\nrm -f " + shellQuote(VmFileManager.getAudioRaw(context, vmID))
                + "\nrm -f " + shellQuote(StartVM.getVncSecretFilePath(context));

        String commandToRun = env; // StartVM already wires audiodev; adding another duplicates it
        if (xtermLogFilePath != null) {
            String logFilePath = xtermLogFilePath;
            xtermLogFilePath = null;
            String logParent = new File(logFilePath).getParent();
            commandToRun = "mkdir -p " + shellQuote(logParent == null ? "." : logParent)
                    + "; xterm -e bash -c " + shellQuote(commandToRun + " 2>&1 | tee " + shellQuote(logFilePath))
                    + "; cat " + shellQuote(logFilePath)
                    + "; rm -f " + shellQuote(logFilePath);
        } else if (runCommandFormat != null && !runCommandFormat.equals("%s")) {
            commandToRun = String.format(runCommandFormat, commandToRun);
        }

        // Print the command with printf and a shell-quoted, secret-masked copy: the old
        // echo "<command>" re-parsed $(...), backticks and quotes inside paths, and put
        // the VNC password on screen and in the log.
        String finalCommand = "printf '%s\\n' '===== COMMAND =====' '' "
                + shellQuote(maskSecrets(context, commandToRun))
                + " '' '===== LOGS =====' ''\n"
                + commandToRun + cleanUpCommand;

        if (MainSettingsManager.getVmUi(context).equals("X11")) {
            finalCommand = "export DISPLAY=:0 && " + finalCommand;
            DisplaySystem.startDesktop(context);
        }
        Log.i(TAG, maskSecrets(context, finalCommand));

        if (breakNow) {
            dismissDialog();
            if (callback != null) callback.onError(ERROR_BREAK, "");
            return;
        }

        if (ServiceUtils.isServiceRunning(context, MainService.class)) {
            MainService.startCommand(vmName, finalCommand, context);
        } else {
            Intent serviceIntent = new Intent(context, MainService.class);
            MainService.activityContext = context;
            MainService.env = finalCommand;
            MainService.vmName = vmName;
            MainService.CHANNEL_ID = vmName;
            if (SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent);
            } else {
                context.startService(serviceIntent);
            }
        }

        final long launchDeadline = System.currentTimeMillis() + LAUNCH_TIMEOUT_MS;
        tickForLaunch = new Runnable() {
            @Override
            public void run() {
                boolean qmpReady = FileUtils.isFileExists(Config.getLocalQMPSocketPath(vmID));
                boolean timedOut = !qmpReady && System.currentTimeMillis() >= launchDeadline;

                if (breakNow || VMManager.isQemuStopedWithError || qmpReady || timedOut) {
                    handlerForLaunch.removeCallbacks(this);

                    Activity activity = context instanceof Activity ? (Activity) context : null;

                    if (!breakNow && !VMManager.isQemuStopedWithError && qmpReady) {
                        new Thread(() -> {
                            if (!forceDisableMigrate && VMManager.isNeedLoadMigrate(vmID)) {
                                if (activity != null) {
                                    StartVmDialog currentDialog = dialog;
                                    if (currentDialog != null)
                                        activity.runOnUiThread(() -> currentDialog.setStatus(R.string.resuming));
                                }
                                String loadMigrateResponse = VMManager.loadMigrate(vmID);
                                Log.d(TAG, "loadMigrateResponse: " + loadMigrateResponse);

                                Boolean[] result = VMManager.getMigrateStatus(vmID);
                                long migrateDeadline = System.currentTimeMillis() + MIGRATE_TIMEOUT_MS;

                                while (!Boolean.TRUE.equals(result[0]) && !Boolean.TRUE.equals(result[1])
                                        && System.currentTimeMillis() < migrateDeadline) {
                                    try {
                                        Thread.sleep(1000);
                                    } catch (InterruptedException e) {
                                        Thread.currentThread().interrupt();
                                        break;
                                    }

                                    result = VMManager.getMigrateStatus(vmID);
                                }

                                if (Boolean.TRUE.equals(result[0])) {
                                    VMManager.deleteMigrate(vmID);
                                } else {
                                    QmpSender.quickShutdown(vmID);
                                    if (activity == null) {
                                        dismissDialog();
                                        if (callback != null) callback.onError(ERROR_RESUME, "");
                                        return;
                                    }
                                    activity.runOnUiThread(() -> {
                                        dismissDialog();

                                        DialogUtils.threeDialog(
                                                activity,
                                                activity.getString(R.string.oops),
                                                activity.getString(R.string.vm_resume_error_note),
                                                activity.getString(R.string.keep_and_continue),
                                                activity.getString(R.string.remove_and_continue),
                                                activity.getString(R.string.close),
                                                true,
                                                R.drawable.error_96px,
                                                true,
                                                () -> {
                                                    forceDisableMigrate = true;
                                                    startNow(context, vmName, env.replace("-incoming defer", ""), vmID, thumbnailFile, dialog);
                                                },
                                                () -> {
                                                    VMManager.deleteMigrate(vmID);
                                                    startNow(context, vmName, env.replace("-incoming defer", ""), vmID, thumbnailFile, dialog);
                                                },
                                                null,
                                                null
                                        );

                                        if (callback != null) callback.onError(ERROR_RESUME, "");
                                    });

                                    return;
                                }
                            } else {
                                forceDisableMigrate = false;
                                StartVmDialog currentDialog = dialog;
                                if (activity != null && currentDialog != null)
                                    activity.runOnUiThread(() -> currentDialog.setStatus(R.string.booting_up));
                            }

                            QmpSender.resume(vmID);

                            if (MainSettingsManager.getVmUi(context).equals("VNC")) {
                                if (MainSettingsManager.getVncExternal(context)) {
                                    Config.currentVNCServervmID = vmID;
                                    if (activity != null) {
                                        activity.runOnUiThread(() -> DialogUtils.oneDialog(context,
                                                context.getString(R.string.vnc_server),
                                                context.getString(R.string.running_vm_with_vnc_server_content) + " " + getExternalVncPort(context) + ".",
                                                R.drawable.cast_24px
                                        ));
                                    }
                                } else {
                                    MainVNCActivity.started = true;
                                    context.startActivity(new Intent(context, MainVNCActivity.class));
                                }
//                    } else if (MainSettingsManager.getVmUi(activity).equals("SPICE")) {
//                        //This feature is not available yet.
                            } else if (MainSettingsManager.getVmUi(context).equals("X11") && !DisplaySystem.isUseBuiltInX11()) {
                                if (activity != null) activity.runOnUiThread(() -> {
                                    DisplaySystem.launch(context);
                                    VmAudioManager.stream(vmID);
                                });
                            }

                            // The boot snapshot is one-shot: only now, with QEMU up (and the
                            // migration, when there was one, restored), is it consumed and
                            // cleared from the saved configuration. A failed start never
                            // reaches here, so the setting survives for the next attempt,
                            // including the keep/remove-and-continue retries above, whose env
                            // still carries the same -loadvm. snapshot.sh is written without
                            // -loadvm as well: the migration restore strips and re-inserts it
                            // from the (now cleared) configuration, so a consumed snapshot
                            // cannot come back through the saved command either.
                            StartVM.consumePendingBootSnapshot(vmID, env);

                            FileUtils.writeToFile(VmFileManager.getPath(vmID), VmFileManager.SNAPSHOT_SH_FILE_NAME, StartVM.removeLoadvmParams(StartVM.removeDisplayParams(env)));

                            Log.i(TAG, "Virtual machine running.");

                            if (activity != null) {
                                activity.runOnUiThread(() -> {
                                    MainStartVM.dismissDialog();
                                    if (callback != null) callback.onStarted(STARTED_VM, "");
                                });
                            } else {
                                MainStartVM.dismissDialog();
                                if (callback != null) callback.onStarted(STARTED_VM, "");
                            }
                        }).start();
                    } else {
                        int errorCode = timedOut ? ERROR_LAUNCH_TIMEOUT : ERROR_VM;
                        if (timedOut)
                            Log.e(TAG, "startVm: QEMU did not create the QMP socket within "
                                    + LAUNCH_TIMEOUT_MS + "ms, giving up.");
                        if (activity != null) {
                            activity.runOnUiThread(() -> {
                                MainStartVM.dismissDialog();
                                if (timedOut) {
                                    DialogUtils.oneDialog(
                                            activity,
                                            activity.getString(R.string.problem_has_been_detected),
                                            "The virtual machine did not start in time.",
                                            R.drawable.warning_48px
                                    );
                                }
                                if (callback != null) callback.onError(errorCode, "");
                            });
                        } else {
                            MainStartVM.dismissDialog();
                            if (callback != null) callback.onError(errorCode, "");
                        }
                    }

                    skipIDEwithARM64DialogInStartVM = false;
                    tickForLaunch = null;
                    return;
                }

                handlerForLaunch.postDelayed(this, 500);
            }
        };
        handlerForLaunch.postDelayed(tickForLaunch, 1000);

        String[] params = maskSecrets(context, env).split("\\s+");
        VectrasStatus.logInfo("Params:");
        Log.d("HomeStartVM", "Params:");
        for (int i = 0; i < params.length; i++) {
            VectrasStatus.logInfo(i + ": " + params[i]);
            Log.d("HomeStartVM", i + ": " + params[i]);
        }
    }

    public static void startTryAgain(Context context) {
        startNow(context, lastVMName, lastEnv, lastVMID, lastThumbnailFile, dialog);
        VMManager.isTryAgain = false;
    }

    public static void startPending(Context context, MainStartVMCallback callback) {
        isLaunchFromPending = true;
        startNow(context, pendingVMName, pendingEnv, pendingVMID, pendingThumbnailFile, null, callback);
    }

    private static void showDialog(Activity activity, String vmId, String vmName, String thumbnailPath, String status) {
        if (dialog != null) {
            dialog.dismiss();
        }

        dialog = new StartVmDialog(activity, vmId, vmName, thumbnailPath);
        dialog.show(() -> breakNow = true);
        if (status != null) dialog.setStatus(status);
    }

    public static void dismissDialog() {
        if (dialog != null) dialog.dismiss();
        if (breakNow) {
            new Thread(QmpSender::shutdown).start();
        }
    }

    public static void setDefault() {
        runCommandFormat = "%s";
        xtermLogFilePath = null;
    }

    /** Wraps a value for the shell line that runs the VM, so it cannot break out. */
    private static String shellQuote(String value) {
        String text = value == null ? "" : value;
        return "'" + text.replace("'", "'\\''") + "'";
    }

    /**
     * Masks secrets before a command is logged, shown in the terminal or put in the
     * status log: the inline-secret fallback form and the configured VNC password
     * wherever it appears.
     */
    private static String maskSecrets(Context context, String command) {
        if (command == null) return "";

        String masked = command.replaceAll(
                "data=(?:'(?:[^']|'\\'')*'|\"[^\"]*\"|[^,\\s]*)",
                "data=***");

        try {
            String password = MainSettingsManager.getVncExternalPassword(context);
            if (password != null && !password.isEmpty())
                masked = masked.replace(password, "***");
        } catch (Exception ignored) {
        }

        return masked;
    }

    /**
     * The port of the external VNC server is the configured display number plus the first VNC port (5900),
     * the same value the "VNC server" dialog shows.
     */
    private static int getExternalVncPort(Context context) {
        String display = MainSettingsManager.getVncExternalDisplay(context);
        try {
            return 5900 + Integer.parseInt(display.trim());
        } catch (Exception e) {
            Log.e(TAG, "getExternalVncPort: invalid display \"" + display + "\"", e);
            return 5901;
        }
    }
}
