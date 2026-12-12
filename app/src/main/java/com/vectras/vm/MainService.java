package com.vectras.vm;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.vectras.vm.crashtracker.CrashTrackerUtils;
import com.vectras.vm.main.core.MainStartVM;
import com.vectras.vm.manager.QemuDiagnostics;
import com.vectras.vm.manager.VmServiceManager;
import com.vectras.vm.settings.SettingsData;
import com.vectras.vm.utils.ClipboardUltils;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vterm.Terminal2;

import java.util.Objects;

public class MainService extends Service {
    public static String CHANNEL_ID = "NeoVM Service";
    private final int NOTIFICATION_ID = 1;
    public static String vmName = "NeoVM";
    public static String env = null;
    private static String TAG = "MainService";
    public static MainService service;
    public static Context activityContext;

    private final String STOP_ACTION = "STOP";

    @Override
    public void onCreate() {
        super.onCreate();
        service = this;
        createNotificationChannel();

        Intent stopSelf = new Intent(this, MainService.class);
        stopSelf.setAction(STOP_ACTION);
        PendingIntent pStopSelf = PendingIntent.getService(
                this, 0, stopSelf, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
        );

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.app_name))
                .setContentText("The virtual machines are running...")
                .setSmallIcon(R.drawable.ic_service_notification)
                .addAction(R.drawable.close_24px, getString(R.string.stop), pStopSelf)
                .build();

        startForeground(NOTIFICATION_ID, notification);

        if (env != null) {
            // The activity context may be gone (e.g. the process was restarted), so fall back to the service itself.
            startCommand(vmName, env, activityContext != null ? activityContext : this);
        } else {
            Log.e(TAG, "env is null");
        }
    }

    public static void stopService() {
        MainService currentService = service;
        if (currentService == null) return;

        new Thread(() -> {
            currentService.stopForeground(true);
            currentService.stopSelf();
            VMManager.killallqemuprocesses(currentService);
        }).start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && Objects.equals(intent.getAction(), STOP_ACTION)) {
            new Thread(() -> {
                VMManager.killallqemuprocesses(this);
                new Handler(Looper.getMainLooper()).post(() -> {
                    stopForeground(true);
                    stopSelf();
                });
            }).start();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel serviceChannel = new NotificationChannel(
                    CHANNEL_ID, CHANNEL_ID,
                    NotificationManager.IMPORTANCE_LOW
            );

            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(serviceChannel);
        }
    }

    public static void startCommand(String vmName, String env, Context context) {
        Context commandContext = context != null ? context : MainService.service;
        if (commandContext == null) {
            Log.e(TAG, "startCommand: no usable context");
            return;
        }

        Terminal2 terminal2 = new Terminal2(commandContext);
        terminal2.setDefaultShellBash();
        terminal2.setStartup("export XDG_RUNTIME_DIR=/tmp && unset PULSE_SERVER");
        terminal2.execute(env, new Terminal2.Terminal2Callback() {
            @Override
            public void onRunning(String command, String newLine) {
                // Nothing to do.
            }

            @Override
            public void onFinished(String command, String log, int status) {
                // Always release the foreground service so the notification does not stay behind,
                // even when the screen that launched the VM is already gone.
                VmServiceManager.stopService(commandContext);

                if (!isUsableActivity(commandContext)) {
                    Log.e(TAG, "onFinished: context is not an usable Activity");
                    return;
                }

                Activity activity = (Activity) commandContext;

                if (!(log.trim().isEmpty() || log.trim().equals(MainStartVM.TAG_FINISHED_WITHOUT_ERROR))) {
                    new Handler(Looper.getMainLooper()).post(() -> {
                        MainStartVM.dismissDialog();

                        if (!VMManager.isExecutedCommandError(command, log, commandContext)) {
                            if (!SettingsData.alwaysShowLog(commandContext) && status == terminal2.SUCCESS) return;

                            String finalLog = stripFinishedMarker(log);

                            // One line cause first, then the raw log for anyone who wants the details.
                            String diagnosis = QemuDiagnostics.summarize(commandContext, log, status);
                            String message = diagnosis.isEmpty() ? finalLog : diagnosis + "\n\n" + finalLog;

                            DialogUtils.twoDialog(commandContext, vmName, message, commandContext.getString(R.string.copy), commandContext.getString(R.string.close), true, R.drawable.stack_24px, true,
                                    () -> ClipboardUltils.copyToClipboard(commandContext, log), null, null);
                        }
                    });
                }
            }

            @Override
            public void onError(String command, Exception exception) {
                String message = exception.getMessage() != null ? exception.getMessage() : exception.toString();

                // A one line cause helps more than the raw exception text.
                String diagnosis = QemuDiagnostics.summarize(commandContext, message, 1);
                if (!diagnosis.isEmpty()) message = diagnosis + "\n\n" + message;

                // The dialog callbacks below capture this value, so it has to be final.
                final String finalMessage = message;

                new Handler(Looper.getMainLooper()).post(() -> {
                    VMManager.isQemuStopedWithError = true;
                    MainStartVM.dismissDialog();

                    // Stop the foreground service in every case; otherwise it stays running with its notification.
                    VmServiceManager.stopService(commandContext);

                    if (!isUsableActivity(commandContext)) {
                        Log.e(TAG, "onError: context is not an usable Activity");
                        return;
                    }

                    Activity activity = (Activity) commandContext;

                    if (finalMessage.contains("android.content.Context.getFilesDir()")) {
                        CrashTrackerUtils.showCoreFeatureErrorDialog(activity, exception);
                        return;
                    }

                    DialogUtils.twoDialog(commandContext, activity.getString(R.string.something_went_wrong), finalMessage, commandContext.getString(R.string.copy), commandContext.getString(R.string.close), true, R.drawable.round_terminal_24, true,
                            () -> ClipboardUltils.copyToClipboard(commandContext, finalMessage), null, null);
                });
            }
        });
    }

    /**
     * Removes the "finished without error" marker and the line before it from the log shown to the
     * user. The old substring() call used index - 1 unconditionally, which threw
     * StringIndexOutOfBoundsException when the marker was the first line of the log.
     */
    private static String stripFinishedMarker(String log) {
        int markerIndex = log.lastIndexOf(MainStartVM.TAG_FINISHED_WITHOUT_ERROR);
        if (markerIndex <= 0) return log;

        int cut = log.lastIndexOf('\n', markerIndex - 1);
        return cut > 0 ? log.substring(0, cut) : log.substring(0, markerIndex);
    }

    private static boolean isUsableActivity(Context context) {
        return context instanceof Activity activity && !activity.isFinishing() && !activity.isDestroyed();
    }
}
