package com.vectras.vm.utils;

import android.util.Log;

import com.vectras.vm.VectrasApp;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.utils.IOUtils;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class TarUtils {
    private static final String TAG = "TarUtils";

    private TarUtils() {

    }

    public static void compress(String name, File... files) throws IOException {
        try (TarArchiveOutputStream out = getTarArchiveOutputStream(name)){
            for (File file : files){
                addToArchiveCompression(out, file, ".");
            }
        }
    }

    public static void decompress(String in, File out) throws IOException {
        // Same limits as isAllowExtract, enforced while writing: validation and
        // extraction are separate passes over a file that could change in between.
        final long maxFileSize = 200L * 1024 * 1024;
        final long maxTotalSize = 4000L * 1024 * 1024;
        final int maxFileCount = 10_000;
        long totalSize = 0;
        int fileCount = 0;
        File canonicalOut = out.getCanonicalFile();
        if (!canonicalOut.exists() && !canonicalOut.mkdirs()) {
            throw new IOException("decompress: cannot create " + canonicalOut);
        }

        InputStream rawIn = new FileInputStream(in);
        if (in.endsWith(".tar.gz") || in.endsWith(".tgz")) {
            rawIn = new GzipCompressorInputStream(rawIn);
        }
        try (TarArchiveInputStream fin = new TarArchiveInputStream(new BufferedInputStream(rawIn))) {
            TarArchiveEntry entry;
            while ((entry = fin.getNextTarEntry()) != null) {
                if (++fileCount > maxFileCount) {
                    throw new IOException("decompress: too many entries");
                }
                if (entry.isDirectory()) {
                    continue;
                }

                // Every entry is checked here as well; the caller's single up front check does not
                // protect a second extraction path.
                // Links and device/fifo entries are never materialized here: a symlink
                // entry followed by a file under it is the classic tar-slip escape.
                if (!entry.isFile() || entry.isSymbolicLink() || entry.isLink()) {
                    Log.w(TAG, "decompress: skipped non-file entry " + entry.getName());
                    continue;
                }
                long size = entry.getSize();
                if (size < 0 || size > maxFileSize || totalSize + size > maxTotalSize) {
                    throw new IOException("decompress: entry too large: " + entry.getName());
                }
                totalSize += size;

                if (!isSafePath(entry.getName(), canonicalOut.getAbsolutePath())) {
                    Log.w(TAG, "decompress: skipped " + entry.getName());
                    continue;
                }

                File curfile = new File(canonicalOut, entry.getName());
                File parent = curfile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                // Re-check after mkdirs: a pre-existing symlink in the destination
                // tree must not redirect the write outside it.
                String parentPath = parent == null ? canonicalOut.getCanonicalPath()
                        : parent.getCanonicalPath();
                if (!parentPath.equals(canonicalOut.getCanonicalPath())
                        && !parentPath.startsWith(canonicalOut.getCanonicalPath() + File.separator)) {
                    Log.w(TAG, "decompress: skipped symlink escape " + entry.getName());
                    continue;
                }
                if (java.nio.file.Files.isSymbolicLink(curfile.toPath())) {
                    Log.w(TAG, "decompress: skipped symlink target " + entry.getName());
                    continue;
                }

                long written = 0;
                try (FileOutputStream fileOutputStream = new FileOutputStream(curfile)) {
                    byte[] buffer = new byte[64 * 1024];
                    int n;
                    while ((n = fin.read(buffer)) != -1) {
                        written += n;
                        if (written > maxFileSize) {
                            throw new IOException("decompress: entry grew past limit: "
                                    + entry.getName());
                        }
                        fileOutputStream.write(buffer, 0, n);
                    }
                }
            }
        }
    }

    private static TarArchiveOutputStream getTarArchiveOutputStream(String name) throws IOException {
        TarArchiveOutputStream taos = new TarArchiveOutputStream(new FileOutputStream(name));
        // TAR has an 8 gig file limit by default, this gets around that
        taos.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_STAR);
        // TAR originally didn't support long file names, so enable the support for it
        taos.setLongFileMode(TarArchiveOutputStream.LONGFILE_GNU);
        taos.setAddPaxHeadersForNonAsciiNames(true);
        return taos;
    }

    private static void addToArchiveCompression(TarArchiveOutputStream out, File file, String dir) throws IOException {
        String entry = dir + File.separator + file.getName();
        if (file.isFile()){
            out.putArchiveEntry(new TarArchiveEntry(file, entry));
            try (FileInputStream in = new FileInputStream(file)){
                IOUtils.copy(in, out);
            }
            out.closeArchiveEntry();
        } else if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null){
                for (File child : children){
                    addToArchiveCompression(out, child, entry);
                }
            }
        } else {
            System.out.println(file.getName() + " is not supported");
        }
    }

    public static boolean isAllowExtract(String tarFile) throws Exception {

        File cacheDir = VectrasApp.getContext().getCacheDir();
        File tarTestDir = new File(cacheDir, "tartest");

        if (!tarTestDir.exists() && !tarTestDir.mkdirs()) {
            Log.e(TAG, "isAllowExtract: Failed to create tartest directory!");
            return false;
        }

        File canonicalDestDir = tarTestDir.getCanonicalFile();

        long MAX_FILE_SIZE = 200L * 1024 * 1024;   // 200 MB
        long MAX_TOTAL_SIZE = 4000L * 1024 * 1024;   // 4000 MB
        int  MAX_FILE_COUNT = 10_000;

        long totalSize = 0;
        int fileCount = 0;

        InputStream in;

        if (tarFile.endsWith(".tar.gz")) {
            in = new GzipCompressorInputStream(new FileInputStream(tarFile));
        } else {
            in = new FileInputStream(tarFile);
        }

        try (TarArchiveInputStream tarIn = new TarArchiveInputStream( new BufferedInputStream(in))) {

            TarArchiveEntry entry;
            while ((entry = tarIn.getNextEntry()) != null) {

                String name = entry.getName();

                // Only regular files, directories and safe links may be installed.
                // Device nodes, fifos and setuid/setgid files have no place in a
                // QEMU bootstrap archive and are a privilege-escalation vector.
                if (!entry.isFile() && !entry.isDirectory()
                        && !entry.isSymbolicLink() && !entry.isLink()) {
                    Log.w(TAG, "Special entry in TAR: " + name);
                    return false;
                }
                if ((entry.getMode() & 06000) != 0) {
                    Log.w(TAG, "Setuid/setgid entry in TAR: " + name);
                    return false;
                }

                if (entry.isSymbolicLink() || entry.isLink()) {
                    if (!isSafeLink(entry, canonicalDestDir)) {
                        Log.w(TAG, "Unsafe link in TAR: " + name + " -> " + entry.getLinkName());
                        return false;
                    }
                }

                if (!isSafePath(name, canonicalDestDir.getAbsolutePath())) {
                    return false;
                }

                long size = entry.getSize();
                if (size < 0 || size > MAX_FILE_SIZE) {
                    Log.w(TAG, "Invalid entry size: " + name);
                    return false;
                }

                totalSize += size;
                fileCount++;

                if (totalSize > MAX_TOTAL_SIZE || fileCount > MAX_FILE_COUNT) {
                    Log.w(TAG, "Tar bomb detected!");
                    return false;
                }
            }
        }

        return true;
    }

    private static boolean isSafeLink(TarArchiveEntry entry, File canonicalDestDir) throws IOException {
        String linkName = entry.getLinkName();
        if (linkName == null || linkName.isEmpty() || linkName.startsWith("/") || linkName.startsWith("\\")) {
            return false;
        }

        File entryFile = new File(canonicalDestDir, entry.getName());
        File linkTarget = entry.isSymbolicLink()
                ? new File(entryFile.getParentFile(), linkName)
                : new File(canonicalDestDir, linkName);

        String destinationPath = canonicalDestDir.getCanonicalPath();
        String targetPath = linkTarget.getCanonicalPath();
        return targetPath.startsWith(destinationPath + File.separator);
    }


    public static boolean isSafePath(String name, String targetDir) throws IOException {
        if (name.startsWith("/") || name.startsWith("\\")) {
            Log.w(TAG, "Absolute path blocked: " + name);
            return false;
        }

        File destDir = new File(targetDir);
        File outFile = new File(destDir, name);

        String destPath = destDir.getCanonicalPath();
        String outPath  = outFile.getCanonicalPath();

        if (!outPath.startsWith(destPath + File.separator) && !name.equals("./")) {
            Log.w(TAG, "TarSlip detected: " + name);
            return false;
        }
        return true;
    }
}
