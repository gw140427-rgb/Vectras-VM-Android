package com.vectras.vm.setupwizard;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * File-level verification and repair for the bundled Termux proot runtime.
 *
 * <p>The bootstrap archive ships {@code libtalloc.so.2} as a regular file, but an older install
 * (or a tar extraction that drops symlinks) may only have {@code libtalloc.so.2.5.0} or a
 * dangling {@code libtalloc.so.2} symlink. This class is independent of Android so the repair
 * logic can be unit tested on the JVM.</p>
 */
public final class ProotRuntime {
    public static final String LIBTALLOC_SO = "libtalloc.so.2";
    public static final String LIBTALLOC_VERSION_PREFIX = "libtalloc.so.2.";
    public static final String LIBANDROID_SHMEM_SO = "libandroid-shmem.so";

    private static final String[] EXECUTABLES = {
            "usr/bin/proot",
            "usr/bin/vectras-pd",
            "usr/bin/termux-x11",
            "usr/bin/termux-x11-preference",
            "usr/bin/termux-chroot",
            "usr/libexec/proot/loader",
            "usr/libexec/proot/loader32"
    };

    private ProotRuntime() {
    }

    public static File usrDir(File filesDir) {
        return new File(filesDir, "usr");
    }

    public static File libDir(File filesDir) {
        return new File(filesDir, "usr/lib");
    }

    public static File prootBinary(File filesDir) {
        return new File(filesDir, "usr/bin/proot");
    }

    public static boolean hasProot(File filesDir) {
        return filesDir != null && prootBinary(filesDir).isFile();
    }

    /**
     * Returns the file that can provide libtalloc.so.2: the real libtalloc.so.2 first, then a
     * versioned file such as libtalloc.so.2.5.0.
     */
    public static File resolveLibtalloc(File filesDir) {
        if (filesDir == null) return null;
        File libDir = libDir(filesDir);
        File direct = new File(libDir, LIBTALLOC_SO);
        if (direct.isFile() && direct.length() > 0) return direct;

        File[] children = libDir.listFiles();
        if (children == null) return null;
        List<File> candidates = new ArrayList<>();
        for (File child : children) {
            String name = child.getName();
            if (name.startsWith(LIBTALLOC_VERSION_PREFIX) && child.isFile() && child.length() > 0) {
                candidates.add(child);
            }
        }
        if (candidates.isEmpty()) return null;
        Collections.sort(candidates, (a, b) -> a.getName().compareTo(b.getName()));
        // Highest version name last (libtalloc.so.2.5.0).
        return candidates.get(candidates.size() - 1);
    }

    /** True when the extracted files contain everything the linker needs for proot. */
    public static boolean hasRequiredLibraries(File filesDir) {
        if (filesDir == null) return false;
        File talloc = new File(libDir(filesDir), LIBTALLOC_SO);
        File shmem = new File(libDir(filesDir), LIBANDROID_SHMEM_SO);
        return talloc.isFile() && talloc.length() > 0 && shmem.isFile() && shmem.length() > 0;
    }

    /** True when proot can be repaired/repaired from the files currently on disk. */
    public static boolean isProotUsable(File filesDir) {
        if (!hasProot(filesDir)) return false;
        File shmem = new File(libDir(filesDir), LIBANDROID_SHMEM_SO);
        return resolveLibtalloc(filesDir) != null && shmem.isFile() && shmem.length() > 0;
    }

    /** True when proot and its libraries are ready to execute without any repair. */
    public static boolean isRuntimeReady(File filesDir) {
        if (!hasProot(filesDir) || !hasRequiredLibraries(filesDir)) return false;
        for (String name : EXECUTABLES) {
            File file = new File(filesDir, name);
            if (file.isFile() && !file.canExecute()) return false;
        }
        return true;
    }

    /**
     * Recreates libtalloc.so.2 from the versioned library when the symlink/file is missing.
     * A plain copy is used so the runtime never depends on the archive tool preserving symlinks.
     */
    public static boolean ensureLibraries(File filesDir) {
        if (filesDir == null) return false;
        File target = new File(libDir(filesDir), LIBTALLOC_SO);
        if (target.isFile() && target.length() > 0) return true;

        File source = resolveLibtalloc(filesDir);
        if (source == null || source.equals(target)) return false;

        // Remove a dangling symlink/zero-byte file before copying.
        if (target.exists() && !target.delete()) {
            return false;
        }
        return copyFile(source, target);
    }

    /** Makes the bootstrap binaries executable and ensures the proot temporary directory exists. */
    public static void ensureExecutables(File filesDir) {
        if (filesDir == null) return;
        for (String name : EXECUTABLES) {
            File file = new File(filesDir, name);
            if (file.isFile() && !file.canExecute()) {
                //noinspection ResultOfMethodCallIgnored
                file.setExecutable(true, false);
            }
        }
        File tmp = new File(filesDir, "usr/tmp");
        if (!tmp.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.mkdirs();
        }
        if (tmp.isDirectory() && !tmp.canWrite()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.setWritable(true, false);
        }
    }

    /** Repairs libraries and permissions; returns true when proot can be executed afterwards. */
    public static boolean repair(File filesDir) {
        if (!hasProot(filesDir)) return false;
        ensureLibraries(filesDir);
        ensureExecutables(filesDir);
        return hasRequiredLibraries(filesDir);
    }

    private static boolean copyFile(File source, File target) {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;
        try (InputStream in = new FileInputStream(source);
             OutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        } catch (IOException e) {
            return false;
        }
        //noinspection ResultOfMethodCallIgnored
        target.setExecutable(true, false);
        return target.isFile() && target.length() == source.length() && target.length() > 0;
    }
}
