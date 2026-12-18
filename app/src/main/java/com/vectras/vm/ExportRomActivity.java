package com.vectras.vm;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.Gson;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.databinding.ActivityExportRomBinding;
import com.vectras.vm.file.FilePickerDialog;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.manager.VmFileManager;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.PackageUtils;
import com.vectras.vm.utils.UIUtils;
import com.vectras.vm.utils.ZipUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Objects;

public class ExportRomActivity extends AppCompatActivity {

    private final String TAG = "ExportRomActivity";
    ActivityExportRomBinding binding;
    private SharedPreferences data;
    private boolean isExporting = false;
    private ActivityResultLauncher<String> folderPicker;
    private DataMainRoms current;


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UIUtils.edgeToEdge(this);
        binding = ActivityExportRomBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        UIUtils.setOnApplyWindowInsetsListener(findViewById(R.id.main));
        binding.appbar.post(() -> binding.appbar.setExpanded(false, false));
        setSupportActionBar(binding.toolbar);
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        binding.btnDone.setOnClickListener(v -> {
            binding.edAuthor.setEnabled(false);
            binding.edContent.setEnabled(false);
            binding.edAuthor.setEnabled(true);
            binding.edContent.setEnabled(true);

            if (MainSettingsManager.getBuiltInFilePicker(this)) {
                FilePickerDialog filePickerDialog = new FilePickerDialog();
                filePickerDialog.pick(this, FilePickerDialog.TYPE_FOLDER, (path -> new Thread(() -> {
                    String exportFolder = path + "/";
                    String outputPath;
                    String safeName = current.itemName.replaceAll("[^A-Za-z0-9._-]", "_");
                    String outputFileName = safeName + ".cvbi";

                    if (!FileUtils.isFileExists(exportFolder + safeName + ".cvbi")) {
                        outputPath = exportFolder + outputFileName;
                    } else {
                        int prefix = 0;
                        while (true) {
                            if (!FileUtils.isFileExists(exportFolder + safeName + " (" + prefix + ").cvbi")) {
                                outputFileName = safeName + " (" + prefix + ").cvbi";
                                outputPath = exportFolder + outputFileName;
                                break;
                            } else {
                                prefix++;
                            }
                        }
                    }

                    runOnUiThread(() -> startCreate(Uri.fromFile(new File(outputPath))));
                }).start()));
            } else {
                folderPicker.launch(current.itemName.replaceAll("[^A-Za-z0-9._-]", "_") + ".cvbi");
            }
        });

        data = getSharedPreferences("data", Activity.MODE_PRIVATE);

        binding.edAuthor.setText(data.getString("author", ""));
        binding.edContent.setText(data.getString("desc", ""));

        String exportVmId = getIntent().getStringExtra("VMID");
        current = (exportVmId != null && !exportVmId.isEmpty())
                ? VMManager.getVMConfigById(exportVmId)
                : VMManager.getVMConfig(getIntent().getIntExtra("POS", 0));
        if (current != null) current.normalizeStrings();
        if (current == null) {
            DialogUtils.oopsDialog(this, getString(R.string.an_error_occurred_and_vm_was_not_modified));
            finish();
            return;
        }

        folderPicker = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/octet-stream"),
                uri -> {
                    if (uri != null) {
                        startCreate(uri);
                    }
                });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBack();
            }
        });
    }

    @Override
    public void onPause() {
        super.onPause();
        data.edit().putString("author", Objects.requireNonNull(binding.edAuthor.getText()).toString()).apply();
        data.edit().putString("desc", Objects.requireNonNull(binding.edContent.getText()).toString()).apply();
    }

    private void onBack() {
        if (!isExporting) finish();
    }

    @SuppressLint("SetTextI18n")
    /** File name of a disk or icon path. Works for plain paths and for content style values. */
    private String fileNameOf(String path) {
        if (path == null || path.trim().isEmpty()) return "";

        try {
            String parsed = Uri.parse(path).getPath();
            if (parsed != null && !parsed.isEmpty()) return new File(parsed).getName();
        } catch (Exception ignored) {
            // Fall back to the raw value below.
        }

        try {
            return new File(path).getName();
        } catch (Exception e) {
            return "";
        }
    }

    /** Canonical path, or the absolute path when canonicalization fails. */
    private String canonicalPath(String path) {
        try {
            return new File(path).getCanonicalPath();
        } catch (IOException e) {
            return new File(path).getAbsolutePath();
        }
    }

    /** True when target is the folder itself or really below it (canonical boundary). */
    private boolean isInsideFolder(String targetPath, String folderPath) {
        String folder = canonicalPath(folderPath);
        String target = canonicalPath(targetPath);
        return target.equals(folder) || target.startsWith(folder + File.separator);
    }

    /** Only the export staging folder is cleaned up, never the VM's whole temp folder. */
    private void removeExportTemp() {
        try {
            VmFileManager.removeTemp(this, current.vmID, "export");
        } catch (Exception e) {
            Log.e(TAG, "removeExportTemp: ", e);
        }
    }

    private void startCreate(Uri uri) {
        if (isExporting) return;
        isExporting = true;
        current.normalizeStrings();
        /*String cvbiFolder = Objects.requireNonNull(getExternalCacheDir()).getAbsolutePath() + "/cvbi/";
        File vDir = new File(cvbiFolder);
        if (!vDir.exists()) {
            if (!vDir.mkdirs()) {
                DialogUtils.oneDialog(this,
                        getString(R.string.oops),
                        getString(R.string.could_not_create_dir_to_save_cvbi_content),
                        getString(R.string.ok),
                        true,
                        R.drawable.error_96px,
                        true,
                        null,
                        this::finish
                );
            }
        }*/

        String getRomPath = VmFileManager.getPath(current.vmID);
        HashMap<String, Object> vmConfigMap = new HashMap<>();

        vmConfigMap.put("title", current.itemName);

        if (FileUtils.isFileExists(current.itemIcon)) {
            vmConfigMap.put("icon", fileNameOf(current.itemIcon));
        } else {
            vmConfigMap.put("icon", current.itemIcon);
        }

        vmConfigMap.put("machine", current.machine);

        vmConfigMap.put("cpu", current.cpu);
        vmConfigMap.put("cores", current.cores);
        vmConfigMap.put("threads", current.threads);
        vmConfigMap.put("nvirt", current.nvirt);

        vmConfigMap.put("memory", current.memory);

        vmConfigMap.put("battery", current.battery);

        vmConfigMap.put("mouse", current.mouse);
        vmConfigMap.put("keyboard", current.keyboard);

        boolean isUsingDiskInQemuExtraParams = VMManager.isHaveADisk(current.itemExtra);

        if (FileUtils.isFileExists(current.itemPath)) {
            vmConfigMap.put("drive", fileNameOf(current.itemPath));
        } else {
            vmConfigMap.put("drive", isUsingDiskInQemuExtraParams ? "" : VMManager.quickScanDiskFileInFolder(getRomPath));
        }

        if (FileUtils.isFileExists(current.hd1)) {
            vmConfigMap.put("hd1", fileNameOf(current.hd1));
        }

        if (FileUtils.isFileExists(current.imgCdrom)) {
            vmConfigMap.put("cdrom", fileNameOf(current.imgCdrom));
        } else {
            vmConfigMap.put("cdrom", isUsingDiskInQemuExtraParams || FileUtils.isFileExists(Objects.requireNonNull(vmConfigMap.get("drive")).toString()) ? "" : VMManager.quickScanISOFileInFolder(getRomPath));
        }

        if (FileUtils.isFileExists(current.cdrom1)) {
            vmConfigMap.put("cdrom1", fileNameOf(current.cdrom1));
        } else {
            vmConfigMap.put("cdrom1", isUsingDiskInQemuExtraParams || FileUtils.isFileExists(Objects.requireNonNull(vmConfigMap.get("drive")).toString()) ? "" : VMManager.quickScanISOFileInFolder(getRomPath));
        }

        if (FileUtils.isFileExists(current.fda)) {
            vmConfigMap.put("fda", fileNameOf(current.fda));
        } else {
            vmConfigMap.put("fda", "");
        }

        if (FileUtils.isFileExists(current.fdb)) {
            vmConfigMap.put("fdb", fileNameOf(current.fdb));
        } else {
            vmConfigMap.put("fdb", "");
        }

        vmConfigMap.put("sharedFolder", current.sharedFolder);

        vmConfigMap.put("graphicCard", current.graphicCard);

        vmConfigMap.put("networkCard", current.networkCard);

        vmConfigMap.put("wifi", current.wifi);

        vmConfigMap.put("soundCard", current.soundCard);

        vmConfigMap.put("bootFrom", current.bootFrom);
        vmConfigMap.put("isShowBootMenu", current.isShowBootMenu);
        vmConfigMap.put("isUseLocalTime", current.isUseLocalTime);

        vmConfigMap.put("isUseUefi", current.isUseUefi);
        vmConfigMap.put("isUseDefaultBios", current.isUseDefaultBios);

        // Power features travel with the exported ROM.
        vmConfigMap.put("tpm", current.tpm);
        vmConfigMap.put("bootSnapshot", current.bootSnapshot);
        vmConfigMap.put("sshForward", current.sshForward);
        vmConfigMap.put("sshPort", current.sshPort);

        vmConfigMap.put("accel", current.accel);
        vmConfigMap.put("preset", current.preset);

        vmConfigMap.put("qemu", VmFileManager.pathToTextMark(this, current.vmID, current.itemExtra));
        vmConfigMap.put("arch", current.itemArch);

        if (Objects.requireNonNull(binding.edAuthor.getText()).toString().isEmpty()) {
            vmConfigMap.put("author", "Unknow");
        } else {
            vmConfigMap.put("author", binding.edAuthor.getText().toString());
        }
        if (Objects.requireNonNull(binding.edContent.getText()).toString().isEmpty()) {
            vmConfigMap.put("desc", "Empty.");
        } else {
            vmConfigMap.put("desc", binding.edContent.getText().toString());
        }

        vmConfigMap.put("versioncode", PackageUtils.getThisVersionCode(getApplicationContext()));

        String tempFolder = VmFileManager.getTempPath(this, current.vmID + "/export");

        FileUtils.writeToFile(tempFolder, "rom-data.json", new Gson().toJson(vmConfigMap));

        ArrayList<String> pathList = new ArrayList<>();

        ArrayList<String> _filelist = new ArrayList<>();
        FileUtils.getAListOfAllFilesAndFoldersInADirectory(VmFileManager.getPath(current.vmID), _filelist);

        for (int _repeat = 0; _repeat < _filelist.size(); _repeat++) {
            if (!_filelist.get(_repeat).endsWith("vmID.txt") &&
                    !_filelist.get(_repeat).endsWith("vmID.old.txt")) {

                if (_filelist.get(_repeat).endsWith("rom-data.json")) {
                    pathList.add(tempFolder + "rom-data.json");
                } else if (_filelist.get(_repeat).endsWith(VmFileManager.SNAPSHOT_SH_FILE_NAME)) {
                    if (VmFileManager.isSnapshotBinExists(current.vmID)) {
                        String snapshotParams = FileUtils.readAFile(_filelist.get(_repeat));
                        snapshotParams = StartVM.removeQmpParams(snapshotParams);
                        snapshotParams = StartVM.removeDisplayParams(snapshotParams);
                        FileUtils.writeToFile(tempFolder, VmFileManager.SNAPSHOT_SH_FILE_NAME, VmFileManager.pathToTextMark(this, current.vmID, snapshotParams));
                        pathList.add(tempFolder + VmFileManager.SNAPSHOT_SH_FILE_NAME);
                    }
                } else if (_filelist.get(_repeat).endsWith(VmFileManager.CREATE_COMMAND_CONFIG_FILE_NAME)) {
                    FileUtils.writeToFile(tempFolder, VmFileManager.CREATE_COMMAND_CONFIG_FILE_NAME, FileUtils.readAFile(_filelist.get(_repeat)).replace(getRomPath, VmFileManager.TEXT_MARK_VM_PATH));
                    pathList.add(tempFolder + VmFileManager.CREATE_COMMAND_CONFIG_FILE_NAME);
                } else if (_filelist.get(_repeat).endsWith(VmFileManager.SCREENSHOT_PNG_FILE_NAME) || _filelist.get(_repeat).endsWith(VmFileManager.AUDIO_STREAM_FILE_NAME)) {
                    //ignore
                } else {
                    pathList.add(_filelist.get(_repeat));
                }
            }
        }

        if (!pathList.contains(tempFolder + "rom-data.json")) {
            pathList.add(tempFolder + "rom-data.json");
        }

        // Disks and the icon may live outside the VM folder. The exported config refers to
        // them by file name only, so the files themselves must be added explicitly or the
        // .cvbi cannot be restored.
        String[] referencedPaths = {
                current.itemIcon, current.itemPath, current.hd1, current.imgCdrom,
                current.cdrom1, current.fda, current.fdb
        };
        for (String referencedPath : referencedPaths) {
            if (referencedPath == null || referencedPath.isEmpty()) continue;

            File referencedFile = new File(referencedPath);
            if (!referencedFile.isFile()) continue;

            String canonical = canonicalPath(referencedPath);
            boolean alreadyIncluded = false;
            for (String included : pathList) {
                if (canonical.equals(canonicalPath(included))) {
                    alreadyIncluded = true;
                    break;
                }
            }
            if (!alreadyIncluded) pathList.add(canonical);
        }

        // The archive stores plain file names, so two different files with the same name
        // would silently overwrite each other in the .cvbi. Block instead of exporting a
        // broken ROM.
        HashMap<String, String> fileNameOwners = new HashMap<>();
        String collidingName = null;
        ArrayList<String> fileOnlyList = new ArrayList<>();
        for (String path : pathList) {
            File file = new File(path);
            if (!file.isFile()) continue;

            String canonical = canonicalPath(path);
            String owner = fileNameOwners.get(file.getName());
            if (owner == null) fileNameOwners.put(file.getName(), canonical);
            if (owner != null && !owner.equals(canonical)) {
                collidingName = file.getName();
                break;
            }
            if (owner == null) fileOnlyList.add(path);
        }

        if (collidingName != null) {
            isExporting = false;
            removeExportTemp();
            DialogUtils.oopsDialog(this, getString(R.string.something_went_wrong) + ": " + collidingName);
            return;
        }

        String[] filePaths = fileOnlyList.toArray(new String[0]);

        View progressView = LayoutInflater.from(this).inflate(R.layout.dialog_progress_style, null);
        TextView progressText = progressView.findViewById(R.id.progress_text);
        progressText.setText(getString(R.string.exporting) + "\n" + getString(R.string.please_stay_here));
        ProgressBar progressBar = progressView.findViewById(R.id.progress_bar);
        AlertDialog progressDialog = new MaterialAlertDialogBuilder(this, R.style.CenteredDialogTheme)
                .setView(progressView)
                .setCancelable(false)
                .create();

        progressDialog.show();

        String[] finalFilePaths = filePaths;
        new Thread(() -> {
            try {
                String outputPath = FileUtils.getPath(this, uri);
                if (outputPath == null) outputPath = "";

                // Saving into the VM folder (or over one of the files being exported) would
                // corrupt the VM. Refuse without deleting anything: the file that is already
                // there is not ours to remove. The boundary is canonical, so a sibling folder
                // whose name merely starts with the VM folder name is allowed.
                boolean forbiddenLocation = !outputPath.isEmpty()
                        && isInsideFolder(outputPath, VmFileManager.quickGetPath(current.vmID));
                if (!forbiddenLocation && !outputPath.isEmpty()) {
                    String canonicalOutput = canonicalPath(outputPath);
                    for (String included : finalFilePaths) {
                        if (canonicalOutput.equals(canonicalPath(included))) {
                            forbiddenLocation = true;
                            break;
                        }
                    }
                }

                if (forbiddenLocation) {
                    runOnUiThread(() -> {
                        DialogUtils.safeDismiss(this, progressDialog);
                        DialogUtils.oopsDialog(this, getString(R.string.cannot_save_here_please_choose_another_location));
                    });
                    return;
                }

                boolean result = ZipUtils.compress(
                        this,
                        finalFilePaths,
                        uri,
                        progressText,
                        progressBar
                );
                String finalOutputPath = outputPath;
                runOnUiThread(() -> {
                    DialogUtils.safeDismiss(this, progressDialog);

                    String title;
                    String content;
                    if (result) {
                        title = getString(R.string.done);
                        content = finalOutputPath.isEmpty() ? getString(R.string.rom_successfully_exported) : getString(R.string.saved_in) + ": " + finalOutputPath + ".";
                    } else {
                        title = getString(R.string.oops);
                        content = getString(R.string.something_went_wrong) + ":\n\n" + ZipUtils.lastErrorContent;
                    }

                    File file = new File(finalOutputPath);
                    boolean isShowInFolder = !finalOutputPath.isEmpty() && result && file.getParent() != null && FileUtils.isFileExists(file.getParent());

                    DialogUtils.twoDialog(this,
                            title,
                            content,
                            getString(isShowInFolder ? R.string.show_in_folder : R.string.ok),
                            getString(isShowInFolder ? R.string.close : R.string.exit),
                            true,
                            result ? R.drawable.check_24px : R.drawable.error_96px,
                            true,
                            () -> {
                                if (isShowInFolder) {
                                    if (MainSettingsManager.getBuiltInFilePicker(this)) {
                                        FilePickerDialog filePickerDialog = new FilePickerDialog();
                                        filePickerDialog.setLockHome(true);
                                        filePickerDialog.browse(this, file.getParent());
                                    } else {
                                        FileUtils.openFolder(this, file.getParent());
                                    }
                                }
                            },
                            () -> {
                                if (!result) {
                                    finish();
                                }
                            },
                            null);
                });
            } finally {
                // Every exit path (forbidden location, failure, success) releases the export
                // lock and cleans only the export staging folder.
                removeExportTemp();
                isExporting = false;
            }
        }).start();
    }
}