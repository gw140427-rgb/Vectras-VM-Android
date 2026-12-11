package com.vectras.vm.main.vms;

import com.google.gson.annotations.SerializedName;

public class DataMainRoms {
    public String vmID = "";

    @SerializedName(
            value = "arch",
            alternate = { "imgArch" }
    )
    public String itemArch = "";

    // Personalize

    @SerializedName(
            value = "icon",
            alternate = { "imgIcon" }
    )
    public String itemIcon = "";

    @SerializedName(
            value = "title",
            alternate = { "imgName" }
    )
    public String itemName = "";

    // Board
    public int machine;
    public boolean nvirt; // Nested virtualization

    public int cpu;
    public int cores;
    public int threads;

    public int memory;

    // Dummy devices

    public boolean battery;
    public boolean wifi;

    // Storage

    @SerializedName(
            value = "drive",
            alternate = { "imgPath" }
    )
    public String itemPath = "";

    public String hd1 = "";


    @SerializedName(
            value = "cdrom",
            alternate = { "imgCdrom" }
    )
    public String imgCdrom = "";

    public String cdrom1 = "";


    public String fda = "";

    public String fdb = "";


    public boolean sharedFolder;

    // Input devices

    public int mouse;

    public int keyboard;

    // Graphics

    public int graphicCard;

    // Network

    public int networkCard;

    // Sound

    public int soundCard;

    // Firmware

    public int bootFrom;

    public boolean isShowBootMenu;

    public boolean isUseLocalTime = true;

    public boolean isUseUefi;

    public boolean isUseDefaultBios = true;

    // TPM 2.0 through swtpm. Only used when the build actually contains the binary.
    public boolean tpm;

    // Name of a qcow2 internal snapshot to load at boot (-loadvm). Empty means a normal boot.
    public String bootSnapshot = "";

    // Per VM power features

    public boolean sshForward;

    public int sshPort;

    // Acceleration

    public int accel;

    // Advanced

    @SerializedName(
            value = "qemu",
            alternate = { "imgExtra" }
    )
    public String itemExtra = "";

    // Deprecated

    @Deprecated
    public int qmpPort;
}
