package me.ag2s.epublib.util.zip;

import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure JVM wrapper over java.util.zip.ZipFile.
 */
public class ZipFileWrapper {
    private final ZipFile zipFile;

    public ZipFileWrapper(ZipFile zipFile) {
        if (zipFile == null) {
            throw new IllegalArgumentException("zipFile must not be null");
        }
        this.zipFile = zipFile;
    }

    public String getName() {
        return zipFile.getName();
    }

    public String getComment() {
        return zipFile.getComment();
    }

    public ZipEntryWrapper getEntry(String name) {
        ZipEntry entry = zipFile.getEntry(name);
        return entry == null ? null : new ZipEntryWrapper(entry);
    }

    public Enumeration<? extends ZipEntry> entries() {
        return zipFile.entries();
    }

    public InputStream getInputStream(ZipEntryWrapper entry) throws IOException {
        return zipFile.getInputStream(entry.getZipEntry());
    }

    public void close() throws IOException {
        zipFile.close();
    }
}
