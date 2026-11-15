// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.data;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Unit tests for {@link FileImporter}.
 */
public class FileImporterTest {

    @Test
    public void computeBrouterRd5Filename_formats5DegreeGridCorrectly() {
        assertEquals("E135_N35.rd5", FileImporter.computeBrouterRd5Filename(35.6812, 139.7671));
        assertEquals("E0_N45.rd5", FileImporter.computeBrouterRd5Filename(48.8566, 2.3522));
        assertEquals("W5_N50.rd5", FileImporter.computeBrouterRd5Filename(51.5074, -0.1278));
        assertEquals("E150_S35.rd5", FileImporter.computeBrouterRd5Filename(-33.8688, 151.2093));
    }

    @Test
    public void importZipStream_extractsSupportedFilesAndRejectsZipSlip() throws Exception {
        File tmpRoot = new File(System.getProperty("java.io.tmpdir"),
                "pp_zip_test_" + System.nanoTime());
        File mapsDir = new File(tmpRoot, "maps");
        File poisDir = new File(tmpRoot, "pois");
        File gpxDir = new File(tmpRoot, "gpx");
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ZipOutputStream zos = new ZipOutputStream(baos);

            zos.putNextEntry(new ZipEntry("nested/area.map"));
            zos.write("mapsforge binary OSM\u0000\u0000payload".getBytes("US-ASCII"));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("area.poi"));
            zos.write("SQLite format 3\u0000payload".getBytes("US-ASCII"));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("route.gpx"));
            zos.write("<?xml version=\"1.0\"?><gpx version=\"1.1\"/>".getBytes("UTF-8"));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("readme.txt"));
            zos.write("ignore me".getBytes("UTF-8"));
            zos.closeEntry();
            zos.close();

            List<FileImporter.ImportResult> res = FileImporter.importZipStream(
                    new ByteArrayInputStream(baos.toByteArray()),
                    mapsDir,
                    poisDir,
                    gpxDir
            );
            assertEquals(3, res.size());
            assertTrue(new File(mapsDir, "area.map").exists());
            assertTrue(new File(poisDir, "area.poi").exists());
            assertTrue(new File(gpxDir, "route.gpx").exists());

            // Reject Zip Slip traversal entry.
            ByteArrayOutputStream badBaos = new ByteArrayOutputStream();
            ZipOutputStream badZos = new ZipOutputStream(badBaos);
            badZos.putNextEntry(new ZipEntry("../../evil.gpx"));
            badZos.write("<gpx/>".getBytes("UTF-8"));
            badZos.closeEntry();
            badZos.close();
            try {
                FileImporter.importZipStream(
                        new ByteArrayInputStream(badBaos.toByteArray()),
                        mapsDir,
                        poisDir,
                        gpxDir
                );
                fail("Expected IOException for Zip Slip entry");
            } catch (IOException expected) {
                assertTrue(expected.getMessage() != null);
            }
        } finally {
            deleteRecursively(tmpRoot);
        }
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    deleteRecursively(children[i]);
                }
            }
        }
        f.delete();
    }

    @Test
    public void isValidMagicHeader_validatesMapHeaders() throws Exception {
        byte[] valid = "mapsforge binary OSM\u0000\u0000\u0000".getBytes("US-ASCII");
        assertTrue(FileImporter.isValidMagicHeader("map", valid, valid.length));

        byte[] invalid = "not a mapsforge file".getBytes("US-ASCII");
        assertFalse(FileImporter.isValidMagicHeader("map", invalid, invalid.length));
        assertFalse(FileImporter.isValidMagicHeader("map", valid, 10));
    }

    @Test
    public void isValidMagicHeader_validatesPoiSqliteHeaders() throws Exception {
        byte[] sqlite = "SQLite format 3\u0000extra-bytes".getBytes("US-ASCII");
        assertTrue(FileImporter.isValidMagicHeader("poi", sqlite, sqlite.length));

        byte[] truncated = "SQLite format 3".getBytes("US-ASCII");
        assertFalse(FileImporter.isValidMagicHeader("poi", truncated, truncated.length));

        byte[] wrong = "Not SQLite\u0000format".getBytes("US-ASCII");
        assertFalse(FileImporter.isValidMagicHeader("poi", wrong, wrong.length));
    }

    @Test
    public void isValidMagicHeader_validatesGpxHeadersWithBomAndWhitespace() throws Exception {
        byte[] xml = "  \n\t<?xml version=\"1.0\"?><gpx/>".getBytes("UTF-8");
        assertTrue(FileImporter.isValidMagicHeader("gpx", xml, xml.length));

        byte[] raw = "<gpx version=\"1.1\"></gpx>".getBytes("UTF-8");
        byte[] withBom = new byte[3 + raw.length];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(raw, 0, withBom, 3, raw.length);
        assertTrue(FileImporter.isValidMagicHeader("gpx", withBom, withBom.length));

        byte[] html = "<!DOCTYPE html><html></html>".getBytes("UTF-8");
        assertFalse(FileImporter.isValidMagicHeader("gpx", html, html.length));
        assertFalse(FileImporter.isValidMagicHeader("unknown", raw, raw.length));
    }

    @Test
    public void zipImport_requiresDoubleSpaceAndRejectsTightStorage() throws Exception {
        long tenMb = 10L * 1024L * 1024L;
        long needSingle = FileImporter.computeRequiredSpaceBytes(tenMb, false);
        long needZip = FileImporter.computeRequiredSpaceBytes(tenMb, true);
        assertTrue("ZIP must require > 2x archive size, got " + needZip, needZip >= tenMb * 2L);
        assertTrue("ZIP must require more space than single file", needZip > needSingle);

        long fifteenMb = 15L * 1024L * 1024L;
        assertTrue(FileImporter.hasEnoughSpace(fifteenMb, tenMb, false));
        assertFalse(FileImporter.hasEnoughSpace(fifteenMb, tenMb, true));
        assertTrue(FileImporter.hasEnoughSpace(25L * 1024L * 1024L, tenMb, true));

        File tmpRoot = new File(System.getProperty("java.io.tmpdir"),
                "pathpocket_space_test_" + System.nanoTime());
        final File mapsDir = new File(tmpRoot, "maps");
        File poisDir = new File(tmpRoot, "pois");
        File gpxDir = new File(tmpRoot, "gpx");
        mapsDir.mkdirs();
        poisDir.mkdirs();
        gpxDir.mkdirs();
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ZipOutputStream zos = new ZipOutputStream(baos);
            zos.putNextEntry(new ZipEntry("small.gpx"));
            zos.write("<gpx version=\"1.1\"/>".getBytes("UTF-8"));
            zos.closeEntry();
            zos.close();

            File tightMapsDir = new File(mapsDir.getAbsolutePath()) {
                @Override
                public long getUsableSpace() {
                    return 15L * 1024L * 1024L;
                }
            };
            try {
                FileImporter.importZipStream(
                        new ByteArrayInputStream(baos.toByteArray()),
                        tightMapsDir,
                        poisDir,
                        gpxDir,
                        tenMb
                );
                fail("Expected IOException when usable space is below 2x zip size");
            } catch (IOException expected) {
                assertTrue(expected.getMessage() != null);
            }
        } finally {
            deleteRecursively(tmpRoot);
        }
    }
}
