package com.vectras.vm;

import android.Manifest;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.util.Log;
import android.widget.Button;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import java.io.File;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.Objects;

import com.vectras.vm.creator.VMCreatorActivity;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.UIUtils;
import com.vectras.vm.utils.PermissionUtils;

public class RomReceiverActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (PermissionUtils.storagepermission(this, false)) {
            UIUtils.edgeToEdge(this);
            setContentView(R.layout.activity_cqcm);
            UIUtils.setOnApplyWindowInsetsListener(findViewById(R.id.main));
            Button buttonallow;
            buttonallow = findViewById(R.id.buttonallow);
            buttonallow.setOnClickListener(v -> {
                if (shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                    Toast.makeText(getApplicationContext(), getResources().getString(R.string.find_and_allow_access_to_storage_in_settings), Toast.LENGTH_LONG).show();
                } else {
                    ActivityCompat.requestPermissions(RomReceiverActivity.this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1000);
                }
            });
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (PermissionUtils.storagepermission(this, false)) {
            String filesDir = getFilesDir().getAbsolutePath();
            if ((new File(filesDir, "/distro/usr/local/bin/qemu-system-x86_64").exists()) || (new File(filesDir, "/distro/usr/bin/qemu-system-x86_64").exists())) {
                Intent intent = getIntent();
                String action = intent.getAction();
                Uri uri = intent.getData();

                if (Intent.ACTION_VIEW.equals(action) && uri != null) {
                    if (!isCvbiFile(uri)) {
                        Toast.makeText(RomReceiverActivity.this, getResources().getString(R.string.format_not_supported_please_select_file_with_format_cvbi), Toast.LENGTH_LONG).show();
                    } else {
                        startCreator(uri);
                    }
                } else if (Intent.ACTION_SEND.equals(action)) {
                    uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                    if (uri != null) {
                        if (!isCvbiFile(uri)) {
                            Toast.makeText(RomReceiverActivity.this, getResources().getString(R.string.format_not_supported_please_select_file_with_format_cvbi), Toast.LENGTH_LONG).show();
                        } else {
                            startCreator(uri);
                        }
                    }
                }
            } else {
                Toast.makeText(RomReceiverActivity.this, getResources().getString(R.string.you_need_to_complete_vectras_vm_setup_before_importing_this_file), Toast.LENGTH_LONG).show();
                startActivity(new Intent(this, SplashActivity.class));
            }
            finish();
        }
    }
    /**
     * A shared document is named by the provider, not by its URI path: a content uri for
     * "My VM.cvbi" has a path such as /document/1234, so the display name decides the format.
     */
    private boolean isCvbiFile(Uri uri) {
        String name = FileUtils.getFileNameFromUri(this, uri);
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) name = uri.getPath();
        return name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith(".cvbi");
    }

    private void startCreator(Uri uri) {
        String filePath = getFilePath(uri);
        // Only a path that really is a readable file can be imported from the disk; otherwise the
        // content uri is handed over so the creator reads the document itself.
        boolean hasUsablePath = filePath != null && !filePath.isEmpty() && new File(filePath).isFile();

        Intent _intent = new Intent();
        _intent.setClass(this, VMCreatorActivity.class);
        _intent.putExtra("addromnow", "");
        _intent.putExtra("romextra", "");
        _intent.putExtra("romname", "");
        _intent.putExtra("romicon", "");
        _intent.putExtra("romfilename", ".cvbi");
        _intent.putExtra("rompath", hasUsablePath ? filePath : "");
        _intent.putExtra("romuri", uri.toString());
        // The creator reads the document after this activity is gone, so the read grant has to
        // travel with the URI: with only the string extra it had no permission at all for a
        // provider that hands out a temporary grant (the same hand-over the drop flow uses).
        _intent.setData(uri);
        _intent.setClipData(ClipData.newRawUri("", uri));
        _intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(_intent);
        Log.i("ReceiveRomFileActivity", uri + " (path=" + _intent.getStringExtra("rompath") + ")");
    }

    private String getFilePath(Uri _uri) {
        String result = "";
        if (_uri.toString().contains("/file%253A%252F%252F%252F")) {
            //Decrypt 2 times by FileProvider
            try {
                String decoded1 = URLDecoder.decode(_uri.getPath(), "UTF-8");
                String decoded2 = URLDecoder.decode(decoded1, "UTF-8");
                //No need to check and works perfectly with return decoded2.replace("file://", "");
                if (decoded2.startsWith("/file://")) {
                    result = decoded2.replace("/file://", "");
                } else {
                    result = decoded2.replace("file://", "");
                }
            } catch (UnsupportedEncodingException _e) {
                _e.printStackTrace();
            }
        } else {
            result = _uri.getPath();
        }

        // An opaque uri has no path; the old assert did nothing at runtime and the next line threw
        // a NullPointerException.
        if (result == null) return "";

        if (result.startsWith("/external_files")) {
            result = result.replace("/external_files", Environment.getExternalStorageDirectory().getAbsolutePath());
        }

        return result;
    }
}
