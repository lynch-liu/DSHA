import java.io.*;
import java.nio.file.*;
import java.util.zip.*;

/** Client-path check: java.util.zip.ZipInputStream must read the ZIP64 archive produced by engine-pack.mjs. */
public class Zip64Read {
  public static void main(String[] args) throws Exception {
    byte[] data = Files.readAllBytes(Paths.get(args[0]));
    long count = 0;
    long total = 0;
    String first = null;
    String last = null;
    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
      ZipEntry e;
      while ((e = zis.getNextEntry()) != null) {
        count++;
        total += e.getSize();
        if (first == null) first = e.getName();
        last = e.getName();
        // drain the entry
        while (zis.read() != -1) { }
      }
    }
    System.out.println("entries=" + count + " totalUncompressed=" + total + " first=" + first + " last=" + last);
    if (count != 70000) throw new IllegalStateException("expected 70000 entries, got " + count);
    if (!"dir000/entry-000000.bin".equals(first)) throw new IllegalStateException("first entry mismatch: " + first);
    if (!"dir099/entry-069999.bin".equals(last)) throw new IllegalStateException("last entry mismatch: " + last);
    System.out.println("JAVA ZIP64 READ OK");
  }
}
