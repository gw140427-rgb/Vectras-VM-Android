package com.vectras.vm.manager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.vm.R;

import java.util.Locale;

/**
 * Turns a QEMU run log into a single, human readable cause so the user does not have to read
 * hundreds of lines of terminal output. The messages are resource strings so they follow the
 * app language.
 */
public class QemuDiagnostics {

    public static final String TAG = "QemuDiagnostics";

    public static class Diagnosis {
        public final int cause;
        public final int messageRes;

        Diagnosis(int cause, int messageRes) {
            this.cause = cause;
            this.messageRes = messageRes;
        }
    }

    public static final int CAUSE_UNKNOWN = 0;
    public static final int CAUSE_MEMORY = 1;
    public static final int CAUSE_DISK_MISSING = 2;
    public static final int CAUSE_PORT_IN_USE = 3;
    public static final int CAUSE_BAD_OPTION = 4;
    public static final int CAUSE_PERMISSION = 5;
    public static final int CAUSE_ENVIRONMENT = 6;
    public static final int CAUSE_IMAGE_CORRUPT = 7;
    public static final int CAUSE_SNAPSHOT = 8;
    public static final int CAUSE_TPM = 9;
    public static final int CAUSE_DISPLAY = 10;
    public static final int CAUSE_CPU_MODEL = 11;
    public static final int CAUSE_IMAGE_LOCKED = 12;
    public static final int CAUSE_NOT_ENOUGH_STORAGE = 13;

    /**
     * @param log    the log the terminal produced for the QEMU command
     * @param status the last exit status (0 means the command finished as asked)
     */
    @Nullable
    public static Diagnosis analyze(@Nullable String log, int status) {
        String text = log == null ? "" : log.toLowerCase(Locale.ROOT);

        // Only a log with something in it can be diagnosed; an empty log on a clean exit is fine.
        if (text.trim().isEmpty()) return null;

        if (containsAny(text,
                "cannot allocate memory",
                "out of memory",
                "failed to allocate",
                "cannot set up guest memory",
                "oom")) {
            return new Diagnosis(CAUSE_MEMORY, R.string.diagnosis_memory);
        }

        if (containsAny(text,
                "could not open '",
                "could not open disk image",
                "could not open iso",
                "no such file or directory",
                "failed to open disk image")) {
            return new Diagnosis(CAUSE_DISK_MISSING, R.string.diagnosis_disk_missing);
        }

        if (containsAny(text,
                "address already in use",
                "could not set up host forwarding rule",
                "could not bind",
                "bind() failed",
                "failed to bind socket")) {
            return new Diagnosis(CAUSE_PORT_IN_USE, R.string.diagnosis_port_in_use);
        }

        if (containsAny(text,
                "invalid option",
                "unrecognized option",
                "unknown option",
                "invalid parameter",
                "invalid argument",
                "parameter '",
                "invalid accelerator")) {
            return new Diagnosis(CAUSE_BAD_OPTION, R.string.diagnosis_bad_option);
        }

        if (containsAny(text,
                "permission denied",
                "operation not permitted")) {
            return new Diagnosis(CAUSE_PERMISSION, R.string.diagnosis_permission);
        }

        if (containsAny(text,
                "proot\":" , "proot: error",
                "command not found",
                "no such file or directory: qemu",
                "exec format error",
                "libiscsi",
                "error while loading shared libraries")) {
            return new Diagnosis(CAUSE_ENVIRONMENT, R.string.diagnosis_environment);
        }

        if (containsAny(text,
                "qcow2 is corrupt",
                "is corrupt",
                "invalid cluster",
                "could not read image",
                "error while reading")) {
            return new Diagnosis(CAUSE_IMAGE_CORRUPT, R.string.diagnosis_image_corrupt);
        }

        // These used to match the bare words "snapshot" and "tpm", so an ordinary log line that
        // mentioned either was reported as that failure. Only the error wordings count now.
        if (containsAny(text,
                "error while loading vm state",
                "could not load snapshot",
                "error while loading snapshot",
                "snapshot does not exist",
                "snapshot not found",
                "invalid snapshot",
                "could not delete snapshot")) {
            return new Diagnosis(CAUSE_SNAPSHOT, R.string.diagnosis_snapshot);
        }

        if (containsAny(text,
                "swtpm",
                "tpmdev",
                "could not open tpm",
                "tpm device",
                "error: tpm")) {
            return new Diagnosis(CAUSE_TPM, R.string.diagnosis_tpm);
        }

        if (containsAny(text,
                "gtk initialization failed",
                "opengl is not available",
                "couldn't connect to xserver",
                "x11 not available",
                "invalid sdl display")) {
            return new Diagnosis(CAUSE_DISPLAY, R.string.diagnosis_display);
        }

        if (containsAny(text,
                "unable to find cpu model",
                "unknown cpu",
                "cpu model not supported",
                "requested feature",
                "unsupported cpu")) {
            return new Diagnosis(CAUSE_CPU_MODEL, R.string.diagnosis_cpu_model);
        }

        if (containsAny(text,
                "another process using",
                "is locked",
                "failed to lock")) {
            return new Diagnosis(CAUSE_IMAGE_LOCKED, R.string.diagnosis_image_locked);
        }

        if (containsAny(text,
                "no space left on device",
                "disk quota exceeded")) {
            return new Diagnosis(CAUSE_NOT_ENOUGH_STORAGE, R.string.diagnosis_storage);
        }

        if (containsAny(text, "killed") || status == 137) {
            return new Diagnosis(CAUSE_MEMORY, R.string.diagnosis_memory);
        }

        // A command that exited with status 0 finished as asked. Its log is then just output, not
        // a failure, so the caller must not be told that something went wrong.
        if (status == 0) return null;

        return new Diagnosis(CAUSE_UNKNOWN, R.string.diagnosis_unknown);
    }

    /**
     * A one line summary for dialogs and toasts, already localized.
     */
    @NonNull
    public static String describe(@NonNull android.content.Context context, @NonNull Diagnosis diagnosis) {
        return context.getString(diagnosis.messageRes);
    }

    /**
     * Convenience wrapper: analyze and localize in one call. Returns an empty string when there is
     * nothing worth telling the user.
     */
    @NonNull
    public static String summarize(@NonNull android.content.Context context, @Nullable String log, int status) {
        Diagnosis diagnosis = analyze(log, status);
        if (diagnosis == null) return "";
        return describe(context, diagnosis);
    }

    private static boolean containsAny(String text, String... needles) {
        for (String needle : needles) {
            if (text.contains(needle)) return true;
        }
        return false;
    }
}
