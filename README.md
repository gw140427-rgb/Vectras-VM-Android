<div align="center">
  <img src="resources/neovm-icon.png" alt="NeoVM logo" width="128" />
</div>

# 🌱 NeoVM

### A lightweight personal fork of Vectras VM for Android

NeoVM is a personal, de-bloated fork of the open-source
[Vectras VM](https://github.com/xoureldeen/Vectras-VM-Android) project, maintained in
[this repository](https://github.com/gw140427-rgb/Vectras-VM-Android). It is **not** the
upstream Vectras VM app and it is not affiliated with the upstream project: downloads,
releases and bug reports for NeoVM live here, and the app never updates itself from the
upstream release channel.

Compared with upstream, NeoVM removes the ROM store, the software store and the
promotional links, is rebranded, and fixes a number of bugs in VM creation, VM launch
and QEMU process cleanup. It also adds snapshots, automatic boot, SSH port forwarding
and UEFI/TPM (via `swtpm`) support where the installed QEMU package provides it. Local
virtual machines (`.cvbi` packages, ISO/disk images), the built-in X11/Termux:X11
display, VNC and the terminal work as they did upstream.

[![Latest release](https://img.shields.io/github/v/release/gw140427-rgb/Vectras-VM-Android)](https://github.com/gw140427-rgb/Vectras-VM-Android/releases)
[![Android](https://img.shields.io/badge/Android-6.0%2B-3DDC84?logo=android&logoColor=white)](#-device-compatibility)
[![License: GPL v2](https://img.shields.io/badge/License-GPL_v2-blue.svg)](LICENSE)

NeoVM is a QEMU-based virtual machine app for Android. Create and manage virtual
machines, import prepared ROM packages, and experiment with guest operating systems
from your phone or tablet.

## 📑 Contents

- [Features](#-features)
- [Device compatibility](#-device-compatibility)
- [Installation](#-installation)
- [First-time setup](#-first-time-setup)
- [ROMs and software](#-roms-and-software)
- [Online resources](#-online-resources)
- [Build from source](#-build-from-source)
- [Issues and contributions](#-issues-and-contributions)
- [License and policies](#-license-and-policies)
- [Acknowledgements](#-acknowledgements)

## ✨ Features

- Create and configure QEMU virtual machines, including their memory, storage, and boot media.
- Import and export `.cvbi` ROM packages, or use your own disk images and installation media.
- Take and restore VM snapshots, and boot a VM automatically.
- Forward SSH to the guest and use UEFI firmware with TPM 2.0 (`swtpm`) where supported.
- Use the bundled bootstrap and Alpine Linux environment through PROOT, with an integrated terminal.
- Choose an online QEMU package or supply a compatible local archive when available.
- Use supported graphics options, including 3dfx with a suitable QEMU build and guest configuration.

There is no built-in ROM store or software store: bring your own disk images,
installation media and `.cvbi` packages.

The QEMU version depends on the package you install; it is not fixed by the APK version.

## 📱 Device Compatibility

Works fine on devices manufactured in 2021 or later and devices equipped with Snapdragon 855 CPU or better. You can try running NeoVM on unsupported devices, but stability and support cannot be guaranteed. The table below is inherited from upstream testing:

| Brands       | Compatibility status |
| ------------ | -------------------- |
| Samsung      | ⭐⭐⭐⭐⭐         |
| Google Pixel | ⭐⭐⭐⭐⭐         |
| Xiaomi       | ⭐⭐⭐⭐⭐         |
| Redmi        | ⭐⭐⭐⭐⭐         |
| Poco         | ⭐⭐⭐⭐⭐         |
| ZTE          | ⭐⭐⭐⭐           |
| RedMagic     | ⭐⭐⭐⭐           |
| Oppo         | ⭐⭐⭐              |
| Realme       | ⭐⭐⭐              |
| OnePlus      | ⭐⭐                |
| vivo         | ⭐⭐                |
| IQOO         | ⭐⭐                |
| Huawei       | ⭐                   |
| Honor        | ⭐                   |

### ⚡ Minimum System Requirements
- Android 6.0 and up.
- 3GB RAM (1GB of free RAM).
- A good processor.

### 💡 Recommended System Requirements
- Android 8.1 and up.
- 8GB RAM (3GB of free RAM).
- CPU and Android OS support 64-bit.
- Snapdragon 855 CPU or better.
- Integrated or removable cooling system (if running operating systems from 2010 to present).
> [!TIP]
> If the OS you are trying to emulate crashes, try using an older version.

## 📥 Installation

Download a NeoVM APK from this repository's
[GitHub Releases page](https://github.com/gw140427-rgb/Vectras-VM-Android/releases).
Do not install an upstream Vectras VM APK over NeoVM (or the other way around): they
are different builds, and NeoVM does not check the upstream update channel.

1. Choose the APK matching your Android device's CPU architecture, or choose `universal` if you are unsure.
2. Allow installation from the app you use to open the APK when Android asks.
3. Install NeoVM and open it to complete the first-time setup below.

Release filenames currently follow this pattern: `vectras-vm-github-<architecture>-<versionCode>.apk`.

| APK architecture | Package |
| --- | --- |
| Universal | `vectras-vm-github-universal-<versionCode>.apk` |
| ARM64 | `vectras-vm-github-arm64-v8a-<versionCode>.apk` |
| ARM 32-bit | `vectras-vm-github-armeabi-v7a-<versionCode>.apk` |
| x86 | `vectras-vm-github-x86-<versionCode>.apk` |
| x86-64 | `vectras-vm-github-x86_64-<versionCode>.apk` |

`versionCode` is the numeric build identifier, not the dotted app version. The APK architecture describes your Android device, not the architecture of the guest operating system you want to run.

## 🚀 First-time setup

NeoVM uses the bootstrap and Alpine Linux environment bundled in the APK. The app extracts this environment during setup, then installs QEMU using the path for your device architecture.

**The 3dfx-patched QEMU builds are currently available only for ARM64 (`arm64-v8a`) and x86_64.** ARMv7 (`armeabi-v7a`) and 32-bit x86 use standard official QEMU packages from Alpine, without the 3dfx modification, when their archive links in `setupfiles.json` are empty.

When prompted, choose one of the two QEMU setup options:

- **Online QEMU:** fetch the download configuration and download the package specified for your device architecture. An internet connection and an available package link are required.
- **Select QEMU:** choose a compatible QEMU `.tar.gz` archive already saved on your device, for example in Downloads. Use a package intended for your device architecture and the bundled Alpine environment.

Allow extraction and setup to finish before starting a virtual machine. Keep enough free storage for the extracted environment, the QEMU package, and your guest disks.

## 💿 ROMs and software

NeoVM has no ROM store or software store. Import a `.cvbi` file that you have
downloaded or exported yourself, or create a custom virtual machine from your own disk
image or installation media and configure the guest architecture, memory, drives, and
boot settings. Attach installation ISOs as CD/DVD media in the virtual machine
configuration when appropriate.

Back up important guest disks and exported packages before changing their configuration or replacing files. Only download and use operating systems and software that you are authorized to use.

## 🌐 Online resources

NeoVM does not fetch app updates, a ROM catalog or a software catalog from the
upstream project. The one piece of upstream metadata it still reads is the QEMU setup
configuration (`setupfiles.json` in the upstream
[`vectras-vm-bucket`](https://github.com/xoureldeen/vectras-vm-bucket/tree/main/web/data)
repository), which tells the first-time setup where to download the QEMU package for
your device architecture. Downloadable QEMU archives are separate assets linked from
that file. If you prefer not to use it, choose **Select QEMU** during setup and supply
a compatible local archive instead.

## 🔧 Build from source

### 📋 Requirements

- Android Studio with Gradle JDK set to **Java 21**.
- Android SDK Platform **37** and Build Tools **36.1.0**.
- Android NDK **27.3.13750724** and CMake **3.22.1**.
- The repository's Gradle wrapper; it currently selects **Gradle 9.6.1**.

### 🧩 Android Studio

1. Clone [this repository](https://github.com/gw140427-rgb/Vectras-VM-Android) and open its root directory in Android Studio.
2. Install the required SDK components and select Java 21 as the Gradle JDK.
3. Sync the project with Gradle.
4. Run `:app:assembleRelease` from the Gradle tool window's **Execute Gradle Task** action. For a debug build, run `:app:assembleDebug` instead.

Release builds produce a universal APK and the four architecture-specific APKs listed above in `app/build/outputs/apk/release/`. The universal debug APK is named `app-debug.apk` and is written to `app/build/outputs/apk/debug/`.

### 💻 Command line

With Java 21 configured in your environment, use the wrapper from the repository root:

```powershell
# Windows
.\gradlew.bat :app:assembleRelease
```

```sh
# Linux / macOS
./gradlew :app:assembleRelease
```

When distributing your own builds, configure your own release signing key and keep its credentials private. Preserve the project's license notices and the licenses of bundled components.

## 🤝 Issues and contributions

- [Report a bug or request a feature](https://github.com/gw140427-rgb/Vectras-VM-Android/issues) in this repository. Please do not report NeoVM issues to the upstream project.

Bug reports are most useful when they include the app version, device model, Android version, APK architecture, installed QEMU version, relevant VM settings, and steps to reproduce the issue. Remove personal information from logs before sharing them.

## 📜 License and policies

NeoVM is a fork of Vectras VM and, like the upstream project, is distributed under the
[GNU General Public License v2](LICENSE). Third-party components and guest software
remain subject to their own licenses.

Read the [Terms of Service](TERMSOFSERVICE.md) and [Privacy Policy](PRIVACYANDPOLICY.md). Both documents are also accessible from the app's About screen.

## 💖 Acknowledgements

NeoVM exists because of the upstream [Vectras VM](https://github.com/xoureldeen/Vectras-VM-Android)
project and its contributors. Special thanks to **AnbBui2004** for his code
contributions and for the time he spent maintaining the upstream GitHub Community
Version.

Thanks also to the projects and contributors whose work makes NeoVM possible:

- [QEMU](https://github.com/qemu/qemu)
- [QEMU 3dfx patches](https://github.com/kjliew/qemu-3dfx)
- [Alpine Linux](https://www.alpinelinux.org/)
- [PROOT](https://proot-me.github.io/)
- [Termux](https://github.com/termux)
- [Mesa for Android Container](https://github.com/lfdevs/mesa-for-android-container)
- [Glide](https://github.com/bumptech/glide)
- [Gson](https://github.com/google/gson)
- [OkHttp](https://github.com/square/okhttp)
- [ZoomImageView](https://github.com/k1slay/ZoomImageView)
