package com.vectras.vm.manager;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Architecture-aware QEMU device choices.
 *
 * <p>The device picker lists a single set of names shared by every architecture. Some of those
 * models only exist in the x86 QEMU builds (for example {@code virtio-vga} is not compiled into
 * qemu-system-aarch64). Handing such a model to the ARM64 binary makes QEMU exit before the
 * guest starts ("'virtio-vga' is not a valid device model name"), so the selected value is
 * mapped to a device that the target build actually provides.</p>
 *
 * <p>This class has no Android dependencies so the mapping can be unit tested on the JVM.</p>
 */
public final class QemuDevicePolicy {
    public static final String ARM64 = "ARM64";
    public static final String PPC = "PPC";
    public static final String X86_64 = "X86_64";
    public static final String I386 = "I386";

    /** Selector sentinel for "no display device" (ListManager.NONE_VALUE). */
    public static final String NONE_VALUE = "-1";

    public static final String VIRTIO_GPU_PCI = "virtio-gpu-pci";
    public static final String RAMFB = "ramfb";
    public static final String INTEL_HDA = "intel-hda";

    /** PCI/VGA display models whose device is not built into qemu-system-aarch64 / qemu-system-ppc. */
    private static final Set<String> X86_ONLY_VGA = new HashSet<>(Arrays.asList(
            "virtio-vga",
            "vmware-svga",
            "qxl-vga"
    ));

    /** ISA/legacy sound cards whose devices do not exist on the ARM64 virt machine. */
    private static final Set<String> LEGACY_ISA_SOUND = new HashSet<>(Arrays.asList(
            "cs4231a",
            "sb16",
            "adlib"
    ));

    private QemuDevicePolicy() {
    }

    public static boolean isArm64(String arch) {
        return ARM64.equals(arch);
    }

    private static boolean isNonX86(String arch) {
        return ARM64.equals(arch) || PPC.equals(arch);
    }

    /**
     * ARM64's virt machine does not create the PC-style default USB controller that {@code -usb}
     * relied on. USB input/storage devices need an explicit PCI xHCI controller there.
     */
    public static boolean needsUsbController(String arch) {
        return isArm64(arch);
    }

    /**
     * Resolves a selected graphics device value for the architecture.
     * Empty stays empty on x86 (QEMU default), but becomes virtio-gpu-pci on ARM64 so the VM has
     * a working display device; x86-only cards fall back to virtio-gpu-pci on non-x86 targets.
     */
    public static String resolveGraphics(String arch, String selected) {
        String value = selected == null ? "" : selected.trim();
        if (NONE_VALUE.equals(value)) return NONE_VALUE;

        if (isNonX86(arch)) {
            if (X86_ONLY_VGA.contains(value)) return VIRTIO_GPU_PCI;
            if (value.isEmpty() && isArm64(arch)) return VIRTIO_GPU_PCI;
        }
        return value;
    }

    /** Builds the QEMU graphics option fragment for the given architecture and picker value. */
    public static String graphicsQemuArgs(String arch, String selected) {
        String value = resolveGraphics(arch, selected);
        if (value.isEmpty()) return "";
        if (NONE_VALUE.equals(value)) return " -vga none";
        return " -device " + value;
    }

    /**
     * Resolves a sound card value. The ARM64 QEMU build has no ISA bus, so legacy ISA models
     * (cs4231a, sb16, adlib) are replaced with the PCI Intel HDA controller the virt machine supports.
     */
    public static String resolveSound(String arch, String selected) {
        String value = selected == null ? "" : selected.trim();
        if (isArm64(arch) && LEGACY_ISA_SOUND.contains(value)) return INTEL_HDA;
        return value;
    }

    /** Intel HDA controllers need a matching hda-duplex codec device. */
    public static boolean needsHdaCodec(String resolvedSound) {
        return resolvedSound != null && resolvedSound.contains("intel-hda");
    }

    /**
     * Builds the input device fragment. On x86 the legacy {@code -usb} switch enables the PC's
     * default controller; on ARM64 an explicit qemu-xhci controller is added and every USB
     * device is attached to its bus. {@code hasUsbInExtra} is the old "user already passed -usb"
     * suppression, which does not apply on ARM64.
     */
    public static String inputQemuArgs(String arch, String mouse, String keyboard, boolean hasUsbInExtra) {
        boolean hasMouse = mouse != null && !mouse.isEmpty();
        boolean hasKeyboard = keyboard != null && !keyboard.isEmpty();
        if (!hasMouse && !hasKeyboard) return "";

        StringBuilder args = new StringBuilder();
        if (needsUsbController(arch)) {
            String controllerId = "usbinput0";
            args.append(" -device qemu-xhci,id=").append(controllerId);
            if (hasMouse) {
                args.append(" -device ").append(mouse)
                        .append(",bus=").append(controllerId).append(".0");
            }
            if (hasKeyboard) {
                args.append(" -device ").append(keyboard)
                        .append(",bus=").append(controllerId).append(".0");
            }
            return args.toString();
        }

        if (!hasUsbInExtra) args.append(" -usb");
        if (hasMouse) args.append(" -device ").append(mouse);
        if (hasKeyboard) args.append(" -device ").append(keyboard);
        return args.toString();
    }
}
