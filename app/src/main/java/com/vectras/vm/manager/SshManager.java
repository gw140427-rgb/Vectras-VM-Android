package com.vectras.vm.manager;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.vm.R;
import com.vectras.vm.VMManager;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.utils.ClipboardUltils;
import com.vectras.vm.utils.NetworkUtils;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * User mode networking can forward a host port to the guest SSH server
 * ({@code hostfwd=tcp:127.0.0.1:<port>-:22}). This class keeps the port, the command and the
 * hand-off to an SSH app in one place.
 */
public class SshManager {

    public static final String TAG = "SshManager";
    public static final int DEFAULT_PORT = 2222;
    public static final String DEFAULT_USER = "neovm";
    private static final int MAX_PORT_PROBES = 20;
    private static final Pattern HOSTFWD_PATTERN =
            Pattern.compile("hostfwd=tcp:(?:[^:]*:)?(\\d+)-:22", Pattern.CASE_INSENSITIVE);

    /**
     * The port that will actually be forwarded: the configured one, moved forward while it is
     * taken by another app on this device. Returns -1 when every candidate is taken; callers
     * must check for a non-positive result and boot without forwarding (or keep SSH off) rather
     * than putting the occupied port into the QEMU command line, which fails the whole boot.
     * Note the running VM itself occupies its forwarded port, so this must not be used to
     * re-resolve the port of a VM that is already up.
     */
    public static int resolvePort(int configuredPort) {
        int port = configuredPort > 0 && configuredPort < 65536 ? configuredPort : DEFAULT_PORT;

        if (!isPortInUse(port)) return port;

        for (int i = 1; i <= MAX_PORT_PROBES; i++) {
            int candidate = port + i;
            if (candidate > 65535) break;
            if (!isPortInUse(candidate)) {
                Log.i(TAG, "resolvePort: " + port + " is used, forwarding " + candidate + " instead.");
                return candidate;
            }
        }

        Log.w(TAG, "resolvePort: no free port near " + port + ", SSH forwarding unavailable.");
        return -1;
    }

    public static boolean isPortInUse(int port) {
        try {
            return NetworkUtils.isPortOpen("127.0.0.1", port, 300);
        } catch (Exception e) {
            Log.d(TAG, "isPortInUse: " + e.getMessage());
            return false;
        }
    }

    /** Reads the forwarded port back from a running QEMU command line, 0 when it is not there. */
    public static int getForwardedPort(@Nullable String qemuCommand) {
        if (qemuCommand == null || qemuCommand.isEmpty()) return 0;

        Matcher matcher = HOSTFWD_PATTERN.matcher(qemuCommand);
        if (!matcher.find()) return 0;

        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * The port to show for a VM: the running VM's command line wins, then the saved setting.
     */
    public static int getPortForUi(@NonNull Context context, @Nullable DataMainRoms config) {
        // Only trust the last command line while this very VM is running; it is left over from a
        // previous boot otherwise and would show a port that is not forwarded now.
        if (config != null && !config.vmID.isEmpty() && VMManager.isVMRunning(config.vmID)) {
            int forwarded = getForwardedPort(VMManager.lastQemuCommand);
            if (forwarded > 0) return forwarded;
        }

        if (config != null && config.sshPort > 0) return config.sshPort;

        return DEFAULT_PORT;
    }

    @NonNull
    public static String buildCommand(int port, @Nullable String user) {
        String name = user == null || user.trim().isEmpty() ? DEFAULT_USER : user.trim();
        return String.format(Locale.ROOT, "ssh -p %d %s@127.0.0.1", port, name);
    }

    public static void copyCommand(@NonNull Context context, int port, @Nullable String user) {
        ClipboardUltils.copyToClipboard(context, buildCommand(port, user));
        Toast.makeText(context, R.string.ssh_command_copied, Toast.LENGTH_SHORT).show();
    }

    /**
     * Hands the connection to an installed SSH app. When nothing handles ssh:// the command is
     * copied instead, so the tap is never a dead end.
     */
    public static void openInApp(@NonNull Context context, int port, @Nullable String user) {
        String name = user == null || user.trim().isEmpty() ? DEFAULT_USER : user.trim();
        Uri uri = Uri.parse("ssh://" + name + "@127.0.0.1:" + port);

        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            if (intent.resolveActivity(context.getPackageManager()) == null) {
                copyCommand(context, port, name);
                Toast.makeText(context, R.string.ssh_no_terminal_app, Toast.LENGTH_LONG).show();
                return;
            }
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            copyCommand(context, port, name);
            Toast.makeText(context, R.string.ssh_no_terminal_app, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Log.e(TAG, "openInApp: " + e.getMessage());
            copyCommand(context, port, name);
        }
    }

    /**
     * Persists the SSH settings of a VM. A non-positive port is the "no free port" sentinel from
     * {@link #resolvePort}: SSH then stays off instead of being saved as on with a port that
     * cannot be forwarded, and the previously configured port is kept for the next attempt.
     */
    public static void saveConfig(@NonNull DataMainRoms config, boolean enabled, int port) {
        if (port > 0 && port < 65536) {
            config.sshPort = port;
            config.sshForward = enabled;
        } else {
            if (config.sshPort <= 0 || config.sshPort >= 65536) config.sshPort = DEFAULT_PORT;
            config.sshForward = false;
        }
        VMManager.replaceToVMList(-1, config.vmID, config);
    }
}
