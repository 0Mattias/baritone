import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

// Throwaway timing harness for PR 1 (never committed). Uses reflection, so the same source runs against
// plain classes or the ProGuard'd release jar (names from its mapping file).
public class T1 {
    static Map<String, String> cls = new HashMap<>(), mem = new HashMap<>();
    static void mapping(String f) throws Exception {
        if (f.equals("none")) return;
        String cur = null;
        for (String l : Files.readAllLines(Paths.get(f))) {
            if (!l.startsWith(" ")) { String[] p = l.split(" -> "); cur = p[0]; cls.put(cur, p[1].replace(":", "")); }
            else if (l.contains("(") && l.contains(" -> ")) {
                String s = l.trim(); s = s.replaceFirst("^\\d+:\\d+:", "");
                String name = s.substring(s.indexOf(' ') + 1, s.indexOf('('));
                mem.put(cur + "#" + name, s.substring(s.indexOf(" -> ") + 4));
            }
        }
    }
    static Class<?> c(String n) throws Exception { return Class.forName(cls.getOrDefault(n, n)); }
    static String m(String c, String n) { return mem.getOrDefault(c + "#" + n, n); }
    static final String P = "baritone.process.elytra.pathfinder.";

    public static void main(String[] a) throws Exception {
        mapping(a[1]);
        switch (a[0]) {
            case "write": write(a[2], Integer.parseInt(a[3])); break;
            case "load": load(a[2], Integer.parseInt(a[3]), Integer.parseInt(a[4])); break;
            case "gen": gen(Integer.parseInt(a[2])); break;
        }
    }

    static Object generator() throws Exception {
        Method f = c(P + "ChunkGeneratorHell").getDeclaredMethod(m(P + "ChunkGeneratorHell", "fromSeed"), long.class);
        f.setAccessible(true);
        return f.invoke(null, 146008555100680L);
    }
    static Method genM(Object g) throws Exception {
        Method gm = g.getClass().getDeclaredMethod(m(P + "ChunkGeneratorHell", "generateChunk"), int.class, int.class);
        gm.setAccessible(true); return gm;
    }

    // n x n regions around 0,0 from the nether generator, in Baritone's cache format
    static void write(String dir, int n) throws Exception {
        Object g = generator(); Method gm = genM(g);
        Method solid = c(P + "Chunk").getDeclaredMethod("isSolid", int.class, int.class, int.class); solid.setAccessible(true);
        Path d = Paths.get(dir, "the_nether_128", "cache"); Files.createDirectories(d);
        for (int rx = -n / 2; rx < n - n / 2; rx++) for (int rz = -n / 2; rz < n - n / 2; rz++) {
            try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(d.resolve("r." + rx + "." + rz + ".bcr").toFile())))) {
                out.writeInt(456022911);
                for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) {
                    out.writeByte(1);
                    Object ch = gm.invoke(g, x + 32 * rx, z + 32 * rz);
                    BitSet bits = new BitSet(2 * 16 * 16 * 256);
                    for (int y = 0; y < 256; y++) for (int bz = 0; bz < 16; bz++) for (int bx = 0; bx < 16; bx++)
                        if ((boolean) solid.invoke(ch, bx, y, bz)) { int i = (bx << 1) | (bz << 5) | (y << 9); bits.set(i); bits.set(i + 1); }
                    byte[] data = new byte[2 * 16 * 16 * 256 / 8]; byte[] w = bits.toByteArray();
                    System.arraycopy(w, 0, data, 0, w.length); out.write(data);
                }
            }
        }
        System.out.println("wrote " + n * n + " regions");
    }

    // first region load in this JVM, then the rest of the pass, then warm passes
    static void load(String dir, int n, int warm) throws Exception {
        Class<?> br = c(P + "BaritoneRegion"), sink = c(P + "BaritoneRegion$ChunkSink");
        Method load = null;
        for (Method x : br.getDeclaredMethods()) if (x.getName().equals(m(P + "BaritoneRegion", "load")) && x.getParameterCount() == 4) load = x;
        load.setAccessible(true);
        int[] count = {0};
        Object s = Proxy.newProxyInstance(sink.getClassLoader(), new Class[]{sink}, (p, mm, args) -> { if (args != null && args.length == 3) count[0]++; return null; });
        String d = Paths.get(dir, "the_nether_128", "cache").toString();
        List<int[]> rs = new ArrayList<>();
        for (int rx = -n / 2; rx < n - n / 2; rx++) for (int rz = -n / 2; rz < n - n / 2; rz++) rs.add(new int[]{rx, rz});
        long t0 = System.nanoTime();
        load.invoke(null, d, rs.get(0)[0], rs.get(0)[1], s);
        long first = System.nanoTime() - t0;
        for (int i = 1; i < rs.size(); i++) load.invoke(null, d, rs.get(i)[0], rs.get(i)[1], s);
        long pass = System.nanoTime() - t0;
        double[] w = new double[warm];
        for (int k = 0; k < warm; k++) { long t = System.nanoTime(); for (int[] r : rs) load.invoke(null, d, r[0], r[1], s); w[k] = (System.nanoTime() - t) / 1e6 / rs.size(); }
        Arrays.sort(w);
        System.out.printf("LOAD first=%.1f ms firstpass=%.1f ms (%d regions) warm=%.1f ms/region chunks=%d%n", first / 1e6, pass / 1e6, rs.size(), w[warm / 2], count[0]);
    }

    static void gen(int n) throws Exception {
        Object g = generator(); Method gm = genM(g);
        long t0 = System.nanoTime(); gm.invoke(g, 0, 0); long first = System.nanoTime() - t0;
        for (int i = 0; i < 2000; i++) gm.invoke(g, i % 50, i / 50);
        double[] w = new double[7];
        for (int k = 0; k < 7; k++) { long t = System.nanoTime(); for (int i = 0; i < n; i++) gm.invoke(g, 100 + i % 40, k * 100 + i / 40); w[k] = (System.nanoTime() - t) / 1e3 / n; }
        Arrays.sort(w);
        System.out.printf("GEN first=%.1f ms warm=%.0f us/chunk%n", first / 1e6, w[3]);
    }
}
