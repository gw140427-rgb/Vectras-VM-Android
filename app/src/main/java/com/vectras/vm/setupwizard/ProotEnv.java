package com.vectras.vm.setupwizard;

import java.io.File;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Environment required to start the bundled Termux proot from NeoVM's private files directory.
 *
 * <p>The Termux proot binary links libtalloc.so.2 / libandroid-shmem.so and looks for its loader
 * under Termux's own prefix. NeoVM keeps those files under {@code filesDir/usr}, so the app has
 * to provide the library search path and explicit proot loader/tmp paths.</p>
 */
public final class ProotEnv {
    public static final String LIBRARY_PATH = "LD_LIBRARY_PATH";
    public static final String PROOT_LOADER = "PROOT_LOADER";
    public static final String PROOT_LOADER_32 = "PROOT_LOADER_32";
    public static final String PROOT_TMP_DIR = "PROOT_TMP_DIR";

    private ProotEnv() {
    }

    public static String libraryDir(File filesDir) {
        return new File(filesDir, "usr/lib").getAbsolutePath();
    }

    public static String loaderPath(File filesDir) {
        return new File(filesDir, "usr/libexec/proot/loader").getAbsolutePath();
    }

    public static String loader32Path(File filesDir) {
        return new File(filesDir, "usr/libexec/proot/loader32").getAbsolutePath();
    }

    public static String tmpDir(File filesDir) {
        return new File(filesDir, "usr/tmp").getAbsolutePath();
    }

    /** Prepends the app's library directory to any existing LD_LIBRARY_PATH without duplicates. */
    public static String libraryPathValue(File filesDir, String existing) {
        String libraryDir = libraryDir(filesDir);
        if (existing == null || existing.trim().isEmpty()) return libraryDir;

        StringBuilder value = new StringBuilder(libraryDir);
        for (String part : existing.split(":")) {
            if (part.isEmpty() || part.equals(libraryDir)) continue;
            value.append(':').append(part);
        }
        return value.toString();
    }

    /** Applies the proot environment to a mutable ProcessBuilder-style environment map. */
    public static void apply(Map<String, String> environment, File filesDir) {
        environment.put(LIBRARY_PATH, libraryPathValue(filesDir, environment.get(LIBRARY_PATH)));
        environment.put(PROOT_LOADER, loaderPath(filesDir));
        environment.put(PROOT_LOADER_32, loader32Path(filesDir));
        environment.put(PROOT_TMP_DIR, tmpDir(filesDir));
    }

    /** Applies the same values to the "NAME=value" list used by Termux terminal sessions. */
    public static void applyToList(List<String> environment, File filesDir) {
        String existingLibraryPath = null;
        Iterator<String> iterator = environment.iterator();
        while (iterator.hasNext()) {
            String entry = iterator.next();
            if (entry.startsWith(LIBRARY_PATH + "=")) {
                if (existingLibraryPath == null) {
                    existingLibraryPath = entry.substring(LIBRARY_PATH.length() + 1);
                }
                iterator.remove();
            } else if (entry.startsWith(PROOT_LOADER + "=")
                    || entry.startsWith(PROOT_LOADER_32 + "=")
                    || entry.startsWith(PROOT_TMP_DIR + "=")) {
                iterator.remove();
            }
        }
        environment.add(LIBRARY_PATH + "=" + libraryPathValue(filesDir, existingLibraryPath));
        environment.add(PROOT_LOADER + "=" + loaderPath(filesDir));
        environment.add(PROOT_LOADER_32 + "=" + loader32Path(filesDir));
        environment.add(PROOT_TMP_DIR + "=" + tmpDir(filesDir));
    }
}
