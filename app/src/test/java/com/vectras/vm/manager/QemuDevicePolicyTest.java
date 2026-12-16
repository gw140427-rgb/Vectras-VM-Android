package com.vectras.vm.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class QemuDevicePolicyTest {

    @Test
    public void arm64NeverEmitsUnsupportedX86VgaModels() {
        String[] unsupported = {"virtio-vga", "qxl-vga", "vmware-svga"};
        for (String device : unsupported) {
            String args = QemuDevicePolicy.graphicsQemuArgs("ARM64", device);
            assertFalse(device + " must not reach qemu-system-aarch64: " + args, args.contains(device));
            assertEquals(" -device virtio-gpu-pci", args);
        }
    }

    @Test
    public void arm64DefaultGetsVirtioGpuPci() {
        assertEquals(" -device virtio-gpu-pci", QemuDevicePolicy.graphicsQemuArgs("ARM64", ""));
        assertEquals(" -device virtio-gpu-pci", QemuDevicePolicy.graphicsQemuArgs("ARM64", null));
    }

    @Test
    public void arm64KeepsSupportedDisplayChoices() {
        assertEquals(" -device virtio-gpu-pci", QemuDevicePolicy.graphicsQemuArgs("ARM64", "virtio-gpu-pci"));
        assertEquals(" -device ramfb", QemuDevicePolicy.graphicsQemuArgs("ARM64", "ramfb"));
        assertEquals(" -device bochs-display", QemuDevicePolicy.graphicsQemuArgs("ARM64", "bochs-display"));
        assertEquals(" -vga none", QemuDevicePolicy.graphicsQemuArgs("ARM64", "-1"));
    }

    @Test
    public void x86KeepsLegacyVgaChoicesAndDefault() {
        assertEquals(" -device virtio-vga", QemuDevicePolicy.graphicsQemuArgs("X86_64", "virtio-vga"));
        assertEquals(" -device qxl-vga", QemuDevicePolicy.graphicsQemuArgs("I386", "qxl-vga"));
        assertEquals("", QemuDevicePolicy.graphicsQemuArgs("X86_64", ""));
        assertEquals(" -vga none", QemuDevicePolicy.graphicsQemuArgs("X86_64", "-1"));
    }

    @Test
    public void ppcMapsUnsupportedX86VgaToVirtioGpuPci() {
        assertEquals(" -device virtio-gpu-pci", QemuDevicePolicy.graphicsQemuArgs("PPC", "virtio-vga"));
    }

    @Test
    public void arm64ReplacesLegacyIsaSoundCards() {
        assertEquals("intel-hda", QemuDevicePolicy.resolveSound("ARM64", "cs4231a"));
        assertEquals("intel-hda", QemuDevicePolicy.resolveSound("ARM64", "sb16"));
        assertEquals("intel-hda", QemuDevicePolicy.resolveSound("ARM64", "adlib"));
        assertTrue(QemuDevicePolicy.needsHdaCodec(QemuDevicePolicy.resolveSound("ARM64", "sb16")));
    }

    @Test
    public void arm64KeepsSupportedSoundCards() {
        assertEquals("intel-hda", QemuDevicePolicy.resolveSound("ARM64", "intel-hda"));
        assertEquals("ich9-intel-hda", QemuDevicePolicy.resolveSound("ARM64", "ich9-intel-hda"));
        assertEquals("ES1370", QemuDevicePolicy.resolveSound("ARM64", "ES1370"));
        assertEquals("virtio-sound-pci", QemuDevicePolicy.resolveSound("ARM64", "virtio-sound-pci"));
        assertEquals("", QemuDevicePolicy.resolveSound("ARM64", ""));
    }

    @Test
    public void x86KeepsLegacySoundCards() {
        assertEquals("sb16", QemuDevicePolicy.resolveSound("X86_64", "sb16"));
        assertFalse(QemuDevicePolicy.needsHdaCodec("sb16"));
    }

    @Test
    public void arm64UsbInputUsesExplicitXhciController() {
        String args = QemuDevicePolicy.inputQemuArgs("ARM64", "usb-tablet", "usb-kbd", false);
        assertEquals(" -device qemu-xhci,id=usbinput0"
                + " -device usb-tablet,bus=usbinput0.0"
                + " -device usb-kbd,bus=usbinput0.0", args);
        assertFalse(args.contains(" -usb "));
    }

    @Test
    public void arm64UsbInputWorksEvenWhenExtraParamsContainUsb() {
        String args = QemuDevicePolicy.inputQemuArgs("ARM64", "usb-mouse", "", true);
        assertEquals(" -device qemu-xhci,id=usbinput0 -device usb-mouse,bus=usbinput0.0", args);
    }

    @Test
    public void x86UsbInputKeepsLegacyUsbSwitch() {
        assertEquals(" -usb -device usb-tablet -device usb-kbd",
                QemuDevicePolicy.inputQemuArgs("X86_64", "usb-tablet", "usb-kbd", false));
        assertEquals(" -device usb-tablet -device usb-kbd",
                QemuDevicePolicy.inputQemuArgs("X86_64", "usb-tablet", "usb-kbd", true));
    }

    @Test
    public void noUsbDevicesProducesNoFragment() {
        assertEquals("", QemuDevicePolicy.inputQemuArgs("ARM64", "", "", false));
        assertEquals("", QemuDevicePolicy.inputQemuArgs("X86_64", "", "", false));
    }

    @Test
    public void selectedDeviceValuesAreTrimmedBeforeMatching() {
        assertEquals(" -device virtio-gpu-pci", QemuDevicePolicy.graphicsQemuArgs("ARM64", " virtio-vga "));
        assertEquals("intel-hda", QemuDevicePolicy.resolveSound("ARM64", " sb16 "));
        assertEquals("", QemuDevicePolicy.resolveSound("ARM64", "  "));
        assertEquals("", QemuDevicePolicy.resolveSound("ARM64", null));
    }
}
