package com.vectras.vm.creator.configs;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.vectras.qemu.MainSettingsManager;
import com.vectras.vm.R;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.utils.CpuHelper;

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
                config.tpm = false;
                config.sshForward = true;
            }
            case DESKTOP_LINUX -> {
                config.itemArch = MainSettingsManager.ARM64_ARCH;
                config.cpu = findCpuPosition(context, config.itemArch, "max");
                config.cores = positionOfCore(context, config.itemArch, Math.min(4, deviceCores));
                config.memory = Math.min(2048, recommendMemory(deviceMemory));
                config.machine = findPosition(context, ListManager.machines(context, config.itemArch), "virt");
                config.graphicCard = findPosition(context, ListManager.graphicCards(context), "virtio-vga");
                config.networkCard = findPosition(context, ListManager.networkCards(context), "virtio-net-pci");
                config.soundCard = findPosition(context, ListManager.soundCards(context), "intel-hda");
                config.isUseDefaultBios = true;
                config.isUseUefi = true;
                config.isShowBootMenu = true;
                config.bootFrom = findPosition(context, ListManager.bootFrom(context), "c");
                config.sshForward = true;
            }
            case WINDOWS_ARM64 -> {
                config.itemArch = MainSettingsManager.ARM64_ARCH;
                config.cpu = findCpuPosition(context, config.itemArch, "max");
                config.cores = positionOfCore(context, config.itemArch, Math.min(4, deviceCores));
                config.memory = Math.min(4096, recommendMemory(deviceMemory));
                config.machine = findPosition(context, ListManager.machines(context, config.itemArch), "virt");
                config.graphicCard = findPosition(context, ListManager.graphicCards(context), "virtio-vga");
                config.networkCard = findPosition(context, ListManager.networkCards(context), "e1000e");
                config.soundCard = findPosition(context, ListManager.soundCards(context), "ich9-intel-hda");
                config.isUseDefaultBios = true;
                config.isUseUefi = true;
                config.isShowBootMenu = true;
                config.bootFrom = findPosition(context, ListManager.bootFrom(context), "d");
                config.tpm = false; // Stays off unless swtpm is part of the build.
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
                config.tpm = false;
            }
            case RECOMMENDED -> {
                config.cores = positionOfCore(context, config.itemArch.isEmpty()
                        ? MainSettingsManager.getArch(context) : config.itemArch, Math.min(2, deviceCores));
                config.memory = recommendMemory(deviceMemory);
                config.threads = 0;
                config.isUseDefaultBios = true;
                config.isShowBootMenu = true;
            }
            default -> {
                return false;
            }
        }

        if (config.itemArch == null || config.itemArch.isEmpty())
            config.itemArch = MainSettingsManager.getArch(context);

        return true;
    }

    /**
     * A memory value that leaves room for Android itself: at most 60% of the reported free memory,
     * rounded down to 128 MB and never below 512 MB.
     */
    public static int recommendMemory(int deviceMemory) {
        int target = (int) (Math.max(512, deviceMemory) * 0.6);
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
            return (int) (memoryInfo.totalMem / 1048576L);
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
