package com.vectras.vm.setupwizard;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class QemuSetupPolicyTest {
    @Test
    public void arm32AndX86UseAlpinePackagesOnlyForEmptyLinks() {
        assertTrue(QemuSetupPolicy.usesAlpinePackages("armeabi-v7a", ""));
        assertTrue(QemuSetupPolicy.usesAlpinePackages("armeabi", ""));
        assertTrue(QemuSetupPolicy.usesAlpinePackages("x86", "  "));
    }

    @Test
    public void sixtyFourBitAndUnknownAbisKeepArchiveSetup() {
        assertFalse(QemuSetupPolicy.usesAlpinePackages("arm64-v8a", ""));
        assertFalse(QemuSetupPolicy.usesAlpinePackages("x86_64", ""));
        assertFalse(QemuSetupPolicy.usesAlpinePackages("riscv64", ""));
        assertFalse(QemuSetupPolicy.usesAlpinePackages(null, ""));
    }

    @Test
    public void populatedMissingAndInvalidLinksNeverUseAlpinePackages() {
        for (String abi : new String[]{"armeabi-v7a", "armeabi", "x86", "arm64-v8a", "x86_64"}) {
            assertFalse(QemuSetupPolicy.usesAlpinePackages(abi, "https://example.com/qemu.tar.gz"));
            assertFalse(QemuSetupPolicy.usesAlpinePackages(abi, null));
            assertFalse(QemuSetupPolicy.usesAlpinePackages(abi, "not-a-url"));
        }
    }

    @Test
    public void abiMapsToTheCorrectManifestKey() {
        org.junit.Assert.assertEquals("aarch64", QemuSetupPolicy.manifestKey("arm64-v8a"));
        org.junit.Assert.assertEquals("armhf", QemuSetupPolicy.manifestKey("armeabi-v7a"));
        org.junit.Assert.assertEquals("armhf", QemuSetupPolicy.manifestKey("armeabi"));
        org.junit.Assert.assertEquals("amd64", QemuSetupPolicy.manifestKey("x86_64"));
        org.junit.Assert.assertEquals("x86", QemuSetupPolicy.manifestKey("x86"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownAbiDoesNotSelectAnUnrelatedDownload() {
        QemuSetupPolicy.manifestKey("riscv64");
    }

    @Test
    public void packageListIncludesAllAppEnginesToolsAndModules() {
        Set<String> packages = new HashSet<>(Arrays.asList(QemuSetupPolicy.ALPINE_QEMU_PACKAGES.split(" ")));
        for (String required : new String[]{"qemu", "qemu-img", "qemu-tools", "qemu-modules",
                "qemu-system-i386", "qemu-system-x86_64", "qemu-system-aarch64", "qemu-system-ppc", "tigervnc"}) {
            assertTrue("Missing package: " + required, packages.contains(required));
        }
    }

    @Test
    public void acceptsBothNeoVmAndLegacyVectrasBootstrapFileNames() {
        for (String abi : new String[]{"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}) {
            assertTrue(abi, QemuSetupPolicy.isAcceptedBootstrapFile("neovm-bootstrap-" + abi + ".tar.gz", abi));
            assertTrue(abi, QemuSetupPolicy.isAcceptedBootstrapFile("vectras-vm-" + abi + ".tar.gz", abi));
        }
        assertTrue(QemuSetupPolicy.isAcceptedBootstrapFile("  NeoVM-Bootstrap-ARM64-V8A.TAR.GZ ", "arm64-v8a"));
    }

    @Test
    public void rejectsOtherAbiAndNonArchiveNames() {
        assertFalse(QemuSetupPolicy.isAcceptedBootstrapFile("neovm-bootstrap-x86_64.tar.gz", "arm64-v8a"));
        assertFalse(QemuSetupPolicy.isAcceptedBootstrapFile("vectras-vm-armeabi-v7a.tar.gz", "arm64-v8a"));
        assertFalse(QemuSetupPolicy.isAcceptedBootstrapFile("neovm-bootstrap-arm64-v8a.zip", "arm64-v8a"));
        assertFalse(QemuSetupPolicy.isAcceptedBootstrapFile("neovm-bootstrap-arm64-v8a.tar", "arm64-v8a"));
        assertFalse(QemuSetupPolicy.isAcceptedBootstrapFile(null, "arm64-v8a"));
        assertFalse(QemuSetupPolicy.isAcceptedBootstrapFile("", "arm64-v8a"));
    }

    @Test
    public void acceptsRenamedArchiveWhenItDoesNotNameAnotherAbi() {
        assertTrue(QemuSetupPolicy.isAcceptedBootstrapFile("QEMU (1).tar.gz", "arm64-v8a"));
        assertFalse(QemuSetupPolicy.isAcceptedBootstrapFile("QEMU x86.tar.gz", "arm64-v8a"));
    }

    @Test
    public void assetsAbiPicksFirstSupportedAbi() {
        org.junit.Assert.assertEquals("arm64-v8a",
                QemuSetupPolicy.assetsAbi(new String[]{"armeabi", "arm64-v8a", "armeabi-v7a"}));
        org.junit.Assert.assertEquals("x86_64",
                QemuSetupPolicy.assetsAbi(new String[]{"x86_64"}));
        org.junit.Assert.assertEquals("riscv64",
                QemuSetupPolicy.assetsAbi(new String[]{"riscv64"}));
        org.junit.Assert.assertEquals("", QemuSetupPolicy.assetsAbi(null));
    }

    @Test
    public void thirtyTwoBitQemuUsesPinnedLegacyAlpinePackages() {
        for (String abi : new String[]{"armeabi-v7a", "x86"}) {
            String packages = QemuSetupPolicy.alpineQemuPackages(abi);
            assertTrue(packages.contains("qemu=8.1.5-r0"));
            assertTrue(packages.contains("qemu-system-x86_64"));
            assertTrue(packages.contains("qemu-system-aarch64"));
            assertTrue(packages.contains("qemu-modules"));
            String repos = QemuSetupPolicy.alpineQemuRepositoryArgs(abi);
            assertTrue(repos.contains("v3.19/main"));
            assertTrue(repos.contains("v3.19/community"));
        }
        org.junit.Assert.assertEquals(QemuSetupPolicy.ALPINE_QEMU_PACKAGES, QemuSetupPolicy.alpineQemuPackages("arm64-v8a"));
        org.junit.Assert.assertEquals("", QemuSetupPolicy.alpineQemuRepositoryArgs("arm64-v8a"));
        org.junit.Assert.assertEquals("", QemuSetupPolicy.alpineQemuRepositoryArgs("x86_64"));
    }
}
