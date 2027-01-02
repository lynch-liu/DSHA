import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.zip.*;

/** Client-path check (t14): java.util.zip.ZipInputStream must read the real engine.zip (ZIP64, 68258 entries). */
public class EngineZipRead {
  public static void main(String[] args) throws Exception {
    byte[] data = Files.readAllBytes(Paths.get(args[0]));
    long count = 0;
    long total = 0;
    String first = null;
    String last = null;
    String distIndexSha = null;
    long distIndexBytes = -1;
    try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
      ZipEntry e;
      while ((e = zis.getNextEntry()) != null) {
        count++;
        total += e.getSize();
        if (first == null) first = e.getName();
        last = e.getName();
        if (e.getName().equals("node_modules/@deepseek-ai/dsh-web-frontend/dist/index.html")) {
          distIndexBytes = e.getSize();
          distIndexSha = sha256(zis);
        }
        while (zis.read() != -1) { }
      }
    }
    System.out.println("entries=" + count + " totalUncompressed=" + total);
    System.out.println("first=" + first + " last=" + last);
    System.out.println("dist/index.html bytes=" + distIndexBytes + " sha256=" + distIndexSha);
    if (count != 68258) throw new IllegalStateException("expected 68258 entries, got " + count);
    if (total != 856072731L) throw new IllegalStateException("expected 856072731 bytes, got " + total);
    if (distIndexSha == null || !distIndexSha.equalsIgnoreCase("02e28f2815b2e0796bbf49c79411c8088b28a6b26884af305434735f447f7743")) {
      throw new IllegalStateException("dist/index.html sha mismatch: " + distIndexSha);
    }
    System.out.println("ENGINE ZIP JAVA READ OK");
  }

  static String sha256(InputStream in) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    byte[] buf = new byte[64 * 1024];
    int n;
    while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
    StringBuilder sb = new StringBuilder();
    for (byte b : md.digest()) sb.append(String.format("%02x", b));
    return sb.toString();
  }
}
