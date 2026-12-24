package baritone;

import org.junit.Test;
import org.objectweb.asm.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Whether everything that our mixins name is still in the game. The game itself only finds out when it starts. */
public class MixinProbe {

    static final class M { String name, desc; List<String> insns = new ArrayList<>(); }
    static final class C { String name, superName; Map<String, String> fields = new HashMap<>(); List<M> methods = new ArrayList<>(); }

    static byte[] old(byte[] b) { if (b[7] > 65) b[7] = 65; return b; }

    static C game(String name) throws IOException {
        InputStream in = MixinProbe.class.getClassLoader().getResourceAsStream(name + ".class");
        if (in == null) return null;
        C c = new C();
        new ClassReader(old(in.readAllBytes())).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public void visit(int v, int a, String n, String s, String sup, String[] i) { c.name = n; c.superName = sup; }
            @Override public FieldVisitor visitField(int a, String n, String d, String s, Object v) { c.fields.put(n, d); return null; }
            @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                M m = new M(); m.name = n; m.desc = d; c.methods.add(m);
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int op, String o, String mn, String md, boolean i) { m.insns.add("L" + o + ";" + mn + md); }
                    @Override public void visitFieldInsn(int op, String o, String fn, String fd) { m.insns.add(op + " L" + o + ";" + fn + ":" + fd); }
                    @Override public void visitTypeInsn(int op, String t) { if (op == Opcodes.NEW) m.insns.add("NEW " + t); }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return c;
    }

    static class Values extends AnnotationVisitor {
        final Map<String, Object> all; final String key;
        Values(Map<String, Object> all, String key) { super(Opcodes.ASM9); this.all = all; this.key = key; }
        @SuppressWarnings("unchecked")
        void put(String n, Object v) { if (key != null) ((List<Object>) all.computeIfAbsent(key, k -> new ArrayList<>())).add(v); else all.put(n, v); }
        @Override public void visit(String n, Object v) { put(n, v); }
        @Override public void visitEnum(String n, String d, String v) { put(n, v); }
        @Override public AnnotationVisitor visitAnnotation(String n, String d) { Map<String, Object> in = new HashMap<>(); put(n, in); return new Values(in, null); }
        @Override public AnnotationVisitor visitArray(String n) { all.putIfAbsent(n, new ArrayList<>()); return new Values(all, n); }
    }

    static List<Object> list(Object o) { return o == null ? List.of() : o instanceof List ? (List<Object>) o : List.of(o); }

    static void say(boolean ok, String what) { System.out.println((ok ? "@X fine " : "@X MISSING ") + what); }

    static String norm(String t) {
        t = t.replaceAll("\\s", "");
        if (!t.startsWith("L") && t.contains("/")) { int dot = t.indexOf('.'); if (dot > 0) t = "L" + t.substring(0, dot) + ";" + t.substring(dot + 1); }
        return t;
    }

    @Test
    public void mixins() throws Exception {
        List<Path> files = new ArrayList<>();
        try (var walk = Files.walk(Paths.get("build/classes/java/launch"))) { walk.filter(p -> p.toString().contains("mixins") && p.toString().endsWith(".class")).forEach(files::add); }
        System.out.println("@X files " + files.size());
        for (Path file : files) {
            Map<String, Object> mixin = new HashMap<>();
            List<Object[]> members = new ArrayList<>();
            new ClassReader(old(Files.readAllBytes(file))).accept(new ClassVisitor(Opcodes.ASM9) {
                AnnotationVisitor note(String kind, String n, String d, String a) {
                    Map<String, Object> v = new HashMap<>(); members.add(new Object[]{kind, n, d, a.substring(a.lastIndexOf('/') + 1, a.length() - 1), v}); return new Values(v, null);
                }
                @Override public AnnotationVisitor visitAnnotation(String d, boolean vis) { return d.endsWith("/Mixin;") ? new Values(mixin, null) : null; }
                @Override public FieldVisitor visitField(int a, String n, String d, String s, Object v) {
                    return new FieldVisitor(Opcodes.ASM9) { @Override public AnnotationVisitor visitAnnotation(String ad, boolean vis) { return note("field", n, d, ad); } };
                }
                @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                    return new MethodVisitor(Opcodes.ASM9) { @Override public AnnotationVisitor visitAnnotation(String ad, boolean vis) { return note("method", n, d, ad); } };
                }
            }, ClassReader.SKIP_FRAMES);
            String me = file.getFileName().toString().replace(".class", "");
            List<String> targets = new ArrayList<>();
            for (Object t : list(mixin.get("value"))) targets.add(((Type) t).getInternalName());
            for (Object t : list(mixin.get("targets"))) targets.add(((String) t).replace('.', '/'));
            for (String target : targets) {
                C c = game(target);
                say(c != null, me + " -> " + target);
                if (c == null) continue;
                for (Object[] m : members) {
                    String kind = (String) m[0], n = (String) m[1], d = (String) m[2], a = (String) m[3];
                    Map<String, Object> v = (Map<String, Object>) m[4];
                    if (a.equals("Shadow")) {
                        if (kind.equals("field")) say(d.equals(c.fields.get(n)), me + " shadow " + n + " " + d + " is " + c.fields.get(n));
                        else say(c.methods.stream().anyMatch(x -> x.name.equals(n) && x.desc.equals(d)), me + " shadow " + n + d);
                    } else if (a.equals("Accessor")) {
                        String f = (String) v.get("value");
                        if (f == null) { f = n.replaceFirst("^(get|set|is)", ""); f = Character.toLowerCase(f.charAt(0)) + f.substring(1); }
                        String type = Type.getReturnType(d) == Type.VOID_TYPE ? Type.getArgumentTypes(d)[0].getDescriptor() : Type.getReturnType(d).getDescriptor();
                        say(type.equals(c.fields.get(f)), me + " accessor " + f + " " + type + " is " + c.fields.get(f));
                    } else if (a.equals("Invoker")) {
                        String f = (String) v.get("value");
                        if (f == null) { f = n.replaceFirst("^(call|invoke)", ""); f = Character.toLowerCase(f.charAt(0)) + f.substring(1); }
                        String ff = f; say(c.methods.stream().anyMatch(x -> x.name.equals(ff) && x.desc.equals(d)), me + " invoker " + f + d);
                    } else if (v.containsKey("method")) {
                        for (Object in : list(v.get("method"))) {
                            String want = ((String) in).replaceAll("\\s", "");
                            List<M> found = new ArrayList<>();
                            for (M x : c.methods) if (want.contains("(") ? (x.name + x.desc).equals(want) : x.name.equals(want.replace("*", ""))) found.add(x);
                            say(!found.isEmpty(), me + " @" + a + " " + want);
                            if (found.isEmpty()) continue;
                            if (a.equals("Inject")) {
                                List<Type> args = new ArrayList<>(List.of(Type.getArgumentTypes(d)));
                                int ci = 0; while (ci < args.size() && !args.get(ci).getClassName().contains("CallbackInfo")) ci++;
                                List<Type> before = args.subList(0, ci);
                                say(found.stream().anyMatch(x -> before.isEmpty() || before.equals(List.of(Type.getArgumentTypes(x.desc)))), me + " arguments of " + n + d + " for " + found.get(0).name + found.get(0).desc);
                            }
                            for (Object at : list(v.get("at"))) {
                                Map<String, Object> av = (Map<String, Object>) at;
                                String t = (String) av.get("target");
                                if (t == null) continue;
                                String tt = norm(t); Object op = av.get("opcode"); int ordinal = av.get("ordinal") == null ? 0 : Math.max(0, (Integer) av.get("ordinal"));
                                long count = found.stream().mapToLong(x -> x.insns.stream().filter(i -> { String j = i.replaceFirst("^\\d+ ", ""); return (j.equals(tt) || j.replaceFirst("^L[^;]*;", "").equals(tt) || j.replaceFirst("^L[^;]*;", "").equals(tt.replaceFirst("^L[^;]*;", "")) && !tt.startsWith("L")) && (op == null || !i.contains(" L") || i.startsWith(op + " ")); }).count()).sum();
                                say(count > ordinal, me + " @" + a + " " + want + " at " + av.get("value") + " " + tt + (op == null ? "" : " op " + op) + " no " + ordinal + " of " + count);
                            }
                        }
                    }
                }
            }
        }
    }
}
