package com.vectras.vm;

import android.app.Activity;
import android.content.Context;
import android.system.Os;
import android.util.Log;

import com.vectras.qemu.Config;
import com.vectras.qemu.MainSettingsManager;
import com.vectras.qemu.utils.RamInfo;
import com.vectras.vm.creator.configs.ListManager;
import com.vectras.vm.creator.utils.VMCreatorSelector;
import com.vectras.vm.main.vms.DataMainRoms;
import com.vectras.vm.manager.BatteryEmulatorManager;
import com.vectras.vm.manager.FirmwareManager;
import com.vectras.vm.manager.ParamManager;
import com.vectras.vm.manager.QemuManager;
import com.vectras.vm.manager.SnapshotManager;
import com.vectras.vm.manager.SshManager;
import com.vectras.vm.manager.TpmManager;
import com.vectras.vm.manager.VmFileManager;
import com.vectras.vm.manager.VmListManager;
import com.vectras.vm.manager.WifiCardEmulatorManager;
import com.vectras.vm.settings.ItemSettingsSelector;
import com.vectras.vm.settings.SettingsData;
import com.vectras.vm.utils.CpuHelper;
import com.vectras.vm.utils.DeviceUtils;
import com.vectras.vm.utils.FileUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class StartVM {
    public static String cache;
    private static DataMainRoms vmConfigs;

    /**
     * The boot snapshot the most recently generated command loads with {@code -loadvm}, if any.
     * It is only remembered here, never cleared: the setting is consumed by
     * {@link #consumePendingBootSnapshot(String, String)} once that command is confirmed to
     * have started, so a failed start (bad snapshot, unsafe command, migration error) keeps
     * {@code bootSnapshot} for the next attempt instead of silently dropping it.
     */
    private static String pendingBootSnapshotVmId;
    private static String pendingBootSnapshotTag;


    /**
     * Detects a disk image format so QEMU never has to probe it. Probing a writable
     * image is both a security risk (a crafted raw image can be misread as qcow2 with
     * a backing file) and a correctness one. Magic bytes win over the extension;
     * anything unrecognized is raw, which is what .img/.iso/floppy images are.
     */
    static String diskFormat(String path) {
        if (path == null || path.isEmpty()) return "raw";
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        try (java.io.FileInputStream in = new java.io.FileInputStream(path)) {
            byte[] head = new byte[512];
            int read = 0;
            while (read < head.length) {
                int n = in.read(head, read, head.length - read);
                if (n < 0) break;
                read += n;
            }
            if (read >= 4 && head[0] == 'Q' && head[1] == 'F' && head[2] == 'I'
                    && head[3] == (byte) 0xFB) {
                return lower.endsWith(".qcow") ? "qcow" : "qcow2";
            }
            if (read >= 8 && new String(head, 0, 8, StandardCharsets.US_ASCII).equals("vhdxfile")) {
                return "vhdx";
            }
            if (read >= 4 && new String(head, 0, 4, StandardCharsets.US_ASCII).equals("KDMV")) {
                return "vmdk";
            }
            if (read >= 21 && new String(head, 0, 21, StandardCharsets.US_ASCII)
                    .startsWith("# Disk DescriptorFile")) {
                return "vmdk";
            }
            if (read >= 68 && head[64] == 0x7F && head[65] == 0x10
                    && head[66] == (byte) 0xDA && head[67] == (byte) 0xBE) {
                return "vdi";
            }
            if (read >= 8 && new String(head, 0, 8, StandardCharsets.US_ASCII).equals("conectix")) {
                return "vpc";
            }
        } catch (Exception e) {
            Log.w("StartVM", "diskFormat: cannot read " + path + ", using extension");
        }
        if (lower.endsWith(".qcow2")) return "qcow2";
        if (lower.endsWith(".qcow")) return "qcow";
        if (lower.endsWith(".vmdk")) return "vmdk";
        if (lower.endsWith(".vdi")) return "vdi";
        if (lower.endsWith(".vhdx")) return "vhdx";
        if (lower.endsWith(".vhd") || lower.endsWith(".vpc")) return "vpc";
        if (lower.endsWith(".dmg")) return "dmg";
        if (lower.endsWith(".parallels") || lower.endsWith(".hdd")) return "parallels";
        return "raw";
    }

    public static String env(Activity activity, DataMainRoms vmData) {
        if (VMManager.isVMRunning(activity, vmData.vmID)) return "";

        vmConfigs = vmData;
        forgetPendingBootSnapshotIfCleared(vmData);

        // The snapshot of the VM that is being started, not of the VM that ran last.
        if (VMManager.isNeedLoadMigrate(vmConfigs.vmID) && FileUtils.isFileExists(VmFileManager.getSnapshotSh(vmConfigs.vmID))) {
            String snapshotParams = FileUtils.readAFile(VmFileManager.getSnapshotSh(vmConfigs.vmID)).replace("\n", "");
            if (VMManager.isthiscommandsafe(snapshotParams, activity)) {
                snapshotParams = removeQemuSystem(snapshotParams);
                snapshotParams = removeQmpParams(snapshotParams);
                snapshotParams = removeDisplayParams(snapshotParams);
                // The saved command carries the SSH port, TPM socket and boot snapshot of the
                // previous run; none of them may come back as-is. Strip them and re-insert
                // what the current configuration asks for.
                snapshotParams = removeHostfwdParams(snapshotParams);
                snapshotParams = removeTpmParams(snapshotParams);
                snapshotParams = removeLoadvmParams(snapshotParams);
                snapshotParams = withCurrentHostfwd(snapshotParams);

                String tpmArgs = tpmQemuArgsIfReady(activity);
                if (!tpmArgs.isEmpty()) snapshotParams += " " + tpmArgs;

                if (SnapshotManager.isBootSnapshotSet(vmConfigs)) {
                    snapshotParams += " -loadvm " + shellQuote(SnapshotManager.normalizeTag(vmConfigs.bootSnapshot));
                    rememberPendingBootSnapshot();
                }

                snapshotParams = ensureAcpiTables(activity, snapshotParams);

                snapshotParams = getQmpParams() + " " + snapshotParams;
                snapshotParams = QemuManager.getQemuExecutableFile(activity) + " " + snapshotParams;
                snapshotParams += " " + getDisplayParams(activity, vmConfigs.itemExtra);
                if (!snapshotParams.contains("-incoming defer"))
                    snapshotParams += " -incoming defer";
                // Never log the display part: it can carry the VNC secret.
                Log.d("StartVM.env", removeDisplayParams(snapshotParams));

                return snapshotParams;
            }
        }

        String extraParams = vmData.itemExtra;

        String machineParams = "";
        if (!ParamManager.hasMachine(extraParams)) {
            String machine = selectorValue(VMCreatorSelector.getMachine(activity, MainSettingsManager.getArch(activity), vmData.machine));
            if (!machine.isEmpty()) {
                machineParams = "-M " + machine;
            }

            if (
                    vmConfigs.nvirt &&
                            !MainSettingsManager.getArch(activity).equals(MainSettingsManager.PPC_ARCH) &&
                            MainSettingsManager.getArch(activity).equals(MainSettingsManager.ARM64_ARCH)
            ) {
                machineParams += ",virtualization=true";
            }

            machineParams += " ";
        }

        String cpuParams = "";
        if (!ParamManager.hasCpu(extraParams)) {
            String cpu = selectorValue(VMCreatorSelector.getCpu(activity, MainSettingsManager.getArch(activity), vmData.cpu));

            String flags = "";
            if (
                    vmConfigs.nvirt &&
                            (
                                    MainSettingsManager.getArch(activity).equals(MainSettingsManager.X86_64_ARCH) ||
                                            MainSettingsManager.getArch(activity).equals(MainSettingsManager.I386_ARCH)
                            )
            ) {
                flags += ",+vmx,+svm";
            }

            if (!flags.isEmpty() && cpu.isEmpty()) {
                if (MainSettingsManager.getArch(activity).equals(MainSettingsManager.X86_64_ARCH)) {
                    cpu = "qemu64";
                } else if (MainSettingsManager.getArch(activity).equals(MainSettingsManager.I386_ARCH)) {
                    cpu = "qemu32";
                }
            }

            if (!cpu.isEmpty()) {
                cpuParams = " -cpu " + cpu + flags;
            }
        }


        if (!ParamManager.hasSmp(extraParams)) {
            CpuHelper cpuHelper = new CpuHelper();

            int cores = parseIntOrDefault(selectorValue(VMCreatorSelector.getCpuCore(MainSettingsManager.getArch(activity), vmConfigs.cores)), 1);
            int threads = Math.max(1, vmConfigs.threads + 1);

            // Concurrent VMs share the host: subtract the vCPUs other running VMs
            // already claim so the sum cannot oversubscribe the phone.
            int otherVcpus = 0;
            for (DataMainRoms other : VmListManager.getAllVm(activity)) {
                if (other == null || other.vmID == null || other.vmID.equals(vmConfigs.vmID)) continue;
                if (VMManager.isVMRunning(other.vmID)) {
                    int otherCores = parseIntOrDefault(
                            selectorValue(VMCreatorSelector.getCpuCore(
                                    MainSettingsManager.getArch(activity), other.cores)), 1);
                    otherVcpus += Math.max(1, otherCores) * Math.max(1, other.threads + 1);
                }
            }
            int vcpuBudget = Math.max(1, cpuHelper.getCpuThreads() - otherVcpus);

            if ((long) cores * threads > vcpuBudget) {
                cpuParams += " -smp sockets=1,cores=" + Math.max(1, Math.min(cpuHelper.getCpuCores(), vcpuBudget)) + ",threads=1";
            } else {
                cpuParams += " -smp sockets=1,cores=" + cores + ",threads=" + threads;
            }
        }

        if (!cpuParams.isEmpty()) cpuParams += " ";


        String memoryParams = "";
        if (!ParamManager.hasMemory(extraParams)) {
            memoryParams = "-m ";
            int availMb = (int) Math.max(512, RamInfo.vectrasMemory(activity) * 0.7);
            // Guest RAM is only touched lazily, so availMem alone does not bound the
            // sum of concurrent VMs. Cap this VM so configured RAM of all running
            // VMs stays within 70% of total RAM.
            long otherRamMb = 0;
            for (DataMainRoms other : VmListManager.getAllVm(activity)) {
                if (other == null || other.vmID == null || other.vmID.equals(vmConfigs.vmID)) continue;
                if (VMManager.isVMRunning(other.vmID)) {
                    otherRamMb += other.memory > 0 ? other.memory : 1024;
                }
            }
            long budgetMb = (long) (RamInfo.totalMemoryMb(activity) * 0.7) - otherRamMb;
            int capMb = (int) Math.max(128, Math.min(availMb, budgetMb));
            if (otherRamMb > 0) {
                Log.d("StartVM.env", "concurrent VM RAM guard: others=" + otherRamMb
                        + "MB cap=" + capMb + "MB");
            }
            memoryParams += vmConfigs.memory > 0 ? Math.min(vmConfigs.memory, capMb) : Math.min(1024, capMb);
        }

        String inputDevicesParams = "";
        String mouse = selectorValue(VMCreatorSelector.getMouse(activity, vmData.mouse));
        if (!mouse.isEmpty()) {
            inputDevicesParams += " -device " + mouse;
        }
        String keyboard = selectorValue(VMCreatorSelector.getKeyboard(activity, vmData.keyboard));
        if (!keyboard.isEmpty()) {
            inputDevicesParams += " -device " + keyboard;
        }
        if (!inputDevicesParams.isEmpty() && !ParamManager.hasUsb(extraParams)) inputDevicesParams = " -usb" + inputDevicesParams;

        String graphicsParams = "";
        String graphics = selectorValue(VMCreatorSelector.getGraphicsCard(activity, vmData.graphicCard));
        if (!graphics.isEmpty()) {
            graphicsParams = graphics.equals(ListManager.NONE_VALUE) ? " -vga none" : " -device " + graphics;
        }

        String networkParams = "";
        String network = selectorValue(VMCreatorSelector.getNetworkCard(activity, vmData.networkCard));
        if (!network.isEmpty()) {
            String netDevId = "netdev" + System.currentTimeMillis();

            String netDevParams = "user,id=" + netDevId;
            if (vmData.sshForward) {
                // One tap SSH: forward a host port to the guest SSH server. The port is moved
                // forward when another app already listens on it, so the boot never fails for
                // it. A non-positive result means no free port was found: boot without the
                // forward instead of handing QEMU an invalid hostfwd.
                int sshPort = SshManager.resolvePort(vmData.sshPort);
                if (sshPort > 0)
                    netDevParams += ",hostfwd=tcp:127.0.0.1:" + sshPort + "-:22";
            }

            networkParams = " -device " + network + ",netdev=" + netDevId + " -netdev " + netDevParams;
        }

        String soundParams = "";
        String sound = selectorValue(VMCreatorSelector.getSoundCard(activity, vmData.soundCard));
        if (!sound.isEmpty()) {
            String audioDevId = "audiodev" + System.currentTimeMillis();

            soundParams = " -device " +
                    sound +
                    (
                            sound.contains("intel-hda") ?
                                    " -device hda-duplex" :
                                    ""
                    ) +
                    ",audiodev=" +
                    audioDevId +
                    " -audiodev wav,id=" +
                    audioDevId +
                    ",out.frequency=48000,out.channels=2,out.format=s16,path=" +
                    qemuValue(VmFileManager.getAudioRaw(VectrasApp.getContext(), vmConfigs.vmID));
        }

        String bootFromParams = selectorValue(VMCreatorSelector.getBootFrom(activity, vmData.bootFrom));
        String showBootMenuParams = vmData.isShowBootMenu ? "menu=on" : "";
        String bootParams = "";
        if (!bootFromParams.isEmpty() || !showBootMenuParams.isEmpty()) {
            bootParams = " -boot " + bootFromParams + (!bootFromParams.isEmpty() && !showBootMenuParams.isEmpty() ? "," : "") + showBootMenuParams + " ";
        }

        String accelParams = "";
        String accel = selectorValue(VMCreatorSelector.getAccel(activity, vmData.accel));
        if (!accel.isEmpty()) {
            accelParams = " -accel " + ((vmData.accel > 1 && !DeviceUtils.is64bit()) ? selectorValue(VMCreatorSelector.getAccel(activity, 1)) : accel);
        }

        extraParams = machineParams + inputDevicesParams + cpuParams + memoryParams + bootParams + graphicsParams + networkParams + soundParams + accelParams + " " + extraParams;
        return env(activity, extraParams, vmData.itemPath, false);
    }

    public static String env(Activity activity, String extras, String img, boolean isQuickRun) {
        if (isQuickRun) {
            vmConfigs = new DataMainRoms();
            vmConfigs.isUseLocalTime = false;
        }

        String[] qemu = new String[0];

        String bios = "";

        String finalextra = extras == null ? "" : extras;

        ArrayList<String> params = new ArrayList<>(Arrays.asList(qemu));

        if (!isQuickRun) {
            if (MainSettingsManager.getArch(activity).equals("I386"))
                params.add("qemu-system-i386");
            else if (MainSettingsManager.getArch(activity).equals("X86_64"))
                params.add("qemu-system-x86_64");
            else if (MainSettingsManager.getArch(activity).equals("ARM64"))
                params.add("qemu-system-aarch64");
            else if (MainSettingsManager.getArch(activity).equals("PPC"))
                params.add("qemu-system-ppc");

            params.add(getQmpParams());

            String ifType;
            ifType = MainSettingsManager.getIfType(activity);

            String cdrom = "";
            String hdd0;

            boolean mainDiskOnIde = false;
            if (img != null && !img.isEmpty()) {
                if (ifType.isEmpty()) {
                    hdd0 = "-drive";
                    hdd0 += " media=disk,if=ide,index=0,format=" + diskFormat(img);
                    hdd0 += ",file=" + qemuValue(img);
                    mainDiskOnIde = true;
                } else {
                    hdd0 = "-drive";
                    hdd0 += " media=disk";
                    hdd0 += ",if=" + ifType;
                    hdd0 += ",format=" + diskFormat(img);
                    hdd0 += ",file=" + qemuValue(img);
                    mainDiskOnIde = ifType.equals("ide");

                    if ((MainSettingsManager.getArch(activity).equals("ARM64") && ifType.equals("ide")) || MainSettingsManager.getArch(activity).equals("PPC")) {
                        hdd0 = "-drive";
                        hdd0 += " media=disk";
                        hdd0 += ",format=" + diskFormat(img);
                        hdd0 += ",file=" + qemuValue(img);
                        mainDiskOnIde = true;
                    }
                }
                params.add(hdd0);
            }

            if (notEmpty(vmConfigs.hd1)) {
                hdd0 = "-drive";
                hdd0 += " media=disk";
                hdd0 += ",index=" + (mainDiskOnIde ? 1 : 0);
                hdd0 += ",format=" + diskFormat(vmConfigs.hd1);
                hdd0 += ",file=" + qemuValue(vmConfigs.hd1);

                params.add(hdd0);
            }

            // IDE CD-ROM slots are index 2 and 3; a -cdrom in the extra parameters already
            // takes the first one. Allocate from here so two CDs never share an index.
            int nextCdromIndex = finalextra.contains("-cdrom ") ? 3 : 2;

            if (notEmpty(vmConfigs.imgCdrom)) {
                if (MainSettingsManager.getArch(activity).equals("ARM64")) {
                    cdrom += " -device";
                    cdrom += " nec-usb-xhci,id=usbopticaldiscreader0";
                    cdrom += " -device";
                    cdrom += " usb-storage,bus=usbopticaldiscreader0.0,drive=cdromdrive0";
                    cdrom += " -drive";
                    cdrom += " if=none,id=cdromdrive0,format=" + diskFormat(vmConfigs.imgCdrom) + ",media=cdrom,file=" + qemuValue(vmConfigs.imgCdrom);
                } else {
                    if (!finalextra.contains("-cdrom ")) {
                        cdrom = "-drive";
                        cdrom += " media=cdrom,index=2,format=" + diskFormat(vmConfigs.imgCdrom);
                        cdrom += ",file=" + qemuValue(vmConfigs.imgCdrom);
                        nextCdromIndex = 3;
                    } else if (nextCdromIndex <= 3) {
                        cdrom = "-drive";
                        cdrom += " media=cdrom,index=" + nextCdromIndex++;
                        cdrom += ",format=" + diskFormat(vmConfigs.imgCdrom);
                        cdrom += ",file=" + qemuValue(vmConfigs.imgCdrom);
                    } else {
                        Log.w("StartVM.env", "No free IDE slot for the first CD-ROM, skipping it.");
                    }
                }
                if (!cdrom.isEmpty()) params.add(cdrom);
            }

            if (notEmpty(vmConfigs.cdrom1)) {
                String cdromParams;
                String controllerId = notEmpty(vmConfigs.imgCdrom) ? "usbopticaldiscreader1" : "usbopticaldiscreader0";

                if (MainSettingsManager.getArch(activity).equals("ARM64")) {
                    cdromParams = " -device";
                    cdromParams += " nec-usb-xhci,id=" + controllerId;
                    cdromParams += " -device";
                    cdromParams += " usb-storage,bus=" + controllerId + ".0,drive=cdromdrive1";
                    cdromParams += " -drive";
                    cdromParams += " if=none,id=cdromdrive1,format=" + diskFormat(vmConfigs.cdrom1) + ",media=cdrom,file=" + qemuValue(vmConfigs.cdrom1);
                } else if (nextCdromIndex <= 3) {
                    cdromParams = "-drive";
                    cdromParams += " media=cdrom,index=" + nextCdromIndex++;
                    cdromParams += ",format=" + diskFormat(vmConfigs.cdrom1);
                    cdromParams += ",file=" + qemuValue(vmConfigs.cdrom1);
                } else {
                    cdromParams = "";
                    Log.w("StartVM.env", "No free IDE slot for the second CD-ROM, skipping it.");
                }
                if (!cdromParams.isEmpty()) params.add(cdromParams);
            }

            if (notEmpty(vmConfigs.fda) && !MainSettingsManager.getArch(activity).equals("ARM64")) {
                params.add("-drive if=floppy,index=0,format=" + diskFormat(vmConfigs.fda) + ",file=" + qemuValue(vmConfigs.fda));
            }

            if (notEmpty(vmConfigs.fdb) && !MainSettingsManager.getArch(activity).equals("ARM64")) {
                params.add("-drive if=floppy,index=1,format=" + diskFormat(vmConfigs.fdb) + ",file=" + qemuValue(vmConfigs.fdb));
            }

            if (vmConfigs.sharedFolder) {
                String driveParams = "-drive ";
                driveParams += "file=fat:rw:"; //Disk Drives are always Read/Write
                driveParams += qemuValue(AppConfig.sharedFolder) + ",format=raw";
                params.add(driveParams);
            }

            if (vmConfigs.isUseDefaultBios) {
                boolean firmwareReady = extractFirmware(activity);

                // Only hand QEMU a firmware argument when the file is really there: a
                // missing BIOS/pflash file otherwise kills the boot with no explanation.
                if (!firmwareReady) {
                    // Extraction could not provide the firmware this VM needs: add no
                    // -bios/-L/pflash argument instead of pointing QEMU at a missing file.
                    Log.w("StartVM.env", "Firmware extraction failed, starting without a firmware argument.");
                } else if (MainSettingsManager.getArch(activity).equals("PPC")) {
                    String pcBiosDir = AppConfig.basefiledir + "pc-bios";
                    if (new File(pcBiosDir).isDirectory()) {
                        bios = "-L " + shellQuote(pcBiosDir);
                    } else {
                        Log.w("StartVM.env", "pc-bios directory not found at " + pcBiosDir + ", using the QEMU default search path.");
                    }
                } else if (MainSettingsManager.getArch(activity).equals("ARM64")) {
                    String codePath = AppConfig.basefiledir + "QEMU_EFI.img";
                    String varsPath = VmFileManager.getPath(vmConfigs.vmID, "QEMU_VARS.img");

                    if (!FileUtils.isFileExists(varsPath) && FileUtils.isFileExists(AppConfig.basefiledir + "QEMU_VARS.img"))
                        FileUtils.copyFile(AppConfig.basefiledir + "QEMU_VARS.img", VmFileManager.getPath(vmConfigs.vmID));

                    if (FileUtils.isFileExists(codePath) && FileUtils.isFileExists(varsPath)) {
                        bios = "-drive file=" + qemuValue(codePath) + ",format=raw,readonly=on,if=pflash";
                        bios += " -drive file=" + qemuValue(varsPath) + ",format=raw,if=pflash";
                    } else {
                        Log.w("StartVM.env", "ARM64 UEFI firmware missing (code=" + codePath + ", vars=" + varsPath + "), starting without pflash.");
                    }
                } else if (vmConfigs.isUseUefi) {
                    String codeFile = "edk2-" + MainSettingsManager.getArch(activity).toLowerCase() + "-code.fd";
                    String varsFile = "edk2-" + MainSettingsManager.getArch(activity).toLowerCase() + "-vars.fd";
                    String codePath = AppConfig.basefiledir + codeFile;
                    String varsPath = VmFileManager.getPath(vmConfigs.vmID, varsFile);

                    if (!FileUtils.isFileExists(varsPath) && FileUtils.isFileExists(AppConfig.basefiledir + varsFile))
                        FileUtils.copyFile(AppConfig.basefiledir + varsFile, VmFileManager.getPath(vmConfigs.vmID));

                    if (FileUtils.isFileExists(codePath) && FileUtils.isFileExists(varsPath)) {
                        bios = "-drive file=" + qemuValue(codePath) + ",format=raw,readonly=on,if=pflash";
                        bios += " -drive file=" + qemuValue(varsPath) + ",format=raw,if=pflash";
                    } else {
                        Log.w("StartVM.env", "UEFI firmware missing (code=" + codePath + ", vars=" + varsPath + "), starting without pflash.");
                    }
                } else {
                    String biosPath = AppConfig.basefiledir + "bios-vectras.bin";
                    if (FileUtils.isFileExists(biosPath)) {
                        bios = "-bios " + shellQuote(biosPath);
                    } else {
                        Log.w("StartVM.env", "BIOS file not found at " + biosPath + ", starting with the QEMU default BIOS.");
                    }
                }
            }

            if (vmConfigs.isUseLocalTime) {
                params.add("-rtc");
                params.add("base=localtime");
            }

            if (!bios.isEmpty()) params.add(bios);

            // TPM 2.0: arguments are added only when prepare() reports a ready socket.
            // A leftover socket file from a previous run is not proof swtpm is alive.
            String tpmArgs = tpmQemuArgsIfReady(activity);
            if (!tpmArgs.isEmpty()) params.add(tpmArgs);

            // Boot straight from a saved state (fast boot). The snapshot lives inside the qcow2.
            // One-shot: remembered as pending here and consumed only after this command is
            // confirmed running, so the next boot does not roll back to it again.
            if (SnapshotManager.isBootSnapshotSet(vmConfigs)) {
                params.add("-loadvm");
                params.add(shellQuote(SnapshotManager.normalizeTag(vmConfigs.bootSnapshot)));
                rememberPendingBootSnapshot();
            }
        }

        params.add(finalextra);

        if (isQuickRun) {
            params.add(getQmpParams());
        }

        params.add(getDisplayParams(activity, finalextra));

        // Only this VM's own snapshot may add -incoming; a quick run has no vmID, so
        // isNeedLoadMigrate(null/empty) is false and no unrelated snapshot is resumed.
        if (VMManager.isNeedLoadMigrate(vmConfigs.vmID)) {
            params.add("-incoming");
            params.add("defer");
        }

        if (vmConfigs.battery) {
            if (BatteryEmulatorManager.setup(activity, vmConfigs.vmID))
                params.add("-acpitable file=" + qemuValue(VmFileManager.getCompiledBatteryAcpi(activity, vmConfigs.vmID)));
        }

        if (vmConfigs.wifi) {
            if (WifiCardEmulatorManager.setup(activity, vmConfigs.vmID))
                params.add("-acpitable file=" + qemuValue(VmFileManager.getCompiledWifiCardAcpi(activity, vmConfigs.vmID)));
        }

        return String.join(" ", params);
    }

    /** Records the {@code -loadvm} just put into the command; clearing waits for a confirmed start. */
    private static synchronized void rememberPendingBootSnapshot() {
        if (vmConfigs == null || vmConfigs.vmID == null || vmConfigs.vmID.isEmpty()
                || !SnapshotManager.isBootSnapshotSet(vmConfigs)) return;
        pendingBootSnapshotVmId = vmConfigs.vmID;
        pendingBootSnapshotTag = SnapshotManager.normalizeTag(vmConfigs.bootSnapshot);
    }

    /**
     * A fresh command for a VM whose boot snapshot was turned off in the meantime must not
     * leave a stale pending entry behind for a later, unrelated start to consume.
     */
    private static synchronized void forgetPendingBootSnapshotIfCleared(DataMainRoms config) {
        if (config != null && pendingBootSnapshotVmId != null
                && pendingBootSnapshotVmId.equals(config.vmID)
                && !SnapshotManager.isBootSnapshotSet(config)) {
            pendingBootSnapshotVmId = null;
            pendingBootSnapshotTag = null;
        }
    }

    /**
     * Consumes the one-shot boot snapshot after the command that carried its {@code -loadvm}
     * is confirmed running: clears {@code bootSnapshot} in the saved configuration so the next
     * boot starts normally instead of rolling back to the same snapshot. Called only from the
     * launch-success path; every failure path leaves the pending entry and the saved setting
     * untouched, so a retry with the same command (try-again, pending X11 launch, migration
     * keep/remove-and-continue) can still load and then consume it.
     */
    public static synchronized void consumePendingBootSnapshot(String vmId, String env) {
        if (pendingBootSnapshotVmId == null || vmId == null
                || !pendingBootSnapshotVmId.equals(vmId)) return;

        String tag = pendingBootSnapshotTag;

        // Only the command that actually carried this -loadvm may consume it: a quick run or a
        // fresh boot of the same VM must not eat a snapshot it never loaded.
        Pattern loadvm = Pattern.compile("(?<=^|\\s)-loadvm\\s+(?:'"
                + Pattern.quote(tag) + "'|\"" + Pattern.quote(tag) + "\"|"
                + Pattern.quote(tag) + ")(?=\\s|$)");
        if (env == null || !loadvm.matcher(env).find()) return;

        pendingBootSnapshotVmId = null;
        pendingBootSnapshotTag = null;

        // Re-read the saved configuration instead of trusting the object the command was
        // generated from: consuming must not resurrect stale fields over newer edits.
        DataMainRoms config = VMManager.getVMConfigById(vmId);
        if (!SnapshotManager.isBootSnapshotSet(config)) return;

        if (!tag.equals(SnapshotManager.normalizeTag(config.bootSnapshot))) {
            // Re-armed with another tag while this boot was starting; that one is for the
            // next boot and must not be eaten by this one.
            Log.d("StartVM", "Boot snapshot '" + tag + "' loaded; a different boot snapshot is now set, keeping it.");
            return;
        }

        String consumed = SnapshotManager.consumeBootSnapshot(config);
        if (consumed != null)
            Log.i("StartVM", "Boot snapshot '" + consumed + "' loaded once and cleared.");

        DataMainRoms persisted = VMManager.getVMConfigById(vmId);
        if (SnapshotManager.isBootSnapshotSet(persisted)
                && tag.equals(SnapshotManager.normalizeTag(persisted.bootSnapshot)))
            Log.w("StartVM", "Boot snapshot '" + tag + "' could not be cleared from the saved configuration; it will load again on the next boot.");
    }

    /** A config field that came from JSON can be null; an empty string is what the code expects. */
    private static boolean notEmpty(String value) {
        return value != null && !value.isEmpty();
    }

    /** Wraps a path for the shell line Terminal2 runs, so quotes and spaces cannot break out. */
    private static String shellQuote(String value) {
        String text = value == null ? "" : value;
        return "'" + text.replace("'", "'\\''") + "'";
    }


    /**
     * A value inside a QEMU {@code key=value,...} option: commas in the value itself must be
     * doubled or QEMU reads them as option separators, and the result still needs shell
     * quoting because the whole command line runs through a shell.
     */
    private static String qemuValue(String value) {
        String text = value == null ? "" : value;
        return shellQuote(text.replace(",", ",,"));
    }

    /** One shell word: single-quoted, double-quoted or bare. */
    private static final String SHELL_WORD = "(?:'(?:[^']|'\\\\'')*'|\"[^\"]*\"|\\S+)";

    private static String collapseSpaces(String params) {
        return params.replaceAll("\\s{2,}", " ").trim();
    }

    /** Drops a stale {@code hostfwd=} from a saved command; the port is re-resolved per boot. */
    public static String removeHostfwdParams(String params) {
        if (params == null) return "";
        return collapseSpaces(params
                .replaceAll(",hostfwd=[^,\\s'\"]+", "")
                .replaceAll("hostfwd=[^,\\s'\"]+,", "")
                .replaceAll("hostfwd=[^,\\s'\"]+", ""));
    }

    /** Drops the TPM chardev/tpmdev/device of a saved command; prepare() decides per boot. */
    public static String removeTpmParams(String params) {
        if (params == null) return "";
        return collapseSpaces(params
                .replaceAll("(?<=^|\\s)-chardev\\s+(?:'(?:[^']|'\\\\'')*chrtpm(?:[^']|'\\\\'')*'|\"[^\"]*chrtpm[^\"]*\"|\\S*chrtpm\\S*)", "")
                .replaceAll("(?<=^|\\s)-tpmdev\\s+" + SHELL_WORD, "")
                .replaceAll("(?<=^|\\s)-device\\s+(?:'(?:[^']|'\\\\'')*tpm-[^']*'|\"[^\"]*tpm-[^\"]*\"|tpm-\\S*)", ""));
    }

    /** Drops a saved {@code -loadvm}; the current boot-snapshot setting decides per boot. */
    public static String removeLoadvmParams(String params) {
        if (params == null) return "";
        return collapseSpaces(params.replaceAll("(?<=^|\\s)-loadvm\\s+" + SHELL_WORD, ""));
    }

    /**
     * Re-inserts the SSH forward into the user netdev of a restored command, with a freshly
     * resolved port. No user netdev (no network card) or no free port means no forward.
     */
    private static String withCurrentHostfwd(String params) {
        if (vmConfigs == null || !vmConfigs.sshForward) return params;

        int sshPort = SshManager.resolvePort(vmConfigs.sshPort);
        if (sshPort <= 0) return params;

        Matcher matcher = Pattern.compile("(?<=^|\\s)-netdev\\s+(" + SHELL_WORD + ")").matcher(params);
        while (matcher.find()) {
            String token = matcher.group(1);
            if (!token.contains("user")) continue;

            int insertAt = matcher.end(1);
            if (token.startsWith("'") || token.startsWith("\"")) insertAt--;
            return params.substring(0, insertAt)
                    + ",hostfwd=tcp:127.0.0.1:" + sshPort + "-:22"
                    + params.substring(insertAt);
        }
        return params;
    }

    /**
     * TPM arguments for this boot, or empty when TPM is off, the architecture has no
     * tpm-tis device (PPC and anything unknown), swtpm is not in the build, or prepare()
     * could not bring the socket up. A leftover socket file alone never counts as ready.
     */
    private static String tpmQemuArgsIfReady(Activity activity) {
        if (vmConfigs == null || !vmConfigs.tpm) return "";

        String arch = MainSettingsManager.getArch(activity);
        if (!MainSettingsManager.X86_64_ARCH.equals(arch)
                && !MainSettingsManager.I386_ARCH.equals(arch)
                && !MainSettingsManager.ARM64_ARCH.equals(arch)) {
            Log.w("StartVM.env", "TPM is not supported on " + arch + ", starting without it.");
            return "";
        }

        if (!TpmManager.isAvailable(activity)) return "";

        if (!TpmManager.prepare(activity, vmConfigs.vmID)) {
            Log.w("StartVM.env", "swtpm did not become ready, starting without TPM.");
            return "";
        }

        String args = TpmManager.getQemuArgs(activity, vmConfigs.vmID);
        String socket = TpmManager.getSocketPath(activity, vmConfigs.vmID);
        if (args == null || socket == null || socket.isEmpty()) return args == null ? "" : args;

        // The chardev path is a QEMU key=value: quote it and double any comma in it.
        if (args.contains("path='" + socket + "'") || args.contains("path=\"" + socket + "\"")) {
            args = args.replace(socket, socket.replace(",", ",,"));
        } else if (args.contains(socket)) {
            args = args.replace(socket, qemuValue(socket));
        }
        return args;
    }

    /**
     * Makes sure the ACPI tables a restored command points at exist in this VM's temp
     * folder: copy the saved table back, regenerate it when the copy is missing or fails,
     * and drop the argument when neither works so the boot does not die on a missing file.
     */
    private static String ensureAcpiTables(Activity activity, String params) {
        params = ensureAcpiTable(activity, params, vmConfigs.battery,
                VmFileManager.COMPILED_BATERRY_ACPI_FILE_NAME, true);
        params = ensureAcpiTable(activity, params, vmConfigs.wifi,
                VmFileManager.COMPILED_WIFI_CARD_ACPI_FILE_NAME, false);
        return params;
    }

    private static String ensureAcpiTable(Activity activity, String params, boolean enabled,
                                          String fileName, boolean isBattery) {
        Pattern acpiArg = Pattern.compile("(?<=^|\\s)-acpitable\\s+file=(?:'(?:[^']|'\\\\'')*"
                + Pattern.quote(fileName) + "(?:[^']|'\\\\'')*'|\"[^\"]*"
                + Pattern.quote(fileName) + "[^\"]*\"|\\S*" + Pattern.quote(fileName) + "\\S*)");

        if (!enabled) {
            return collapseSpaces(acpiArg.matcher(params).replaceAll(""));
        }

        String destPath = VmFileManager.getTempPath(activity, vmConfigs.vmID, fileName);

        if (!FileUtils.isFileExists(destPath)) {
            boolean copied = FileUtils.copyFile(
                    VmFileManager.getPath(vmConfigs.vmID, fileName),
                    VmFileManager.getTempPath(activity, vmConfigs.vmID));

            if (!copied || !FileUtils.isFileExists(destPath)) {
                if (isBattery) {
                    BatteryEmulatorManager.setup(activity, vmConfigs.vmID);
                } else {
                    WifiCardEmulatorManager.setup(activity, vmConfigs.vmID);
                }
            }
        }

        if (!FileUtils.isFileExists(destPath)) {
            Log.w("StartVM.env", "ACPI table " + fileName + " could not be restored or regenerated, dropping it.");
            return collapseSpaces(acpiArg.matcher(params).replaceAll(""));
        }

        String arg = "-acpitable file=" + qemuValue(destPath);
        Matcher matcher = acpiArg.matcher(params);
        if (matcher.find()) {
            return collapseSpaces(matcher.replaceFirst(Matcher.quoteReplacement(arg)));
        }
        return params + " " + arg;
    }

    /** The "value" entry of a selector map, or an empty string when the entry is missing. */
    private static String selectorValue(java.util.HashMap<String, Object> map) {
        if (map == null) return "";
        Object value = map.get("value");
        return value == null ? "" : value.toString();
    }

    private static int parseIntOrDefault(String value, int fallback) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static String removeQemuSystem(String params) {
        return params.replaceAll("^qemu-system-\\S+\\s*", "");
    }


    public static String getQmpParams() {
        // unix:<path>,server,nowait is a key=value list: double commas in the path and
        // shell-quote the whole word.
        String path = Config.getLocalQMPSocketPath() == null ? "" : Config.getLocalQMPSocketPath();
        return "-qmp " + shellQuote("unix:" + path.replace(",", ",,") + ",server,nowait");
    }

    public static String removeQmpParams(String params) {
        if (params == null) return "";
        return collapseSpaces(params.replaceAll("(?<=\\s|^)-qmp\\s+" + SHELL_WORD, ""));
    }

    /** Where the external-VNC password is handed to QEMU; app-private cache, mode 0600. */
    public static String getVncSecretFilePath(Context context) {
        return new File(context.getCacheDir(), "neovm-vnc-secret").getAbsolutePath();
    }

    /**
     * Writes the VNC password to a 0600 secret file so it never appears in the command
     * line, the logs or snapshot.sh. Returns the path, or null when the file could not
     * be prepared (the caller then falls back to an inline, quoted secret).
     */
    private static String writeVncSecretFile(Context context, String password) {
        File file = new File(getVncSecretFilePath(context));
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) return null;

            if (file.exists() && !file.delete()) return null;
            if (!file.createNewFile()) return null;

            // Restrict before the password lands in the file.
            file.setReadable(false, false);
            file.setWritable(false, false);
            file.setExecutable(false, false);
            file.setReadable(true, true);
            file.setWritable(true, true);
            try {
                Os.chmod(file.getAbsolutePath(), 0600);
            } catch (Exception ignored) {
            }

            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(password.getBytes(StandardCharsets.UTF_8));
            }
            return file.getAbsolutePath();
        } catch (Exception e) {
            Log.e("StartVM", "writeVncSecretFile: " + e.getMessage());
            return null;
        }
    }

    public static String getDisplayParams(Context context, String mainParams) {
        if (mainParams == null) mainParams = "";
        String params = "";

        if (MainSettingsManager.getVmUi(context).equals("VNC")) {
            boolean external = MainSettingsManager.getVncExternal(context);
            String password = MainSettingsManager.getVncExternalPassword(context);
            if (password == null) password = "";

            // The secret only exists for the external server; the local unix socket has
            // no password and must not carry one in the command line.
            if (external && !password.isEmpty()) {
                String secretFile = writeVncSecretFile(context, password);
                if (secretFile != null) {
                    params += "-object secret,id=vncpass,file=" + qemuValue(secretFile);
                } else {
                    params += "-object secret,id=vncpass,data=" + qemuValue(password);
                }
            }

            params += (params.isEmpty() ? "" : " ") + "-vnc ";
            if (external) {
                // Without a password the external server must stay on loopback; opening
                // 0.0.0.0 unauthenticated would hand the console to the whole network.
                String host = password.isEmpty()
                        ? "127.0.0.1"
                        : (Config.defaultVNCHost == null || Config.defaultVNCHost.isEmpty()
                                ? "127.0.0.1" : Config.defaultVNCHost);
                String vncParams = host + ":" + Config.defaultVNCPort;

                if (!password.isEmpty())
                    vncParams += ",password-secret=vncpass";

                params += shellQuote(vncParams);
            } else {
                String socketPath = Config.getLocalVNCSocketPath() == null ? "" : Config.getLocalVNCSocketPath();
                String vncParams = "unix:" + socketPath.replace(",", ",,")
                        + (MainSettingsManager.getVncLosslessQuality(context) ? ",lossy=off" : "");

                if (QemuManager.isSupportSetRefreshRate(context))
                    vncParams += ",refresh-rate=" + ((context instanceof Activity activity) ? QemuManager.getAppropriateRefreshRate(activity, mainParams, DeviceUtils.getMaxRefreshRate(activity)) : parseIntOrDefault(ItemSettingsSelector.getVncRefreshRateValue(MainSettingsManager.getVncRefreshRate(context)), 60));

                params += shellQuote(vncParams);
            }

            params += " -monitor vc";
        } else if (MainSettingsManager.getVmUi(context).equals("SPICE")) {
            // SPICE has no ticketing here, so it must not listen on every interface: that would
            // give anyone on the network an unauthenticated console.
            params += "-spice port=6999,disable-ticketing=on,addr=127.0.0.1";
        } else if (MainSettingsManager.getVmUi(context).equals("X11")) {
            params += "-display ";
            params += MainSettingsManager.getUseSdl(context) ? "sdl" : "gtk";
            if (SettingsData.opengl(context)) params += ",gl=on";
            params += " -monitor ";
            params += MainSettingsManager.getRunQemuWithXterm(context) ? "stdio" : "vc";
        }

        return params;
    }

    public static String removeDisplayParams(String params) {
        if (params == null) return "";
        return collapseSpaces(params
                .replaceAll("(?<=\\s|^)-object\\s+secret,id=vncpass(?:,[A-Za-z-]+=(?:'(?:[^']|'\\\\'')*'|\"[^\"]*\"|[^,\\s]*))*", "")
                .replaceAll("(?<=\\s|^)-vnc\\s+" + SHELL_WORD, "")
                .replaceAll("(?<=\\s|^)-monitor\\s+" + SHELL_WORD, "")
                .replaceAll("(?<=\\s|^)-display\\s+" + SHELL_WORD, "")
                .replaceAll("(?<=\\s|^)-spice\\s+" + SHELL_WORD, ""));
    }

    /**
     * Extracts the firmware for the VM being started, driven by its own configuration
     * (architecture, UEFI and default-BIOS flags).
     *
     * @return true when the required firmware files are present afterwards
     */
    public static boolean extractFirmware(Context context) {
        return vmConfigs != null && FirmwareManager.extract(context, vmConfigs);
    }
}
