package com.vectras.vm.manager;

import android.content.Context;
import android.net.Uri;

import com.vectras.qemu.Config;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.ImageUtils;

import java.io.File;

public class VmActions {
    public static boolean takeScreenshot(Context context, boolean isSaveToGallery) {
        return takeScreenshot(context, Config.vmID, isSaveToGallery);
    }

    public static boolean takeScreenshot(Context context, String vmId, boolean isSaveToGallery) {
        boolean isSaved = QmpSender.takeScreenshot(vmId);
        if (isSaved) {
            try {
                if (isSaveToGallery) {
                    Uri imageFile = ImageUtils.saveToGallery(
                            context,
                            ImageUtils.ppmToBitmap(new File(VmFileManager.findScreenshotPpm(context, vmId))),
                            String.valueOf(System.currentTimeMillis())
                    );

                    FileUtils.copyFileFromUri(context, imageFile, VmFileManager.getScreenshotPng(vmId));
                } else {
                    ImageUtils.saveBitmapToPNGFile(
                            ImageUtils.ppmToBitmap(new File(VmFileManager.findScreenshotPpm(context, vmId))),
                            VmFileManager.getPath(vmId),
                            "screenshot.png"
                    );
                }
            } catch (Exception e) {
                isSaved = false;
            }
        }

        VmFileManager.removeScreenshotPpm(context, vmId);

        return isSaved;
    }
}
