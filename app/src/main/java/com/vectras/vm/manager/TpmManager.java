package com.vectras.vm.manager;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.VectrasApp;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vterm.Terminal2;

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
        return getBinaryPath(context) != null && isSupportedArch(context);
    }

    /**
     * The emulated TPM device exists on the PC (tpm-tis) and ARM virt (tpm-tis-device)
     * machines. PPC has no such device, so wiring swtpm up there only breaks the boot.
     */
    public static boolean isSupportedArch(@NonNull Context context) {
        return isSupportedArch(MainSettingsManager.getArch(context));
    }

    public static boolean isSupportedArch(@Nullable String arch) {
        return arch == null || !MainSettingsManager.PPC_ARCH.equals(arch);
    }

    /** Single-quotes a value for the shell command Terminal2 runs. */
    @NonNull
    private static String shellQuote(@NonNull String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    /**
     * pkill pattern that matches only this VM's swtpm: the state directory contains the vmId, so
     * stopping one VM no longer kills the TPM of every other running VM. Regex metacharacters in
     * the path are escaped for the extended regex pkill uses.
     */
    @NonNull
    private static String killPattern(@NonNull Context context, @NonNull String vmId) {
        String stateDir = getStateDir(context, vmId);
        StringBuilder pattern = new StringBuilder("swtpm.*");
        for (int i = 0; i < stateDir.length(); i++) {
            char c = stateDir.charAt(i);
            if (".+*?()[]{}^$|\\".indexOf(c) >= 0) pattern.append('\\');
            pattern.append(c);
        }
        return pattern.toString();
    }

    /**
     * Starts swtpm for this VM. Returns true when a TPM socket is ready to be used by QEMU.
     */
    public static boolean prepare(@NonNull Context context, @NonNull String vmId) {
        if (!isSupportedArch(context)) {
            Log.i(TAG, "prepare: no TPM device on this architecture, TPM will not be used.");
            return false;
        }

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

        // Kill only this VM's previous swtpm and remove its socket before starting a new one:
        // a stale socket file left by a dead daemon otherwise looks exactly like a ready TPM,
        // and the new daemon cannot bind over it.
        String command = "pkill -f " + shellQuote(killPattern(context, vmId)) + " 2>/dev/null; "
                + "rm -f " + shellQuote(socket) + "; "
                + "mkdir -p " + shellQuote(stateDir) + "; "
                + shellQuote(binary) + " socket --tpm2"
                + " --tpmstate dir=" + shellQuote(stateDir)
                + " --ctrl type=unixio,path=" + shellQuote(socket)
                + " --daemon";

        try {
            new Terminal2(context).executeOnThisThread(command);
        } catch (Exception e) {
            Log.e(TAG, "prepare: failed to start swtpm: " + e.getMessage());
            return false;
        }

        // --daemon returns before the socket necessarily exists, so poll briefly instead of
        // checking once and reporting a starting daemon as failed (or a stale file as ready).
        for (int i = 0; i < 20; i++) {
            if (FileUtils.isFileExists(socket)) return true;
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        Log.e(TAG, "prepare: swtpm socket did not appear: " + socket);
        return FileUtils.isFileExists(socket);
    }

    /**
     * The QEMU side of the TPM: a chardev talking to the swtpm socket plus the emulated TPM device.
     * The device name differs between the PC and the ARM virt machine.
     */
    @NonNull
    public static String getQemuArgs(@NonNull Context context, @NonNull String vmId) {
        // No TPM device on PPC: produce no arguments rather than a device QEMU rejects.
        if (!isSupportedArch(context)) return "";

        String socket = getSocketPath(context, vmId);
        String device = MainSettingsManager.getArch(context).equals(MainSettingsManager.ARM64_ARCH)
                ? "tpm-tis-device"
                : "tpm-tis";

        return "-chardev socket,id=chrtpm,path=" + socket
                + " -tpmdev emulator,id=tpm0,chardev=chrtpm"
                + " -device " + device + ",tpmdev=tpm0";
    }

    /** Stops only this VM's swtpm and removes its socket. Other VMs keep their TPM. */
    public static void stop(@NonNull Context context, @NonNull String vmId) {
        try {
            new Terminal2(context).executeOnThisThread(
                    "pkill -f " + shellQuote(killPattern(context, vmId)) + " 2>/dev/null; "
                            + "rm -f " + shellQuote(getSocketPath(context, vmId)));
        } catch (Exception e) {
            Log.d(TAG, "stop: " + e.getMessage());
        }
    }

    /** Stops every VM's swtpm. Kept for the app-wide shutdown path. */
    public static void stop(@NonNull Context context) {
        try {
            new Terminal2(context).executeOnThisThread("pkill -f \"swtpm.*" + STATE_DIR + "\" 2>/dev/null");
        } catch (Exception e) {
            Log.d(TAG, "stop: " + e.getMessage());
        }
    }

    /**
     * Small helper for the UI: why the option cannot be used, or null when it can. An
     * unsupported architecture is reported as such: blaming the missing swtpm binary there
     * would suggest adding it could enable TPM, but PPC has no emulated TPM device to wire
     * it to. There is no string resource for that case yet, so it follows the hardcoded
     * English notes elsewhere in the power-feature dialogs.
     */
    @Nullable
    public static String getUnavailableReason(@NonNull Context context) {
        if (isAvailable(context)) return null;
        if (!isSupportedArch(context)) {
            return "TPM is not supported on this architecture, so TPM stays off.";
        }
        return context.getString(com.vectras.vm.R.string.tpm_unavailable);
    }

    public static void stopFromApp() {
        Context context = VectrasApp.getContext();
        if (context != null) stop(context);
    }
}
