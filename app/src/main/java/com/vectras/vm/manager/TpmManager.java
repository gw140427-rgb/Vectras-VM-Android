package com.vectras.vm.manager;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.VectrasApp;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vterm.Terminal2;

import java.io.File;

/**
 * TPM 2.0 support through swtpm.
 *
 * The app ships no swtpm binary, so everything here is a guard: when the binary is missing the
 * TPM option stays off and no QEMU argument is produced. When a future build adds swtpm to the
 * distro (for example {@code distro/usr/bin/swtpm}), the same code starts it and wires the
 * emulator device without further changes.
 */
public class TpmManager {

    public static final String TAG = "TpmManager";
    private static final String STATE_DIR = "neovm-tpm";
    private static final String SOCKET_NAME = "swtpm.sock";

    /** Candidate locations, in the order the distro looks them up. */
    private static final String[] BINARY_CANDIDATES = {
            "/distro/usr/bin/swtpm",
            "/distro/usr/local/bin/swtpm",
            "/distro/usr/sbin/swtpm",
            "/distro/usr/local/sbin/swtpm",
            "/usr/bin/swtpm"
    };

    @NonNull
    public static String getStateDir(@NonNull Context context, @NonNull String vmId) {
        return VmFileManager.getPath(vmId, STATE_DIR);
    }

    @NonNull
    public static String getSocketPath(@NonNull Context context, @NonNull String vmId) {
        return getStateDir(context, vmId) + "/" + SOCKET_NAME;
    }

    /** Absolute path of the swtpm binary, or null when this build does not include it. */
    @Nullable
    public static String getBinaryPath(@NonNull Context context) {
        String filesDir = context.getFilesDir().getAbsolutePath();

        for (String candidate : BINARY_CANDIDATES) {
            String path = candidate.startsWith("/distro") ? filesDir + candidate : candidate;
            if (FileUtils.isFileExists(path)) return path;
        }

        return null;
    }

    public static boolean isAvailable(@NonNull Context context) {
        return getBinaryPath(context) != null;
    }

    /**
     * Starts swtpm for this VM. Returns true when a TPM socket is ready to be used by QEMU.
     */
    public static boolean prepare(@NonNull Context context, @NonNull String vmId) {
        String binary = getBinaryPath(context);
        if (binary == null) {
            Log.i(TAG, "prepare: swtpm is not part of this build, TPM will not be used.");
            return false;
        }

        String stateDir = getStateDir(context, vmId);
        String socket = getSocketPath(context, vmId);

        try {
            FileUtils.createDirectory(stateDir);
        } catch (Exception e) {
            Log.e(TAG, "prepare: " + e.getMessage());
            return false;
        }

        String command = "pkill -f \"swtpm.*" + STATE_DIR + "\" 2>/dev/null; "
                + "mkdir -p \"" + stateDir + "\"; "
                + "\"" + binary + "\" socket --tpm2"
                + " --tpmstate dir=\"" + stateDir + "\""
                + " --ctrl type=unixio,path=\"" + socket + "\""
                + " --daemon";

        try {
            new Terminal2(context).executeOnThisThread(command);
        } catch (Exception e) {
            Log.e(TAG, "prepare: failed to start swtpm: " + e.getMessage());
            return false;
        }

        return FileUtils.isFileExists(socket);
    }

    /**
     * The QEMU side of the TPM: a chardev talking to the swtpm socket plus the emulated TPM device.
     * The device name differs between the PC and the ARM virt machine.
     */
    @NonNull
    public static String getQemuArgs(@NonNull Context context, @NonNull String vmId) {
        String socket = getSocketPath(context, vmId);
        String device = MainSettingsManager.getArch(context).equals(MainSettingsManager.ARM64_ARCH)
                ? "tpm-tis-device"
                : "tpm-tis";

        return "-chardev socket,id=chrtpm,path=" + socket
                + " -tpmdev emulator,id=tpm0,chardev=chrtpm"
                + " -device " + device + ",tpmdev=tpm0";
    }

    public static void stop(@NonNull Context context) {
        try {
            new Terminal2(context).executeOnThisThread("pkill -f \"swtpm.*" + STATE_DIR + "\" 2>/dev/null");
        } catch (Exception e) {
            Log.d(TAG, "stop: " + e.getMessage());
        }
    }

    /** Small helper for the UI: why the option cannot be used, or null when it can. */
    @Nullable
    public static String getUnavailableReason(@NonNull Context context) {
        if (isAvailable(context)) return null;
        return context.getString(com.vectras.vm.R.string.tpm_unavailable);
    }

    public static void stopFromApp() {
        Context context = VectrasApp.getContext();
        if (context != null) stop(context);
    }
}
