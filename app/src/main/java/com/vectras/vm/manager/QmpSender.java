package com.vectras.vm.manager;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.vectras.qemu.Config;
import com.vectras.qemu.utils.QmpClient;
import com.vectras.vm.R;
import com.vectras.vm.VectrasApp;
import com.vectras.vm.utils.DialogUtils;

import java.io.StringReader;

public class QmpSender {
    public static final String TAG = "QmpSender";

    public static final String SEND_FAILED_MESSAGE = "The command was sent but failed. Please try again later.\r\n";

    public static final String DEFAULT_OPTICAL_DISC_1_ID = "ide1-cd0";
    public static final String DEFAULT_OPTICAL_DISC_2_ID = "ide2-cd0";
    public static final String DEFAULT_SECONDARY_OPTICAL_DISC_1_ID = "ide0-cd1";
    public static final String DEFAULT_SECONDARY_OPTICAL_DISC_2_ID = "ide1-cd1";
    public static final String DEFAULT_FLOPPY_DISK_0_ID = "floppy0";
    public static final String DEFAULT_FLOPPY_DISK_1_ID = "floppy1";
    public static final String DEFAULT_MEMORY_CARD_ID = "sd0";

    public static boolean isShowErrorDialog = true;

    public static String send(String command) {
        // Snapshot the selected VM now: resolving Config.vmID later (async callers)
        // could deliver the command to a different VM after a switch.
        return send(command, Config.vmID);
    }

    /**
     * Sends a human-monitor command to one named VM. The QMP socket is per VM, so the vmId is
     * passed down to {@link QmpClient} instead of trusting the global {@link Config#vmID}, which
     * may point at a different running VM than the one the user selected.
     */
    public static String send(String command, String vmId) {
        // An external QMP server has no per-VM socket to select, so a command for another VM
        // would silently land on the connected one. Refuse it instead.
        if (QmpClient.allow_external && vmId != null && !vmId.trim().isEmpty()
                && !vmId.equals(Config.vmID)) {
            Log.w(TAG, "send: external QMP is connected to " + Config.vmID + ", not " + vmId);
            return SEND_FAILED_MESSAGE;
        }

        JsonObject arguments = new JsonObject();
        arguments.addProperty("command-line", command);

        JsonObject payload = new JsonObject();
        payload.addProperty("execute", "human-monitor-command");
        payload.add("arguments", arguments);

        return getResult(QmpClient.sendCommand(payload.toString(), vmId));
    }

    /**
     * Extracts the human-monitor output from a QMP reply. Only a reply that actually carries a
     * "return" produces output (which may legitimately be empty); an empty reply, a greeting or
     * event with no terminal reply, and unparseable text are all failures. Returning "" for
     * those used to make a dead QEMU look like a successful command.
     */
    public static String getResult(String response) {
        if (response == null || response.trim().isEmpty()) return SEND_FAILED_MESSAGE;

        try {
            String result = null;

            JsonReader reader = new JsonReader(new StringReader(response));
            reader.setStrictness(Strictness.LENIENT);

            while (reader.peek() != JsonToken.END_DOCUMENT) {
                JsonObject obj = JsonParser.parseReader(reader).getAsJsonObject();

                if (obj.has("return")) {
                    JsonElement returnVal = obj.get("return");
                    if (returnVal == null || returnVal.isJsonNull()) {
                        result = "";
                    } else {
                        result = returnVal.isJsonPrimitive()
                                ? returnVal.getAsString()
                                : returnVal.toString();
                    }
                }

                if (obj.has("error")) {
                    result = describeError(obj.get("error"));
                }
            }

            if (result == null) {
                Log.d(TAG, "getResult: no return/error in reply: " + response);
                return SEND_FAILED_MESSAGE;
            }

            Log.d(TAG, "getResult: " + result);
            return result;
        } catch (Exception e) {
            Log.d(TAG, "getResult: " + response, e);
            return SEND_FAILED_MESSAGE;
        }
    }

    /** The QMP error object is {class, desc}; a bare string is also possible. */
    private static String describeError(JsonElement error) {
        if (error == null || error.isJsonNull()) return SEND_FAILED_MESSAGE;
        if (!error.isJsonObject()) return error.toString();

        JsonObject object = error.getAsJsonObject();
        JsonElement desc = object.get("desc");
        if (desc != null && !desc.isJsonNull()) return desc.getAsString();
        JsonElement clazz = object.get("class");
        if (clazz != null && !clazz.isJsonNull()) return clazz.getAsString();
        return SEND_FAILED_MESSAGE;
    }

    /**
     * Quotes a value for a human monitor command. The human monitor splits on whitespace and
     * honours double quotes, so a file name with a quote in it could otherwise end the argument
     * early and append commands of its own.
     */
    public static String quoteMonitorArgument(String value) {
        String text = value == null ? "" : value;
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /**
     * True only for the verified empty "return" of a human-monitor command. That is the one way
     * {@link #send} can produce an empty string now: connection/EOF/timeout failures and replies
     * without a "return" come back as {@link #SEND_FAILED_MESSAGE}, and QEMU errors come back as
     * their message. Only pass results of {@link #send} (or wrappers around it) here; a null or
     * a hand-made empty string is not evidence that anything ran.
     */
    public static boolean isSuccess(String response) {
        return response != null && response.trim().isEmpty();
    }

    public static boolean isDeviceNotFound(String response) {
        if (response == null) return false;
        return response.trim().startsWith("Error: Device '") && response.trim().endsWith("not found");
    }

    public static void quickShutdown() {
        quickShutdown(Config.vmID);
    }

    public static void quickShutdown(String vmId) {
        new Thread(() -> shutdown(vmId)).start();
    }

    public static String shutdown() {
        return shutdown(Config.vmID);
    }

    public static String shutdown(String vmId) {
        return send("quit", vmId);
    }

    public static void quickReset() {
        quickReset(Config.vmID);
    }

    public static void quickReset(String vmId) {
        new Thread(() -> reset(vmId)).start();
    }

    public static String reset() {
        return reset(Config.vmID);
    }

    public static String reset(String vmId) {
        return send("system_reset", vmId);
    }

    public static void quickPause() {
        quickPause(Config.vmID);
    }

    public static void quickPause(String vmId) {
        new Thread(() -> pause(vmId)).start();
    }

    public static String pause() {
        return pause(Config.vmID);
    }

    public static String pause(String vmId) {
        return send("stop", vmId);
    }

    public static void quickResume() {
        quickResume(Config.vmID);
    }

    public static void quickResume(String vmId) {
        new Thread(() -> resume(vmId)).start();
    }

    public static String resume() {
        return resume(Config.vmID);
    }

    public static String resume(String vmId) {
        return send("cont", vmId);
    }

    public static void quickMigrate() {
        quickMigrate(Config.vmID);
    }

    public static void quickMigrate(String vmId) {
        new Thread(() -> migrate(vmId)).start();
    }

    public static String migrate() {
        return migrate(Config.vmID);
    }

    public static String migrate(String vmId) {
        return send("migrate " + quoteMonitorArgument("exec:cat > " + VmFileManager.getSnapshotBin(vmId)), vmId);
    }

    public static boolean takeScreenshot() {
        return takeScreenshot(Config.vmID);
    }

    public static boolean takeScreenshot(String vmId) {
        return isSuccess(send("screendump " + quoteMonitorArgument(VmFileManager.getScreenshotPpm(VectrasApp.getContext(), vmId)), vmId));
    }

    public static String getAllDevice() {
        return send("info block").trim();
    }

    public static String changeOpticalDisc(Context context, String filePath, String infoBlock) {
        String device = infoBlock.trim().isEmpty() ? getAllDevice() : infoBlock;

        if (device.contains(DEFAULT_OPTICAL_DISC_2_ID)) {
            return changeOpticalDisc2(context, filePath);
        } else if (device.contains(DEFAULT_OPTICAL_DISC_1_ID)) {
            return changeOpticalDisc1(context, filePath);
        }

        return SEND_FAILED_MESSAGE;
    }

    public static String ejectOpticalDisc(Context context, String infoBlock) {
        String device = infoBlock.trim().isEmpty() ? getAllDevice() : infoBlock;

        if (device.contains(DEFAULT_OPTICAL_DISC_2_ID)) {
            return ejectOpticalDisc2(context);
        } else if (device.contains(DEFAULT_OPTICAL_DISC_1_ID)) {
            return ejectOpticalDisc1(context);
        }

        return SEND_FAILED_MESSAGE;
    }

    public static String changeOpticalDisc1(Context context, String filePath) {
        if (context == null) {
            return changeDevice(DEFAULT_OPTICAL_DISC_1_ID, filePath);
        } else {
            quickChangeDevice(context, DEFAULT_OPTICAL_DISC_1_ID, filePath);
        }
        return "";
    }

    public static String ejectOpticalDisc1(Context context) {
        if (context == null) {
            return ejectDevice(DEFAULT_OPTICAL_DISC_1_ID);
        } else {
            quickEjectDevice(context, DEFAULT_OPTICAL_DISC_1_ID);
        }
        return "";
    }

    public static String changeOpticalDisc2(Context context, String filePath) {
        if (context == null) {
            return changeDevice(DEFAULT_OPTICAL_DISC_2_ID, filePath);
        } else {
            quickChangeDevice(context, DEFAULT_OPTICAL_DISC_2_ID, filePath);
        }
        return "";
    }

    public static String ejectOpticalDisc2(Context context) {
        if (context == null) {
            return ejectDevice(DEFAULT_OPTICAL_DISC_2_ID);
        } else {
            quickEjectDevice(context, DEFAULT_OPTICAL_DISC_2_ID);
        }
        return "";
    }

    public static boolean isHavingSecondaryOpticalDisc(String infoBlock) {
        String device = infoBlock.trim().isEmpty() ? getAllDevice() : infoBlock;
        return device.contains(DEFAULT_SECONDARY_OPTICAL_DISC_1_ID) || (device.contains(DEFAULT_OPTICAL_DISC_2_ID) && device.contains(DEFAULT_SECONDARY_OPTICAL_DISC_2_ID));
    }

    public static String changeDynamicSecondaryOpticalDisc(Context context, String filePath, String infoBlock) {
        String device = infoBlock.trim().isEmpty() ? getAllDevice() : infoBlock;

        if (isHavingSecondaryOpticalDisc(device)) {
            changeSecondaryOpticalDisc(context, filePath, device);
        } else {
            changeOpticalDisc(context, filePath, device);
        }

        return "";
    }

    public static String changeSecondaryOpticalDisc(Context context, String filePath, String infoBlock) {
        String device = infoBlock.trim().isEmpty() ? getAllDevice() : infoBlock;

        if (device.contains(DEFAULT_SECONDARY_OPTICAL_DISC_1_ID)) {
            return changeSecondaryOpticalDisc1(context, filePath);
        } else if (device.contains(DEFAULT_OPTICAL_DISC_2_ID) && device.contains(DEFAULT_SECONDARY_OPTICAL_DISC_2_ID)) {
            return changeSecondaryOpticalDisc2(context, filePath);
        }

        return SEND_FAILED_MESSAGE;
    }

    public static String ejectDynamicSecondaryOpticalDisc(Context context, String infoBlock) {
        String device = infoBlock.trim().isEmpty() ? getAllDevice() : infoBlock;

        if (isHavingSecondaryOpticalDisc(device)) {
            ejectSecondaryOpticalDisc(context, device);
        } else {
            ejectOpticalDisc(context, device);
        }

        return "";
    }

    public static String ejectSecondaryOpticalDisc(Context context, String infoBlock) {
        String device = infoBlock.trim().isEmpty() ? getAllDevice() : infoBlock;

        if (device.contains(DEFAULT_SECONDARY_OPTICAL_DISC_1_ID)) {
            return ejectSecondaryOpticalDisc1(context);
        } else if (device.contains(DEFAULT_OPTICAL_DISC_2_ID) && device.contains(DEFAULT_SECONDARY_OPTICAL_DISC_2_ID)) {
            return ejectSecondaryOpticalDisc2(context);
        }

        return SEND_FAILED_MESSAGE;
    }

    public static String changeSecondaryOpticalDisc1(Context context, String filePath) {
        if (context == null) {
            return changeDevice(DEFAULT_SECONDARY_OPTICAL_DISC_1_ID, filePath);
        } else {
            quickChangeDevice(context, DEFAULT_SECONDARY_OPTICAL_DISC_1_ID, filePath);
        }
        return "";
    }

    public static String ejectSecondaryOpticalDisc1(Context context) {
        if (context == null) {
            return ejectDevice(DEFAULT_SECONDARY_OPTICAL_DISC_1_ID);
        } else {
            quickEjectDevice(context, DEFAULT_SECONDARY_OPTICAL_DISC_1_ID);
        }
        return "";
    }

    public static String changeSecondaryOpticalDisc2(Context context, String filePath) {
        if (context == null) {
            return changeDevice(DEFAULT_SECONDARY_OPTICAL_DISC_2_ID, filePath);
        } else {
            quickChangeDevice(context, DEFAULT_SECONDARY_OPTICAL_DISC_2_ID, filePath);
        }
        return "";
    }

    public static String ejectSecondaryOpticalDisc2(Context context) {
        if (context == null) {
            return ejectDevice(DEFAULT_SECONDARY_OPTICAL_DISC_2_ID);
        } else {
            quickEjectDevice(context, DEFAULT_SECONDARY_OPTICAL_DISC_2_ID);
        }
        return "";
    }

    public static String changeFloppyDiskA(Context context, String filePath) {
        if (context == null) {
            return changeDevice(DEFAULT_FLOPPY_DISK_0_ID, filePath);
        } else {
            quickChangeDevice(context, DEFAULT_FLOPPY_DISK_0_ID, filePath);
        }
        return "";
    }

    public static String ejectFloppyDiskA(Context context) {
        if (context == null) {
            return ejectDevice(DEFAULT_FLOPPY_DISK_0_ID);
        } else {
            quickEjectDevice(context, DEFAULT_FLOPPY_DISK_0_ID);
        }
        return "";
    }

    public static String changeFloppyDiskB(Context context, String filePath) {
        if (context == null) {
            return changeDevice(DEFAULT_FLOPPY_DISK_1_ID, filePath);
        } else {
            quickChangeDevice(context, DEFAULT_FLOPPY_DISK_1_ID, filePath);
        }
        return "";
    }

    public static String ejectFloppyDiskB(Context context) {
        if (context == null) {
            return ejectDevice(DEFAULT_FLOPPY_DISK_1_ID);
        } else {
            quickEjectDevice(context, DEFAULT_FLOPPY_DISK_1_ID);
        }
        return "";
    }

    public static String changeMemoryCard(Context context, String filePath) {
        if (context == null) {
            return changeDevice(DEFAULT_MEMORY_CARD_ID, filePath);
        } else {
            quickChangeDevice(context, DEFAULT_MEMORY_CARD_ID, filePath);
        }
        return "";
    }

    public static String ejectMemoryCard(Context context) {
        if (context == null) {
            return ejectDevice(DEFAULT_MEMORY_CARD_ID);
        } else {
            quickEjectDevice(context, DEFAULT_MEMORY_CARD_ID);
        }
        return "";
    }

    public static void quickChangeDevice(Context context, String deviceId, String filePath) {
        new Thread(() -> {
            String response = changeDevice(deviceId, filePath);

            if (context == null) return;

            new Handler(Looper.getMainLooper()).post(() -> {
                if (isSuccess(response)) {
                    Toast.makeText(context.getApplicationContext(), context.getString(R.string.changed), Toast.LENGTH_SHORT).show();
                } else {
                    if (!isShowErrorDialog) return;

                    String message = context.getString(R.string.change_failed);
                    if (response.contains("is not removable")) {
                        message = context.getString(R.string.this_is_not_a_removable_device);
                    } else if (response.contains("is locked")) {
                        message = context.getString(R.string.locked_and_cannot_be_ejected_content);
                    }
                    DialogUtils.oopsDialog(context, message);
                }
            });
        }).start();
    }

    public static String changeDevice(String deviceId, String filePath) {
        if (filePath == null || filePath.trim().isEmpty()) return ejectDevice(deviceId);

        return send("change " + deviceId + " " + quoteMonitorArgument(filePath));
    }

    public static void quickEjectDevice(Context context, String deviceId) {
        new Thread(() -> {
            String response = ejectDevice(deviceId);

            if (context == null) return;

            new Handler(Looper.getMainLooper()).post(() -> {
                if (isSuccess(response)) {
                    Toast.makeText(context.getApplicationContext(), context.getString(R.string.ejected), Toast.LENGTH_SHORT).show();
                } else {
                    if (!isShowErrorDialog) return;

                    String message = context.getString(R.string.eject_failed);
                    if (response.contains("is not removable")) {
                        message = context.getString(R.string.this_is_not_a_removable_device);
                    } else if (response.contains("is locked")) {
                        message = context.getString(R.string.locked_and_cannot_be_ejected_content);
                    }
                    DialogUtils.oopsDialog(context, message);
                }
            });
        }).start();
    }

    public static String ejectDevice(String deviceId) {
        return send("eject " + deviceId);
    }
}
