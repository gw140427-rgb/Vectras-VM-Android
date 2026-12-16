package com.vectras.vm.setupwizard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class ProotEnvTest {
    private static final File FILES_DIR = new File("/data/user/0/com.vectras.vm/files");

    @Test
    public void applyPrependsAppLibraryDirAndSetsLoaderAndTmpPaths() {
        Map<String, String> env = new HashMap<>();
        env.put("LD_LIBRARY_PATH", "/system/lib64");

        ProotEnv.apply(env, FILES_DIR);

        assertEquals("/data/user/0/com.vectras.vm/files/usr/lib:/system/lib64", env.get("LD_LIBRARY_PATH"));
        assertEquals("/data/user/0/com.vectras.vm/files/usr/libexec/proot/loader", env.get("PROOT_LOADER"));
        assertEquals("/data/user/0/com.vectras.vm/files/usr/libexec/proot/loader32", env.get("PROOT_LOADER_32"));
        assertEquals("/data/user/0/com.vectras.vm/files/usr/tmp", env.get("PROOT_TMP_DIR"));
    }

    @Test
    public void applySetsLibraryPathWhenNoneExisted() {
        Map<String, String> env = new HashMap<>();
        ProotEnv.apply(env, FILES_DIR);
        assertEquals("/data/user/0/com.vectras.vm/files/usr/lib", env.get("LD_LIBRARY_PATH"));
    }

    @Test
    public void libraryPathDoesNotDuplicateTheAppLibraryDir() {
        String lib = "/data/user/0/com.vectras.vm/files/usr/lib";
        assertEquals(lib + ":/system/lib64", ProotEnv.libraryPathValue(FILES_DIR, lib + ":/system/lib64"));
        assertEquals(lib + ":/system/lib64", ProotEnv.libraryPathValue(FILES_DIR, "/system/lib64:" + lib));
        assertEquals(lib, ProotEnv.libraryPathValue(FILES_DIR, ""));
        assertEquals(lib, ProotEnv.libraryPathValue(FILES_DIR, null));
    }

    @Test
    public void applyToListReplacesExistingEntriesAndKeepsOtherVariables() {
        List<String> env = new ArrayList<>(Arrays.asList(
                "PATH=/usr/bin",
                "LD_LIBRARY_PATH=/system/lib",
                "PROOT_LOADER=/old/loader",
                "HOME=/root"
        ));

        ProotEnv.applyToList(env, FILES_DIR);

        int libraryEntries = 0;
        int loaderEntries = 0;
        for (String entry : env) {
            if (entry.startsWith("LD_LIBRARY_PATH=")) {
                libraryEntries++;
                assertEquals("LD_LIBRARY_PATH=/data/user/0/com.vectras.vm/files/usr/lib:/system/lib", entry);
            }
            if (entry.startsWith("PROOT_LOADER=")) {
                loaderEntries++;
                assertEquals("PROOT_LOADER=/data/user/0/com.vectras.vm/files/usr/libexec/proot/loader", entry);
            }
            assertFalse(entry.contains("/old/loader"));
        }
        assertEquals(1, libraryEntries);
        assertEquals(1, loaderEntries);
        assertTrue(env.contains("PATH=/usr/bin"));
        assertTrue(env.contains("HOME=/root"));
        assertTrue(env.contains("PROOT_LOADER_32=/data/user/0/com.vectras.vm/files/usr/libexec/proot/loader32"));
        assertTrue(env.contains("PROOT_TMP_DIR=/data/user/0/com.vectras.vm/files/usr/tmp"));
    }

    @Test
    public void trailingSlashInFilesDirIsNormalized() {
        Map<String, String> env = new HashMap<>();
        ProotEnv.apply(env, new File("/data/user/0/com.vectras.vm/files/"));
        assertEquals("/data/user/0/com.vectras.vm/files/usr/lib", env.get("LD_LIBRARY_PATH"));
    }
}
