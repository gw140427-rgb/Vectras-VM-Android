package com.vectras.vm.utils;

import static android.os.Build.VERSION.SDK_INT;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.R;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class ZipUtils {

    public static final String TAG = "ZipUtils";
    public static int lastProgress = 0;
    public static double lastZipFileSize = 0;
    public static String lastErrorContent = "";

    // Audit 1/18: an imported archive is untrusted input. Cap the entry count and the total
    // extracted size, and never extract more than the destination volume can hold (minus a
    // small reserve so a full disk does not take the rest of the app down with it). The
    // absolute cap is generous because a legitimate VM disk image can be tens of GB; the
    // usable-space comparison is the binding limit on a real device.
    private static final int MAX_ENTRIES = 10_000;
    private static final long MAX_EXTRACTED_BYTES = 1L << 40; // 1 TiB
    private static final long FREE_SPACE_RESERVE_BYTES = 16L * 1024 * 1024;

    public static void reset() {
        lastProgress = 0;
        lastZipFileSize = 0;
    }

    public static boolean extract(
            Context context,
            String fileZip,
            String destDir,
            TextView statusTextView,
            ProgressBar progressBar
    ) {
        if (context == null || fileZip == null || fileZip.isEmpty()
                || destDir == null || destDir.isEmpty()) {
            lastErrorContent = "extract: missing argument";
            return false;
        }

        if (MainSettingsManager.getCheckBeforeExtract(context)) {
            updateStatus(statusTextView, progressBar, context.getString(R.string.checking), 0);
            if (isZipFileCorrupted(context, fileZip)) return false;
        }

        try {
            // Pre-scan the central directory: reject zip-slip entries, duplicates and
            // oversized archives before a single byte is written.
            long totalSize = prescanZipFile(fileZip, destDir);

            try (InputStream in = new BufferedInputStream(new FileInputStream(fileZip))) {
                return extractStream(context, in, destDir, statusTextView, progressBar, totalSize);
            }
        } catch (Exception e) {
            Log.e(TAG, "extract: ", e);
            lastErrorContent = e.toString();
            return false;
        }
    }

    public static boolean extract(
            Context context,
            Uri fileZip,
            String destDir,
            TextView statusTextView,
            ProgressBar progressBar
    ) {
        if (context == null || fileZip == null || destDir == null || destDir.isEmpty()) {
            lastErrorContent = "extract: missing argument";
            return false;
        }

        try {
            boolean sizeCalculation;

            if (MainSettingsManager.getSmartSizeCalculation(context)) {
                // >7GB
                sizeCalculation = SDK_INT < 31 && DeviceUtils.totalMemoryCapacity(context) > 7L * 1024 * 1024 * 1024;
            } else {
                sizeCalculation = false;
            }

            long totalSize = -1;

            //Can be skipped as it may not get the size and is time-consuming. When it does
            //run it also validates the entries up front; when it does not, extractStream()
            //still enforces every limit while writing.
            if (sizeCalculation) {
                InputStream inputStream = context.getContentResolver().openInputStream(fileZip);
                if (inputStream == null) throw new IOException("Cannot open " + fileZip);

                try (ZipInputStream sizeCounter = new ZipInputStream(new BufferedInputStream(inputStream))) {
                    totalSize = prescanEntries(sizeCounter, destDir);
                }
            }

            InputStream inputStream2 = context.getContentResolver().openInputStream(fileZip);
            if (inputStream2 == null) throw new IOException("Cannot open " + fileZip);

            try (InputStream in = new BufferedInputStream(inputStream2)) {
                return extractStream(context, in, destDir, statusTextView, progressBar, totalSize);
            }
        } catch (Exception e) {
            Log.e(TAG, "extract: ", e);
            lastErrorContent = e.toString();
            return false;
        }
    }

    /**
     * Validates every entry of a zip file without extracting it.
     *
     * @return the declared total extracted size, or -1 when an entry does not declare one
     */
    private static long prescanZipFile(String fileZip, String destDir) throws IOException {
        long totalSize = 0;
        boolean sizeKnown = true;
        int count = 0;
        Set<String> seenFiles = new HashSet<>();

        try (ZipFile zipFile = new ZipFile(fileZip)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                count++;
                if (count > MAX_ENTRIES)
                    throw new IOException("Too many entries in archive: " + count);

                String relative = relativePathOf(entry, destDir);
                if (relative == null) continue; // the destination directory itself

                if (!entry.isDirectory() && !seenFiles.add(relative))
                    throw new IOException("Duplicate entry in archive: " + entry.getName());

                if (entry.getSize() < 0) {
                    sizeKnown = false;
                } else {
                    totalSize += entry.getSize();
                    if (totalSize > MAX_EXTRACTED_BYTES)
                        throw new IOException("Archive extracts to more than the allowed total");
                }
            }
        }

        return sizeKnown ? totalSize : -1;
    }

    /** Same validation as {@link #prescanZipFile} for a stream that has to be read sequentially. */
    private static long prescanEntries(ZipInputStream zin, String destDir) throws IOException {
        long totalSize = 0;
        boolean sizeKnown = true;
        int count = 0;
        Set<String> seenFiles = new HashSet<>();
        ZipEntry entry;

        while ((entry = zin.getNextEntry()) != null) {
            count++;
            if (count > MAX_ENTRIES)
                throw new IOException("Too many entries in archive: " + count);

            String relative = relativePathOf(entry, destDir);
            if (relative != null && !entry.isDirectory() && !seenFiles.add(relative))
                throw new IOException("Duplicate entry in archive: " + entry.getName());

            if (entry.getSize() < 0) {
                sizeKnown = false;
            } else {
                totalSize += entry.getSize();
                if (totalSize > MAX_EXTRACTED_BYTES)
                    throw new IOException("Archive extracts to more than the allowed total");
            }
            zin.closeEntry();
        }

        return sizeKnown ? totalSize : -1;
    }

    /**
     * Extracts into a temporary sibling folder first and only moves the verified result into
     * place. Any failure (zip slip, duplicate, size limit, I/O error) removes the temporary
     * folder and leaves the destination exactly as it was.
     */
    private static boolean extractStream(
            Context context,
            InputStream inputStream,
            String destDir,
            TextView statusTextView,
            ProgressBar progressBar,
            long totalSize
    ) {
        File dest = new File(destDir);
        File staging = null;

        try {
            if (dest.exists() && !dest.isDirectory())
                throw new IOException("Destination is not a folder: " + destDir);

            File parent = dest.getCanonicalFile().getParentFile();
            if (parent == null) throw new IOException("Destination has no parent folder: " + destDir);
            if (!parent.exists() && !parent.mkdirs())
                throw new IOException("Cannot create folder: " + parent.getAbsolutePath());

            long usable = parent.getUsableSpace();
            long limit = Math.min(MAX_EXTRACTED_BYTES,
                    usable > FREE_SPACE_RESERVE_BYTES ? usable - FREE_SPACE_RESERVE_BYTES : 0);
            if (limit <= 0)
                throw new IOException("Not enough free space to extract into " + destDir);
            if (totalSize > limit)
                throw new IOException("Archive needs " + totalSize + " bytes but only "
                        + limit + " are available");

            staging = new File(parent, ".neovm-extract-" + UUID.randomUUID());
            if (!staging.mkdirs())
                throw new IOException("Cannot create temporary folder: " + staging.getAbsolutePath());
            String stagingPath = staging.getCanonicalPath();

            byte[] buffer = new byte[DeviceUtils.totalMemoryCapacity(context) < 4L * 1024 * 1024 * 1024
                    ? 64 * 1024 : 128 * 1024];

            List<String> relativeDirs = new ArrayList<>();
            Map<String, Long> relativeFiles = new HashMap<>();
            Set<String> seenFiles = new HashSet<>();
            long extractedSize = 0;
            int count = 0;
            long lastProgress = -1;

            try (ZipInputStream zin = new ZipInputStream(inputStream)) {
                ZipEntry entry;
                while ((entry = zin.getNextEntry()) != null) {
                    count++;
                    if (count > MAX_ENTRIES)
                        throw new IOException("Too many entries in archive: " + count);

                    // Audit 1: a single entry escaping the destination fails the whole
                    // import instead of being silently skipped or, worse, written outside.
                    String relative = relativePathOf(entry, stagingPath);
                    if (relative == null) {
                        zin.closeEntry();
                        continue;
                    }

                    File newFile = new File(staging, relative);

                    if (entry.isDirectory()) {
                        if (newFile.exists() && !newFile.isDirectory())
                            throw new IOException("Entry collides with an earlier entry: " + entry.getName());
                        if (!newFile.exists() && !newFile.mkdirs())
                            throw new IOException("Cannot create folder: " + relative);
                        if (!relativeDirs.contains(relative)) relativeDirs.add(relative);
                        zin.closeEntry();
                        continue;
                    }

                    if (!seenFiles.add(relative))
                        throw new IOException("Duplicate entry in archive: " + entry.getName());
                    if (newFile.exists())
                        throw new IOException("Entry collides with an earlier entry: " + entry.getName());

                    File entryParent = newFile.getParentFile();
                    if (entryParent != null && !entryParent.exists() && !entryParent.mkdirs())
                        throw new IOException("Cannot create folder for: " + relative);

                    long fileExtracted = 0;
                    try (FileOutputStream fos = new FileOutputStream(newFile)) {
                        int len;
                        while ((len = zin.read(buffer)) > 0) {
                            fileExtracted += len;
                            extractedSize += len;
                            if (extractedSize > limit)
                                throw new IOException("Archive extracts to more than the available space");
                            fos.write(buffer, 0, len);

                            if (totalSize > 0) {
                                long progress = extractedSize * 100 / totalSize;
                                if (progress != lastProgress) {
                                    lastProgress = progress;
                                    updateStatus(
                                            statusTextView,
                                            progressBar,
                                            (progress == 0 || progress > 100 ?
                                                    context.getString(R.string.importing) :
                                                    context.getString(R.string.completed) + " " + progress + "%")
                                                    + "\n" + context.getString(R.string.please_stay_here),
                                            (int) Math.min(progress, 100)
                                    );
                                }
                            } else if (extractedSize > lastProgress + (1024 * 1024) || lastProgress < 1) {
                                lastProgress = extractedSize;
                                long mb = extractedSize / (1024 * 1024);
                                updateStatus(
                                        statusTextView,
                                        progressBar,
                                        (mb == 0 ?
                                                context.getString(R.string.importing) :
                                                context.getString(R.string.completed) + " " + NumberUtils.getFormatSizeFromMB(mb))
                                                + "\n" + context.getString(R.string.please_stay_here),
                                        0
                                );
                            }
                        }
                    }
                    zin.closeEntry();

                    if (entry.getSize() >= 0 && fileExtracted != entry.getSize())
                        throw new IOException("Entry size mismatch: " + entry.getName());
                    relativeFiles.put(relative, fileExtracted);
                }
            }

            // Verify the staged result before it is allowed to replace anything.
            for (Map.Entry<String, Long> file : relativeFiles.entrySet()) {
                File staged = new File(staging, file.getKey());
                if (!staged.isFile() || staged.length() != file.getValue())
                    throw new IOException("Extracted file failed verification: " + file.getKey());
            }
            if (totalSize >= 0 && extractedSize != totalSize)
                throw new IOException("Extracted size mismatch: " + extractedSize + " != " + totalSize);

            commitStaged(staging, dest, relativeDirs, new ArrayList<>(relativeFiles.keySet()));
            staging = null; // moved into place, or emptied and removed by commitStaged()
            return true;
        } catch (Exception e) {
            Log.e(TAG, "extract: ", e);
            lastErrorContent = e.toString();
            return false;
        } finally {
            if (staging != null) deleteRecursively(staging);
        }
    }

    /**
     * Moves the staged tree into the destination. Pre-existing files that would be
     * overwritten are first moved aside inside the staging folder, so a failure halfway
     * through can restore the destination to its previous state.
     */
    private static void commitStaged(File staging, File dest,
                                     List<String> relativeDirs, List<String> relativeFiles)
            throws IOException {
        if (!dest.exists()) {
            if (staging.renameTo(dest)) return;
            if (!dest.mkdirs()) throw new IOException("Cannot create folder: " + dest.getAbsolutePath());
        }

        String backupName = ".neovm-backup";
        while (relativeFiles.contains(backupName) || relativeDirs.contains(backupName))
            backupName += "-x";
        File backupRoot = new File(staging, backupName);

        List<File> movedTargets = new ArrayList<>();
        List<File[]> backedUp = new ArrayList<>(); // [original location, backup location]
        List<File> createdDirs = new ArrayList<>();

        try {
            for (String relative : relativeDirs) {
                File targetDir = new File(dest, relative);
                if (targetDir.exists()) {
                    if (!targetDir.isDirectory())
                        throw new IOException("Entry collides with an existing file: " + relative);
                } else {
                    if (!targetDir.mkdirs())
                        throw new IOException("Cannot create folder: " + relative);
                    createdDirs.add(targetDir);
                }
            }

            for (String relative : relativeFiles) {
                File staged = new File(staging, relative);
                File target = new File(dest, relative);

                File targetParent = target.getParentFile();
                if (targetParent != null && !targetParent.exists()) {
                    if (!targetParent.mkdirs())
                        throw new IOException("Cannot create folder for: " + relative);
                    createdDirs.add(targetParent);
                }

                if (target.exists()) {
                    if (target.isDirectory())
                        throw new IOException("Entry collides with an existing folder: " + relative);
                    File backup = new File(backupRoot, relative);
                    File backupParent = backup.getParentFile();
                    if (backupParent != null && !backupParent.exists() && !backupParent.mkdirs())
                        throw new IOException("Cannot create backup folder for: " + relative);
                    moveFile(target, backup);
                    backedUp.add(new File[]{target, backup});
                }

                moveFile(staged, target);
                movedTargets.add(target);
            }
        } catch (IOException | RuntimeException e) {
            // Roll back: drop what was moved in, put overwritten files back, and remove
            // folders that only exist because of this import.
            for (File moved : movedTargets) deleteRecursively(moved);
            for (File[] pair : backedUp) {
                try {
                    if (pair[1].exists() && !pair[0].exists()) moveFile(pair[1], pair[0]);
                } catch (Exception rollbackError) {
                    Log.e(TAG, "commitStaged: rollback failed for " + pair[0], rollbackError);
                }
            }
            for (int i = createdDirs.size() - 1; i >= 0; i--) {
                File dir = createdDirs.get(i);
                String[] children = dir.list();
                if (children != null && children.length == 0) dir.delete();
            }
            throw e;
        }

        // Success: the staging folder now only holds backups of overwritten files.
        deleteRecursively(staging);
    }

    private static void moveFile(File src, File dst) throws IOException {
        if (src.renameTo(dst)) return;

        long expected = src.length();
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buffer = new byte[128 * 1024];
            int len;
            while ((len = in.read(buffer)) > 0) out.write(buffer, 0, len);
        } catch (IOException e) {
            deleteRecursively(dst);
            throw e;
        }
        if (!dst.isFile() || dst.length() != expected) {
            deleteRecursively(dst);
            throw new IOException("Copy verification failed: " + src.getAbsolutePath());
        }
        if (!src.delete()) Log.w(TAG, "moveFile: could not delete " + src.getAbsolutePath());
    }

    /**
     * @return the entry path relative to {@code targetDir}, or null when the entry is the
     * destination directory itself
     * @throws IOException when the entry would be written outside {@code targetDir}
     */
    private static String relativePathOf(ZipEntry entry, String targetDir) throws IOException {
        String entryName = entry.getName();
        if (entryName == null || entryName.isEmpty() || entryName.indexOf('\0') >= 0)
            throw new IOException("Invalid entry name in archive");

        String destPath = new File(targetDir).getCanonicalPath();
        String outPath = new File(destPath, entryName).getCanonicalPath();

        if (outPath.equals(destPath)) {
            if (entry.isDirectory()) return null;
            throw new IOException("Invalid entry in archive: " + entryName);
        }
        if (!outPath.startsWith(destPath + File.separator)) {
            Log.w(TAG, "ZipSlip detected: " + entryName);
            throw new IOException("Entry escapes the destination folder: " + entryName);
        }
        return outPath.substring(destPath.length() + 1);
    }

    private static boolean isSymlink(File file) {
        try {
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent == null) return false;
            String expected = new File(parent.getCanonicalPath(), file.getName()).getPath();
            return !expected.equals(file.getCanonicalPath());
        } catch (IOException e) {
            return false;
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (!isSymlink(file) && file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        if (!file.delete()) Log.w(TAG, "deleteRecursively: could not delete " + file.getAbsolutePath());
    }

    public static boolean isZipFileCorrupted(Context context, String path) {
        try (ZipFile zip = new ZipFile(path)) {

            Enumeration<? extends ZipEntry> entries = zip.entries();
            byte[] buffer;
            if (DeviceUtils.totalMemoryCapacity(context) < 4L * 1024 * 1024 * 1024)
                buffer = new byte[64 * 1024];
            else if (DeviceUtils.totalMemoryCapacity(context) < 11L * 1024 * 1024 * 1024)
                buffer = new byte[128 * 1024];
            else
                buffer = new byte[256 * 1024];

            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();

                try (InputStream is = zip.getInputStream(entry)) {
                    while (is.read(buffer) != -1) {

                    }
                }
            }

            return false;
        } catch (Exception e) {
            return true;
        }
    }

    public static boolean compress(
            Context context,
            String[] filePaths,
            String outputZip,
            TextView statusTextView,
            ProgressBar progressBar
    ) {
        try {
            try (FileOutputStream fos = new FileOutputStream(outputZip);
                 ZipOutputStream zos = new ZipOutputStream(fos)) {

                compressCore(context, filePaths, zos, statusTextView, progressBar);
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "compress: ", e);
            lastErrorContent = e.toString();
            return false;
        }
    }

    public static boolean compress(
            Context context,
            String[] filePaths,
            Uri outputZip,
            TextView statusTextView,
            ProgressBar progressBar
    ) {
        try {
            try (OutputStream os = context.getContentResolver().openOutputStream(outputZip);
                 ZipOutputStream zos = new ZipOutputStream(os)) {

                compressCore(context, filePaths, zos, statusTextView, progressBar);
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "compress: ", e);
            lastErrorContent = e.toString();
            return false;
        }
    }

    public static void compressCore(
            Context context,
            String[] filePaths,
            ZipOutputStream zos,
            TextView statusTextView,
            ProgressBar progressBar) throws Exception {

        long totalBytes = 0;
        for (String path : filePaths) {
            File f = new File(path);
            if (f.isFile()) totalBytes += f.length();
        }

        long bytesWritten = 0;
        byte[] buffer;

        for (String filePath : filePaths) {
            File file = new File(filePath);
            long size = file.length();
            long crc = calculateCrc(context, file);

            try (FileInputStream fis = new FileInputStream(file)) {
                ZipEntry entry = new ZipEntry(file.getName());

                entry.setMethod(ZipEntry.DEFLATED);
                entry.setSize(size);

                if (MainSettingsManager.getCyclicRedundancyCheck(context))
                    entry.setCrc(crc);

                zos.putNextEntry(entry);

                if (DeviceUtils.totalMemoryCapacity(context) < 4L * 1024 * 1024 * 1024)
                    buffer = new byte[64 * 1024];
                else
                    buffer = new byte[128 * 1024];

                int len;
                long lastProgress = -1;
                while ((len = fis.read(buffer)) != -1) {
                    zos.write(buffer, 0, len);
                    bytesWritten += len;

                    final int progress = (int) ((bytesWritten * 100L) / totalBytes);

                    if (progress > lastProgress) {
                        lastProgress = progress;
                        updateStatus(
                                statusTextView,
                                progressBar,
                                (totalBytes > 0 && (progress == 0 || progress > 100) ?
                                        context.getString(R.string.exporting) :
                                        context.getString(R.string.completed) + " " + progress + "%")
                                        + "\n" + context.getString(R.string.please_stay_here),
                                progress
                        );
                    }
                }

                zos.closeEntry();
            }
        }
    }

    private static void updateStatus(TextView statusTextView, ProgressBar progressbar, String msg, int progress) {
        // The view context is not always the Activity (a dialog theme wrapper is common), and the
        // cast threw a ClassCastException while extracting.
        Activity textActivity = activityOf(statusTextView);
        if (textActivity != null) {
            textActivity.runOnUiThread(() -> statusTextView.setText(msg));
        }

        Activity progressActivity = activityOf(progressbar);
        if (progressActivity != null) {
            progressActivity.runOnUiThread(() -> {
                progressbar.setIndeterminate(progress == 0 || progress > 100);

                if (progressbar.getMax() != 100) progressbar.setMax(100);

                if (SDK_INT >= Build.VERSION_CODES.N) {
                    progressbar.setProgress(progress, true);
                } else {
                    progressbar.setProgress(progress);
                }
            });
        }
    }

    private static Activity activityOf(View view) {
        if (view == null) return null;
        Context context = view.getContext();
        if (context instanceof Activity) return (Activity) context;
        if (context instanceof ContextWrapper) {
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base instanceof Activity) return (Activity) base;
        }
        return null;
    }

    public static long calculateCrc(Context context, File file) throws IOException {
        CRC32 crc = new CRC32();
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buffer;
            if (DeviceUtils.totalMemoryCapacity(context) < 4L * 1024 * 1024 * 1024)
                buffer = new byte[64 * 1024];
            else
                buffer = new byte[128 * 1024];
            int len;
            while ((len = fis.read(buffer)) > 0) {
                crc.update(buffer, 0, len);
            }
        }
        return crc.getValue();
    }

    public static boolean isAllowExtract(ZipEntry entry, String targetDir) throws IOException {
        try {
            relativePathOf(entry, targetDir);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
