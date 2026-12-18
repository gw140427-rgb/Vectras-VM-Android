package com.vectras.vm.creator.configs;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.R;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.utils.CpuHelper;
import com.vectras.vm.utils.DeviceUtils;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * One tap OS presets for the VM creator. Each preset only fills the fields the creator already
 * understands, so the result is a normal VM the user can still edit field by field.
 */
public class VmPresets {

    public static final String LIGHT_CLI = "light_cli";
    public static final String DESKTOP_LINUX = "desktop_linux";
    public static final String WINDOWS_ARM64 = "windows_arm64";
    public static final String WINDOWS_X86 = "windows_x86";
    public static final String RECOMMENDED = "recommended";

    public static class Preset {
        public final String id;
        public final String arch;
        public final String cpuName;
        public final int cores;
        public final int memory;
        public final String machineValue;
        public final String graphicValue;
        public final String networkValue;
        public final String soundValue;
        public final boolean uefi;
        public final boolean bootMenu;
        public final boolean ssh;

        Preset(String id, String arch, String cpuName, int cores, int memory, String machineValue,
               String graphicValue, String networkValue, String soundValue, boolean uefi,
               boolean bootMenu, boolean ssh) {
            this.id = id;
            this.arch = arch;
            this.cpuName = cpuName;
            this.cores = cores;
            this.memory = memory;
            this.machineValue = machineValue;
            this.graphicValue = graphicValue;
            this.networkValue = networkValue;
            this.soundValue = soundValue;
            this.uefi = uefi;
            this.bootMenu = bootMenu;
            this.ssh = ssh;
        }
    }

    @NonNull
    public static ArrayList<HashMap<String, Object>> list(@NonNull Context context) {
        ArrayList<HashMap<String, Object>> list = new ArrayList<>();
        add(list, LIGHT_CLI, context.getString(R.string.preset_light_cli));
        add(list, DESKTOP_LINUX, context.getString(R.string.preset_desktop_linux));
        add(list, WINDOWS_ARM64, context.getString(R.string.preset_windows_arm64));
        add(list, WINDOWS_X86, context.getString(R.string.preset_windows_x86));
        add(list, RECOMMENDED, context.getString(R.string.preset_recommended));
        return list;
    }

    @NonNull
    public static String getName(@NonNull Context context, @Nullable String id) {
        if (id == null) return "";
        return switch (id) {
            case LIGHT_CLI -> context.getString(R.string.preset_light_cli);
            case DESKTOP_LINUX -> context.getString(R.string.preset_desktop_linux);
            case WINDOWS_ARM64 -> context.getString(R.string.preset_windows_arm64);
            case WINDOWS_X86 -> context.getString(R.string.preset_windows_x86);
            case RECOMMENDED -> context.getString(R.string.preset_recommended);
            default -> "";
        };
    }

    private static void add(ArrayList<HashMap<String, Object>> list, String id, String name) {
        HashMap<String, Object> item = new HashMap<>();
        item.put("name", name);
        item.put("value", id);
        list.add(item);
    }

    /**
     * Fills the configuration. Unknown ids leave the configuration untouched.
     */
    public static boolean apply(@NonNull Context context, @NonNull DataMainRoms config, @Nullable String id) {
        if (id == null) return false;

        switch (id) {
            case LIGHT_CLI, DESKTOP_LINUX, WINDOWS_ARM64, WINDOWS_X86, RECOMMENDED -> {
                // Known preset, applied below.
            }
            default -> {
                return false;
            }
        }

        config.normalizeStrings();
        // Start from common values so switching presets cannot leave the previous
        // preset's tpm/nvirt/mouse/ssh behind. RECOMMENDED intentionally preserves
        // the user's other choices, so it is exempt.
        if (!RECOMMENDED.equals(id)) resetCommonFields(config);

        int deviceCores = Math.max(1, new CpuHelper().getCpuCores());
        int deviceMemory = Math.max(512, getDeviceMemoryMb(context));

        switch (id) {
            case LIGHT_CLI -> {
                config.itemArch = MainSettingsManager.ARM64_ARCH;
                config.cpu = findCpuPosition(context, config.itemArch, "max");
                config.cores = positionOfCore(context, config.itemArch, Math.min(2, deviceCores));
                config.memory = Math.min(1024, recommendMemory(deviceMemory));
                config.machine = findPosition(context, ListManager.machines(context, config.itemArch), "virt");
                config.graphicCard = findPosition(context, ListManager.graphicCards(context), ListManager.NONE_VALUE);
                config.networkCard = findPosition(context, ListManager.networkCards(context), "virtio-net-pci");
                config.soundCard = 0;
                config.isUseDefaultBios = true;
                config.isUseUefi = true;
                config.isShowBootMenu = false;
                config.bootFrom = 0;
                config.nvirt = true;
                config.mouse = 0; // PS/2, no graphical pointer needed.
                config.keyboard = 0;
                config.sshForward = true;
            }
            case DESKTOP_LINUX -> {
                config.itemArch = MainSettingsManager.ARM64_ARCH;
                config.cpu = findCpuPosition(context, config.itemArch, "max");
                config.cores = positionOfCore(context, config.itemArch, Math.min(4, deviceCores));
                config.memory = Math.min(2048, recommendMemory(deviceMemory));
                config.machine = findPosition(context, ListManager.machines(context, config.itemArch), "virt");
                config.graphicCard = findPosition(context, ListManager.graphicCards(context), "virtio-gpu-pci");
                config.networkCard = findPosition(context, ListManager.networkCards(context), "virtio-net-pci");
                config.soundCard = findPosition(context, ListManager.soundCards(context), "intel-hda");
                config.isUseDefaultBios = true;
                config.isUseUefi = true;
                config.isShowBootMenu = true;
                config.bootFrom = findPosition(context, ListManager.bootFrom(context), "c");
                config.nvirt = true;
                config.sshForward = true;
            }
            case WINDOWS_ARM64 -> {
                config.itemArch = MainSettingsManager.ARM64_ARCH;
                config.cpu = findCpuPosition(context, config.itemArch, "max");
                config.cores = positionOfCore(context, config.itemArch, Math.min(4, deviceCores));
                config.memory = Math.min(4096, recommendMemory(deviceMemory));
                config.machine = findPosition(context, ListManager.machines(context, config.itemArch), "virt");
                config.graphicCard = findPosition(context, ListManager.graphicCards(context), "virtio-gpu-pci");
                config.networkCard = findPosition(context, ListManager.networkCards(context), "e1000e");
                config.soundCard = findPosition(context, ListManager.soundCards(context), "ich9-intel-hda");
                config.isUseDefaultBios = true;
                config.isUseUefi = true;
                config.isShowBootMenu = true;
                config.bootFrom = findPosition(context, ListManager.bootFrom(context), "d");
                config.nvirt = true;
                // Windows wants TPM 2.0. StartVM only wires it up when the build actually
                // contains swtpm, so turning it on here is safe before that package lands.
                config.tpm = true;
            }
            case WINDOWS_X86 -> {
                config.itemArch = MainSettingsManager.X86_64_ARCH;
                config.cpu = findCpuPosition(context, config.itemArch, "max");
                config.cores = positionOfCore(context, config.itemArch, Math.min(4, deviceCores));
                config.memory = Math.min(4096, recommendMemory(deviceMemory));
                config.machine = findPosition(context, ListManager.machines(context, config.itemArch), "q35");
                config.graphicCard = findPosition(context, ListManager.graphicCards(context), "virtio-vga");
                config.networkCard = findPosition(context, ListManager.networkCards(context), "e1000e");
                config.soundCard = findPosition(context, ListManager.soundCards(context), "ich9-intel-hda");
                config.isUseDefaultBios = true;
                config.isUseUefi = true;
                config.isShowBootMenu = true;
                config.bootFrom = findPosition(context, ListManager.bootFrom(context), "d");
                config.tpm = true; // Same swtpm availability guard as the ARM64 preset.
            }
            case RECOMMENDED -> {
                config.cores = positionOfCore(context, config.itemArch.isEmpty()
                        ? MainSettingsManager.getArch(context) : config.itemArch, Math.min(2, deviceCores));
                config.memory = Math.min(2048, recommendMemory(deviceMemory));
                config.nvirt = MainSettingsManager.ARM64_ARCH.equals(config.itemArch.isEmpty()
                        ? MainSettingsManager.getArch(context) : config.itemArch);
                config.isUseDefaultBios = true;
                config.isShowBootMenu = true;
            }
            default -> {
                return false;
            }
        }

        if (config.itemArch.isEmpty())
            config.itemArch = MainSettingsManager.getArch(context);

        config.preset = id;

        return true;
    }

    /**
     * Every preset starts from the same values for the fields presets do not all set explicitly,
     * so switching presets cannot leave stale threads/nvirt/mouse/accel/tpm/ssh/... behind from
     * the previous one. The preset cases then override what they care about.
     */
    private static void resetCommonFields(@NonNull DataMainRoms config) {
        config.threads = 0;
        config.nvirt = false;
        config.mouse = 2; // USB tablet: absolute pointer, what desktop guests expect.
        config.keyboard = 1; // USB keyboard.
        config.accel = DeviceUtils.is64bit() ? 2 : 1; // TCG multi-threaded, like setDefault().
        config.wifi = false;
        config.battery = false;
        config.sharedFolder = false;
        config.bootSnapshot = "";
        config.sshForward = false;
        config.sshPort = 0; // 0 lets the start code pick a free port again.
        config.tpm = false;
        config.isUseLocalTime = true;
        config.isUseDefaultBios = true;
        config.isShowBootMenu = true;
    }

    /**
     * Default RAM for a brand new VM: enough for a modern graphical installer instead of the old
     * 512 MB, but capped at 2 GB so a 4-6 GB phone keeps room for Android itself.
     */
    public static int recommendedNewVmMemory(@NonNull Context context) {
        return Math.min(2048, recommendMemory(getDeviceMemoryMb(context)));
    }

    /**
     * A memory value that leaves room for Android itself: at most 60% of the reported free memory,
     * rounded down to 128 MB and never below 512 MB.
     */
    public static int recommendMemory(int deviceMemory) {
        int target = (int) (Math.max(512, deviceMemory) * 0.5);
        int rounded = (target / 128) * 128;
        return Math.max(512, rounded);
    }

    /** Total RAM of the device in MB, used to keep the recommended values realistic. */
    private static int getDeviceMemoryMb(@NonNull Context context) {
        try {
            android.app.ActivityManager activityManager =
                    (android.app.ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (activityManager == null) return 2048;

            android.app.ActivityManager.MemoryInfo memoryInfo = new android.app.ActivityManager.MemoryInfo();
            activityManager.getMemoryInfo(memoryInfo);
            return (int) (memoryInfo.availMem / 1048576L);
        } catch (Exception e) {
            return 2048;
        }
    }

    private static int positionOfCore(@NonNull Context context, @NonNull String arch, int core) {
        ArrayList<HashMap<String, Object>> list = ListManager.cores(arch);
        int best = 0;

        for (int i = 0; i < list.size(); i++) {
            try {
                int value = Integer.parseInt(String.valueOf(list.get(i).get("value")));
                best = i;
                if (value >= core) return i;
            } catch (NumberFormatException ignored) {
                // Skip malformed entries instead of crashing the creator.
            }
        }

        return best;
    }

    private static int findCpuPosition(@NonNull Context context, @NonNull String arch, @Nullable String model) {
        return findPosition(context, ListManager.cpus(context, arch), model);
    }

    private static int findPosition(@NonNull Context context, @Nullable ArrayList<HashMap<String, Object>> list, @Nullable String value) {
        if (list == null || list.isEmpty()) return 0;
        if (value == null) return 0;

        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i).get("value");
            if (item != null && value.equalsIgnoreCase(item.toString())) return i;
        }

        return 0;
    }
}
