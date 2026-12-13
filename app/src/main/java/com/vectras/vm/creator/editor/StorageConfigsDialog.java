package com.vectras.vm.creator.editor;

import android.annotation.SuppressLint;
import android.content.DialogInterface;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.AppConfig;
import com.vectras.vm.Fragment.CreateImageDialogFragment;
import com.vectras.vm.R;
import com.vectras.vm.creator.utils.CreatorUtils;
import com.vectras.vm.creator.utils.EditorUtils;
import com.vectras.vm.databinding.CreatorStorageDialogBinding;
import com.vectras.vm.file.FilePickerDialog;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.manager.FormatManager;
import com.vectras.vm.manager.VmFileManager;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.IntentUtils;
import com.vectras.vterm.Terminal2;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class StorageConfigsDialog extends BottomSheetDialogFragment {
    final String TAG = "StorageConfigsDialog";

    String vmId;
    DataMainRoms configs;

    boolean isSave = true;

    public void setConfigs(DataMainRoms configs) {
        this.configs = configs;
        if (configs != null) {
            configs.normalizeStrings();
            vmId = configs.vmID;
            if (isAdded()) utils = new CreatorUtils(requireActivity(), vmId);
        }
    }

    CreatorStorageDialogBinding binding;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private CreatorUtils utils;
    private ActivityResultLauncher<Uri> folderPicker;

    @NonNull
    @Override
    public BottomSheetDialog onCreateDialog(Bundle savedInstanceState) {
        // This can happen after the app is freed from memory and then reopened.
        if (configs == null) {
            isSave = false;
            if (savedInstanceState == null)
                DialogUtils.oopsDialog(requireActivity(), getString(R.string.something_went_wrong));
            dismiss();
            return EditorUtils.getDummyDialog(requireActivity());
        }

        binding = CreatorStorageDialogBinding.inflate(getLayoutInflater());

        utils = new CreatorUtils(requireActivity(), vmId);

        BottomSheetDialog dialog = new BottomSheetDialog(requireActivity());
        dialog.setContentView(binding.getRoot());

        initialize();

        dialog.setOnShowListener(d -> {
            BottomSheetBehavior<FrameLayout> behavior = dialog.getBehavior();
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        });

        return dialog;
    }

    StorageConfigsDialogCallback callback;

    public void setOnDismiss(StorageConfigsDialogCallback callback) {
        this.callback = callback;
    }

    public interface StorageConfigsDialogCallback {
        void onDismiss(DataMainRoms configs);
    }

    public void onDismiss(@NonNull DialogInterface dialogInterface) {
        super.onDismiss(dialogInterface);
        if (callback != null && isSave) {
            save();
            callback.onDismiss(configs);
        }
    }

    // Auto save.
    public void onPause() {
        super.onPause();
        if (callback != null && isSave) {
            save();
            callback.onDismiss(configs);
        }
    }

    private final ActivityResultLauncher<String> diskPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null) return;
                handleDiskFile(uri);
            });

    @SuppressLint("SetTextI18n")
    private final ActivityResultLauncher<String> isoPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null) return;

                String fileName = FileUtils.getFileNameFromUri(requireActivity(), uri);
                if (fileName != null && !fileName.isEmpty() && !FormatManager.isOpticalFileFormat(fileName)) {
                    DialogUtils.twoDialog(requireActivity(), getString(R.string.problem_has_been_detected), getString(R.string.file_format_is_not_supported_optical_drive), getResources().getString(R.string.continuetext), getResources().getString(R.string.cancel), true, R.drawable.album_24px, true,
                            () -> handleFile(uri), null, null);
                } else {
                    handleFile(uri);
                }
            });


    @SuppressLint("SetTextI18n")
    private final ActivityResultLauncher<String> floppyPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null) return;

                String fileName = FileUtils.getFileNameFromUri(requireActivity(), uri);
                if (fileName != null && !fileName.isEmpty() && !FormatManager.isFloppyFileFormat(fileName)) {
                    DialogUtils.twoDialog(requireActivity(), getString(R.string.problem_has_been_detected), getString(R.string.file_format_is_not_supported_floppy_drive), getResources().getString(R.string.continuetext), getResources().getString(R.string.cancel), true, R.drawable.save_24px, true,
                            () -> handleFile(uri), null, null);
                } else {
                    handleFile(uri);
                }
            });


    private void handleFile(Uri uri) {
        if (!isAdded()) return;

        if (MainSettingsManager.copyFile(requireActivity())) {
            utils.showProgressDialog(getString(R.string.copying_file));

            final int slot = PENDING_SELECT_FILE_MODE;
            final String replacedPath = PENDING_OLD_FILE_AFTER_SELECTED_NEW_FILE;
            final android.content.Context appContext = requireContext().getApplicationContext();
            executor.execute(() -> {
                try {
                    // The copy mode gives every slot its own file name, so the path check in
                    // setDrive() cannot see that both slots were given the same image; the
                    // picked document itself has to be compared before anything is copied.
                    final String sourceKey = CreatorUtils.sourceKey(appContext, uri);
                    if (isSourceAlreadyInUse(slot, sourceKey)) {
                        if (isAdded())
                            requireActivity().runOnUiThread(() -> DialogUtils.oopsDialog(requireActivity(), getString(R.string.vm_creator_this_file_is_already_in_use_content)));
                        return;
                    }

                    String path = utils.copyToTemp(uri, "slot" + slot, replacedPath);

                    if (isAdded())
                        requireActivity().runOnUiThread(() -> {
                            setDrive(slot, path);
                            rememberSource(slot, sourceKey);
                        });
                } catch (Exception e) {
                    if (isAdded())
                        requireActivity().runOnUiThread(() -> DialogUtils.oneDialog(requireActivity(),
                                getString(R.string.oops),
                                getString(R.string.unable_to_copy_file_content),
                                getString(R.string.ok),
                                true,
                                R.drawable.warning_48px,
                                true,
                                null,
                                null));
                    Log.e(TAG, "isoPicker: " + e.getMessage());
                } finally {
                    if (isAdded())
                        requireActivity().runOnUiThread(() -> utils.dissmissProgressDialog());
                }
            });
        } else {
            executor.execute(() -> {
                CreatorUtils.FilePathData filePathData = utils.getFilePath(uri);

                if (!isAdded()) return;

                if (!filePathData.isValid) {
                    requireActivity().runOnUiThread(() -> DialogUtils.oneDialog(requireActivity(),
                            getString(R.string.problem_has_been_detected),
                            getString(R.string.invalid_file_path_content),
                            getString(R.string.ok),
                            true,
                            R.drawable.warning_48px,
                            true,
                            null,
                            null)
                    );
                } else {
                    requireActivity().runOnUiThread(() -> utils.showProgressDialog(getString(R.string.just_a_moment)));
                    requireActivity().runOnUiThread(() -> {
                        // Referenced in place: the file itself is the slot's identity.
                        rememberSource(PENDING_SELECT_FILE_MODE, canonicalPathOf(filePathData.path));
                        setDrive(PENDING_SELECT_FILE_MODE, new File(filePathData.path).getAbsolutePath());
                        utils.dissmissProgressDialog();
                    });
                }
            });
        }
    }

    private void handleDiskFile(Uri uri) {
        if (!isAdded()) return;
        utils.showProgressDialog(getString(R.string.just_a_moment));

        new Thread(() -> {
            CreatorUtils.FilePathData filePathData = utils.getFilePath(uri);

            if (!isAdded()) return;

            if (filePathData.isValid) {
                requireActivity().runOnUiThread(() -> {
                    utils.dissmissProgressDialog();

                    if (FormatManager.isHardDriveFileFormat(filePathData.name)) {
                        startHandleHardDriveFile(uri);
                    } else {
                        DialogUtils.twoDialog(requireActivity(), getString(R.string.problem_has_been_detected), getString(R.string.file_format_is_not_supported_hard_drive), getResources().getString(R.string.continuetext), getResources().getString(R.string.cancel), true, R.drawable.hard_drive_24px, true,
                                () -> startHandleHardDriveFile(uri), null, null);
                    }
                });
            } else {
                requireActivity().runOnUiThread(() -> startHandleHardDriveFile(uri));
            }
        }).start();
    }

    @SuppressLint("SetTextI18n")
    private void startHandleHardDriveFile(Uri _content_describer) {
        if (!isAdded()) return;

        if (MainSettingsManager.copyFile(requireActivity())) {

            if (requireActivity().isFinishing() || requireActivity().isDestroyed()) return;
            utils.showProgressDialog(getString(R.string.copying_file));

            int slot = PENDING_SELECT_FILE_MODE;
            final String replacedPath = PENDING_OLD_FILE_AFTER_SELECTED_NEW_FILE;
            final android.content.Context appContext = requireContext().getApplicationContext();
            executor.execute(() -> {
                try {
                    if (!isAdded()) return;

                    // See handleFile(): the copy mode hides a repeated source behind per-slot
                    // names, so the document itself is what has to be compared.
                    final String sourceKey = CreatorUtils.sourceKey(appContext, _content_describer);
                    if (isSourceAlreadyInUse(slot, sourceKey)) {
                        if (isAdded())
                            requireActivity().runOnUiThread(() -> DialogUtils.oopsDialog(requireActivity(), getString(R.string.vm_creator_this_file_is_already_in_use_content)));
                        return;
                    }

                    String path = utils.copyToTemp(_content_describer, "slot" + slot, replacedPath);

                    if (!isAdded()) return;

                    requireActivity().runOnUiThread(() -> {
                        // The copy only lives in the pending temp folder; if the screen is gone
                        // it is cleaned up with the temp folder, never by deleting a same-named
                        // file from the VM folder.
                        if (requireActivity().isFinishing() || requireActivity().isDestroyed()) return;

                        setDrive(slot, path);
                        rememberSource(slot, sourceKey);
                    });
                } catch (Exception e) {
                    if (isAdded())
                        requireActivity().runOnUiThread(() -> DialogUtils.oneDialog(requireActivity(),
                                getString(R.string.oops),
                                getString(R.string.unable_to_copy_hard_drive_file_content),
                                getString(R.string.ok),
                                true,
                                R.drawable.warning_48px,
                                true,
                                null,
                                null));
                } finally {
                    if (isAdded())
                        requireActivity().runOnUiThread(() -> utils.dissmissProgressDialog());
                }
            });
        } else {
            utils.showProgressDialog(getString(R.string.just_a_moment));

            // Read the context before leaving the main thread: the sheet can be dismissed while
            // the path is resolved, and requireContext() would then throw off the main thread.
            android.content.Context appContext = requireContext().getApplicationContext();

            new Thread(() -> {
                String path = FileUtils.getPath(appContext, _content_describer);

                if (!isAdded()) return;

                requireActivity().runOnUiThread(() -> {
                    utils.dissmissProgressDialog();

                    if (!FileUtils.isValidFilePath(requireActivity(), path, false)) {
                        DialogUtils.oneDialog(requireActivity(),
                                getString(R.string.problem_has_been_detected),
                                getString(R.string.invalid_file_path_content),
                                getString(R.string.ok),
                                true,
                                R.drawable.warning_48px,
                                true,
                                null,
                                null);
                    } else {
                        // Referenced in place: the file itself is the slot's identity.
                        rememberSource(PENDING_SELECT_FILE_MODE, canonicalPathOf(path));
                        setDrive(PENDING_SELECT_FILE_MODE, path);
                    }
                });
            }).start();
        }
    }

    private void onFileChange(String oldPath) {
        // Mark the file under its original path; CreatorUtils refuses anything outside the
        // VM folder, so an external file is never marked through a same-named VM file.
        if (oldPath != null && !oldPath.isEmpty()) utils.markDelete(oldPath);
    }

    // STORAGE LOGIC CORE

    private void initialize() {
        if (!isAdded()) return;

        folderPicker = registerForActivityResult(
                new ActivityResultContracts.OpenDocumentTree(),
                this::startCreateOpticalDisk);

        binding.drive.setOnClickListener(v -> pickStorageFile(SELECT_DISK_0_FILE_MODE));
        binding.driveField.setOnClickListener(v -> pickStorageFile(SELECT_DISK_0_FILE_MODE));
        binding.driveField.setEndIconOnClickListener(v -> {
            if (Objects.requireNonNull(binding.drive.getText()).toString().isEmpty()) {
                callQcow2CreatorDialog(SELECT_DISK_0_FILE_MODE);
            } else {
                storageFileOptionDialog(SELECT_DISK_0_FILE_MODE);
            }
        });


        binding.tieHd1.setOnClickListener(v -> pickStorageFile(SELECT_DISK_1_FILE_MODE));
        binding.tilHd1.setOnClickListener(v -> pickStorageFile(SELECT_DISK_1_FILE_MODE));
        binding.tilHd1.setEndIconOnClickListener(v -> {
            if (Objects.requireNonNull(binding.tieHd1.getText()).toString().isEmpty()) {
                callQcow2CreatorDialog(SELECT_DISK_1_FILE_MODE);
            } else {
                storageFileOptionDialog(SELECT_DISK_1_FILE_MODE);
            }
        });


        if (MainSettingsManager.getArch(requireActivity()).equals(MainSettingsManager.ARM64_ARCH)) {
            binding.lnFloppyContainer.setVisibility(View.GONE);
        }

        binding.tieFda.setOnClickListener(v -> pickStorageFile(SELECT_FLOPPY_A_FILE_MODE));
        binding.tilFda.setOnClickListener(v -> pickStorageFile(SELECT_FLOPPY_A_FILE_MODE));
        binding.tilFda.setEndIconOnClickListener(v -> setDrive(SELECT_FLOPPY_A_FILE_MODE, null));

        binding.tieFdb.setOnClickListener(v -> pickStorageFile(SELECT_FLOPPY_B_FILE_MODE));
        binding.tilFdb.setOnClickListener(v -> pickStorageFile(SELECT_FLOPPY_B_FILE_MODE));
        binding.tilFdb.setEndIconOnClickListener(v -> setDrive(SELECT_FLOPPY_B_FILE_MODE, null));


        binding.cdrom.setOnClickListener(v -> pickStorageFile(SELECT_CDROM_0_FILE_MODE));
        binding.cdromField.setOnClickListener(v -> pickStorageFile(SELECT_CDROM_0_FILE_MODE));
        binding.cdromField.setEndIconOnClickListener(v -> {
            if (Objects.requireNonNull(binding.cdrom.getText()).toString().isEmpty()) {
                createOpticalDisk(SELECT_CDROM_0_FILE_MODE);
            } else {
                storageFileOptionDialog(SELECT_CDROM_0_FILE_MODE);
            }
        });

        binding.tieCdrom1.setOnClickListener(v -> pickStorageFile(SELECT_CDROM_1_FILE_MODE));
        binding.tilCdrom1.setOnClickListener(v -> pickStorageFile(SELECT_CDROM_1_FILE_MODE));
        binding.tilCdrom1.setEndIconOnClickListener(v -> {
            if (Objects.requireNonNull(binding.tieCdrom1.getText()).toString().isEmpty()) {
                createOpticalDisk(SELECT_CDROM_1_FILE_MODE);
            } else {
                storageFileOptionDialog(SELECT_CDROM_1_FILE_MODE);
            }
        });


        binding.svSharedFolder.setSubTitle(AppConfig.sharedFolder);

        load();
    }

    private final int SELECT_DISK_0_FILE_MODE = 0;
    private final int SELECT_DISK_1_FILE_MODE = 1;
    public final int SELECT_CDROM_0_FILE_MODE = 2;
    public final int SELECT_CDROM_1_FILE_MODE = 3;
    public final int SELECT_FLOPPY_A_FILE_MODE = 4;
    public final int SELECT_FLOPPY_B_FILE_MODE = 5;
    private int PENDING_SELECT_FILE_MODE = 0;
    private String PENDING_OLD_FILE_AFTER_SELECTED_NEW_FILE = "";

    private void pickStorageFile(int mode) {
        if (!isAdded()) return;

        PENDING_SELECT_FILE_MODE = mode;
        PENDING_OLD_FILE_AFTER_SELECTED_NEW_FILE = Objects.requireNonNull(getPeddingStorageEditText().getText()).toString();

        try {
            if (PENDING_SELECT_FILE_MODE == SELECT_CDROM_0_FILE_MODE || PENDING_SELECT_FILE_MODE == SELECT_CDROM_1_FILE_MODE) {
                if (MainSettingsManager.getBuiltInFilePicker(requireActivity())) {
                    builtInFilePicker(PICK_OPTICAL_FILE_MODE);
                } else {
                    isoPicker.launch("*/*");
                }
            } else if (PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_A_FILE_MODE || PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_B_FILE_MODE) {
                if (MainSettingsManager.getBuiltInFilePicker(requireActivity())) {
                    builtInFilePicker(PICK_FLOPPY_FILE_MODE);
                } else {
                    floppyPicker.launch("*/*");
                }
            } else {
                if (MainSettingsManager.getBuiltInFilePicker(requireActivity())) {
                    builtInFilePicker(PICK_DRIVE_FILE_MODE);
                } else {
                    diskPicker.launch("*/*");
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "pickStorageFile: ", e);
            IntentUtils.showErrorDialog(requireActivity());
        }
    }

    private void storageFileOptionDialog(int mode) {
        if (!isAdded()) return;

        PENDING_SELECT_FILE_MODE = mode;
        boolean isHardDrive = mode == SELECT_DISK_0_FILE_MODE || mode == SELECT_DISK_1_FILE_MODE;

        //TextInputLayout peddingTextInputLayout = getPeddingStorageInputLayout();
        TextInputEditText peddingTextInputEditText = getPeddingStorageEditText();

        DialogUtils.threeDialog(requireActivity(),
                getString(isHardDrive ? R.string.change_hard_drive : R.string.change_optical_drive),
                getString(isHardDrive ? R.string.do_you_want_to_change_create_or_remove : R.string.do_you_want_to_change_create_or_remove_optical_drive),
                getString(R.string.change), getString(R.string.remove),
                getString(R.string.create),
                true,
                isHardDrive ? R.drawable.hard_drive_24px : R.drawable.album_24px,
                true,
                () -> pickStorageFile(mode),
                () -> {
                    String path = new File(Objects.requireNonNull(peddingTextInputEditText.getText()).toString()).getAbsolutePath();
                    if (path.startsWith(VmFileManager.quickGetPath(vmId))) {
                        utils.showProgressDialog(getString(R.string.just_a_moment));
                        new Thread(() -> {
                            utils.markDelete(path);
                            requireActivity().runOnUiThread(utils::dissmissProgressDialog);
                        }).start();
                    }

                    setDrive(mode, "");
                },
                () -> {
                    if (isHardDrive) {
                        callQcow2CreatorDialog(PENDING_SELECT_FILE_MODE);
                    } else {
                        createOpticalDisk(PENDING_SELECT_FILE_MODE);
                    }
                }, null);
    }

    private void callQcow2CreatorDialog(int mode) {
        PENDING_SELECT_FILE_MODE = mode;

        TextInputLayout peddingTextInputLayout = getPeddingStorageInputLayout();
        TextInputEditText peddingTextInputEditText = getPeddingStorageEditText();

        CreateImageDialogFragment dialogFragment = new CreateImageDialogFragment();
        dialogFragment.folder = VmFileManager.getPath(vmId);
        dialogFragment.customRom = true;
        dialogFragment.filename = configs.itemName;
        dialogFragment.drive = peddingTextInputEditText;
        dialogFragment.driveLayout = peddingTextInputLayout;
        dialogFragment.isMarkPendingAdd = true;
        dialogFragment.show(requireActivity().getSupportFragmentManager(), "CreateImageDialogFragment");
    }

    private void setRemovableDriveEndIconOnClickListener(int mode, TextInputLayout textInputLayout) {
        textInputLayout.setEndIconOnClickListener(v -> {
            PENDING_SELECT_FILE_MODE = mode;
            PENDING_OLD_FILE_AFTER_SELECTED_NEW_FILE = Objects.requireNonNull(getPeddingStorageEditText().getText()).toString();
            setDrive(mode, null);
        });
    }

    private void setDrive(Integer mode, String path) {
        setDrive(mode, path, false);
    }

    private void setDrive(Integer mode, String path, boolean fromLoad) {
        if (!isAdded()) return;

        if (mode != null) PENDING_SELECT_FILE_MODE = mode;

        // Loading the stored configuration must never be rejected by the duplicate check:
        // a rejected load left the field empty and the empty value was then saved over the
        // real path. A rejected pick also must not delete a temp file by basename, which
        // could be another slot's pending copy.
        if (!fromLoad && isFileReadyinUse(path)) {
            DialogUtils.oopsDialog(requireActivity(), getString(R.string.vm_creator_this_file_is_already_in_use_content));
            return;
        }

        TextInputLayout peddingTextInputLayout = getPeddingStorageInputLayout();
        TextInputEditText peddingTextInputEditText = getPeddingStorageEditText();

        peddingTextInputEditText.setText(path != null ? path : "");

        // A slot whose file came from somewhere other than a pick (a created image, an optical
        // disc build) now holds that file, so its source is the file itself. A pick records the
        // copied source right after this call and replaces this value.
        if (path != null && !path.isEmpty() && !fromLoad) {
            rememberSource(PENDING_SELECT_FILE_MODE, canonicalPathOf(path));
        }

        if (path == null || path.isEmpty()) {
            // An emptied slot must stop holding its source, or the same file could never be
            // picked for another slot again.
            rememberSource(PENDING_SELECT_FILE_MODE, null);
            if (PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_A_FILE_MODE || PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_B_FILE_MODE) {
                peddingTextInputLayout.setEndIconMode(TextInputLayout.END_ICON_NONE);
            } else {
                peddingTextInputLayout.setEndIconDrawable(R.drawable.add_24px);
            }
        } else {
            if (PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_A_FILE_MODE || PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_B_FILE_MODE) {
                peddingTextInputLayout.setEndIconMode(TextInputLayout.END_ICON_CUSTOM);
                peddingTextInputLayout.setEndIconDrawable(R.drawable.close_24px);
                setRemovableDriveEndIconOnClickListener(PENDING_SELECT_FILE_MODE, peddingTextInputLayout);
            } else {
                peddingTextInputLayout.setEndIconDrawable(R.drawable.more_vert_24px);
            }
        }

        if (!PENDING_OLD_FILE_AFTER_SELECTED_NEW_FILE.isEmpty()) {
            onFileChange(PENDING_OLD_FILE_AFTER_SELECTED_NEW_FILE);
            PENDING_OLD_FILE_AFTER_SELECTED_NEW_FILE = "";
        }
    }

    private TextInputLayout getPeddingStorageInputLayout() {
        if (PENDING_SELECT_FILE_MODE == SELECT_DISK_1_FILE_MODE) {
            return binding.tilHd1;
        } else if (PENDING_SELECT_FILE_MODE == SELECT_CDROM_0_FILE_MODE) {
            return binding.cdromField;
        } else if (PENDING_SELECT_FILE_MODE == SELECT_CDROM_1_FILE_MODE) {
            return binding.tilCdrom1;
        } else if (PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_A_FILE_MODE) {
            return binding.tilFda;
        } else if (PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_B_FILE_MODE) {
            return binding.tilFdb;
        } else {
            return binding.driveField;
        }
    }

    private TextInputEditText getPeddingStorageEditText() {
        if (PENDING_SELECT_FILE_MODE == SELECT_DISK_1_FILE_MODE) {
            return binding.tieHd1;
        } else if (PENDING_SELECT_FILE_MODE == SELECT_CDROM_0_FILE_MODE) {
            return binding.cdrom;
        } else if (PENDING_SELECT_FILE_MODE == SELECT_CDROM_1_FILE_MODE) {
            return binding.tieCdrom1;
        } else if (PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_A_FILE_MODE) {
            return binding.tieFda;
        } else if (PENDING_SELECT_FILE_MODE == SELECT_FLOPPY_B_FILE_MODE) {
            return binding.tieFdb;
        } else {
            return binding.drive;
        }
    }

    private boolean isFileReadyinUse(String path) {
        if (path == null || path.trim().isEmpty()) return false;

        // Exact path equality per slot: a substring match used to reject a different file
        // whose path merely contains (or is contained in) another slot's path. The slot being
        // set is skipped so re-picking its own file is allowed.
        String[] slotPaths = {
                textOf(binding.drive),
                textOf(binding.tieHd1),
                textOf(binding.cdrom),
                textOf(binding.tieCdrom1),
                textOf(binding.tieFda),
                textOf(binding.tieFdb)
        };

        for (int i = 0; i < slotPaths.length; i++) {
            if (i != PENDING_SELECT_FILE_MODE && path.equals(slotPaths[i])) return true;
        }

        if (configs != null) {
            configs.normalizeStrings();
            // In the extra QEMU parameters the path only counts when it stands as its own
            // quoted argument, not as part of a longer path.
            if (configs.itemExtra.contains("\"" + path + "\"")) return true;
        }

        return false;
    }

    private String textOf(TextInputEditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString();
    }

    /**
     * The picked document behind each slot's file. With the copy mode every slot gets its own
     * file name (slot0-image.qcow2, slot1-image.qcow2), so comparing the paths in the fields
     * accepted the same image twice as two separate drives; the source identity is what has to
     * be compared instead, both for the copied and for the referenced-in-place case.
     */
    private final Map<Integer, String> slotSourceKeys = Collections.synchronizedMap(new HashMap<>());

    private boolean isSourceAlreadyInUse(int slot, String sourceKey) {
        if (sourceKey == null || sourceKey.isEmpty()) return false;

        synchronized (slotSourceKeys) {
            for (Map.Entry<Integer, String> entry : slotSourceKeys.entrySet()) {
                if (entry.getKey() != slot && sourceKey.equals(entry.getValue())) return true;
            }
        }

        return false;
    }

    private void rememberSource(int slot, String sourceKey) {
        if (sourceKey == null || sourceKey.isEmpty()) {
            slotSourceKeys.remove(slot);
        } else {
            slotSourceKeys.put(slot, sourceKey);
        }
    }

    /** The stored source of a slot when the config has one, otherwise the field's own file. */
    private static String sourceKeyOf(String storedSource, String fieldPath) {
        if (storedSource != null && !storedSource.isEmpty()) return storedSource;
        return canonicalPathOf(fieldPath);
    }

    private String sourceKeyOf(int slot) {
        String sourceKey = slotSourceKeys.get(slot);
        return sourceKey == null ? "" : sourceKey;
    }

    private static String canonicalPathOf(String path) {
        if (path == null || path.isEmpty()) return "";
        try {
            return new File(path).getCanonicalPath();
        } catch (Exception e) {
            return path;
        }
    }

    final int PICK_DRIVE_FILE_MODE = 0;
    final int PICK_OPTICAL_FILE_MODE = 1;
    final int PICK_FLOPPY_FILE_MODE = 2;

    private void builtInFilePicker(int mode) {
        if (!isAdded()) return;

        FilePickerDialog filePickerDialog = new FilePickerDialog();

        int finalMode;
        if (mode == PICK_DRIVE_FILE_MODE) {
            finalMode = FilePickerDialog.FIT_PICK_DISK_FILE_MODE;
        } else if (mode == PICK_OPTICAL_FILE_MODE) {
            finalMode = FilePickerDialog.FIT_PICK_OPTICAL_FILE_MODE;
        } else {
            finalMode = FilePickerDialog.FIT_PICK_FLOPPY_FILE_MODE;
        }

        filePickerDialog.pick(requireActivity(), finalMode, (path -> handleFile(Uri.fromFile(new File(path)))));
    }

    private void load() {
        configs.normalizeStrings();

        if (!configs.itemPath.isEmpty()) {
            setDrive(SELECT_DISK_0_FILE_MODE, (configs.itemPath.contains("/") ? "" : VmFileManager.getPath(vmId)).concat(configs.itemPath), true);
        }

        if (!configs.hd1.isEmpty()) {
            setDrive(SELECT_DISK_1_FILE_MODE, (configs.hd1.contains("/") ? "" : VmFileManager.getPath(vmId)).concat(configs.hd1), true);
        }

        if (MainSettingsManager.getArch(getContext()).equals(MainSettingsManager.ARM64_ARCH)) {
            binding.lnFloppyContainer.setVisibility(View.GONE);
        } else {
            if (!configs.fda.isEmpty()) {
                setDrive(SELECT_FLOPPY_A_FILE_MODE, (configs.fda.contains("/") ? "" : VmFileManager.getPath(vmId)).concat(configs.fda), true);
            }

            if (!configs.fdb.isEmpty()) {
                setDrive(SELECT_FLOPPY_B_FILE_MODE, (configs.fdb.contains("/") ? "" : VmFileManager.getPath(vmId)).concat(configs.fdb), true);
            }
        }

        if (!configs.imgCdrom.isEmpty()) {
            setDrive(SELECT_CDROM_0_FILE_MODE, (configs.imgCdrom.contains("/") ? "" : VmFileManager.getPath(vmId)).concat(configs.imgCdrom), true);
        }

        if (!configs.cdrom1.isEmpty()) {
            setDrive(SELECT_CDROM_1_FILE_MODE, (configs.cdrom1.contains("/") ? "" : VmFileManager.getPath(vmId)).concat(configs.cdrom1), true);
        }

        // A drive that is already configured holds a source too: without this, the same file
        // could be picked into another slot because only the new pick's key was known. A copied
        // drive only carries its copy, so the stored source of the pick is used first.
        rememberSource(SELECT_DISK_0_FILE_MODE, sourceKeyOf(configs.driveSource, textOf(binding.drive)));
        rememberSource(SELECT_DISK_1_FILE_MODE, sourceKeyOf(configs.hd1Source, textOf(binding.tieHd1)));
        rememberSource(SELECT_CDROM_0_FILE_MODE, sourceKeyOf(configs.cdromSource, textOf(binding.cdrom)));
        rememberSource(SELECT_CDROM_1_FILE_MODE, sourceKeyOf(configs.cdrom1Source, textOf(binding.tieCdrom1)));
        rememberSource(SELECT_FLOPPY_A_FILE_MODE, sourceKeyOf(configs.fdaSource, textOf(binding.tieFda)));
        rememberSource(SELECT_FLOPPY_B_FILE_MODE, sourceKeyOf(configs.fdbSource, textOf(binding.tieFdb)));

        binding.svSharedFolder.setChecked(configs.sharedFolder);
    }

    private void save() {
        if (configs == null || binding == null) return;

        configs.normalizeStrings();
        configs.itemPath = textOf(binding.drive);
        configs.hd1 = textOf(binding.tieHd1);

        // Keep the source of each slot with the VM, so a copied drive can still be recognized
        // when this VM is edited later.
        configs.driveSource = sourceKeyOf(SELECT_DISK_0_FILE_MODE);
        configs.hd1Source = sourceKeyOf(SELECT_DISK_1_FILE_MODE);
        configs.cdromSource = sourceKeyOf(SELECT_CDROM_0_FILE_MODE);
        configs.cdrom1Source = sourceKeyOf(SELECT_CDROM_1_FILE_MODE);

        // On ARM64 the floppy section is hidden and never loaded; saving its empty fields
        // would erase a stored floppy configuration.
        if (binding.lnFloppyContainer.getVisibility() == View.VISIBLE) {
            configs.fda = textOf(binding.tieFda);
            configs.fdb = textOf(binding.tieFdb);
            configs.fdaSource = sourceKeyOf(SELECT_FLOPPY_A_FILE_MODE);
            configs.fdbSource = sourceKeyOf(SELECT_FLOPPY_B_FILE_MODE);
        }

        configs.imgCdrom = textOf(binding.cdrom);
        configs.cdrom1 = textOf(binding.tieCdrom1);

        configs.sharedFolder = binding.svSharedFolder.isChecked();
    }

    private void createOpticalDisk(int mode) {
        if (!isAdded()) return;

        PENDING_SELECT_FILE_MODE = mode;

        if (MainSettingsManager.getBuiltInFilePicker(requireActivity())) {
            FilePickerDialog filePickerDialog = new FilePickerDialog();
            filePickerDialog.setDoNotSelectInSystemFolder(true);
            filePickerDialog.pick(requireActivity(), FilePickerDialog.TYPE_FOLDER, (path -> startCreateOpticalDisk(Uri.fromFile(new File(path)))));
        } else {
            try {
                folderPicker.launch(null);
            } catch (Exception e) {
                Log.e(TAG, "createOpticalDisk: ", e);
                IntentUtils.showErrorDialog(requireActivity());
            }
        }
    }

    private void startCreateOpticalDisk(Uri uri) {
        if (uri != null) {
            utils.showProgressDialog(getString(R.string.just_a_moment));

            new Thread(() -> {
                CreatorUtils.FilePathData filePathData = utils.getFilePath(uri);

                if (!isAdded()) return;

                requireActivity().runOnUiThread(() -> {
                    utils.dissmissProgressDialog();
                    utils.makeTempDirectory();

                    if (filePathData.isValid) {
                        String oldPath = PENDING_SELECT_FILE_MODE == SELECT_CDROM_0_FILE_MODE ? Objects.requireNonNull(binding.cdrom.getText()).toString() : Objects.requireNonNull(binding.tieCdrom1.getText()).toString();
                        if (!oldPath.isEmpty()) utils.markDelete(oldPath);

                        String fileTempPath = utils.getTempPath(PENDING_SELECT_FILE_MODE == SELECT_CDROM_0_FILE_MODE ? VmFileManager.OPTICAL_DISC_0 : VmFileManager.OPTICAL_DISC_1);
                        String filePath = PENDING_SELECT_FILE_MODE == SELECT_CDROM_0_FILE_MODE ? VmFileManager.getOpticalDisk0(vmId) : VmFileManager.getOpticalDisk1(vmId);

                        String COMPLETED_MARK = "iso file has been created.";

                        if (!isAdded()) return;

                        Terminal2 terminal2 = new Terminal2(requireActivity());
                        terminal2.setShowProgressDialog(true);
                        terminal2.execute("mkisofs -o \"" + fileTempPath + "\" -r \"" + filePathData.path + "\" && echo \"" + COMPLETED_MARK + "\"", new Terminal2.Terminal2Callback() {
                            @Override
                            public void onRunning(String command, String newLine) {
                                // Nothing to do.
                            }

                            @Override
                            public void onFinished(String command, String log, int status) {
                                if (!isAdded()) return;

                                requireActivity().runOnUiThread(() -> {
                                    if (log.contains(COMPLETED_MARK)) {
                                        setDrive(PENDING_SELECT_FILE_MODE, filePath);
                                    } else {
                                        if (!oldPath.isEmpty()) utils.unMarkDelete(oldPath);
                                        DialogUtils.oopsDialog(requireActivity(), getString(R.string.something_went_wrong) + "\n\n" + log);
                                    }
                                });
                            }

                            @Override
                            public void onError(String command, Exception exception) {
                                if (!isAdded()) return;

                                requireActivity().runOnUiThread(() -> {
                                    if (!oldPath.isEmpty()) utils.unMarkDelete(oldPath);
                                    DialogUtils.oopsDialog(requireActivity(), getString(R.string.something_went_wrong) + "\n\n" + exception.getMessage());
                                    PENDING_SELECT_FILE_MODE = -1;
                                });
                            }
                        });
                    } else {
                        DialogUtils.oopsDialog(requireActivity(), getString(R.string.invalid_file_path_content));
                        PENDING_SELECT_FILE_MODE = -1;
                    }
                });
            }).start();
        } else {
            PENDING_SELECT_FILE_MODE = -1;
        }
    }
}
