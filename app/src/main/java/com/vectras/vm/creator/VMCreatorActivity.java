package com.vectras.vm.creator;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.AppConfig;
import com.vectras.vm.R;
import com.vectras.vm.creator.configs.ListManager;
import com.vectras.vm.creator.configs.VmPresets;
import com.vectras.vm.creator.editor.AccelerationConfigsDialog;
import com.vectras.vm.creator.editor.AdvancedConfigsDialog;
import com.vectras.vm.creator.editor.BoardConfigsDialog;
import com.vectras.vm.creator.editor.GraphicsConfigsDialog;
import com.vectras.vm.creator.editor.InputDevicesConfigsDialog;
import com.vectras.vm.creator.editor.NetworkConfigsDialog;
import com.vectras.vm.creator.editor.SoundConfigsDialog;
import com.vectras.vm.creator.utils.CreatorUtils;
import com.vectras.vm.creator.editor.FirmwareConfigsDialog;
import com.vectras.vm.creator.editor.StorageConfigsDialog;
import com.vectras.vm.creator.utils.VMCreatorSelector;
import com.vectras.vm.file.FilePickerDialog;
import com.vectras.vm.SplashActivity;
import com.vectras.vm.VMManager;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.databinding.ActivityVmCreatorBinding;
import com.vectras.vm.databinding.DialogProgressStyleBinding;
import com.vectras.vm.main.MainActivity;
import com.vectras.vm.manager.FormatManager;
import com.vectras.vm.manager.VmFileManager;
import com.vectras.vm.utils.ClipboardUltils;
import com.vectras.vm.utils.CpuHelper;
import com.vectras.vm.utils.DeviceUtils;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.ImageUtils;
import com.vectras.vm.utils.IntentUtils;
import com.vectras.vm.utils.JSONUtils;
import com.vectras.vm.utils.ProgressDialog;
import com.vectras.vm.utils.UIUtils;
import com.vectras.vm.utils.UniversalPickerDialog;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.vectras.vm.utils.ZipUtils;
import com.vectras.vm.utils.PermissionUtils;
import com.vectras.vterm.Terminal2;

public class VMCreatorActivity extends AppCompatActivity {

    private final String TAG = "VMCreatorActivity";
    private ActivityVmCreatorBinding binding;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private DialogProgressStyleBinding dialogProgressStyleBinding;
    private AlertDialog progressDialog;
    public String previousName = "";
    public boolean addromnowdone = false;
    private boolean created = false;
    boolean modify;
    private boolean isProcessingFile = false;
    public static DataMainRoms current = new DataMainRoms();
    private String thumbnailPath = "";
    private String vmID = VMManager.idGenerator();

    private CreatorUtils utils;

    // True when vmID names a folder that already holds this VM's files (editing, restored
    // state, or an import being extracted): checkVMID must not regenerate it away.
    private boolean vmIdLocked = false;
    private boolean restoredState = false;

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            finish();
            return true;
        } else if (id == R.id.add_file) {
            try {
                if (MainSettingsManager.getBuiltInFilePicker(this)) {
                    FilePickerDialog filePickerDialog = new FilePickerDialog();
                    filePickerDialog.pick(this, FilePickerDialog.TYPE_FILE, (path -> handleAddFile(Uri.fromFile(new File (path)))));
                } else {
                    filePicker.launch("*/*");
                }
            } catch (Exception e) {
                IntentUtils.showErrorDialog(this);
            }
            return true;
        } else if (id == R.id.show_in_folder) {
            if (MainSettingsManager.getBuiltInFilePicker(this)) {
                FilePickerDialog filePickerDialog = new FilePickerDialog();
                filePickerDialog.setHomeName(current.itemName);
                filePickerDialog.setLockHome(true);
                filePickerDialog.browse(this, VmFileManager.getPath(vmID));
            } else {
                FileUtils.openFolder(this, VmFileManager.getPath(vmID));
            }
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.vm_creator_toolbar_menu, menu);
        return true;
    }

    @SuppressLint("SetTextI18n")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UIUtils.edgeToEdge(this);
        binding = ActivityVmCreatorBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        dialogProgressStyleBinding = DialogProgressStyleBinding.inflate(getLayoutInflater());
        progressDialog = new MaterialAlertDialogBuilder(this)
                .setView(dialogProgressStyleBinding.getRoot())
                .setCancelable(false)
                .create();

        setSupportActionBar(binding.toolbar);
        Objects.requireNonNull(getSupportActionBar()).setDisplayHomeAsUpEnabled(true);

        UIUtils.setOnApplyWindowInsetsListener(binding.main);

        binding.collapsingToolbarLayout.setSubtitle(MainSettingsManager.getArch(this));

        binding.btnCreate.setOnClickListener(v -> startCreateVM());

        TextWatcher afterTextChangedListener = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // ignore
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {

                if (!thumbnailPath.isEmpty())
                    return;

                VMManager.setIconWithName(binding.ivIcon, Objects.requireNonNull(binding.title.getText()).toString());
            }

            @Override
            public void afterTextChanged(Editable s) {

            }
        };
        binding.title.addTextChangedListener(afterTextChangedListener);

        binding.ivIcon.setOnClickListener(v -> {
            if (thumbnailPath.isEmpty()) {
                thumbnailPicker.launch("image/*");
            } else {
                DialogUtils.twoDialog(this,
                        getString(R.string.change_thumbnail),
                        getString(R.string.do_you_want_to_change_or_remove),
                        getString(R.string.change), getString(R.string.remove),
                        true,
                        R.drawable.photo_24px,
                        true,
                        () -> thumbnailPicker.launch("image/*"),
                        () -> {
                            thumbnailPath = "";
                            binding.ivAddThubnail.setImageResource(R.drawable.add_24px);
                            VMManager.setIconWithName(binding.ivIcon, Objects.requireNonNull(binding.title.getText()).toString());

                            if (FileUtils.isFileExists(VmFileManager.getThumbnail(vmID))) utils.markDelete(VmFileManager.getThumbnail(vmID));
                        }, null);
            }
        });

        binding.lineardisclaimer.setOnClickListener(v -> DialogUtils.oneDialog(this, getResources().getString(R.string.dont_miss_out), getResources().getString(R.string.disclaimer_when_using_rom), getResources().getString(R.string.i_agree), true, R.drawable.verified_user_24px, true, null, null));

        binding.lnPreset.setOnClickListener(v -> {
            save();

            ArrayList<HashMap<String, Object>> presets = VmPresets.list(this);
            int selectedPreset = 0;
            current.normalizeStrings();
            for (int i = 0; i < presets.size(); i++) {
                if (current.preset.equals(presets.get(i).get("value"))) {
                    selectedPreset = i;
                    break;
                }
            }

            UniversalPickerDialog.show(this, presets, selectedPreset, (position, name, value) -> {
                if (!VmPresets.apply(this, current, value)) return;

                current.preset = value;

                loadConfig(current);
                checkCreateCommandConfig();

                Toast.makeText(this, getString(R.string.preset_applied, name), Toast.LENGTH_SHORT).show();
            }, getString(R.string.os_presets));
        });
        binding.lnBoard.setOnClickListener(v -> {
            save();

            BoardConfigsDialog dialog = new BoardConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "board_configs_dialog");
        });

        binding.lnInputDevices.setOnClickListener(v -> {
            save();

            InputDevicesConfigsDialog dialog = new InputDevicesConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "input_devices_configs_dialog");
        });

        binding.lnStorage.setOnClickListener(v -> {
            save();

            StorageConfigsDialog dialog = new StorageConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "storage_configs_dialog");
        });

        binding.lnFirmware.setOnClickListener(v -> {
            save();

            FirmwareConfigsDialog dialog = new FirmwareConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "firmware_configs_dialog");
        });

        binding.lnGraphics.setOnClickListener(v -> {
            save();

            GraphicsConfigsDialog dialog = new GraphicsConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "graphics_configs_dialog");
        });

        binding.lnNetwork.setOnClickListener(v -> {
            save();

            NetworkConfigsDialog dialog = new NetworkConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "network_configs_dialog");
        });

        binding.lnSound.setOnClickListener(v -> {
            save();

            SoundConfigsDialog dialog = new SoundConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "sound_configs_dialog");
        });

        binding.lnAcceleration.setOnClickListener(v -> {
            save();

            AccelerationConfigsDialog dialog = new AccelerationConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "acceleration_configs_dialog");
        });

        binding.lnAdvanced.setOnClickListener(v -> {
            save();

            AdvancedConfigsDialog dialog = new AdvancedConfigsDialog();
            dialog.setConfigs(current);
            dialog.setOnDismiss(this::loadConfig);
            dialog.show(getSupportFragmentManager(), "advanced_configs_dialog");
        });

        if (savedInstanceState != null && savedInstanceState.containsKey("vmCreatorCurrent")) {
            restoreState(savedInstanceState);
        } else if ((modify = getIntent().getBooleanExtra("MODIFY", false))) {
            binding.collapsingToolbarLayout.setTitle(getString(R.string.edit));
            created = true;

            String editingVmId = getIntent().getStringExtra("VMID");
            DataMainRoms editingConfig = (editingVmId != null && !editingVmId.isEmpty())
                    ? VMManager.getVMConfigById(editingVmId)
                    : VMManager.getVMConfig(getIntent().getIntExtra("POS", 0));
            if (editingConfig == null) {
                DialogUtils.oneDialog(this,
                        getString(R.string.oops),
                        getString(R.string.an_error_occurred_and_vm_was_not_modified),
                        getString(R.string.ok),
                        true,
                        R.drawable.error_96px,
                        true,
                        this::finish,
                        this::finish);
                return;
            }
            vmIdLocked = true;
            loadConfig(editingConfig);

//            vmID = getIntent().getStringExtra("VMID");
//
//            if (vmID == null || vmID.isEmpty()) {
//                vmID = VMManager.idGenerator();
//            }

            previousName = current.itemName;
        } else {
            checkVMID();

            utils = new CreatorUtils(this, vmID);

            if (getIntent().hasExtra("addromnow")) {
                // Always start from a clean configuration: "current" is static and otherwise still
                // holds the values of the VM that was created or edited before.
                setDefault();
                if (!extra("romextra").isEmpty()) {
                    current.itemExtra = VmFileManager.textMarkToPath(this, vmID, extra("romextra"));
                }

                binding.title.setText(getIntent().getStringExtra("romname"));

                if (!extra("romicon").isEmpty()) {
                    handleThumbnail(Uri.parse(extra("romicon")));
                }

                String romName = extra("romfilename");
                String romPath = extra("rompath");

                if (romName.endsWith(".cvbi")) {
                    importRom(
                            getIntent().hasExtra("romuri") ?
                                    Uri.parse(getIntent().getStringExtra("romuri")) :
                                    null, romPath,
                            romName);
                } else {
                    addromnowdone = true;
                    // A path that is not a file cannot be used as the disk; the content URI is then
                    // the only way to read the file the user dropped or picked.
                    if (!romPath.isEmpty() && new File(romPath).isFile()) {
                        handleDiskFile(Uri.fromFile(new File(romPath)), false);
                    } else if (getIntent().hasExtra("romuri")) {
                        handleDiskFile(Uri.parse(extra("romuri")), false);
                    } else if (!romPath.isEmpty()) {
                        DialogUtils.oneDialog(this,
                                getString(R.string.oops),
                                getString(R.string.invalid_file_path_content),
                                getString(R.string.ok),
                                true,
                                R.drawable.warning_48px,
                                true,
                                this::finish,
                                null);
                    }
                    if (!extra("addtodrive").isEmpty()) {
                        current.itemPath = VmFileManager.getPath(vmID, romName);
                    } else {
                        current.itemPath = "";
                    }
                }

            } else if (getIntent().hasExtra("importcvbinow")) {
                setDefault();
                try {
                    if (MainSettingsManager.getBuiltInFilePicker(this)) {
                        FilePickerDialog filePickerDialog = new FilePickerDialog();
                        filePickerDialog.pick(this, FilePickerDialog.ROM_FILE, (path -> importRom(null, path, new File(path).getName())));
                    } else {
                        cvbiPicker.launch("*/*");
                    }
                } catch (Exception e) {
                    IntentUtils.showErrorDialog(this);
                }
            } else {
                setDefault();
                if (MainSettingsManager.autoCreateDisk(this)) {
                    if (createVMFolder(true)) {
                        Terminal2 terminal2 = new Terminal2(this);
                        terminal2.setShowProgressDialog(true);
                        terminal2.execute("qemu-img create -f qcow2 " + VmFileManager.getPath(vmID, "disk.qcow2") + " 128G", new Terminal2.Terminal2Callback() {
                            @Override
                            public void onRunning(String command, String newLine) {
                                // Nothing to do.
                            }

                            @Override
                            public void onFinished(String command, String log, int status) {
                                new Handler(Looper.getMainLooper()).post(() -> {
                                    if (status == terminal2.SUCCESS)
                                        current.itemPath = VmFileManager.getPath(vmID, "disk.qcow2");
                                });
                            }

                            @Override
                            public void onError(String command, Exception exception) {
                                new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(getApplicationContext(), getString(R.string.an_error_occurred_while_creating_the_virtual_drive), Toast.LENGTH_SHORT).show());

                            }
                        });
                    }
                } else {
                    current.itemPath = "";
                }

            }
        }

        if (!restoredState) utils.removeTemp();

        checkCreateCommandConfig();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBack();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);

        if (binding != null && current != null) save();

        outState.putString("vmCreatorVmID", vmID);
        outState.putString("vmCreatorCurrent", new Gson().toJson(current));
        outState.putBoolean("vmCreatorCreated", created);
        outState.putBoolean("vmCreatorModify", modify);
        outState.putString("vmCreatorThumbnailPath", thumbnailPath);
        outState.putString("vmCreatorPreviousName", previousName);
        outState.putBoolean("vmCreatorAddRomNowDone", addromnowdone);
    }

    /**
     * Recreation (rotation, process death) restores the exact editing state instead of running
     * setDefault(), reloading the intent, or auto-creating a disk again.
     */
    private void restoreState(Bundle savedInstanceState) {
        restoredState = true;
        vmIdLocked = true;

        String savedVmID = savedInstanceState.getString("vmCreatorVmID", "");
        if (isValidVmID(savedVmID)) vmID = savedVmID;

        created = savedInstanceState.getBoolean("vmCreatorCreated", false);
        modify = savedInstanceState.getBoolean("vmCreatorModify", false);
        thumbnailPath = savedInstanceState.getString("vmCreatorThumbnailPath", "");
        if (thumbnailPath == null) thumbnailPath = "";
        previousName = savedInstanceState.getString("vmCreatorPreviousName", "");
        if (previousName == null) previousName = "";
        addromnowdone = savedInstanceState.getBoolean("vmCreatorAddRomNowDone", false);

        if (modify) binding.collapsingToolbarLayout.setTitle(getString(R.string.edit));

        DataMainRoms restored = null;
        try {
            restored = new Gson().fromJson(savedInstanceState.getString("vmCreatorCurrent", ""), DataMainRoms.class);
        } catch (JsonSyntaxException e) {
            Log.e(TAG, "restoreState: " + e.getMessage());
        }

        if (restored == null) restored = new DataMainRoms();
        restored.normalizeStrings();
        restored.vmID = vmID;
        loadConfig(restored);
        if (!thumbnailPath.isEmpty()) {
            String pendingThumbnail = utils.getTempPath(VmFileManager.THUMBNAIL_FILE_NAME);
            updateThumbnailViewer(new File(pendingThumbnail).isFile() ? pendingThumbnail : "");
        }
    }

    /** VM ids become folder names, so only a plain whitelist shape may ever be adopted. */
    private static boolean isValidVmID(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,64}");
    }

    @Override
    public void onResume() {
        super.onResume();
        PermissionUtils.storagepermission(this, true);
    }

    private void onBack() {
        if (isProcessingFile) return;

        if (!created && !modify) {
            new Thread(() -> VmFileManager.delete(this, vmID)).start();
        }
        modify = false;
        finish();
    }

    public void onDestroy() {
        // A recreation (rotation, process death) is not abandoning the VM: deleting the folder
        // or the pending temp copies here destroyed the edit that restoreState() brings back.
        if (isFinishing()) {
            if (!created && !modify) {
                new Thread(() -> VmFileManager.delete(this, vmID)).start();
            } else {
                new Thread(() -> {
                    VmFileManager.unMarkAllPendingDelete(vmID);
                    VmFileManager.removeAllPendingAddMarkFiles(vmID);
                }).start();
            }

            modify = false;
            new Thread(() -> VmFileManager.removeTemp(getApplicationContext(), vmID)).start();
        }

        super.onDestroy();
    }

    private final ActivityResultLauncher<String> thumbnailPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null) return;
                handleThumbnail(uri);
            });


    private final ActivityResultLauncher<String> cvbiPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null)
                    return;

                executor.execute(() -> {
                    String filePath;
                    try {
                        File selectedFilePath = new File(getPath(uri));
                        filePath = selectedFilePath.getAbsolutePath();
                    } catch (Exception e) {
                        filePath = "";
                    }

                    String finalFilePath = filePath;
                    runOnUiThread(() -> importRom(uri, finalFilePath, FileUtils.getFileNameFromUri(this, uri)));
                });
            });

    @SuppressLint("SetTextI18n")
    private final ActivityResultLauncher<String> filePicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), this::handleAddFile);

    public void handleAddFile(Uri uri) {
        if (uri == null) return;
        showProgressDialog(getString(R.string.copying_file));

        executor.execute(() -> {
            try {
                isProcessingFile = true;

                String filePath = utils.copyToTemp(uri, "add");

                runOnUiThread(() -> DialogUtils.twoDialog(this,
                        getString(R.string.file_added),
                        filePath,
                        getString(R.string.copy_full_path),
                        getString(R.string.close),
                        true,
                        R.drawable.check_24px,
                        true,
                        () -> ClipboardUltils.copyToClipboard(this, filePath),
                        null,
                        null));
            } catch (Exception e) {
                runOnUiThread(() -> DialogUtils.oneDialog(this,
                        getString(R.string.oops),
                        getString(R.string.adding_file_failed_content),
                        getString(R.string.ok),
                        true,
                        R.drawable.error_96px,
                        true,
                        null,
                        null));
                Log.e(TAG, "filePicker: " + e.getMessage());
            } finally {
                isProcessingFile = false;
                runOnUiThread(() -> DialogUtils.safeDismiss(this, progressDialog));
            }
        });
    }

    private void loadConfig(DataMainRoms vmConfig) {
        if (vmConfig != null) current = vmConfig;
        if (current == null) current = new DataMainRoms();
        current.normalizeStrings();

        if (binding != null) {
            if (isValidVmID(current.vmID) && !current.vmID.equals(vmID) && (modify || vmIdLocked)) {
                // Editing/restoring an existing VM keeps its own id.
                vmID = current.vmID;
            } else if (!current.vmID.equals(vmID)) {
                // An imported or otherwise external config never brings its vmID along: it
                // could contain "../" or collide with an existing VM. The id this screen
                // generated (and extracted into) is the one that stays.
                current.vmID = vmID;
            }
            // Only an invalid id is regenerated here: this screen's own folder may already
            // hold files (auto-created disk, import), which is not a collision.
            if (!isValidVmID(vmID)) checkVMID();

            utils = new CreatorUtils(this, vmID);

            if (current.itemArch != null) {
                VMManager.setArch(current.itemArch, this);
                binding.collapsingToolbarLayout.setSubtitle(MainSettingsManager.getArch(this));
            }

            if (current.itemName != null) {
                binding.title.setText(current.itemName);
            }

            ArrayList<HashMap<String, Object>> listCpuCores = ListManager.cores(MainSettingsManager.getArch(this));
            if (current.cores >= listCpuCores.size())
                current.cores = listCpuCores.size() - 1;

            thumbnailPath = "";
            if (current.itemIcon != null && !current.itemIcon.isEmpty()) {
                thumbnailPath = (current.itemIcon.contains("/") ? current.itemIcon : VmFileManager.getPath(vmID, current.itemIcon));
                updateThumbnailViewer("");
            }

            if (current.itemPath != null && !current.itemPath.isEmpty())
                current.itemPath = (current.itemPath.contains("/") ? current.itemPath : VmFileManager.getPath(vmID, current.itemPath));

            if (current.hd1 != null && !current.hd1.isEmpty())
                current.hd1 = (current.hd1.contains("/") ? current.hd1 : VmFileManager.getPath(vmID, current.hd1));


            if (current.imgCdrom != null && !current.imgCdrom.isEmpty())
                current.imgCdrom = (current.imgCdrom.contains("/") ? current.imgCdrom : VmFileManager.getPath(vmID, current.imgCdrom));

            if (current.cdrom1 != null && !current.cdrom1.isEmpty())
                current.cdrom1 = (current.cdrom1.contains("/") ? current.cdrom1 : VmFileManager.getPath(vmID, current.cdrom1));


            if (current.fda != null && !current.fda.isEmpty())
                current.fda = (current.fda.contains("/") ? current.fda : VmFileManager.getPath(vmID, current.fda));

            if (current.fdb != null && !current.fdb.isEmpty())
                current.fdb = (current.fdb.contains("/") ? current.fdb : VmFileManager.getPath(vmID, current.fdb));
        }
    }

    private void setDefault() {
        current = new DataMainRoms();

        binding.title.setText(getString(R.string.new_vm));

        String currentArch = MainSettingsManager.getArch(this);

        switch (currentArch) {
            case MainSettingsManager.X86_64_ARCH ->
                    current.cores = VMCreatorSelector.getCpuCorePosition(currentArch, 2);
            case MainSettingsManager.ARM64_ARCH -> {
                current.cores = VMCreatorSelector.getCpuCorePosition(currentArch, 2);
                current.nvirt = true;
            }
            case MainSettingsManager.PPC_ARCH -> current.cores = 0;
        }

        current.memory = VmPresets.recommendedNewVmMemory(this);

        current.graphicCard = 1; // Default
        current.networkCard = 3; // Intel E1000 (82540EM)

        // ENSONIQ AudioPCI ES1370 : Intel HD Audio Controller (ich6)
        current.soundCard = currentArch.equals(MainSettingsManager.PPC_ARCH) ? 5 : 2;

        if (currentArch.equals(MainSettingsManager.ARM64_ARCH)) {
            // The ARM64 virt machine has no PS/2 or default USB controller: use USB input and
            // the devices that actually exist in qemu-system-aarch64.
            current.graphicCard = findListPosition(ListManager.graphicCards(this), "virtio-gpu-pci", current.graphicCard);
            current.networkCard = findListPosition(ListManager.networkCards(this), "virtio-net-pci", current.networkCard);
            current.soundCard = findListPosition(ListManager.soundCards(this), "intel-hda", current.soundCard);
            current.mouse = findListPosition(ListManager.mouseTypes(this), "usb-tablet", 0);
            current.keyboard = findListPosition(ListManager.keyboardTypes(this), "usb-kbd", 0);
        }

        // TCG (multi-threaded) : TCG (single-threaded)
        current.accel = DeviceUtils.is64bit() ? 2 : 1;
    }

    /**
     * Reads a string extra. Callers used to wrap getStringExtra() in Objects.requireNonNull(), so a
     * caller that omitted one of the import extras crashed the screen instead of just leaving the
     * field empty.
     */
    private String extra(String key) {
        String value = getIntent().getStringExtra(key);
        return value == null ? "" : value;
    }

    private int findListPosition(ArrayList<HashMap<String, Object>> list, String value, int fallback) {
        if (list == null) return fallback;
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i).get("value");
            if (item != null && value.equalsIgnoreCase(item.toString())) return i;
        }
        return fallback;
    }

    private void checkVMID() {
        if (!isValidVmID(vmID)) {
            vmID = VMManager.idGenerator();
            vmIdLocked = false;
            Log.d(TAG, "Changed to ID:" + vmID);
            return;
        }

        if (modify || vmIdLocked) return;

        // A fresh id must not land on a folder that already holds another VM's files.
        File folder = new File(VmFileManager.quickGetPath(vmID));
        String[] existing = folder.isDirectory() ? folder.list() : null;
        while (existing != null && existing.length > 0) {
            vmID = VMManager.idGenerator();
            Log.d(TAG, "Changed to ID:" + vmID);
            folder = new File(VmFileManager.quickGetPath(vmID));
            existing = folder.isDirectory() ? folder.list() : null;
        }
    }

    private boolean createVMFolder(boolean isShowDialog) {
        File romDir = new File(VmFileManager.quickGetPath(vmID));
        if (!romDir.exists()) {
            if (!romDir.mkdirs()) {
                if (isShowDialog) DialogUtils.oneDialog(this,
                        getResources().getString(R.string.oops),
                        getResources().getString(R.string.unable_to_create_the_directory_to_create_the_vm),
                        getResources().getString(R.string.ok),
                        true,
                        R.drawable.error_96px,
                        true,
                        getIntent().hasExtra("addromnow") ? this::finish : null,
                        getIntent().hasExtra("addromnow") ? this::finish : null
                );
                return false;
            }
        }
        return true;
    }

    private void startCreateVM() {
        save();

        if (current.itemName.isEmpty()) {
            DialogUtils.oneDialog(this, getString(R.string.oops), getString(R.string.need_set_name), getString(R.string.ok), true, R.drawable.error_96px, true, null, null);
        } else {
            String _contentDialog = "";
//            if (current.itemExtra.isEmpty()) {
//                _contentDialog = getResources().getString(R.string.qemu_params_is_empty);
//            }

            if (isAllDriveEmpty() && !VMManager.isHaveADisk(current.itemExtra)) {
//                if (!_contentDialog.isEmpty()) {
//                    _contentDialog += "\n\n";
//                }
                _contentDialog += getResources().getString(R.string.you_have_not_added_any_storage_devices);
            }

            if (_contentDialog.isEmpty()) {
                createNewVM();
            } else {
                DialogUtils.twoDialog(this, getString(R.string.problem_has_been_detected), _contentDialog, getString(R.string.continuetext), getString(R.string.cancel), true, R.drawable.warning_48px, true,
                        this::createNewVM, null, null);
            }
        }
    }

    private void createNewVM() {
        if (FileUtils.isFileExists(AppConfig.romsdatajson)) {
            if (!VMManager.isRomsDataJsonValid(true, this)) {
                return;
            }
        } else {
            FileUtils.writeToFile(AppConfig.maindirpath, "roms-data.json", "[]");
        }

        if (!VMManager.addVM(current, modify ? getIntent().getIntExtra("POS", 0) : -1)) {
            DialogUtils.oneDialog(
                    this,
                    getString(R.string.oops),
                    getString(R.string.unable_to_save_please_try_again_later),
                    R.drawable.error_96px);
            return;
        }

        created = true;

        if (getIntent().hasExtra("addromnow")) {
            MainActivity.isOpenHome = true;
        }

        modify = false;

        showProgressDialog(getString(R.string.just_a_sec));
        new Thread(() -> {
            utils.moveAllFromTemp();
            VmFileManager.unMarkAllPendingAdd(vmID);
            VmFileManager.removeAllPendingDeleteMarkFiles(vmID);

            runOnUiThread(() -> {
                DialogUtils.safeDismiss(this, progressDialog);
                if (!MainActivity.isActivate) {
                    startActivity(new Intent(this, SplashActivity.class));
                } else {
                    Intent intent = new Intent();
                    intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    intent.setClass(this, MainActivity.class);
                    startActivity(intent);
                }

                finish();
            });
        }).start();
    }

    private void save() {
        if (current == null) current = new DataMainRoms();
        current.normalizeStrings();
        current.vmID = vmID;
        current.itemArch = MainSettingsManager.getArch(this);

        current.itemName = Objects.requireNonNull(binding.title.getText()).toString();
        current.itemIcon = thumbnailPath;


        if (current.qmpPort <= 0) current.qmpPort = 8080;
    }

    private void handleThumbnail(Uri uri) {
        showProgressDialog(getString(R.string.just_a_sec));

        executor.execute(() -> {
            try {
                isProcessingFile = true;

                if (FileUtils.isFileExists(VmFileManager.getThumbnail(vmID)))
                    VmFileManager.markPendingDelete(VmFileManager.getThumbnail(vmID));

                String tempPath = utils.getTempPath(VmFileManager.THUMBNAIL_FILE_NAME);

                ImageUtils.convertToPng(this, uri, tempPath);

                thumbnailPath = VmFileManager.getThumbnail(vmID);
                runOnUiThread(() -> updateThumbnailViewer(tempPath));
            } catch (Exception e) {
                runOnUiThread(() -> DialogUtils.oneDialog(this,
                        getString(R.string.oops),
                        getString(R.string.unable_to_process_thumbnail_content),
                        getString(R.string.ok),
                        true,
                        R.drawable.warning_48px,
                        true,
                        null,
                        null));
            } finally {
                isProcessingFile = false;
                runOnUiThread(() -> DialogUtils.safeDismiss(this, progressDialog));
            }
        });
    }

    private void updateThumbnailViewer(String path) {
        if (isFinishing() || isDestroyed()) return;

        if (!thumbnailPath.isEmpty() || !path.isEmpty()) {
            binding.ivAddThubnail.setImageResource(R.drawable.edit_24px);
            File imgFile = new File(path.isEmpty() ? thumbnailPath : path);

            if (imgFile.exists()) {
                Glide.with(this)
                        .load(imgFile)
                        .placeholder(R.drawable.ic_computer_180dp_with_padding)
                        .error(R.drawable.ic_computer_180dp_with_padding)
                        .skipMemoryCache(true)
                        .diskCacheStrategy(DiskCacheStrategy.NONE)
                        .into(binding.ivIcon);
            } else {
                binding.ivAddThubnail.setImageResource(R.drawable.add_24px);
                VMManager.setIconWithName(binding.ivIcon, Objects.requireNonNull(binding.title.getText()).toString());
            }
        } else {
            binding.ivAddThubnail.setImageResource(R.drawable.add_24px);
        }
    }

    private void handleDiskFile(Uri _content_describer, boolean _addtodrive) {
        ProgressDialog progressDialog1 = new ProgressDialog(this);
        progressDialog1.show();
        new Thread(() -> {
            if (FileUtils.isValidFilePath(this, FileUtils.getPath(this, _content_describer), false)) {
                File selectedFilePath = new File(getPath(_content_describer));
                runOnUiThread(() -> {
                    progressDialog1.reset();

                    if (FormatManager.isHardDriveFileFormat(selectedFilePath.getName())) {
                        startHandleHardDriveFile(_content_describer, _addtodrive);
                    } else {
                        DialogUtils.twoDialog(this, getString(R.string.problem_has_been_detected), getString(R.string.file_format_is_not_supported_hard_drive), getResources().getString(R.string.continuetext), getResources().getString(R.string.cancel), true, R.drawable.hard_drive_24px, true,
                                () -> startHandleHardDriveFile(_content_describer, _addtodrive), null, null);
                    }
                });
            } else {
                runOnUiThread(() -> startHandleHardDriveFile(_content_describer, _addtodrive));
            }
        }).start();
    }

    @SuppressLint("SetTextI18n")
    private void startHandleHardDriveFile(Uri _content_describer, boolean _addtodrive) {
        if (MainSettingsManager.copyFile(this)) {

            if (isFinishing() || isDestroyed() || !createVMFolder(true)) return;
            showProgressDialog(getString(R.string.copying_file));

            executor.execute(() -> {
                try {
                    String path = utils.copyToTemp(_content_describer, "disk");

                    runOnUiThread(() -> {
                        // The copy lives in the pending temp folder and is cleaned up with it;
                        // never delete a same-named file from the VM folder here.
                        if (isFinishing() || isDestroyed()) return;
                        if (_addtodrive) {
                            current.itemPath = path;
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> DialogUtils.oneDialog(this,
                            getString(R.string.oops),
                            getString(R.string.unable_to_copy_hard_drive_file_content),
                            getString(R.string.ok),
                            true,
                            R.drawable.warning_48px,
                            true,
                            null,
                            null));
                } finally {
                    runOnUiThread(() -> DialogUtils.safeDismiss(this, progressDialog));
                }
            });
        } else {
            ProgressDialog progressDialog1 = new ProgressDialog(this);
            progressDialog1.show();
            new Thread(() -> {
                String path = getPath(_content_describer);
                runOnUiThread(() -> {
                    progressDialog1.reset();

                    if (!FileUtils.isValidFilePath(this, path, false)) {
                        DialogUtils.oneDialog(this,
                                getString(R.string.problem_has_been_detected),
                                getString(R.string.invalid_file_path_content),
                                getString(R.string.ok),
                                true,
                                R.drawable.warning_48px,
                                true,
                                null,
                                null);
                    } else {
                        current.itemPath = path;
                    }
                });
            }).start();
        }
    }

    @SuppressLint("SetTextI18n")
    private void importRom(Uri fileUri, String filePath, String fileName) {
        if (filePath == null) filePath = "";
        if (fileName == null) fileName = "";

        if (isFinishing() || isDestroyed()) {
            isProcessingFile = false;
            return;
        }

        if (!(fileName.endsWith(".cvbi") || filePath.endsWith(".cvbi.zip"))) {
            DialogUtils.oneDialog(this,
                    getResources().getString(R.string.problem_has_been_detected),
                    getResources().getString(R.string.format_not_supported_please_select_file_with_format_cvbi),
                    getResources().getString(R.string.ok),
                    true,
                    R.drawable.error_96px,
                    true,
                    getIntent().hasExtra("addromnow") ? this::finish : null,
                    getIntent().hasExtra("addromnow") ? this::finish : null
            );
            isProcessingFile = false;
            return;
        }

        boolean isUseUri;

        if (filePath.isEmpty() || !FileUtils.isFileExists(filePath)) {
            if (fileUri != null && !fileUri.toString().isEmpty()) {
                isUseUri = true;
            } else {
                DialogUtils.oneDialog(this,
                        getResources().getString(R.string.oops),
                        getResources().getString(R.string.error_CR_CVBI1),
                        getResources().getString(R.string.ok),
                        true,
                        R.drawable.error_96px,
                        true,
                        getIntent().hasExtra("addromnow") ? this::finish : null,
                        getIntent().hasExtra("addromnow") ? this::finish : null
                );
                isProcessingFile = false;
                return;
            }
        } else {
            isUseUri = false;
        }

        if (!createVMFolder(false)) {
            DialogUtils.oneDialog(this,
                    getString(R.string.oops),
                    getString(R.string.unable_to_cvbi_file_vm_dir_content),
                    getString(R.string.ok),
                    true,
                    R.drawable.warning_48px,
                    true,
                    null,
                    null);
            isProcessingFile = false;
            return;
        }

        // The archive is extracted into this screen's freshly generated id; that id is locked
        // so nothing later swaps it for the id stored inside the archive.
        vmIdLocked = true;
        isProcessingFile = true;

        showProgressDialog(getString(R.string.importing) + "\n" + getString(R.string.please_stay_here));

        Log.i(TAG, "importRom: Extracting with " + (isUseUri ? "uri" : "path") + " from " + filePath + " to " + VmFileManager.quickGetPath(vmID));

        String finalFilePath = filePath;
        String finalFileName = fileName;
        new Thread(() -> {
            boolean result;
            try {
                result = isUseUri ? ZipUtils.extract(
                        this,
                        fileUri,
                        VmFileManager.getPath(vmID),
                        dialogProgressStyleBinding.progressText,
                        dialogProgressStyleBinding.progressBar
                ) : ZipUtils.extract(
                        this,
                        finalFilePath,
                        VmFileManager.getPath(vmID),
                        dialogProgressStyleBinding.progressText,
                        dialogProgressStyleBinding.progressBar
                );
            } catch (Exception e) {
                Log.e(TAG, "importRom: " + e.getMessage());
                result = false;
            }

            boolean finalResult = result;
            runOnUiThread(() -> {
                DialogUtils.safeDismiss(this, progressDialog);

                if (isFinishing() || isDestroyed()) {
                    isProcessingFile = false;
                    new Thread(() -> VmFileManager.delete(this, vmID)).start();
                    return;
                }

                if (finalResult) {
                    try {
                        afterExtractCVBIFile(finalFileName);
                    } finally {
                        isProcessingFile = false;
                    }
                } else {
                    // A failed extraction must not leave back navigation blocked forever.
                    isProcessingFile = false;
                    DialogUtils.oneDialog(VMCreatorActivity.this,
                            getString(R.string.oops),
                            getString(R.string.could_not_process_cvbi_file_content),
                            getString(R.string.ok),
                            true,
                            R.drawable.warning_48px,
                            true,
                            null,
                            null);
                }
            });
        }).start();
    }

    @SuppressLint("SetTextI18n")
    private void afterExtractCVBIFile(String _filename) {
        if (_filename == null) _filename = "";
        if (current == null) current = new DataMainRoms();
        current.normalizeStrings();
        isProcessingFile = false;
        binding.ivIcon.setEnabled(true);
        try {
            if (!VmFileManager.isConfigFileExists(vmID)) {
                String _getDiskFile = VMManager.quickScanDiskFileInFolder(VmFileManager.getPath(vmID));
                if (!_getDiskFile.isEmpty()) {
                    //Error code: CR_CVBI2
                    if (getIntent().hasExtra("addromnow") && !addromnowdone) {
                        addromnowdone = true;
                        if (extra("romextra").isEmpty()) {
                            setDefault();
                            current.itemPath = _getDiskFile;
                        } else {
                            // "finalromfilename" is only sent by some entry points; without it the
                            // placeholder in the extra parameters is expanded by textMarkToPath().
                            String finalRomFileName = extra("finalromfilename");
                            if (!finalRomFileName.isEmpty() && extra("romextra").contains(finalRomFileName)) {
                                current.itemExtra = extra("romextra").replace(finalRomFileName, "\"" + _getDiskFile + "\"");
                            } else {
                                current.itemPath = _getDiskFile;
                                current.itemExtra = VmFileManager.textMarkToPath(this, vmID, extra("romextra"));
                            }
                        }

                        binding.title.setText(getIntent().getStringExtra("romname"));

                        if (!extra("romicon").isEmpty()) {
                            handleThumbnail(Uri.parse(extra("romicon")));
                        }
                    } else {
                        if (current.itemExtra.isEmpty()) setDefault();
                        if (Objects.requireNonNull(binding.title.getText()).toString().isEmpty() || binding.title.getText().toString().equals("New VM")) {
                            binding.title.setText(_filename.replace(".cvbi", ""));
                        }
                        current.itemPath = _getDiskFile;
                        VMManager.setArch("", this);
                    }

                    DialogUtils.oneDialog(this, getResources().getString(R.string.oops), getResources().getString(R.string.error_CR_CVBI2), getResources().getString(R.string.ok), true, R.drawable.warning_48px, true, null, null);
                } else {
                    //Error code: CR_CVBI3
                    if (getIntent().hasExtra("addromnow")) {
                        DialogUtils.oneDialog(this, getResources().getString(R.string.oops), getResources().getString(R.string.error_CR_CVBI3), getResources().getString(R.string.ok), true, R.drawable.error_96px, true,
                                this::finish, this::finish);
                    } else {
                        DialogUtils.oneDialog(this, getResources().getString(R.string.oops), getResources().getString(R.string.error_CR_CVBI3), getResources().getString(R.string.ok), true, R.drawable.error_96px, true, null, null);
                    }
                }
            } else {
                if (!JSONUtils.isValidFromFile(VmFileManager.getConfigFile(vmID))) {
                    DialogUtils.oneDialog(this, getResources().getString(R.string.oops), getResources().getString(R.string.error_CR_CVBI4), getResources().getString(R.string.ok), true, R.drawable.warning_48px, true, null, null);
                    return;
                }

                try {
                    DataMainRoms newConfigs = new Gson().fromJson(FileUtils.readFromFile(this, new File(VmFileManager.getConfigFile(vmID))), DataMainRoms.class);
                    if (newConfigs == null) newConfigs = new DataMainRoms();
                    newConfigs.normalizeStrings();
                    // Never adopt the vmID stored in the archive: it is unvalidated, may contain
                    // "../" or point at an existing VM. This import keeps the fresh id it was
                    // extracted into.
                    newConfigs.vmID = vmID;
                    newConfigs.itemExtra = VmFileManager.textMarkToPath(this, vmID, newConfigs.itemExtra);
                    loadConfig(newConfigs);
                } catch (JsonSyntaxException e) {
                    DialogUtils.oneDialog(this, getResources().getString(R.string.oops), getResources().getString(R.string.error_CR_CVBI4), getResources().getString(R.string.ok), true, R.drawable.warning_48px, true, null, null);
                    return;
                }

                JSONObject jObj = new JSONObject(FileUtils.readFromFile(this, new File(VmFileManager.getConfigFile(vmID))));

                // The vmID inside the archive is deliberately ignored (see above), and no
                // folder is moved in by the archive's file name: that name is unvalidated and
                // could merge another VM's folder into this one.

                if (!jObj.has("drive") && !jObj.has("cdrom") && !jObj.has("qemu")) {
                    DialogUtils.oneDialog(this, getResources().getString(R.string.problem_has_been_detected), getResources().getString(R.string.this_rom_is_missing_too_much_information), R.drawable.warning_24px);
                }

                if (!jObj.has("versioncode")) {
                    DialogUtils.oneDialog(this, getResources().getString(R.string.problem_has_been_detected), getResources().getString(R.string.this_rom_may_not_be_compatible), R.drawable.warning_24px);
                }

                if (jObj.has("author") && !jObj.isNull("author") && jObj.has("desc") && !jObj.isNull("desc")) {
                    DialogUtils.oneDialog(this,
                            getString(R.string.from) + " " + jObj.getString("author"),
                            jObj.getString("desc"),
                            getString(R.string.ok),
                            true,
                            R.drawable.info_24px,
                            false,
                            null,
                            null);
                }
            }
        } catch (JSONException e) {
            Log.e(TAG, "afterExtractCVBIFile: " + e.getMessage());
        }

        if (VmFileManager.isCreateCommandConfigFileExists(vmID)) {
            FileUtils.writeToFile(VmFileManager.getPath(vmID), VmFileManager.CREATE_COMMAND_CONFIG_FILE_NAME, VmFileManager.textMarkToPath(this, vmID, FileUtils.readAFile(VmFileManager.getCreateCommandConfigFile(vmID))));
            checkCreateCommandConfig();
        }

        if (VmFileManager.isSnapshotShExists(vmID)) {
            String snapshotParams = FileUtils.readAFile(VmFileManager.getSnapshotSh(vmID));
            if (snapshotParams.isEmpty()) return;
            FileUtils.writeToFile(VmFileManager.getPath(vmID), VmFileManager.SNAPSHOT_SH_FILE_NAME, VmFileManager.textMarkToPath(this, vmID, snapshotParams));
        }
    }

    private void showProgressDialog(String message) {
        dialogProgressStyleBinding.progressText.setText(message);
        dialogProgressStyleBinding.progressBar.setIndeterminate(true);
        if (!isFinishing() && !isDestroyed()) progressDialog.show();
    }

    public String getPath(Uri uri) {
        return FileUtils.getPath(this, uri);
    }

    private boolean isAllDriveEmpty() {
        if (current == null) return true;
        current.normalizeStrings();
        return (current.itemPath.isEmpty() &&
                current.hd1.isEmpty() &&
                current.imgCdrom.isEmpty() &&
                current.cdrom1.isEmpty() &&
                current.fda.isEmpty() &&
                current.fdb.isEmpty());
    }

    private void checkCreateCommandConfig() {
        binding.opencqcm.setVisibility(View.GONE);
    }
}
