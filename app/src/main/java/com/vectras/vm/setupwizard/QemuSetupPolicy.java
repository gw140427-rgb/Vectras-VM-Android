package com.vectras.vm.setupwizard;

import java.util.Locale;

/** Selects the QEMU source for the ABI of the bundled Alpine environment. */
final class QemuSetupPolicy {
    /** ABIs that have a bundled bootstrap asset (app/src/main/assets/bootstrap/{abi}.tar). */
    static final String[] ASSET_ABIS = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"};
    /** Current NeoVM archive name and the legacy Vectras name kept for compatibility. */
    static final String[] BOOTSTRAP_PREFIXES = {"neovm-bootstrap-", "vectras-vm-"};
    // apk resolves the matching firmware, shared libraries, and module dependencies.
    static final String ALPINE_QEMU_PACKAGES = "qemu qemu-img qemu-tools qemu-modules"
            + " qemu-system-i386 qemu-system-x86_64 qemu-system-aarch64 qemu-system-ppc"
            // Provides vncpasswd for the existing VNC setup step.
            + " tigervnc";

    // Alpine 3.25 no longer builds qemu-system-* (or qemu-modules / qemu-audio-sdl) for the
    // 32-bit x86 and armv7 repositories: QEMU 11 dropped 32-bit hosts. The last 32-bit build
    // is QEMU 8.1.5 in the frozen Alpine 3.19 repositories; installing it alongside the 3.25
    // rootfs was verified with apk's solver for both x86 and armv7. Pin the three packages that
    // also exist in 3.25 so the solver cannot mix 8.1.5 emulators with 11.x helper/data files.
    static final String ALPINE_QEMU_PACKAGES_32BIT = "qemu=8.1.5-r0 qemu-img=8.1.5-r0"
            + " qemu-tools=8.1.5-r0 qemu-modules qemu-system-i386 qemu-system-x86_64"
            + " qemu-system-aarch64 qemu-system-ppc tigervnc";
    static final String ALPINE_LEGACY_REPOSITORIES =
            "--repository https://dl-cdn.alpinelinux.org/alpine/v3.19/main"
                    + " --repository https://dl-cdn.alpinelinux.org/alpine/v3.19/community";

    private QemuSetupPolicy() {
    }

    static boolean is32BitAbi(String abi) {
        return "armeabi-v7a".equals(abi) || "armeabi".equals(abi) || "x86".equals(abi);
    }

    static boolean usesAlpinePackages(String abi, String manifestUrl) {
        // Missing/invalid metadata or a failed request must not count as an empty link.
        return is32BitAbi(abi) && manifestUrl != null && manifestUrl.trim().isEmpty();
    }

    static boolean isSupportedAssetAbi(String abi) {
        if (abi == null) return false;
        for (String supported : ASSET_ABIS) {
            if (supported.equals(abi)) return true;
        }
        return false;
    }

    /** First device ABI that actually has a bundled bootstrap asset. */
    static String assetsAbi(String[] supportedAbis) {
        if (supportedAbis != null) {
            for (String abi : supportedAbis) {
                if (isSupportedAssetAbi(abi)) return abi;
            }
            if (supportedAbis.length > 0 && supportedAbis[0] != null) return supportedAbis[0];
        }
        return "";
    }

    /**
     * Accepts both the NeoVM bootstrap name (neovm-bootstrap-{abi}.tar.gz) and the legacy
     * Vectras name (vectras-vm-{abi}.tar.gz), plus renamed archives that do not name a
     * different ABI. The archive content itself is still checked by TarUtils.isAllowExtract().
     */
    static boolean isAcceptedBootstrapFile(String fileName, String abi) {
        if (fileName == null) return false;
        String name = fileName.trim().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".tar.gz")) return false;

        if (abi != null && !abi.isEmpty()) {
            String lowerAbi = abi.toLowerCase(Locale.ROOT);
            for (String prefix : BOOTSTRAP_PREFIXES) {
                if (name.endsWith(prefix + lowerAbi + ".tar.gz")) return true;
            }
            if (name.endsWith(lowerAbi + ".tar.gz")) return true;
            for (String other : ASSET_ABIS) {
                if (!other.equals(lowerAbi) && name.contains(other)) return false;
            }
        }
        return true;
    }

    static String alpineQemuPackages(String abi) {
        return is32BitAbi(abi) ? ALPINE_QEMU_PACKAGES_32BIT : ALPINE_QEMU_PACKAGES;
    }

    /** Extra "apk add" repository options needed for the 32-bit QEMU package set. */
    static String alpineQemuRepositoryArgs(String abi) {
        return is32BitAbi(abi) ? " " + ALPINE_LEGACY_REPOSITORIES : "";
    }

    static String manifestKey(String abi) {
        if ("arm64-v8a".equals(abi)) return "aarch64";
        if ("armeabi-v7a".equals(abi) || "armeabi".equals(abi)) return "armhf";
        if ("x86_64".equals(abi)) return "amd64";
        if ("x86".equals(abi)) return "x86";
        throw new IllegalArgumentException("Unsupported QEMU setup ABI: " + abi);
    }
}
