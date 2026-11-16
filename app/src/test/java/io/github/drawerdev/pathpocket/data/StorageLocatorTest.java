// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class StorageLocatorTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File write(File dir, String name, int bytes, long mtime) throws IOException {
        dir.mkdirs();
        File f = new File(dir, name);
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(new byte[bytes]);
        } finally {
            out.close();
        }
        assertTrue(f.setLastModified(mtime));
        return f;
    }

    @Test
    public void sameFileSeenThroughTwoFoldersIsListedOnce() throws IOException {
        long t = 1700000000000L;
        File primary = write(tmp.newFolder("sdcard0"), "shikoku.map", 100, t);
        File alias = write(tmp.newFolder("emulated0"), "shikoku.map", 100, t);
        File other = write(tmp.newFolder("internal"), "kyushu.map", 100, t);

        List<File> got = StorageLocator.dedupeSameFiles(Arrays.asList(primary, alias, other));
        assertEquals(Arrays.asList(primary, other), got);
    }

    @Test
    public void differentFilesWithTheSameNameAreKept() throws IOException {
        long t = 1700000000000L;
        File a = write(tmp.newFolder("a"), "shikoku.map", 100, t);
        File newer = write(tmp.newFolder("b"), "shikoku.map", 100, t + 60000L);
        File bigger = write(tmp.newFolder("c"), "shikoku.map", 200, t);

        assertEquals(3, StorageLocator.dedupeSameFiles(Arrays.asList(a, newer, bigger)).size());
    }
}
