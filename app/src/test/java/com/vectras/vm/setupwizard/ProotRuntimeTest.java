package com.vectras.vm.setupwizard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ProotRuntimeTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private File write(File file, String content) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create " + parent);
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    private File createRuntime(File filesDir) throws IOException {
        write(new File(filesDir, "usr/bin/proot"), "proot-binary");
        write(new File(filesDir, "usr/lib/libtalloc.so.2.5.0"), "talloc-2.5.0");
        write(new File(filesDir, "usr/lib/libandroid-shmem.so"), "shmem");
        write(new File(filesDir, "usr/libexec/proot/loader"), "loader");
        return filesDir;
    }

    @Test
    public void repairCopiesVersionedTallocWhenLibtallocSo2IsMissing() throws Exception {
        File filesDir = createRuntime(temporaryFolder.newFolder("files"));
        File proot = new File(filesDir, "usr/bin/proot");
        assertTrue(proot.setExecutable(false, false));

        assertFalse(ProotRuntime.isRuntimeReady(filesDir));
        assertTrue(ProotRuntime.isProotUsable(filesDir));
        assertTrue(ProotRuntime.repair(filesDir));

        File talloc = new File(filesDir, "usr/lib/libtalloc.so.2");
        assertTrue(talloc.isFile());
        assertEquals(new File(filesDir, "usr/lib/libtalloc.so.2.5.0").length(), talloc.length());
        assertTrue(proot.canExecute());
        assertTrue(new File(filesDir, "usr/tmp").isDirectory());
        assertTrue(ProotRuntime.isRuntimeReady(filesDir));
    }

    @Test
    public void repairKeepsAnExistingLibtallocSo2() throws Exception {
        File filesDir = createRuntime(temporaryFolder.newFolder("files2"));
        File talloc = write(new File(filesDir, "usr/lib/libtalloc.so.2"), "existing");
        assertTrue(ProotRuntime.repair(filesDir));
        assertEquals("existing", new String(java.nio.file.Files.readAllBytes(talloc.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void repairFailsWithoutLibandroidShmem() throws Exception {
        File filesDir = createRuntime(temporaryFolder.newFolder("files3"));
        assertTrue(new File(filesDir, "usr/lib/libandroid-shmem.so").delete());
        assertFalse(ProotRuntime.isProotUsable(filesDir));
        assertFalse(ProotRuntime.repair(filesDir));
        assertFalse(ProotRuntime.isRuntimeReady(filesDir));
    }

    @Test
    public void repairFailsWithoutProotBinary() throws Exception {
        File filesDir = createRuntime(temporaryFolder.newFolder("files4"));
        assertTrue(new File(filesDir, "usr/bin/proot").delete());
        assertFalse(ProotRuntime.hasProot(filesDir));
        assertFalse(ProotRuntime.repair(filesDir));
    }

    @Test
    public void resolveLibtallocPrefersDirectThenNewestVersionedFile() throws Exception {
        File filesDir = createRuntime(temporaryFolder.newFolder("files5"));
        write(new File(filesDir, "usr/lib/libtalloc.so.2.4.2"), "old");
        assertEquals("libtalloc.so.2.5.0", ProotRuntime.resolveLibtalloc(filesDir).getName());

        File direct = write(new File(filesDir, "usr/lib/libtalloc.so.2"), "direct");
        assertNotNull(ProotRuntime.resolveLibtalloc(filesDir));
        assertEquals(direct.getAbsolutePath(), ProotRuntime.resolveLibtalloc(filesDir).getAbsolutePath());
    }

    @Test
    public void runtimeIsNotReadyWhenProotIsNotExecutable() throws Exception {
        File filesDir = createRuntime(temporaryFolder.newFolder("files6"));
        assertTrue(ProotRuntime.repair(filesDir));
        File proot = new File(filesDir, "usr/bin/proot");
        assertTrue(proot.setExecutable(false, false));
        assertFalse(ProotRuntime.isRuntimeReady(filesDir));

        ProotRuntime.ensureExecutables(filesDir);
        assertTrue(ProotRuntime.isRuntimeReady(filesDir));
    }
}
