package me.ag2s.epublib.util.zip;

import java.util.zip.ZipEntry;

public class ZipEntryWrapper {
    private final ZipEntry zipEntry;

    public ZipEntryWrapper(ZipEntry zipEntry) {
        if (zipEntry == null) {
            throw new IllegalArgumentException("zipEntry must not be null");
        }
        this.zipEntry = zipEntry;
    }

    public ZipEntryWrapper(Object element) {
        if (!(element instanceof ZipEntry)) {
            throw new RuntimeException("Unsupported zip entry type: " + element);
        }
        this.zipEntry = (ZipEntry) element;
    }

    public boolean isDirectory() {
        return zipEntry.isDirectory();
    }

    public ZipEntry getZipEntry() {
        return zipEntry;
    }

    public String getName() {
        return zipEntry.getName();
    }

    public long getSize() {
        return zipEntry.getSize();
    }
}
