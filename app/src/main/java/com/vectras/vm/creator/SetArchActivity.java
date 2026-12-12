package com.vectras.vm.creator;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.DragAndDropPermissions;
import android.view.DragEvent;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.R;
import com.vectras.vm.databinding.ActivitySetArchBinding;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.IntentUtils;
import com.vectras.vm.utils.UIUtils;

import java.io.File;

public class SetArchActivity extends AppCompatActivity implements View.OnClickListener {

    SetArchActivity activity;
    ActivitySetArchBinding binding;

    // Keeps the dropped document readable until this screen hands it over; released in onDestroy.
    private DragAndDropPermissions dragPermissions;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UIUtils.edgeToEdge(this);
        binding = ActivitySetArchBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
//        UIUtils.setOnApplyWindowInsetsListener(findViewById(R.id.main));
        activity = this;
        binding.archi386.setOnClickListener(this);
        binding.archx8664.setOnClickListener(this);
        binding.archarm64.setOnClickListener(this);
        binding.archppc.setOnClickListener(this);
        binding.webBtn.setOnClickListener(this);
        binding.buttongetcm.setVisibility(View.GONE);
        binding.bntimport.setOnClickListener(this);

        setSupportActionBar(binding.toolbar);
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        binding.bntimport.setOnDragListener((v, event) -> {
            Log.i("Drag", "onDrag: " + event.getAction());
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    ClipDescription description = event.getClipDescription();
                    if (description != null && description.getMimeTypeCount() > 0) {
                        Log.d("DRAG", "MIME: " + description.getMimeType(0));
                        return true; // Accept to go to event DragEvent.ACTION_DROP
                    }
                    return false;

                case DragEvent.ACTION_DROP:
                    // Without this the content URI grant ends with the drop and the creator
                    // cannot read the file. It must be requested during the drop itself.
                    if (dragPermissions != null) dragPermissions.release();
                    dragPermissions = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N
                            ? requestDragAndDropPermissions(event) : null;

                    ClipData clipData = event.getClipData();
                    if (clipData != null && clipData.getItemCount() > 0) {
                        Uri uri = clipData.getItemAt(0).getUri();
                        if (uri == null) return true;

                        String filePath = FileUtils.getFilePathFromUri(getApplicationContext(), uri);

                        new Thread (() -> {
                            String finalPath = filePath;
                            if (finalPath == null || finalPath.isEmpty())
                                finalPath = FileUtils.getPath(this, uri);

                            // FileUtils can build a /Download/<name> path for a document that is not
                            // stored there. Only a path that really is a file can be handed over as
                            // the disk; otherwise the content URI is passed so the creator reads the
                            // file the way the picker would.
                            boolean hasUsablePath = finalPath != null && !finalPath.isEmpty()
                                    && new File(finalPath).isFile();
                            String resolvedPath = hasUsablePath ? finalPath : "";
                            String resolvedUri = hasUsablePath ? "" : uri.toString();
                            String resolvedName = hasUsablePath
                                    ? new File(finalPath).getName()
                                    : FileUtils.getFileNameFromUri(this, uri);

                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;

                                if (!resolvedPath.isEmpty() || !resolvedUri.isEmpty()) {
                                    Intent intent = new Intent();
                                    intent.setClass(getApplicationContext(), VMCreatorActivity.class);
                                    intent.putExtra("addromnow", "");
                                    intent.putExtra("romextra", "");
                                    intent.putExtra("romname", "");
                                    intent.putExtra("romicon", "");
                                    intent.putExtra("rompath", resolvedPath);
                                    intent.putExtra("romuri", resolvedUri);
                                    intent.putExtra("romfilename", resolvedName == null || resolvedName.isEmpty()
                                            ? "disk.img" : resolvedName);
                                    if (!resolvedUri.isEmpty()) {
                                        // Hand the read grant to the creator along with the URI,
                                        // otherwise it only has the string and no permission.
                                        intent.setData(Uri.parse(resolvedUri));
                                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                    }
                                    startActivity(intent);
                                    finish();
                                } else {
                                    DialogUtils.oopsDialog(this, getString(R.string.invalid_file_path_content));
                                }
                            });
                        }).start();
                    }
                    return true;
            }
            return true;
        });

    }

    public void onClick(View v) {
        int id = v.getId();
        if (id == R.id.archi386) {
            MainSettingsManager.setArchI386(this);

            startActivity(new Intent(activity, VMCreatorActivity.class));
            finish();
        } else if (id == R.id.archx86_64) {
            MainSettingsManager.setArchX86_64(this);

            startActivity(new Intent(activity, VMCreatorActivity.class));
            finish();
        } else if (id == R.id.archarm64) {
            MainSettingsManager.setArchArm64(this);

            startActivity(new Intent(activity, VMCreatorActivity.class));
            finish();
        } else if (id == R.id.archppc) {
            MainSettingsManager.setArchPpc(this);

            startActivity(new Intent(activity, VMCreatorActivity.class));
            finish();
        } else if (id == R.id.webBtn) {
            IntentUtils.openUrl(this, "https://www.qemu.org/");
        } else if (id == R.id.bntimport) {
            Intent intent = new Intent();
            intent.setClass(getApplicationContext(), VMCreatorActivity.class);
            intent.putExtra("importcvbinow", "");
            startActivity(intent);
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        if (dragPermissions != null) {
            dragPermissions.release();
            dragPermissions = null;
        }
        super.onDestroy();
    }
}
