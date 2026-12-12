package com.vectras.vm.Fragment;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.vectras.vm.AppConfig;
import com.vectras.vm.R;
import com.vectras.vm.manager.SnapshotManager;
import com.vectras.vm.manager.VmFileManager;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.ProgressDialog;
import com.vectras.vterm.Terminal2;

import java.io.File;
import java.util.Objects;

public class CreateImageDialogFragment extends DialogFragment {

    public boolean customRom = false;

    public String folder = AppConfig.maindirpath;
    public String filename = "disk";
    public TextInputEditText drive;
    public TextInputLayout driveLayout;
    public boolean isMarkPendingAdd;

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        return inflater.inflate(R.layout.create_vhd, container, false);
    }

    // If you want to style the dialog to have no title or to adjust the width, etc., override onCreateDialog.
    @SuppressLint("SetTextI18n")
    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        AlertDialog.Builder builder = new AlertDialog.Builder(requireActivity(), R.style.MainDialogTheme);

        View view = requireActivity().getLayoutInflater().inflate(R.layout.create_vhd, null);

        TextInputEditText imageSize = view.findViewById(R.id.size);

        TextInputEditText imageName = view.findViewById(R.id.name);

        if (customRom)
            imageName.setText(filename);

        TextView createPath = view.findViewById(R.id.createPath);

        createPath.setText(requireContext().getString(R.string.it_will_be_created_in) + ": " + folder);

        if (customRom)
            createPath.append(filename + ".qcow2");

        Button createQcow2Btn = view.findViewById(R.id.createQcow2Btn);

        TextWatcher afterTextChangedListener = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // ignore
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                createQcow2Btn.setEnabled(isFilled(imageName) && isFilled(imageSize));
                createPath.setText(requireContext().getString(R.string.it_will_be_created_in) + ": " + folder + Objects.requireNonNull(imageName.getText()) + ".qcow2");
            }

            @Override
            public void afterTextChanged(Editable s) {
                createQcow2Btn.setEnabled(isFilled(imageName) && isFilled(imageSize));
            }
        };
        imageName.addTextChangedListener(afterTextChangedListener);
        imageSize.addTextChangedListener(afterTextChangedListener);

        createQcow2Btn.setOnClickListener(v -> {
            String imageNameText = Objects.requireNonNull(imageName.getText()).toString().trim();
            String imageSizeText = Objects.requireNonNull(imageSize.getText()).toString().trim();

            // A name or a size that qemu-img cannot use used to fail with a raw shell error.
            if (!isValidImageName(imageNameText) || !isValidImageSize(imageSizeText)) {
                DialogUtils.oopsDialog(requireActivity(), getString(R.string.something_went_wrong));
                return;
            }

            File vDir = new File(folder);
            if (!vDir.exists() && !vDir.mkdirs()) {
                DialogUtils.oopsDialog(requireActivity(), getString(R.string.unable_to_create_the_directory_to_create_the_vm));
                return;
            }

            // The fragment can be detached by the time the background work ends; keep a context
            // that outlives the view instead of calling requireContext() off the main thread.
            android.content.Context appContext = requireContext().getApplicationContext();
            String imagePath = new File(vDir, imageNameText + ".qcow2").getAbsolutePath();

            ProgressDialog progressDialog = new ProgressDialog(requireActivity());
            progressDialog.setText(getString(R.string.just_a_sec));
            progressDialog.show();

            new Thread(() -> {
                String result = new Terminal2(appContext).executeOnThisThread(
                        "qemu-img create -f qcow2 " + shellQuote(imagePath) + " " + imageSizeText + "G");
                result = result == null ? "" : result.trim();

                // qemu-img reports a failure such as "Is a directory" without the word "error", and
                // an existing path can be a directory, so the created file itself is verified: it
                // has to be a regular file whose header is the qcow2 magic.
                boolean isCreated = FileUtils.isFileExists(imagePath)
                        && new File(imagePath).isFile()
                        && SnapshotManager.isQcow2(imagePath)
                        && !result.toLowerCase().contains("error");

                if (isCreated && isMarkPendingAdd) VmFileManager.markPendingAdd(imagePath);

                String finalResult = result;
                // The dialog belongs to the main thread, and it has to be closed even when the screen
                // went away while qemu-img was running.
                new Handler(Looper.getMainLooper()).post(() -> {
                    progressDialog.dismiss();

                    if (!isAdded() || getActivity() == null) return;

                    if (isCreated) {
                        if (customRom) {
                            if (drive != null)
                                drive.setText(imagePath);

                            if (driveLayout != null)
                                driveLayout.setEndIconDrawable(R.drawable.more_vert_24px);
                        }

                        dismiss();
                    } else {
                        DialogUtils.oopsDialog(requireActivity(), getString(R.string.something_went_wrong) + "\n\n" + finalResult);
                    }
                });
            }).start();
        });

        builder.setView(view);
        return builder.create();
    }

    private boolean isFilled(TextInputEditText TXT) {
        return !Objects.requireNonNull(TXT.getText()).toString().trim().isEmpty();
    }

    /** Quotes a path for the shell line, so a quote or space in it cannot break the command. */
    private String shellQuote(String value) {
        return "'" + (value == null ? "" : value.replace("'", "'\\''")) + "'";
    }

    /** A disk name ends up inside a shell command and a file path, so keep it simple. */
    private boolean isValidImageName(String name) {
        return !name.isEmpty() && !name.contains("/") && !name.contains("\\") && !name.contains("..");
    }

    /** Size in GB, digits only. The upper bound avoids a size that no device can hold. */
    private boolean isValidImageSize(String size) {
        if (size.isEmpty() || size.length() > 4) return false;

        for (int i = 0; i < size.length(); i++) {
            if (!Character.isDigit(size.charAt(i))) return false;
        }

        try {
            int value = Integer.parseInt(size);
            return value >= 1 && value <= 2048;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
