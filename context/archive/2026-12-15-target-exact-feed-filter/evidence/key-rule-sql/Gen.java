import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class Gen {
  static String hex(String s) {
    StringBuilder b = new StringBuilder();
    for (byte x : s.getBytes(StandardCharsets.UTF_8)) b.append(String.format("%02x", x));
    return b.toString();
  }
  static boolean ok(int cp) { return cp != 0 && !(cp >= 0xD800 && cp <= 0xDFFF); }
  public static void main(String[] a) throws Exception {
    List<String> in = new ArrayList<>();
    for (int cp = 1; cp <= 0x10FFFF; cp++) if (ok(cp)) in.add(new String(Character.toChars(cp)));
    for (int cp = 1; cp <= 0x2FFFF; cp++) if (ok(cp)) { String c = new String(Character.toChars(cp)); in.add("a" + c + "b"); }
    in.addAll(List.of("ΟΔΟΣ", "ΟΔΟΣ ΚΑΙ", "Σ", "aΣ", "aΣb", "ΣΑ", "İstanbul", "ẞ", "ŁÓDŹ", "ŻABKA", "#Giełda", "# #gielda", " #  #  Orlen  SA ", "#", "##", "  ", "Ś", "Ś", "Å", "r/stocks", "PKN ORLEN", "#gielda.", "İ̇", "Ǆ", "ǅ", "ᾼ", "ΐ"));
    Random r = new Random(42);
    int[][] ranges = {{0x20,0x7E},{0xA0,0x24F},{0x370,0x3FF},{0x400,0x4FF},{0x300,0x36F},{0x1E00,0x1FFF},{0x2000,0x206F},{0x3000,0x303F},{0x10400,0x1044F},{0x1E900,0x1E95F},{0x23,0x23}};
    for (int i = 0; i < 300000; i++) {
      StringBuilder b = new StringBuilder(); int n = 1 + r.nextInt(12);
      for (int j = 0; j < n; j++) { int[] g = ranges[r.nextInt(ranges.length)]; b.appendCodePoint(g[0] + r.nextInt(g[1]-g[0]+1)); }
      in.add(b.toString());
    }
    try (PrintWriter w = new PrintWriter(new OutputStreamWriter(new FileOutputStream("corpus.tsv"), StandardCharsets.UTF_8))) {
      for (String s : in) w.println(hex(s) + "\t" + hex(pl.szczurradar.api.text.AnchorText.normalize(s)));
    }
    System.out.println(in.size());
  }
}
