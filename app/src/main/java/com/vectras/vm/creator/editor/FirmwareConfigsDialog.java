package com.vectras.vm.creator.editor;

import android.content.DialogInterface;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.R;
import com.vectras.vm.creator.utils.EditorUtils;
import com.vectras.vm.creator.utils.VMCreatorSelector;
import com.vectras.vm.databinding.CreatorFirmwareDialogBinding;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.manager.TpmManager;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.UniversalPickerDialog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Objects;

public class FirmwareConfigsDialog extends BottomSheetDialogFragment {
    final String TAG = "FirmwareConfigsDialog";

    private static final int MODE_LEGACY = 0;
    private static final int MODE_UEFI = 1;
    private static final int MODE_CUSTOM = 2;

    String vmId;
    DataMainRoms configs;

    boolean isSave = true;

    public void setConfigs(DataMainRoms configs) {
        this.configs = configs;
        if (configs != null) {
            vmId = configs.vmID;
        }
    }

    CreatorFirmwareDialogBinding binding;

    @NonNull
    @Override
    public BottomSheetDialog onCreateDialog(Bundle savedInstanceState) {
        // This can happen after the app is freed from memory and then reopened.
        if (configs == null) {
            isSave = false;
            if (savedInstanceState == null) DialogUtils.oopsDialog(requireActivity(), getString(R.string.something_went_wrong));
            dismiss();
            return EditorUtils.getDummyDialog(requireActivity());
        }

        binding = CreatorFirmwareDialogBinding.inflate(getLayoutInflater());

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

    FirmwareConfigsDialogCallback callback;

    public void setOnDismiss(FirmwareConfigsDialogCallback callback) {
        this.callback = callback;
    }

    public interface FirmwareConfigsDialogCallback {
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

    private boolean isArm64() {
        return MainSettingsManager.getArch(requireContext()).equals(MainSettingsManager.ARM64_ARCH);
    }

    private boolean isPpc() {
        return MainSettingsManager.getArch(requireContext()).equals(MainSettingsManager.PPC_ARCH);
    }

    private int getFirmwareMode() {
        if (!configs.isUseDefaultBios) return MODE_CUSTOM;
        return configs.isUseUefi ? MODE_UEFI : MODE_LEGACY;
    }

    private void applyFirmwareMode(int mode) {
        switch (mode) {
            case MODE_UEFI -> {
                configs.isUseDefaultBios = true;
                configs.isUseUefi = true;
            }
            case MODE_CUSTOM -> configs.isUseDefaultBios = false;
            default -> {
                configs.isUseDefaultBios = true;
                configs.isUseUefi = false;
            }
        }

        updateFirmwareSubtitle();
    }

    private ArrayList<HashMap<String, Object>> firmwareModes() {
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();

        if (isArm64()) {
            // The ARM virt machine boots from QEMU_EFI, so UEFI is the only built in option.
            UniversalPickerDialog.putToList(list, getString(R.string.firmware_uefi), String.valueOf(MODE_UEFI));
            UniversalPickerDialog.putToList(list, getString(R.string.firmware_custom), String.valueOf(MODE_CUSTOM));
            return list;
        }

        UniversalPickerDialog.putToList(list, getString(R.string.firmware_legacy_bios), String.valueOf(MODE_LEGACY));
        if (!isPpc()) {
            UniversalPickerDialog.putToList(list, getString(R.string.firmware_uefi), String.valueOf(MODE_UEFI));
        }
        UniversalPickerDialog.putToList(list, getString(R.string.firmware_custom), String.valueOf(MODE_CUSTOM));
        return list;
    }

    private int firmwareModePosition() {
        int mode = getFirmwareMode();
        ArrayList<HashMap<String, Object>> list = firmwareModes();
        for (int i = 0; i < list.size(); i++) {
            if (String.valueOf(mode).equals(String.valueOf(list.get(i).get("value")))) return i;
        }
        return 0;
    }

    private void updateFirmwareSubtitle() {
        if (!isAdded()) return;

        int mode = getFirmwareMode();
        String text;
        if (mode == MODE_UEFI) {
            text = getString(R.string.firmware_uefi);
        } else if (mode == MODE_CUSTOM) {
            text = getString(R.string.firmware_custom);
        } else {
            text = getString(R.string.firmware_legacy_bios);
        }

        binding.sbvFirmware.setSubtitle(text);
    }

    private void initialize() {
        if (!isAdded()) return;

        binding.sbvFirmware.setOnClickListener(v -> UniversalPickerDialog.show(
                requireActivity(),
                firmwareModes(),
                firmwareModePosition(),
                (position, name, value) -> applyFirmwareMode(Integer.parseInt(value)),
                getString(R.string.firmware_mode)));

        binding.sbvBootfrom.setOnClickListener(v -> VMCreatorSelector.bootFrom(requireActivity(), configs.bootFrom, ((position, name, value) -> {
            configs.bootFrom = position;
            binding.sbvBootfrom.setSubtitle(name);
        })));

        binding.cbvShowbootmenu.setOnCheckedChangeListener((v, isChecked) -> configs.isShowBootMenu = isChecked);

        binding.cbvUselocaltime.setOnCheckedChangeListener((v, isChecked) -> configs.isUseLocalTime = isChecked);

        boolean tpmAvailable = TpmManager.isAvailable(requireContext());
        binding.cbvTpm.setEnabled(tpmAvailable);
        binding.cbvTpm.setOnCheckedChangeListener((v, isChecked) -> {
            // Never store an option the build cannot honour.
            if (!tpmAvailable) {
                if (isChecked) binding.cbvTpm.setChecked(false);
                return;
            }
            configs.tpm = isChecked;
        });

        binding.tvTpmNote.setText(tpmAvailable
                ? getString(R.string.tpm_available_note)
                : getString(R.string.tpm_unavailable));

        // ARM64 boots from QEMU_EFI, but custom firmware is a valid choice on that machine too.
        // Resetting it here turned a saved custom mode back into UEFI every time the dialog opened.
        if (isArm64() && getFirmwareMode() != MODE_CUSTOM) {
            configs.isUseDefaultBios = true;
            configs.isUseUefi = true;
        }
        if (isPpc()) {
            configs.isUseUefi = false;
        }

        load();
    }

    private void load() {
        if (!isAdded()) return;

        updateFirmwareSubtitle();

        binding.sbvBootfrom.setSubtitle(renderBootFrom(configs.bootFrom));

        binding.cbvShowbootmenu.setChecked(configs.isShowBootMenu);

        binding.cbvUselocaltime.setChecked(configs.isUseLocalTime);

        binding.cbvTpm.setChecked(TpmManager.isAvailable(requireContext()) && configs.tpm);

        if (isArm64() && getFirmwareMode() != MODE_CUSTOM) {
            // Firmware is fixed for the ARM machine; the picker only offers UEFI and custom args.
            binding.sbvFirmware.setSubtitle(getString(R.string.firmware_uefi));
        }
    }

    private String renderBootFrom(int position) {
        try {
            return Objects.requireNonNull(VMCreatorSelector.getBootFrom(requireActivity(), position).get("name")).toString();
        } catch (Exception e) {
            return getString(R.string.defaulttext);
        }
    }

    private void save() {
        // onDismiss and onPause can run after the fragment let go of its activity; requireContext()
        // throws IllegalStateException then, and the binding is already gone as well.
        if (!isAdded() || binding == null) return;

        configs.isShowBootMenu = binding.cbvShowbootmenu.isChecked();

        if (TpmManager.isAvailable(requireContext())) {
            configs.tpm = binding.cbvTpm.isChecked();
        } else {
            configs.tpm = false;
        }

        configs.isUseLocalTime = binding.cbvUselocaltime.isChecked();

        // isUseUefi / isUseDefaultBios are written when the firmware picker changes, because they
        // are a single choice (three states) rather than two independent switches.
    }
}
