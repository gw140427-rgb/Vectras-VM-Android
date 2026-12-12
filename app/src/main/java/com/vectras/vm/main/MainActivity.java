package com.vectras.vm.main;

import static android.content.Intent.ACTION_VIEW;
import static com.vectras.vm.VectrasApp.getApp;

import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.view.GravityCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.anbui.elephant.retrofit2utils.Retrofit2Utils;
import com.anbui.elephant.vm.VmEditor;
import com.google.android.material.behavior.HideViewOnScrollBehavior;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.termux.app.TermuxActivity;
import com.vectras.qemu.Config;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.AboutActivity;
import com.vectras.vm.AppConfig;
import com.vectras.vm.creator.VMCreatorActivity;
import com.vectras.vm.creator.SetArchActivity;
import com.vectras.vm.file.FilePickerDialog;
import com.vectras.vm.settings.Minitools;
import com.vectras.vm.R;
import com.vectras.vm.WebViewActivity;
import com.vectras.vm.databinding.ActivityMainBinding;
import com.vectras.vm.databinding.ActivityMainContentBinding;
import com.vectras.vm.databinding.UpdateBottomDialogLayoutBinding;
import com.vectras.vm.databinding.BottomsheetdialogLoggerBinding;
import com.vectras.vm.VMManager;
import com.vectras.vm.adapter.LogsAdapter;
import com.vectras.vm.main.core.CallbackInterface;
import com.vectras.vm.main.core.DisplaySystem;
import com.vectras.vm.main.core.PendingCommand;
import com.vectras.vm.manager.AutoStartManager;
import com.vectras.vm.main.monitor.SystemMonitorFragment;
import com.vectras.vm.main.vms.VmsFragment;
import com.vectras.vm.logger.VectrasStatus;
import com.vectras.vm.settings.Settings2Activity;
import com.vectras.vm.settings.UpdaterActivity;
import com.vectras.vm.utils.DialogUtils;
import com.vectras.vm.utils.FileUtils;
import com.vectras.vm.utils.IntentUtils;
import com.vectras.vm.utils.LibraryChecker;
import com.vectras.vm.utils.NotificationUtils;
import com.vectras.vm.utils.PackageUtils;
import com.vectras.vm.utils.UIUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends AppCompatActivity {
    private final String TAG = "HomeActivity";
    private static final String TAG_VMS_FRAGMENT = "vms_fragment";
    private static final String TAG_MONITOR_FRAGMENT = "monitor_fragment";
    private int currentBottomBarSelectedItemId = 0;
    public static boolean isActivate = false;
    public static boolean isNeedRecreate = false;
    public static boolean isOpenHome = false;
    ActivityMainBinding binding;
    ActivityMainContentBinding bindingContent;
    private VmsFragment vmsFragment() {
        VmsFragment fragment = (VmsFragment) getSupportFragmentManager()
                .findFragmentByTag(TAG_VMS_FRAGMENT);
        if (fragment == null) fragment = new VmsFragment();
        return fragment;
    }
    private Fragment currentFragment;
    private boolean isInVmsFragment = true;

    public static CallbackInterface.HomeCallToVmsListener homeCallToVmsListener;

    public static void refeshVMListNow() {
        // Called from background work (VM created, deleted, stopped); the home screen may never
        // have been opened, so the listener can still be null.
        if (homeCallToVmsListener != null) homeCallToVmsListener.refeshVMList();
    }

    Handler handlerUpdateLog = new Handler(Looper.getMainLooper());
    Runnable updateLogTask = () -> {

    };

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);

        EdgeToEdge.enable(this);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        bindingContent = binding.maincontent;
        setContentView(binding.getRoot());
        isActivate = true;

        UIUtils.setOnApplyWindowInsetsListenerHorizontal(bindingContent.main);
        UIUtils.setOnApplyWindowInsetsListenerBottomOnly(bindingContent.containerView);
        UIUtils.setOnApplyWindowInsetsListenerNavigationView(binding.navView);

        initialize(bundle);
    }

    private void initialize(Bundle savedInstanceState) {
        //Any view
        getWindow().setNavigationBarColor(MaterialColors.getColor(binding.drawerLayout, com.google.android.material.R.attr.colorSurfaceContainer));

        bindingContent.efabCreate.setOnClickListener(view -> startActivity(new Intent(this, SetArchActivity.class)));

        setSupportActionBar(bindingContent.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayShowTitleEnabled(true);
            getSupportActionBar().setTitle(R.string.app_name);
        }

        ActionBarDrawerToggle toggle = new ActionBarDrawerToggle(this, binding.drawerLayout, bindingContent.toolbar,
                R.string.navigation_drawer_open, R.string.navigation_drawer_close);
        binding.drawerLayout.addDrawerListener(toggle);
        toggle.syncState();

        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(bindingContent.containerView.getId(),
                            new VmsFragment(), TAG_VMS_FRAGMENT)
                    .commit();
        }

        bindingContent.bottomNavigation.setOnItemSelectedListener(item -> {
            FragmentManager fragmentManager = getSupportFragmentManager();
            FragmentTransaction fragmentTransaction = fragmentManager.beginTransaction();
            VmsFragment vms = vmsFragment();
            String selectedTag;

            int id = item.getItemId();

            if (id == currentBottomBarSelectedItemId) {
                return true;
            }

            if (id == R.id.item_home) {
                if (!vms.isAdded()) {
                    fragmentTransaction.add(bindingContent.containerView.getId(), vms, TAG_VMS_FRAGMENT);
                }

                fragmentTransaction.show(vms);
                if (!isInVmsFragment && currentFragment != null) {
                    fragmentTransaction.remove(currentFragment);
                }

                bindingContent.efabCreate.setVisibility(View.VISIBLE);
            } else {
                fragmentTransaction.hide(vms);
                Fragment selectedFragment;

                if (id == R.id.item_monitor) {
                    selectedFragment = new SystemMonitorFragment();
                    selectedTag = TAG_MONITOR_FRAGMENT;
                    bindingContent.efabCreate.setVisibility(View.GONE);
                } else {
                    selectedFragment = new VmsFragment();
                    selectedTag = TAG_VMS_FRAGMENT;
                    bindingContent.efabCreate.setVisibility(View.VISIBLE);
                }

                if (!isInVmsFragment && currentFragment != null) fragmentTransaction.remove(currentFragment);
                fragmentTransaction.add(bindingContent.containerView.getId(), selectedFragment, selectedTag);

                currentFragment = selectedFragment;
            }

            if (!fragmentManager.isStateSaved()) {
                fragmentTransaction.commit();
            }

            isInVmsFragment = id == R.id.item_home;
            currentBottomBarSelectedItemId = id;
            return true;
        });

        currentBottomBarSelectedItemId = bindingContent.bottomNavigation.getSelectedItemId();

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.drawerLayout.closeDrawer(GravityCompat.START);
                } else if (bindingContent.bottomNavigation.getSelectedItemId() != R.id.item_home) {
                    bindingContent.bottomNavigation.setSelectedItemId(R.id.item_home);
                    showBottomBarAndFab();
                } else if (bindingContent.efabCreate.getTranslationX() != 0f) {
                    showBottomBarAndFab();
                } else if (MainSettingsManager.getQuickStart(MainActivity.this)) {
                    try {
                        Intent intent = new Intent(Intent.ACTION_MAIN);
                        intent.addCategory(Intent.CATEGORY_HOME);
                        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(intent);
                    } catch (Exception e) {
                        finish();
                    }
                } else {
                    finish();
                }
            }
        });

        new LibraryChecker(this).
        checkMissingLibraries(this);

        setupDrawer();
        NotificationUtils.clearAll(this);

        if (MainSettingsManager.getPromptUpdateVersion(this))
            updateApp();

        NotificationUtils.requestPermission(this);
    }

    @Override
    protected void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);

        if (savedInstanceState != null) {
            restoreCurrentFragment();
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (homeCallToVmsListener != null) homeCallToVmsListener.configurationChanged(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
    }

    @Override
    public void onDestroy() {
        isActivate = false;
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.home_toolbar_menu, menu);
        return true;

    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {

        // Menu items
        int id = item.getItemId();
        if (id == R.id.shutdown) {
            VMManager.requestKillAllQemuProcess(this, null);
        } else if (id == R.id.importrom) {
            Intent intent = new Intent();
            intent.setClass(getApplicationContext(), VMCreatorActivity.class);
            intent.putExtra("importcvbinow", "");
            startActivity(intent);
        } else if (id == R.id.backtothedisplay) {
            DisplaySystem.launch(this);
        }

        return super.onOptionsItemSelected(item);
    }

    public void onResume() {
        super.onResume();
        Log.d(TAG, "onResume");

        if (isNeedRecreate) {
            isNeedRecreate = false;
            recreate();
            return;
        }

        Config.ui = MainSettingsManager.getVmUi(this);
        // The saved value is a VNC display number (port = 5900 + display), and the settings
        // screen can store an out-of-range one, so validate it before QEMU sees it. Fall back
        // to display 1, the same default MainSettingsManager returns when nothing is saved.
        String vncDisplay = MainSettingsManager.getVncExternalDisplay(this);
        try {
            int displayNumber = Integer.parseInt(vncDisplay == null ? "" : vncDisplay.trim());
            if (displayNumber < 0 || displayNumber > 65535 - 5900) {
                throw new NumberFormatException("VNC display out of range: " + displayNumber);
            }
            Config.defaultVNCPort = displayNumber;
        } catch (NumberFormatException e) {
            Config.defaultVNCPort = 1;
            Log.e(TAG, "onResume: invalid VNC display number, using the default.", e);
        }
        Config.forceRefeshVNCDisplay = MainSettingsManager.getForceRefeshVNCDisplay(this);

        if (!MainSettingsManager.getVncExternal(this))
            NotificationUtils.clearAll(this);
        Config.ui = MainSettingsManager.getVmUi(this);

        DisplaySystem.reLaunchVNC(this);
        PendingCommand.runNow(this);

        if (
                PendingCommand.vmId != null &&
                        PendingCommand.vmConfig != null &&
                        PendingCommand.paramsNotebookConfig != null
        ) {
            if (VmEditor.handle()) {
                Toast.makeText(this, getString(PendingCommand.forceCreate ? R.string.vm_has_been_created : R.string.vm_has_been_edited), Toast.LENGTH_LONG).show();
            } else {
                DialogUtils.oopsDialog(this, getString(PendingCommand.forceCreate ?  R.string.an_error_occurred_and_vm_was_not_created : R.string.an_error_occurred_and_vm_was_not_modified));
            }

            PendingCommand.vmId = null;
            PendingCommand.vmConfig = null;
            PendingCommand.paramsNotebookConfig = null;
        }

        if (isOpenHome) {
            isOpenHome = false;
            bindingContent.bottomNavigation.setSelectedItemId(R.id.item_home);
            showBottomBarAndFab();
        }

        new Handler(Looper.getMainLooper()).post(() -> DisplaySystem.startTermuxX11(this));

        // Boots the VM the user marked as the automatic one. The manager guarantees a single
        // attempt per process, so a resume after a VM screen does not start it again.
        AutoStartManager.maybeAutoStart(this);
    }

    private void restoreCurrentFragment() {
        FragmentManager fm = getSupportFragmentManager();

        currentBottomBarSelectedItemId = bindingContent.bottomNavigation.getSelectedItemId();

        if (currentBottomBarSelectedItemId == R.id.item_monitor) {
            currentFragment = fm.findFragmentByTag(TAG_MONITOR_FRAGMENT);
        } else if (currentBottomBarSelectedItemId == R.id.item_home) {
            currentFragment = fm.findFragmentByTag(TAG_VMS_FRAGMENT);
        }

        if (currentBottomBarSelectedItemId != R.id.item_home) isInVmsFragment = false;
    }

    private void setupDrawer() {
        //Setting Navigation View Item Selected Listener to handle the item click of the navigation menu
        // This method will trigger on item Click of navigation menu
        binding.navView.setNavigationItemSelectedListener(menuItem -> {
            //Closing drawer on item click
            binding.drawerLayout.closeDrawers();

            //Check to see which item was being clicked and perform appropriate action
            int id = menuItem.getItemId();
            if (id == R.id.navigation_item_info) {
                startActivity(new Intent(this, AboutActivity.class));
            }
            if (id == R.id.navigation_item_help) {
                IntentUtils.openUrl(this, AppConfig.vectrasHelp, true);
            } else if (id == R.id.navigation_item_desktop) {
                DisplaySystem.launch(this);
            } else if (id == R.id.navigation_item_terminal) {
                startActivity(new Intent(this, TermuxActivity.class));
            } else if (id == R.id.navigation_item_view_logs) {
                showLogsDialog();
            } else if (id == R.id.navigation_item_settings) {
                startActivity(new Intent(this, Settings2Activity.class));
            } else if (id == R.id.navigation_data_explorer) {
//                startActivity(new Intent(this, DataExplorerActivity.class));
                if (MainSettingsManager.getBuiltInFilePicker(this)) {
                    FilePickerDialog filePickerDialog = new FilePickerDialog();
                    filePickerDialog.setHomeName(getString(R.string.app_name));
                    filePickerDialog.setLockHome(true);
                    filePickerDialog.browse(this, AppConfig.maindirpath);
                } else {
                    FileUtils.openFolder(this, AppConfig.maindirpath);
                }
            } else if (id == R.id.mini_tools) {
                Intent intent = new Intent();
                intent.setClass(this, Minitools.class);
                startActivity(intent);
            } else if (id == R.id.navigation_qemu_doc) {
                Intent intent = new Intent();
                if (FileUtils.isFileExists(getFilesDir().getPath() + "/distro/usr/local/share/doc/qemu/index.html")) {
                    intent.putExtra("url", "file://" + getFilesDir().getPath() + "/distro/usr/local/share/doc/qemu/index.html");
                    intent.setClass(this, WebViewActivity.class);
                } else {
                    intent.setAction(ACTION_VIEW);
                    intent.setData(Uri.parse("https://www.qemu.org/docs/master/"));
                }
                startActivity(intent);
            }

            return false;
        });
    }

    private void showBottomBarAndFab() {
        bindingContent.bottomNavigation.post(() -> {
            CoordinatorLayout.LayoutParams lp =
                    (CoordinatorLayout.LayoutParams) bindingContent.bottomNavigation.getLayoutParams();

            HideViewOnScrollBehavior<BottomNavigationView> behavior = (HideViewOnScrollBehavior<BottomNavigationView>) lp.getBehavior();

            if (behavior != null) {
                behavior.slideIn(bindingContent.bottomNavigation);
            }
        });

        bindingContent.efabCreate.post(() -> {
            CoordinatorLayout.LayoutParams lpfab =
                    (CoordinatorLayout.LayoutParams) bindingContent.efabCreate.getLayoutParams();

            HideViewOnScrollBehavior<ExtendedFloatingActionButton> behaviorfab = (HideViewOnScrollBehavior<ExtendedFloatingActionButton>) lpfab.getBehavior();

            if (behaviorfab != null) {
                behaviorfab.slideIn(bindingContent.efabCreate);
            }
        });
    }

    private void updateApp() {
        // A blank updateJson means the update channel is disabled/blocked (the upstream feed
        // must not offer its APK to NeoVM), so skip the check instead of requesting a bad URL.
        if (AppConfig.updateJson == null || AppConfig.updateJson.trim().isEmpty()) {
            Log.d(TAG, "updateApp: update channel disabled, skipping update check.");
            return;
        }

        int versionCode = PackageUtils.getThisVersionCode(getApplicationContext());
//        String versionName = PackageUtils.getThisVersionName(getApplicationContext());

        Retrofit2Utils.get(AppConfig.updateJson, ((isSuccess, body, status, error) -> {
            if (isSuccess) {
                if (!body.isEmpty()) {
                    try {
                        final JSONObject obj = new JSONObject(body);
                        String versionNameonUpdate;
                        int versionCodeonUpdate;
//                        String message;
//                        String size;

                        if (MainSettingsManager.getcheckforupdatesfromthebetachannel(MainActivity.this)) {
                            versionNameonUpdate = obj.getString("versionNameBeta");
                            versionCodeonUpdate = obj.getInt("versionCodeBeta");
//                            message = obj.getString("MessageBeta");
//                            size = obj.getString("sizeBeta");
                        } else {
                            versionNameonUpdate = obj.getString("versionName");
                            versionCodeonUpdate = obj.getInt("versionCode");
//                            message = obj.getString("Message");
//                            size = obj.getString("size");
                        }

                        if ((versionCode < versionCodeonUpdate &&
                                !MainSettingsManager.getSkipVersion(MainActivity.this).equals(versionNameonUpdate))) {

                            BottomSheetDialog bottomSheetDialog = new BottomSheetDialog(MainActivity.this);
                            UpdateBottomDialogLayoutBinding updateBottomDialogLayoutBinding = UpdateBottomDialogLayoutBinding.inflate(getLayoutInflater());
                            bottomSheetDialog.setContentView(updateBottomDialogLayoutBinding.getRoot());

//                            TextView tvContent = v.findViewById(R.id.tv_content);

//                            tvContent.setMovementMethod(LinkMovementMethod.getInstance());
//                            tvContent.setText(Html.fromHtml(message + "<br><br>Update size:<br>" + size));

                            updateBottomDialogLayoutBinding.bnSkip.setOnClickListener(view -> {
                                MainSettingsManager.setSkipVersion(MainActivity.this, versionNameonUpdate);
                                bottomSheetDialog.dismiss();
                            });

                            updateBottomDialogLayoutBinding.bnLater.setOnClickListener(view -> bottomSheetDialog.dismiss());

                            updateBottomDialogLayoutBinding.bnUpdate.setOnClickListener(view -> {
                                startActivity(new Intent(MainActivity.this, UpdaterActivity.class));
                                bottomSheetDialog.dismiss();
                            });

                            bottomSheetDialog.show();
                        }
                    } catch (JSONException e) {
                        Log.e(TAG, "updateApp: ", e);
                    }
                }
            }
        }));
    }

    private void showLogsDialog() {
        BottomSheetDialog bottomSheetDialog = new BottomSheetDialog(this);
        BottomsheetdialogLoggerBinding bottomsheetdialogLoggerBinding = BottomsheetdialogLoggerBinding.inflate(getLayoutInflater());
        bottomSheetDialog.setContentView(bottomsheetdialogLoggerBinding.getRoot());
        bottomSheetDialog.show();

        LinearLayoutManager layoutManager = new LinearLayoutManager(getApp());
        LogsAdapter mLogAdapter = new LogsAdapter(layoutManager, getApp(), false);
        bottomsheetdialogLoggerBinding.recyclerLog.setAdapter(mLogAdapter);
        bottomsheetdialogLoggerBinding.recyclerLog.setLayoutManager(layoutManager);
        mLogAdapter.scrollToLastPosition();

        AtomicBoolean isStop = new AtomicBoolean(false);

        try {
            Process process = Runtime.getRuntime().exec("logcat -e");
            BufferedReader bufferedReader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()));
            Process process2 = Runtime.getRuntime().exec("logcat -w");
            BufferedReader bufferedReader2 = new BufferedReader(
                    new InputStreamReader(process2.getInputStream()));


            updateLogTask = new Runnable() {
                @Override
                public void run() {
                    if (isStop.get()) return;

                    try {
                        if (bufferedReader.readLine() != null || bufferedReader2.readLine() != null) {
                            String logLine = bufferedReader.readLine();
                            String logLine2 = bufferedReader2.readLine();
                            VectrasStatus.logError("<font color='red'>[E] " + logLine + "</font>");
                            VectrasStatus.logError("<font color='#FFC107'>[W] " + logLine2 + "</font>");
                        }
                    } catch (IOException e) {
                        Log.e(TAG, "Log: ", e);
                    }
                    handlerUpdateLog.postDelayed(this, 1000);
                }
            };

            handlerUpdateLog.post(updateLogTask);
        } catch (IOException e) {
            Log.e(TAG, "Log: ", e);
        }

        bottomSheetDialog.setOnDismissListener(menuItem1 -> {
            isStop.set(true);
            handlerUpdateLog.removeCallbacks(updateLogTask);
        });
    }
}
