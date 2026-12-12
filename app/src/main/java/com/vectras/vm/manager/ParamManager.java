package com.vectras.vm.manager;

import java.util.regex.Pattern;

/**
 * Detects options the user already put in the extra QEMU parameters, so the generated command
 * line does not add a second, conflicting one. QEMU accepts each of these as "-opt value",
 * "-opt=value" and "--opt=value", and the short forms also take an attached value ("-m2048");
 * only the spaced form used to be recognised, so the other forms got a duplicate default added.
 */
public class ParamManager {
    public static boolean hasMachine(String param) {
        if (param == null) return false;
        // -M virt, -M=virt, -machine virt, --machine=virt
        return Pattern.compile("(?<![\\w-])--?(?:M|machine)(?:\\s+|=)[a-zA-Z0-9._-]+").matcher(param).find();
    }

    public static boolean hasCpu(String param) {
        if (param == null) return false;
        // -cpu host, -cpu=host, --cpu=host (flags after commas may carry + and =)
        return Pattern.compile("(?<![\\w-])--?cpu(?:\\s+|=)[a-zA-Z0-9_,=+-]+").matcher(param).find();
    }

    public static boolean hasSmp(String param) {
        if (param == null) return false;
        // -smp 4, -smp=4, --smp=4, -smp4, -smp 4,cores=2
        return Pattern.compile("(?<![\\w-])--?smp(?:(?:\\s+|=)[a-zA-Z0-9,=]+|\\d[a-zA-Z0-9,=]*)").matcher(param).find();
    }

    public static boolean hasMemory(String param) {
        if (param == null) return false;
        // -m 2048, -m=2048, --m=2048, -m2048, -m 2G, -m size=2048.
        // The character after "m" must start the value, so -machine/-monitor do not match.
        return Pattern.compile("(?<![\\w-])--?m(?:\\s+|=)?(?:size=)?\\d+[a-zA-Z]*").matcher(param).find();
    }

    public static boolean hasUsb(String param) {
        if (param == null) return false;
        return Pattern.compile("(?<=^|\\s)-usb(?=$|\\s)").matcher(param).find();
    }
}
