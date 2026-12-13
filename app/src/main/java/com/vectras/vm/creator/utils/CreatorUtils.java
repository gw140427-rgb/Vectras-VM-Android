package com.vectras.vm.creator.utils;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.vectras.vm.manager.VmFileManager;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.ProgressDialog;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;

public class CreatorUtils {
    final String TAG = "CreatorUtils";

    public static final String PENDING_FOLDER = "pending/";

    Activity activity;
    String vmId;

    ProgressDialog progressDialog;

    public CreatorUtils(Activity activity, String vmId) {
        this.activity = activity;
        this.vmId = vmId;
    }

    public void showProgressDialog(String message) {
        if (progressDialog == null) progressDialog = new ProgressDialog(activity);
        progressDialog.setText(message);
        if (!activity.isFinishing() && !activity.isDestroyed()) progressDialog.show();
    }
    
    public void dissmissProgressDialog() {
        if (progressDialog != null && !activity.isFinishing() && !activity.isDestroyed()) {
            progressDialog.dismiss();
        }
    }

    public boolean makeTempDirectory() {
        return FileUtils.createDirectory(VmFileManager.getTempPath(activity, vmId, PENDING_FOLDER));
    }

    public String getTempPath(String fileName) {
        return VmFileManager.getTempPath(activity, vmId, PENDING_FOLDER + sanitizeFileName(fileName));
    }

    /**
     * A display name from a content URI is untrusted: it can contain path separators or ".." and
     * must never be able to point the temp copy (or the file later moved into the VM folder)
     * outside its folder. Keep only a plain file name.
     */
    public static String sanitizeFileName(String fileName) {
        if (fileName == null) return String.valueOf(System.currentTimeMillis());

        String name = new File(fileName.replace('\\', '/')).getName();
        if (name == null) name = "";
        name = name.replaceAll("[\\u0000-\\u001f\\u007f/:*?\"<>|]", "_").trim();

        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            return String.valueOf(System.currentTimeMillis());
        }

        if (name.length() > 180) {
            int dot = name.lastIndexOf('.');
            String extension = dot > 0 && name.length() - dot <= 16 ? name.substring(dot) : "";
            name = name.substring(0, 180 - extension.length()) + extension;
        }

        return name;
    }

    /** True only when the canonical path really is inside this VM's own folder. */
    public boolean isInsideVmFolder(String path) {
        if (path == null || path.isEmpty() || vmId == null || vmId.isEmpty()) return false;

        try {
            String folder = new File(VmFileManager.quickGetPath(vmId)).getCanonicalPath();
            String target = new File(path).getCanonicalPath();
            return target.startsWith(folder + File.separator);
        } catch (IOException e) {
            Log.e(TAG, "isInsideVmFolder: " + path, e);
            return false;
        }
    }

    public boolean removeTemp() {
        return VmFileManager.removeTemp(activity, vmId, PENDING_FOLDER);
    }

    public String copyToTemp(Uri uri) throws IOException {
        return copyToTemp(uri, "file", null);
    }

    public String copyToTemp(Uri uri, String slot) throws IOException {
        return copyToTemp(uri, slot, null);
    }

    /**
     * Copies into the pending temp folder under a slot-prefixed name, so picking the same file
     * name for two different slots (disk, cdrom, ...) can no longer overwrite the other slot's
     * pending copy. Re-picking for the same slot replaces that slot's own copy, as before.
     * The returned path is where the file lands in the VM folder once creation finishes.
     *
     * The name is resolved against the VM folder here, because the move at the end never
     * overwrites what is already there: a taken name (an older copy, an added file) would make
     * that move store the new copy under a suffixed name, while the config kept the path
     * returned here and the VM went on using the old file. The plain name stays when the file
     * that holds it is the one this pick replaces ({@code replacedPath}), because that file is
     * marked for deletion as soon as the pick is applied and frees the name before the move.
     */
    public String copyToTemp(Uri uri, String slot, String replacedPath) throws IOException {
        String fileName = sanitizeFileName(FileUtils.getFileNameFromUri(activity, uri));
        String safeSlot = sanitizeFileName(slot == null || slot.isEmpty() ? "file" : slot);
        String uniqueName = safeSlot + "-" + fileName;

        makeTempDirectory();

        String pendingName = uniqueName;
        File destination = new File(VmFileManager.quickGetPath(vmId), uniqueName);
        if (destination.exists() && !isSameFile(destination, replacedPath)) {
            pendingName = FileUtils.freeFileInFolder(new File(VmFileManager.quickGetPath(vmId)), uniqueName).getName();
        }

        FileUtils.copyFileFromUri(activity, uri, VmFileManager.getTempPath(activity, vmId, PENDING_FOLDER + pendingName));
        return VmFileManager.getPath(vmId, pendingName);
    }

    private static boolean isSameFile(File file, String path) {
        if (path == null || path.isEmpty()) return false;
        try {
            return file.getCanonicalPath().equals(new File(path).getCanonicalPath());
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Identity of a picked document, for refusing the same image in two storage slots.
     * Only a path that is already a real file is used: resolving a generic content uri through
     * FileUtils.getPath() would copy the whole document into the app's files folder just to
     * name it (and name that copy from the display name, so two different documents with the
     * same name would collide). Everything else is identified by its own uri.
     */
    public static String sourceKey(Context context, Uri uri) {
        if (context == null || uri == null) return "";
        try {
            String path = FileUtils.getFilePathFromUri(context, uri);
            if (path != null && !path.isEmpty()) {
                File file = new File(path);
                if (file.isFile()) return file.getCanonicalPath();
            }
        } catch (Exception ignored) {
            // A provider that cannot answer still compares by its URI below.
        }
        return uri.toString();
    }

    public void moveAllFromTemp() {
        ArrayList<String> fileList = new ArrayList<>();
        FileUtils.getAListOfAllFilesAndFoldersInADirectory(VmFileManager.getTempPath(activity, vmId, PENDING_FOLDER), fileList);
        for (int position = 0; position < fileList.size(); position++) {
            FileUtils.moveToFolder(fileList.get(position), VmFileManager.getPath(vmId));
        }

        ArrayList<String> fileListInternal = new ArrayList<>();
        FileUtils.getAListOfAllFilesAndFoldersInADirectory(VmFileManager.getInternalTempPath(activity, vmId, PENDING_FOLDER), fileListInternal);
        for (int position = 0; position < fileListInternal.size(); position++) {
            FileUtils.moveToFolder(fileListInternal.get(position), VmFileManager.getPath(vmId));
        }
    }

    public void deleteTemp(String fileName) {
        VmFileManager.removeTemp(activity, vmId, PENDING_FOLDER + sanitizeFileName(fileName));
    }

    /**
     * Marks a file for deletion once creation finishes. Only a file that really lives in this
     * VM's folder may be marked, under its original path: matching by basename alone used to
     * mark (and delete the pending temp copy of) an unrelated same-named file.
     */
    public void markDelete(String path) {
        if (!isInsideVmFolder(path)) return;
        VmFileManager.markPendingDelete(path);
    }

    public void unMarkDelete(String path) {
        if (!isInsideVmFolder(path)) return;
        VmFileManager.unMarkPendingDelete(path);
    }

    public FilePathData getFilePath(Uri uri) {
        try {
            String filePath = FileUtils.getDirectoryPath(activity, uri);

            if (filePath != null && FileUtils.isFileExists(filePath)) {
                return new FilePathData() {
                    {
                        isValid = true;
                        path = filePath;
                        name = new File(filePath).getName();
                    }
                };
            }
        } catch (Exception e) {
            Log.e(TAG, "getFilePath: " + uri.toString(), e);
            return new FilePathData();
        }

        return new FilePathData();
    }

    public static class FilePathData {
        public boolean isValid = false;
        public String path;
        public String name;
    }
}
