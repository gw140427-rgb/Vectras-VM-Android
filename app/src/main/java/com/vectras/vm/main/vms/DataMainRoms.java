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

    // Source document behind each slot when the copy mode stored a copy of it (the value is
    // CreatorUtils.sourceKey(): a canonical path or the document uri). Without it a copied
    // drive only knows its own copy, so the same image could be picked into a second slot.
    // Empty means the slot points at the file itself or the source of an older copy is unknown.
    public String driveSource = "";
    public String hd1Source = "";
    public String cdromSource = "";
    public String cdrom1Source = "";
    public String fdaSource = "";
    public String fdbSource = "";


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

    // Id of the OS preset last applied in the creator (see VmPresets). Empty means none.
    public String preset = "";

    // Deprecated
    @Deprecated
    public int qmpPort;

    /**
     * Gson writes an explicit JSON null over the "" field defaults, so a config read from disk can
     * carry null strings and crash the first isEmpty()/contains() call. Call this right after
     * deserializing (and before touching string fields of a config from any other source).
     */
    public void normalizeStrings() {
        if (vmID == null) vmID = "";
        if (itemArch == null) itemArch = "";
        if (itemIcon == null) itemIcon = "";
        if (itemName == null) itemName = "";
        if (itemPath == null) itemPath = "";
        if (hd1 == null) hd1 = "";
        if (imgCdrom == null) imgCdrom = "";
        if (cdrom1 == null) cdrom1 = "";
        if (fda == null) fda = "";
        if (fdb == null) fdb = "";
        if (driveSource == null) driveSource = "";
        if (hd1Source == null) hd1Source = "";
        if (cdromSource == null) cdromSource = "";
        if (cdrom1Source == null) cdrom1Source = "";
        if (fdaSource == null) fdaSource = "";
        if (fdbSource == null) fdbSource = "";
        if (bootSnapshot == null) bootSnapshot = "";
        if (itemExtra == null) itemExtra = "";
        if (preset == null) preset = "";
    }
}
