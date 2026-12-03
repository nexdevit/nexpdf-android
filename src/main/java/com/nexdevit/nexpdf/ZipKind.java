package com.nexdevit.nexpdf;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tells e-books and comics (for {@link NexPdfJni#openEbook}) from Office files, by ZIP entry names
 * only (nothing is decompressed). Same rules as the Java, Swift, Python and .NET SDKs.
 */
public final class ZipKind {
    private ZipKind() {}

    public static boolean isZip(byte[] d) {
        return d.length >= 4 && d[0] == 'P' && d[1] == 'K' && d[2] == 3 && d[3] == 4;
    }

    /** EPUB, zipped FictionBook, XPS/OpenXPS, or a CBZ holding only pictures. */
    public static boolean isEbook(byte[] d) {
        if (!isZip(d) || d.length < 30) return false;
        int n = u16(d, 26), x = u16(d, 28);
        if (30 + n + x + 20 <= d.length && "mimetype".equals(new String(d, 30, n, StandardCharsets.UTF_8))
                && "application/epub+zip".equals(new String(d, 30 + n + x, 20, StandardCharsets.US_ASCII))) return true;
        int pictures = 0, others = 0;
        for (String name : names(d)) {
            String k = name.toLowerCase(Locale.ROOT);
            if (k.equals("meta-inf/container.xml") || k.endsWith(".fb2") || k.endsWith(".fdseq") || k.endsWith(".fpage") || k.contains(".fpage/")) return true;
            if (k.endsWith("/") || k.startsWith("__macosx/") || k.equals("comicinfo.xml") || k.endsWith(".ds_store") || k.endsWith("thumbs.db")) continue;
            if (k.endsWith(".jpg") || k.endsWith(".jpeg") || k.endsWith(".png") || k.endsWith(".tif") || k.endsWith(".tiff")) pictures++;
            else others++;
        }
        return pictures > 0 && others == 0;
    }

    /** An unzipped FictionBook (.fb2): XML whose first kilobyte has a FictionBook root. */
    public static boolean isFictionBookXml(byte[] d) {
        if (d.length >= 5 && d[0] == '%' && d[1] == 'P' && d[2] == 'D' && d[3] == 'F') return false;
        String head = new String(d, 0, Math.min(d.length, 1024), StandardCharsets.UTF_8);
        return head.contains("<FictionBook");
    }

    /** Whatever {@link NexPdfJni#openEbook} converts: {@link #isEbook} or {@link #isFictionBookXml}. */
    public static boolean isBook(byte[] d) {
        return isEbook(d) || (!isZip(d) && isFictionBookXml(d));
    }

    /** Entry names from the central directory; empty when it cannot be found. */
    static List<String> names(byte[] d) {
        List<String> out = new ArrayList<>();
        int eocd = -1;
        for (int i = d.length - 22; i >= 0 && i >= d.length - 22 - 0xFFFF; i--) {
            if (d[i] == 'P' && d[i + 1] == 'K' && d[i + 2] == 5 && d[i + 3] == 6) { eocd = i; break; }
        }
        if (eocd < 0) return out;
        int count = u16(d, eocd + 10);
        long p = u32(d, eocd + 16);
        for (; count > 0 && p + 46 <= d.length; count--) {
            int q = (int) p;
            if (d[q] != 'P' || d[q + 1] != 'K' || d[q + 2] != 1 || d[q + 3] != 2) break;
            int n = u16(d, q + 28), x = u16(d, q + 30), c = u16(d, q + 32);
            if (q + 46 + n > d.length) break;
            out.add(new String(d, q + 46, n, StandardCharsets.UTF_8));
            p = (long) q + 46 + n + x + c;
        }
        return out;
    }

    private static int u16(byte[] d, int i) { return (d[i] & 0xFF) | (d[i + 1] & 0xFF) << 8; }

    private static long u32(byte[] d, int i) { return u16(d, i) | (long) u16(d, i + 2) << 16; }
}
