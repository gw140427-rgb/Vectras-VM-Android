package com.vectras.vm.utils;

import android.annotation.SuppressLint;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.Os;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;
import androidx.documentfile.provider.DocumentFile;

import com.vectras.vm.R;
import com.vectras.vm.file.FilePickerDialog;
import com.vectras.vm.manager.VmFileManager;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 *
 * @author dev
 */
public class FileUtils {
    public static final String TAG = "FileUtils";

    @NonNull
    public static File getExternalFilesDirectory(Context context) {
        return new File(Environment.getExternalStorageDirectory(), "Documents/VectrasVM");
    }

    public static void chmod(File file, int mode) {
        try {
            Os.chmod(file.getAbsolutePath(), mode);
        } catch (ErrnoException ignored) {
        }
    }

    public static String getDirectoryPath(Context context, Uri uri) {
        try {
            if (uri.getHost() != null && uri.getHost().equals("com.android.externalstorage.documents")) {
                String docId = DocumentsContract.getTreeDocumentId(uri);
                String[] split = docId.split(":");
                String type = split[0];

                if ("primary".equalsIgnoreCase(type)) {
                    String path = Environment.getExternalStorageDirectory() + "/" + split[1];
                    if (isFileExists(path)) return path;
                }
            }
        } catch (Exception ignored) {
        }

        return getPath(context, uri);
    }

    @SuppressLint("NewApi")
    public static String getPath(Context context, final Uri uri) {
        if ((uri.toString().startsWith("content://ru.zdevs.zarchiver") ||
                uri.toString().startsWith("content://bin.mt.plus") ||
                uri.toString().startsWith("content://com.android.fileexplorer.myprovider") ||
                uri.toString().startsWith("content://com.estrongs.files") ||
                uri.toString().startsWith("content://me.zhanghai.android")) &&
                uri.getPath() != null) {
            String path = uri.getPath();

            if (uri.toString().startsWith("content://com.android.fileexplorer.myprovider/external_files")) {
                path = new File(Environment.getExternalStorageDirectory(), path.substring("/external_files".length())).getAbsolutePath();
            } else if (uri.toString().startsWith("content://me.zhanghai.android.files.file_provider/file")) {
                path = new File(Uri.decode(path).substring("file://".length())).getAbsolutePath();
            }

            if (isFileExists(path)) return path;
        }


        // check here to KITKAT or new version
        final boolean isKitKat = true;
        String selection = null;
        String[] selectionArgs = null;
        // DocumentProvider
        // ExternalStorageProvider

        if (isExternalStorageDocument(uri)) {
            final String docId = DocumentsContract.getDocumentId(uri);
            final String[] split = docId.split(":");
            final String type = split[0];

            String fullPath = getPathFromExtSD(split);
            if (!fullPath.isEmpty()) {
                return fullPath;
            } else {
                return null;
            }
        }


        // DownloadsProvider

        if (isDownloadsDocument(uri)) {
            final String id;
            try (Cursor cursor = context.getContentResolver().query(uri, new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    String fileName = cursor.getString(0);
                    String path = Environment.getExternalStorageDirectory().toString() + "/Download/" + fileName;
                    if (!TextUtils.isEmpty(path)) {
                        return path;
                    }
                }
            }
            id = DocumentsContract.getDocumentId(uri);
            if (!TextUtils.isEmpty(id)) {
                if (id.startsWith("raw:")) {
                    return id.replaceFirst("raw:", "");
                }
                String[] contentUriPrefixesToTry = new String[]{
                        "content://downloads/public_downloads",
                        "content://downloads/my_downloads"
                };
                for (String contentUriPrefix : contentUriPrefixesToTry) {
                    try {
                        final Uri contentUri = ContentUris.withAppendedId(Uri.parse(contentUriPrefix), Long.parseLong(id));


                        return getDataColumn(context, contentUri, null, null);
                    } catch (NumberFormatException e) {
                        //In Android 8 and Android P the id is not a number
                        return Objects.requireNonNull(uri.getPath()).replaceFirst("^/document/raw:", "").replaceFirst("^raw:", "");
                    }
                }
            }
        }


        // MediaProvider
        if (isMediaDocument(uri)) {
            final String docId = DocumentsContract.getDocumentId(uri);
            final String[] split = docId.split(":");
            final String type = split[0];

            Uri contentUri = null;

            if ("image".equals(type)) {
                contentUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            } else if ("video".equals(type)) {
                contentUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            } else if ("audio".equals(type)) {
                contentUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            }
            selection = "_id=?";
            selectionArgs = new String[]{split[1]};


            return getDataColumn(context, contentUri, selection,
                    selectionArgs);
        }

        if (isGoogleDriveUri(uri)) {
            return getDriveFilePath(context, uri);
        }

        if (isWhatsAppFile(uri)) {
            return getFilePathForWhatsApp(context, uri);
        }


        if ("content".equalsIgnoreCase(uri.getScheme())) {

            if (isGooglePhotosUri(uri)) {
                return uri.getLastPathSegment();
            }
            if (isGoogleDriveUri(uri)) {
                return getDriveFilePath(context, uri);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {

                // return getFilePathFromURI(context,uri);
                return copyFileToInternalStorage(context, uri, "userfiles");
                // return getRealPathFromURI(context,uri);
            } else {
                return getDataColumn(context, uri, null, null);
            }

        }
        if ("file".equalsIgnoreCase(uri.getScheme())) {
            return uri.getPath();
        }
        return null;
    }

    private static boolean fileExists(String filePath) {
        File file = new File(filePath);

        return file.exists();
    }

    private static String getPathFromExtSD(String[] pathData) {
        final String type = pathData[0];
        final String relativePath = "/" + pathData[1];
        String fullPath = "";

        // on my Sony devices (4.4.4 & 5.1.1), `type` is a dynamic string
        // something like "71F8-2C0A", some kind of unique id per storage
        // don't know any API that can get the root path of that storage based on its id.
        //
        // so no "primary" type, but let the check here for other devices
        if ("primary".equalsIgnoreCase(type)) {
            fullPath = Environment.getExternalStorageDirectory() + relativePath;
            if (fileExists(fullPath)) {
                return fullPath;
            }
        }

        // Environment.isExternalStorageRemovable() is `true` for external and internal storage
        // so we cannot relay on it.
        //
        // instead, for each possible path, check if file exists
        // we'll start with secondary storage as this could be our (physically) removable sd card
        fullPath = System.getenv("SECONDARY_STORAGE") + relativePath;
        if (fileExists(fullPath)) {
            return fullPath;
        }

        fullPath = System.getenv("EXTERNAL_STORAGE") + relativePath;

        return fullPath;
    }

    private static String getDriveFilePath(Context context, Uri uri) {
        String name = null;
        long size = -1;

        // The cursor has to be closed (it used to be left open), and a provider can return null or
        // omit the columns, which used to crash on getString(-1) and on the assert that is not
        // active at runtime.
        try (Cursor returnCursor = context.getContentResolver().query(uri, null, null, null, null)) {
            if (returnCursor != null && returnCursor.moveToFirst()) {
                int nameIndex = returnCursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeIndex = returnCursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameIndex >= 0) name = returnCursor.getString(nameIndex);
                if (sizeIndex >= 0) size = returnCursor.getLong(sizeIndex);
            }
        } catch (Exception e) {
            Log.e(TAG, "getDriveFilePath: could not read the document: " + e);
        }

        name = sanitizeFileName(name);
        if (name == null) name = "download_" + System.currentTimeMillis();

        File file = new File(context.getCacheDir(), name);
        Log.d(TAG, "getDriveFilePath: copying " + name + " (" + size + " bytes) to " + file.getPath());

        try (InputStream inputStream = context.getContentResolver().openInputStream(uri);
             OutputStream outputStream = new FileOutputStream(file)) {
            if (inputStream == null) return file.getPath();

            // The buffer used to be sized from available(), which is 0 for a stream that cannot tell
            // its length: read() then returned 0 forever and the copy never finished.
            byte[] buffer = new byte[128 * 1024];
            int read;
            while ((read = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, read);
            }
            outputStream.flush();
        } catch (Exception e) {
            Log.e(TAG, "getDriveFilePath: copy failed: " + e);
        }

        return file.getPath();
    }

    /***
     * Used for Android Q+
     * @param uri
     * @param newDirName if you want to create a directory, you can set this variable
     * @return
     */
    private static String copyFileToInternalStorage(Context context, Uri uri, String newDirName) {
        String name = null;

        try (Cursor returnCursor = context.getContentResolver().query(uri, new String[]{
                OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE
        }, null, null, null)) {
            if (returnCursor != null && returnCursor.moveToFirst()) {
                int nameIndex = returnCursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIndex >= 0) name = returnCursor.getString(nameIndex);
            }
        } catch (Exception e) {
            Log.e(TAG, "copyFileToInternalStorage: could not read the document: " + e);
        }

        name = sanitizeFileName(name);
        if (name == null) name = "download_" + System.currentTimeMillis();

        File output;
        if (!newDirName.equals("")) {
            File dir = new File(context.getFilesDir() + "/" + newDirName);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            output = new File(dir, name);
        } else {
            output = new File(context.getFilesDir(), name);
        }

        try (InputStream inputStream = context.getContentResolver().openInputStream(uri);
             FileOutputStream outputStream = new FileOutputStream(output)) {
            if (inputStream == null) return output.getPath();

            int read;
            byte[] buffer;
            if (DeviceUtils.totalMemoryCapacity(context) < 4L * 1024 * 1024 * 1024)
                buffer = new byte[64 * 1024];
            else
                buffer = new byte[128 * 1024];

            while ((read = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, read);
            }
            outputStream.flush();
        } catch (Exception e) {
            Log.e(TAG, "copyFileToInternalStorage: copy failed: " + e);
        }

        return output.getPath();
    }

    /**
     * A display name that comes from a content provider is not trusted: it could carry a directory
     * part and let the copy land outside the folder it was meant for.
     */
    private static String sanitizeFileName(String name) {
        if (name == null) return null;

        String cleaned = name.trim().replace("/", "").replace("\\", "");
        if (cleaned.isEmpty() || ".".equals(cleaned) || "..".equals(cleaned)) return null;

        return cleaned;
    }

    private static String getFilePathForWhatsApp(Context context, Uri uri) {
        return copyFileToInternalStorage(context, uri, "whatsapp");
    }

    private static String getDataColumn(Context context, Uri uri, String selection, String[] selectionArgs) {
        if (uri == null) return null;

        Cursor cursor = null;
        final String column = "_data";
        final String[] projection = {column};

        try {
            cursor = context.getContentResolver().query(uri, projection,
                    selection, selectionArgs, null);

            if (cursor != null && cursor.moveToFirst()) {
                final int index = cursor.getColumnIndexOrThrow(column);
                return cursor.getString(index);
            }
        } finally {
            if (cursor != null)
                cursor.close();
        }

        return null;
    }

    private static boolean isExternalStorageDocument(Uri uri) {
        return "com.android.externalstorage.documents".equals(uri.getAuthority());
    }

    private static boolean isDownloadsDocument(Uri uri) {
        return "com.android.providers.downloads.documents".equals(uri.getAuthority());
    }

    private static boolean isMediaDocument(Uri uri) {
        return "com.android.providers.media.documents".equals(uri.getAuthority());
    }

    private static boolean isGooglePhotosUri(Uri uri) {
        return "com.google.android.apps.photos.content".equals(uri.getAuthority());
    }

    public static boolean isWhatsAppFile(Uri uri) {
        return "com.whatsapp.provider.media".equals(uri.getAuthority());
    }

    private static boolean isGoogleDriveUri(Uri uri) {
        return "com.google.android.apps.docs.storage".equals(uri.getAuthority()) || "com.google.android.apps.docs.storage.legacy".equals(uri.getAuthority());
    }

    public static void writeToFile(String data, File file, Context context) {
        if (data == null || file == null) return;
        if (!atomicWrite(file, data.getBytes(StandardCharsets.UTF_8))) {
            Log.e(TAG, "writeToFile: could not write " + file.getPath());
        }
    }

    private static final Object ATOMIC_WRITE_LOCK = new Object();

    /**
     * Writes a whole file atomically: the content lands in a temp file in the same
     * directory, is flushed to storage, and is then renamed over the target. A crash or
     * power loss mid-write therefore leaves either the old or the new content, never a
     * truncated roms-data.json / rom-data.json that reads back as an empty VM list.
     * The previous file's permission bits are carried over (snapshot scripts stay
     * executable). Concurrent writers are serialized so two renames cannot interleave.
     */
    public static boolean atomicWrite(File file, byte[] content) {
        if (file == null || content == null) return false;
        synchronized (ATOMIC_WRITE_LOCK) {
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent == null) return false;
            if (!parent.exists() && !parent.mkdirs()) return false;
            if (file.isDirectory()) return false;

            File temp = new File(parent, "." + file.getName() + ".neovm-tmp-" + UUID.randomUUID());
            File backup = null;
            try {
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    out.write(content);
                    out.flush();
                    out.getFD().sync();
                }
                if (file.exists()) {
                    temp.setReadable(file.canRead(), false);
                    temp.setWritable(file.canWrite(), false);
                    temp.setExecutable(file.canExecute(), false);
                }
                if (temp.renameTo(file)) return true;

                // Some filesystems refuse to rename over an existing file: move the old
                // file aside first and restore it if the new one cannot land.
                if (file.exists()) {
                    backup = new File(parent, "." + file.getName() + ".neovm-bak-" + UUID.randomUUID());
                    if (!file.renameTo(backup)) return false;
                }
                if (!temp.renameTo(file)) {
                    if (backup != null && backup.exists() && !file.exists()) backup.renameTo(file);
                    return false;
                }
                if (backup != null) delete(backup);
                return true;
            } catch (Exception e) {
                Log.e(TAG, "atomicWrite: " + file.getPath(), e);
                if (backup != null && backup.exists() && !file.exists()) backup.renameTo(file);
                return false;
            } finally {
                if (temp.exists()) delete(temp);
            }
        }
    }

    public static String readFromFile(Context context, File file) {
        String contents;
        try {
            int length = (int) file.length();

            byte[] bytes = new byte[length];

            // read() may return fewer bytes than asked for, which silently truncated the content.
            try (FileInputStream in = new FileInputStream(file)) {
                int read = 0;
                while (read < bytes.length) {
                    int count = in.read(bytes, read, bytes.length - read);
                    if (count < 0) break;
                    read += count;
                }
                if (read != bytes.length) bytes = java.util.Arrays.copyOf(bytes, read);
            }

            contents = new String(bytes);
        } catch (Exception e) {
            UIUtils.toastLong(context, e.toString());
            return "error";
        }
        return contents;
    }

    public static boolean isFileExists(String filePath) {
        // A null path comes from an old VM config or an empty field; it is "not existing", not a
        // crash. This method is called from almost every screen.
        if (filePath == null) return false;

        String path = filePath.replaceAll("\n", "");
        if (path.isEmpty()) return false;

        File file = new File(path);
        return file.exists();
    }

    public static void copyFileFromUri(Context context, Uri sourceUri, String destFile) throws IOException {

        File file = new File(destFile);
        if (!Objects.requireNonNull(file.getParentFile()).exists()) {
            if (!file.getParentFile().mkdirs())
                throw new IOException("Failed to create directory: " + file.getParentFile().getAbsolutePath());
        }

        try (InputStream inputStream = context.getContentResolver().openInputStream(sourceUri); OutputStream outputStream = new FileOutputStream(destFile)) {
            byte[] buffer = new byte[32 * 1024];
            if (DeviceUtils.totalMemoryCapacity(context) < 3L * 1024 * 1024 * 1024) {
                buffer = new byte[4 * 1024];
            } else if (DeviceUtils.totalMemoryCapacity(context) < 5L * 1024 * 1024 * 1024) {
                buffer = new byte[8 * 1024];
            } else if (DeviceUtils.totalMemoryCapacity(context) < 7L * 1024 * 1024 * 1024) {
                buffer = new byte[16 * 1024];
            }
            int bytesRead;
            while (true) {
                assert inputStream != null;
                if ((bytesRead = inputStream.read(buffer)) == -1) break;
                outputStream.write(buffer, 0, bytesRead);
            }

            outputStream.flush();
        }
    }

    public static void copyFileToUri(
            Context context,
            String sourcePath,
            Uri uri
    ) throws Exception {

        byte[] buffer = new byte[32 * 1024];
        if (DeviceUtils.totalMemoryCapacity(context) < 3L * 1024 * 1024 * 1024) {
            buffer = new byte[4 * 1024];
        } else if (DeviceUtils.totalMemoryCapacity(context) < 5L * 1024 * 1024 * 1024) {
            buffer = new byte[8 * 1024];
        } else if (DeviceUtils.totalMemoryCapacity(context) < 7L * 1024 * 1024 * 1024) {
            buffer = new byte[16 * 1024];
        }

        // Both streams used to stay open after an export, which leaks a file descriptor for every
        // VM that is written out.
        try (InputStream in = new FileInputStream(sourcePath)) {
            OutputStream rawOut = context.getContentResolver().openOutputStream(uri);
            if (rawOut == null) throw new IOException("The export target is not writable: " + uri);

            try (OutputStream out = rawOut) {
                int len;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                }
                out.flush();
            }
        }
    }


    public static String getFileNameFromUri(Context context, Uri uri) {
        String result = null;
        Cursor cursor = null;

        try {
            cursor = context.getContentResolver().query(
                    uri,
                    null,
                    null,
                    null,
                    null
            );

            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                // getString(-1) throws when the provider does not expose DISPLAY_NAME.
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    result = cursor.getString(nameIndex);
                }
            }

            if (cursor != null) {
                cursor.close();
            }
        } catch (SecurityException | IllegalArgumentException ignored) {

        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }

        if (result == null || result.trim().isEmpty()) {
            String path = uri.getLastPathSegment();
            if (path == null) path = uri.getPath();
            if (path != null) {
                path = Uri.decode(path);
                int cut = path.lastIndexOf('/');
                if (cut != -1) path = path.substring(cut + 1);
                // DocumentsProvider ids look like "primary:Download/file.tar.gz".
                int colon = path.lastIndexOf(':');
                if (colon != -1) path = path.substring(colon + 1);
                result = path;
            } else {
                result = null;
            }
        }

        return result;
    }

    public static boolean createDirectory(String path) {
        if (path == null || path.isEmpty()) return false;
        File dir = new File(path);
        if (!dir.exists()) {
            return dir.mkdirs() && dir.isDirectory();
        }
        return dir.isDirectory();
    }

    public static boolean rename(String path, String newName) {
        if (path == null || newName == null || newName.isEmpty()
                || newName.contains("/") || newName.contains("\\")
                || ".".equals(newName) || "..".equals(newName)) return false;
        if (!isFileExists(path)) return false;
        String parent = new File(path).getParent();
        if (parent == null) return false;
        return move(path, parent + "/" + newName);
    }

    public static boolean moveToFolder(String src, String dst) {
        if (src == null || dst == null || dst.isEmpty()) return false;
        File srcFile = new File(src);
        if (!srcFile.exists()) return false;
        File dstFolder = new File(dst);
        if (dstFolder.exists() && !dstFolder.isDirectory()) return false;
        if (!createDirectory(dst)) return false;

        // A folder move (recycle bin, pending files) must not merge into or overwrite an
        // entry that is already there: keep both under a unique name instead. A pending file
        // that has to be renamed here had a name taken in the VM folder, which the creator
        // resolves before the copy; log it so a path mismatch is traceable.
        File target = uniqueDestination(new File(dstFolder, srcFile.getName()));
        if (!target.getName().equals(srcFile.getName())) {
            Log.w(TAG, "moveToFolder: " + srcFile.getName() + " is taken in " + dst
                    + ", keeping the new file as " + target.getName());
        }
        return move(src, target.getAbsolutePath());
    }

    private static File uniqueDestination(File target) {
        if (!target.exists()) return target;
        String name = target.getName();
        String base = name;
        String extension = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            extension = name.substring(dot);
        }
        File parent = target.getParentFile();
        for (int i = 1; ; i++) {
            File candidate = new File(parent, base + " (" + i + ")" + extension);
            if (!candidate.exists()) return candidate;
        }
    }

    /**
     * A file named {@code name} in {@code folder} that is free right now: {@code name} itself
     * when nothing is there, otherwise the first free "name (1)" style variant.
     */
    public static File freeFileInFolder(File folder, String name) {
        return uniqueDestination(new File(folder, name));
    }

    /**
     * Moves a file or folder without ever merging into or overwriting an existing
     * destination (audit 12). A collision, a missing source, src == dst, or moving a
     * folder into itself aborts and returns false. When rename is not possible the copy
     * is verified before the source is deleted, and a failed copy removes its partial
     * destination and returns false.
     */
    public static boolean move(String oldPath, String newPath) {
        if (oldPath == null || oldPath.isEmpty() || newPath == null || newPath.isEmpty())
            return false;

        File src = new File(oldPath);
        File dst = new File(newPath);
        if (!src.exists()) return false;

        try {
            String srcCanonical = src.getCanonicalPath();
            String dstCanonical = dst.getCanonicalPath();
            if (srcCanonical.equals(dstCanonical)) {
                Log.w(TAG, "move: source and destination are the same: " + oldPath);
                return false;
            }
            if (src.isDirectory() && dstCanonical.startsWith(srcCanonical + File.separator)) {
                Log.w(TAG, "move: cannot move a folder into itself: " + oldPath);
                return false;
            }
        } catch (IOException e) {
            Log.e(TAG, "move: ", e);
            return false;
        }

        if (dst.exists()) {
            Log.w(TAG, "move: destination already exists, aborting: " + newPath);
            return false;
        }

        File parent = dst.getParentFile();
        if (parent == null) return false;
        if (!parent.exists() && !parent.mkdirs()) return false;
        if (!parent.isDirectory()) return false;

        Log.d(TAG, "move: " + oldPath + " to " + newPath);
        if (src.renameTo(dst)) {
            return dst.exists() && !src.exists();
        }

        try {
            Log.d(TAG, "move: Moving with copy and delete.");
            copy(src, dst);
            if (!verifyCopy(src, dst)) {
                Log.e(TAG, "move: copy verification failed, keeping source: " + oldPath);
                delete(dst);
                return false;
            }
            if (!delete(src)) {
                // The verified copy stays: deleting it after a partial source delete
                // could lose data, so report the failure with both copies present.
                Log.e(TAG, "move: copied but could not delete source: " + oldPath);
                return false;
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "move: ", e);
            // copy() refuses an existing destination, so anything at dst is the partial
            // result of this attempt and is safe to remove.
            if (dst.exists()) delete(dst);
            return false;
        }
    }

    /**
     * Copies a file or folder to a destination that must not exist yet (audit 12):
     * merging into an existing tree or replacing a file is refused with an IOException
     * instead of silently overwriting it. Callers that need a safe replace of a single
     * file should use {@link #copyFile(String, String, String)}.
     */
    public static void copy(File src, File dst) throws IOException {
        if (src == null || dst == null) throw new IOException("copy: missing argument");
        if (!src.exists()) throw new IOException("copy: source does not exist: " + src.getAbsolutePath());
        if (dst.exists())
            throw new IOException("copy: destination already exists: " + dst.getAbsolutePath());

        String srcCanonical = src.getCanonicalPath();
        String dstCanonical = dst.getCanonicalPath();
        if (srcCanonical.equals(dstCanonical))
            throw new IOException("copy: source and destination are the same: " + srcCanonical);
        if (src.isDirectory() && dstCanonical.startsWith(srcCanonical + File.separator))
            throw new IOException("copy: cannot copy a folder into itself: " + srcCanonical);
        if (isSymlink(src))
            throw new IOException("copy: refusing to follow a symbolic link: " + srcCanonical);

        if (src.isDirectory()) {
            if (!dst.mkdirs() && !dst.isDirectory())
                throw new IOException("copy: cannot create folder: " + dst.getAbsolutePath());
            File[] files = src.listFiles();
            if (files == null)
                throw new IOException("copy: cannot list folder: " + src.getAbsolutePath());
            for (File f : files) {
                copy(f, new File(dst, f.getName()));
            }
        } else {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs())
                throw new IOException("copy: cannot create folder: " + parent.getAbsolutePath());

            long copied = 0;
            try (FileInputStream inStream = new FileInputStream(src);
                 FileOutputStream outStream = new FileOutputStream(dst)) {
                byte[] buffer = new byte[128 * 1024];
                int length;
                while ((length = inStream.read(buffer)) > 0) {
                    outStream.write(buffer, 0, length);
                    copied += length;
                }
                outStream.flush();
            }
            if (copied != src.length() || dst.length() != src.length())
                throw new IOException("copy: size mismatch for " + src.getAbsolutePath());
        }
    }

    /** True when dst holds the same tree (names and file sizes) as src. */
    private static boolean verifyCopy(File src, File dst) {
        if (!src.exists() || !dst.exists()) return false;
        if (src.isDirectory() != dst.isDirectory()) return false;
        if (!src.isDirectory()) return src.length() == dst.length();

        File[] srcFiles = src.listFiles();
        File[] dstFiles = dst.listFiles();
        if (srcFiles == null || dstFiles == null) return false;
        if (srcFiles.length != dstFiles.length) return false;
        for (File srcFile : srcFiles) {
            if (!verifyCopy(srcFile, new File(dst, srcFile.getName()))) return false;
        }
        return true;
    }

    private static boolean isSymlink(File file) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return Files.isSymbolicLink(file.toPath());
        }
        try {
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent == null) return false;
            String expected = new File(parent.getCanonicalPath(), file.getName()).getPath();
            return !expected.equals(file.getCanonicalPath());
        } catch (IOException e) {
            return false;
        }
    }

    public static boolean copyFile(String filePath, String destFolderPath) {
        if (filePath == null) return false;
        return copyFile(filePath, destFolderPath, new File(filePath).getName());
    }

    /**
     * Copies one file into a folder. Unlike {@link #copy(File, File)} an existing file
     * with the same name is replaced, but only after the new content has been fully
     * written and verified next to it; the old file is kept as a backup until the swap
     * succeeds, so a failed copy never leaves a truncated destination (audit 12).
     */
    public static boolean copyFile(String filePath, String destFolderPath, String newName) {
        if (filePath == null || destFolderPath == null || destFolderPath.isEmpty()
                || newName == null || newName.isEmpty()
                || newName.contains("/") || newName.contains("\\")
                || ".".equals(newName) || "..".equals(newName)) return false;

        File file = new File(filePath);
        if (!file.exists() || file.isDirectory()) return false;

        File destFolder = new File(destFolderPath);
        if (destFolder.exists() && !destFolder.isDirectory()) return false;
        if (!createDirectory(destFolderPath)) return false;

        File dst = new File(destFolder, newName);
        try {
            if (file.getCanonicalPath().equals(dst.getCanonicalPath())) return false;
        } catch (IOException e) {
            Log.e(TAG, "copyFile: ", e);
            return false;
        }
        if (dst.exists() && dst.isDirectory()) return false;

        File temp = new File(destFolder, "." + newName + ".neovm-tmp-" + UUID.randomUUID());
        File backup = null;
        try {
            copy(file, temp);
            if (!verifyCopy(file, temp)) {
                delete(temp);
                return false;
            }

            if (dst.exists()) {
                backup = new File(destFolder, "." + newName + ".neovm-bak-" + UUID.randomUUID());
                if (!dst.renameTo(backup)) {
                    delete(temp);
                    return false;
                }
            }

            if (!temp.renameTo(dst)) {
                delete(temp);
                if (backup != null && backup.exists() && !dst.exists()) backup.renameTo(dst);
                return false;
            }

            if (backup != null) delete(backup);
            return dst.exists() && dst.length() == file.length();
        } catch (Exception e) {
            Log.e(TAG, "copyFile: ", e);
            if (temp.exists()) delete(temp);
            if (backup != null && backup.exists() && !dst.exists()) backup.renameTo(dst);
            return false;
        }
    }

    public static boolean delete(String path) {
        try {
            return delete(new File(path));
        } catch (Exception ignored) {

        }

        return false;
    }

    public static boolean delete(File file) {
        if (!file.exists()) return true;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (Files.isSymbolicLink(file.toPath())) {
                try {
                    return Files.deleteIfExists(file.toPath());
                } catch (IOException e) {
                    return false;
                }
            }
        }

        if (file.isDirectory()) {
            String[] children = file.list();

            if (children == null) {
                Log.e(TAG, "delete: Try deleteFolderHard " + file);
                return deleteFolderHard(file);
            }

            for (int i = 0; i < children.length; i++) {
                File temp = new File(file, children[i]);
                delete(temp);
            }
        }
        boolean success = file.delete();
        if (!success) {
            Log.e(TAG, "delete: Try deleteFolderHard " + file);
            success = deleteFolderHard(file);
        }

        return success;
    }

    public static boolean deleteFolderHard(File file) {
        if (file == null) return false;

        Process process = null;
        try {
            // No shell: the path used to be pasted into a command line, so a folder name with a
            // space did not delete what was asked for and one with shell syntax ran it.
            process = new ProcessBuilder("rm", "-rf", file.getAbsolutePath())
                    .redirectErrorStream(true)
                    .start();

            // The output has to be drained, otherwise a full pipe blocks rm.
            try (java.io.InputStream ignored = process.getInputStream()) {
                byte[] buffer = new byte[1024];
                while (ignored.read(buffer) != -1) {
                    // discard
                }
            }

            int status = process.waitFor();
            return status == 0;
        } catch (Exception e) {
            Log.e(TAG, "deleteFolderHard: ", e);
        } finally {
            if (process != null) process.destroy();
        }

        return false;
    }

    public static boolean canRead(String filePath) {
        File file = new File(filePath);
        return file.canRead();
    }

    public static String readAFile(String filePath) {
        if (!FileUtils.isFileExists(filePath)) return "";

        StringBuilder content = new StringBuilder();
        try (FileInputStream inputStream = new FileInputStream(filePath);
             BufferedReader reader = new BufferedReader(new
                     InputStreamReader(inputStream))) {
            String line;
            while ((line = reader.readLine()) != null) {
                content.append(line).append("\n");
            }
        } catch (Exception e) {
            return "";
        }
        return content.toString();
    }

    public static boolean writeToFile(String folderPath, String fileName, String content) {
        if (folderPath == null || fileName == null || content == null) return false;
        File vDir = new File(folderPath);
        if (!vDir.exists() && !vDir.mkdirs()) return false;
        return atomicWrite(new File(folderPath, fileName),
                content.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Lists the direct children of a folder (one level). Every existing caller relies on
     * that: VM folders, pending-file folders and the export file list are all flat, and a
     * recursive listing would hand them nested paths they would move or compress twice.
     * Use {@link #getAListOfAllFilesAndFoldersInADirectoryRecursive(String, ArrayList)}
     * when the whole tree is really wanted.
     *
     * The list is cleared on entry (audit 14): an empty or missing folder used to leave
     * the previous result in place, and callers then deleted or moved those stale paths.
     */
    public static void getAListOfAllFilesAndFoldersInADirectory(String path, ArrayList<String> list) {
        if (list == null) return;
        list.clear();
        if (path == null) return;

        File dir = new File(path);
        if (!dir.isDirectory()) return;

        File[] listFiles = dir.listFiles();
        if (listFiles == null) return;

        for (File file : listFiles) {
            list.add(file.getAbsolutePath());
        }
    }

    /**
     * Recursive variant of {@link #getAListOfAllFilesAndFoldersInADirectory}: every file
     * and folder below {@code path}, depth-first. Symlinked folders are listed but not
     * followed, and each real folder is visited once, so a link cycle cannot loop.
     */
    public static void getAListOfAllFilesAndFoldersInADirectoryRecursive(String path, ArrayList<String> list) {
        if (list == null) return;
        list.clear();
        if (path == null) return;

        File root = new File(path);
        if (!root.isDirectory()) return;

        Set<String> visitedDirs = new HashSet<>();
        ArrayList<File> stack = new ArrayList<>();
        stack.add(root);

        while (!stack.isEmpty()) {
            File dir = stack.remove(stack.size() - 1);
            try {
                if (!visitedDirs.add(dir.getCanonicalPath())) continue;
            } catch (IOException e) {
                continue;
            }

            File[] children = dir.listFiles();
            if (children == null) continue;

            for (File child : children) {
                list.add(child.getAbsolutePath());
                if (child.isDirectory() && !isSymlink(child)) stack.add(child);
            }
        }
    }

    public static boolean isEmpty(String path) {
        File file = new File(path);

        if (file.isDirectory()) {
            File[] files = file.listFiles();
            return files != null && files.length == 0;
        }

        return file.length() == 0;
    }

    public static int getFileSize(String _path) {
        try {
            File file = new File(_path);
            if (!file.exists()) {
                return 0;
            }
            return (int) file.length();
        } catch (Exception _e) {
            return 0;
        }
    }

    public static long getFolderSize(String _path) {
        try {
            File file = new File(_path);
            if (!file.exists()) {
                return 0;
            }
            if (!file.isDirectory()) {
                return (int) file.length();
            }
            final List<File> dirs = new LinkedList<>();
            dirs.add(file);
            long result = 0;
            while (!dirs.isEmpty()) {
                final File dir = dirs.remove(0);
                if (!dir.exists()) {
                    continue;
                }
                final File[] listFiles = dir.listFiles();
                if (listFiles == null || listFiles.length == 0) {
                    continue;
                }
                for (final File child : listFiles) {
                    result += child.length();
                    if (child.isDirectory()) {
                        dirs.add(child);
                    }
                }
            }
            return result;
        } catch (Exception _e) {
            return 0;
        }
    }

    public static String getFilePathFromUri(Context context, Uri uri) {
        String filePath = null;
        if ("content".equalsIgnoreCase(uri.getScheme())) {
            String[] projection = {MediaStore.Files.FileColumns.DATA};
            try (Cursor cursor = context.getContentResolver().query(uri, projection, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int index = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA);
                    filePath = cursor.getString(index);
                }
            } catch (Exception e) {
                Log.e(TAG, "getFilePathFromUri: ", e);
            }
        } else if ("file".equalsIgnoreCase(uri.getScheme())) {
            filePath = uri.getPath();
        }
        return filePath;
    }

    public static boolean isValidFilePath(Activity activity, String filePath, boolean isShowDialog) {
        if (filePath == null || filePath.isEmpty()) {
            if (isShowDialog) {
                DialogUtils.oneDialog(activity,
                        activity.getString(R.string.problem_has_been_detected),
                        activity.getString(R.string.invalid_file_path_content),
                        activity.getString(R.string.ok),
                        true,
                        R.drawable.folder_24px,
                        true,
                        null,
                        null);
            }
            return false;
        }
        return true;
    }

    public static void openFolder(Context context, String folderPath) {
        File folder = new File(folderPath);

        if (!folder.exists() || !folder.isDirectory() || folderPath.equals(Environment.getExternalStorageDirectory().toString())) {
            DialogUtils.oneDialog(
                    context,
                    context.getString(R.string.oops),
                    context.getString(R.string.directory_does_not_exist),
                    context.getString(R.string.ok),
                    true,
                    R.drawable.error_96px,
                    true,
                    null,
                    null
            );
            Log.e(TAG, "openFolder: Folder not found!");
            return;
        }

        Uri uri;

        try {
            uri = FileProvider.getUriForFile(
                    context,
                    context.getPackageName() + ".provider",
                    folder
            );
        } catch (IllegalArgumentException e) {
            DialogUtils.oneDialog(
                    context,
                    context.getString(R.string.oops),
                    context.getString(R.string.this_folder_cannot_be_opened),
                    context.getString(R.string.ok),
                    true,
                    R.drawable.error_96px,
                    true,
                    null,
                    null
            );
            Log.e(TAG, "openFolder: Folder not found!");
            return;
        }

        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "resource/folder");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        try {
            context.startActivity(intent);
        } catch (Exception e) {
            if (context instanceof Activity activity) {
                FilePickerDialog filePickerDialog = new FilePickerDialog();
                filePickerDialog.setLockHome(true);
                filePickerDialog.browse(activity, folderPath);
            } else {
                DialogUtils.oneDialog(
                        context,
                        context.getString(R.string.oops),
                        context.getString(R.string.there_is_no_app_to_perform_this_action),
                        context.getString(R.string.ok),
                        true,
                        R.drawable.error_96px,
                        true,
                        null,
                        null
                );
            }

            Log.e(TAG, "openFolder: " + e.getMessage());
        }
    }

    public static boolean symlink(String targetPath, String linkPath) {
        File target = new File(targetPath);
        File linkFile = new File(linkPath);

        if (target.exists()) {
            if (linkFile.exists() && !linkFile.delete()) return false;
            try {
                Os.symlink(target.getAbsolutePath(), linkFile.getAbsolutePath());
                Log.d(TAG, "Symlink: " + linkFile.getAbsolutePath() + " → " + target.getAbsolutePath());
            } catch (ErrnoException e) {
                Log.e(TAG, "Symlink failed: " + e.getMessage());
                return false;
            }
        } else {
            return false;
        }

        return true;
    }

    public static String getMd5(String filePath) {
        try (InputStream inputStream = new FileInputStream(filePath)) {
            byte[] buffer = new byte[1024];
            MessageDigest digest = MessageDigest.getInstance("MD5");
            int numRead = 0;
            while (numRead != -1) {
                numRead = inputStream.read(buffer);
                if (numRead > 0)
                    digest.update(buffer, 0, numRead);
            }
            byte[] md5Bytes = digest.digest();
            return convertHashToString(md5Bytes);
        } catch (Exception e) {
            return null;
        }
    }

    private static String convertHashToString(byte[] md5Bytes) {
        String returnVal = "";
        for (byte md5Byte : md5Bytes) {
            returnVal += Integer.toString((md5Byte & 0xff) + 0x100, 16).substring(1);
        }
        return returnVal.toLowerCase();
    }
}
