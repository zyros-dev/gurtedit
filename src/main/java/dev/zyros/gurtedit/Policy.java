package dev.zyros.gurtedit;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.block.BlockSlab;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.world.World;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.RhinoException;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;

/**
 * The editable safety policy: config/gurtedit-policy.js, run by an embedded, sandboxed Rhino (no Java access, an
 * instruction limit per call). Reloaded with /gurtedit reload. Callers cache the answers; errors fail closed.
 */
final class Policy {

    static final String FILE = "gurtedit-policy.js";
    private static final int MAX_INSTRUCTIONS = 200_000;

    private static volatile Policy current;

    private final Scriptable scope;
    private final Function exclude, ignoreVeto;
    final String source;

    private Policy(Scriptable scope, Function exclude, Function ignoreVeto, String source) {
        this.scope = scope;
        this.exclude = exclude;
        this.ignoreVeto = ignoreVeto;
        this.source = source;
    }

    static Policy current() {
        return current;
    }

    static void install(Policy p) {
        current = p;
    }

    /** Thrown with a message a player can read (file, line, error). */
    static final class Bad extends Exception {

        Bad(String m) {
            super(m);
        }
    }

    private static final class Limited extends ContextFactory {

        @Override
        protected void observeInstructionCount(Context cx, int count) {
            throw new Error("policy script ran too long (over " + MAX_INSTRUCTIONS + " instructions)");
        }

        @Override
        protected Context makeContext() {
            Context cx = super.makeContext();
            cx.setOptimizationLevel(-1); // interpreted: no class generation, and the instruction counter works
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setClassShutter(name -> false); // no Java classes reachable from the script
            cx.setInstructionObserverThreshold(MAX_INSTRUCTIONS);
            return cx;
        }
    }

    private static final ContextFactory FACTORY = new Limited();

    static String bundled() throws IOException {
        try (InputStream in = Policy.class.getResourceAsStream("/assets/gurtedit/default-policy.js")) {
            if (in == null) throw new IOException("default policy missing from jar");
            byte[] all = new byte[64 * 1024];
            int n = 0, r;
            while ((r = in.read(all, n, all.length - n)) > 0) n += r;
            return new String(all, 0, n, StandardCharsets.UTF_8);
        }
    }

    /** Reads {@code file} (writing the bundled default first if missing) and compiles it. */
    static Policy load(Path file) throws IOException, Bad {
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            Files.write(file, bundled().getBytes(StandardCharsets.UTF_8));
        }
        return compile(
            new String(Files.readAllBytes(file), StandardCharsets.UTF_8),
            file.getFileName()
                .toString());
    }

    static Policy compile(String src, String name) throws Bad {
        Context cx = FACTORY.enterContext();
        try {
            ScriptableObject scope = cx.initSafeStandardObjects();
            cx.evaluateString(scope, src, name, 1, null);
            Function ex = fn(scope, "exclude"), iv = fn(scope, "ignoreVeto");
            Policy p = new Policy(scope, ex, iv, src);
            p.selfTest(cx);
            return p;
        } catch (RhinoException e) {
            throw new Bad(name + ":" + e.lineNumber() + ": " + e.details());
        } catch (Error e) {
            throw new Bad(name + ": " + e.getMessage());
        } finally {
            Context.exit();
        }
    }

    private static Function fn(Scriptable scope, String n) throws Bad {
        Object f = ScriptableObject.getProperty(scope, n);
        if (!(f instanceof Function)) throw new Bad("policy must define function " + n + "(...)");
        return (Function) f;
    }

    /** Runs both hooks once on a made-up block so a typo inside a function body fails the reload, not an edit. */
    private void selfTest(Context cx) throws Bad {
        Scriptable b = facts(
            cx,
            "minecraft:stone",
            0,
            new ArrayList<>(),
            false,
            false,
            false,
            1.5f,
            false,
            0,
            true,
            false);
        Object r = exclude.call(cx, scope, scope, new Object[] { b });
        if (r != null && !(r instanceof String)
            && !Context.getUndefinedValue()
                .equals(r)) {
            throw new Bad("exclude() must return a string or null, got " + Context.toString(r));
        }
        ignoreVeto.call(cx, scope, scope, new Object[] { "test.Listener.method", "test" });
    }

    /** Reason to refuse, or null. Errors refuse (fail closed). */
    String exclude(Block blk, int meta, World w) {
        Context cx = FACTORY.enterContext();
        try {
            Scriptable b = facts(cx, blk, meta, w);
            Object r = exclude.call(cx, scope, scope, new Object[] { b });
            if (r == null || r instanceof org.mozilla.javascript.Undefined) return null;
            return Context.toString(r);
        } catch (Throwable t) {
            return "policy error: " + t.getMessage();
        } finally {
            Context.exit();
        }
    }

    /** Whether a cancel from this listener is ignored. Errors mean no (the veto counts). */
    boolean ignoreVeto(String listener, String mod) {
        Context cx = FACTORY.enterContext();
        try {
            return Context.toBoolean(ignoreVeto.call(cx, scope, scope, new Object[] { listener, mod }));
        } catch (Throwable t) {
            return false;
        } finally {
            Context.exit();
        }
    }

    private Scriptable facts(Context cx, Block b, int meta, World w) {
        List<String> classes = new ArrayList<>();
        Set<Class<?>> seen = new LinkedHashSet<>();
        for (Class<?> c = b.getClass(); c != null; c = c.getSuperclass()) addAll(c, seen);
        for (Class<?> c : seen) {
            classes.add(c.getName());
            classes.add(c.getSimpleName());
        }
        boolean te = safe(() -> b.hasTileEntity(meta));
        boolean liquid = safe(
            () -> b.getMaterial()
                .isLiquid());
        boolean power = safe(b::canProvidePower);
        float hard;
        try {
            hard = b.getBlockHardness(w, 0, 0, 0);
        } catch (Throwable t) {
            hard = 0;
        }
        boolean beacon = safe(() -> b.isBeaconBase(w, 0, 0, 0, 0, 0, 0));
        float ench;
        try {
            ench = b.getEnchantPowerBonus(w, 0, 0, 0);
        } catch (Throwable t) {
            ench = 0;
        }
        boolean item = Item.getItemFromBlock(b) instanceof ItemBlock;
        boolean dslab = b instanceof BlockSlab && b.isOpaqueCube();
        String name = Rules.name(b);
        return facts(cx, name == null ? "?" : name, meta, classes, te, liquid, power, hard, beacon, ench, item, dslab);
    }

    private Scriptable facts(Context cx, String name, int meta, List<String> classes, boolean te, boolean liquid,
        boolean power, float hard, boolean beacon, float ench, boolean item, boolean dslab) {
        Scriptable o = cx.newObject(scope);
        o.put("name", o, name);
        o.put("mod", o, name.contains(":") ? name.substring(0, name.indexOf(':')) : "minecraft");
        o.put("meta", o, meta);
        o.put("classes", o, cx.newArray(scope, classes.toArray()));
        o.put("tileEntity", o, te);
        o.put("liquid", o, liquid);
        o.put("power", o, power);
        o.put("hardness", o, (double) hard);
        o.put("beaconBase", o, beacon);
        o.put("enchantPower", o, (double) ench);
        o.put("blockItem", o, item);
        o.put("doubleSlab", o, dslab);
        Set<String> set = new java.util.HashSet<>(classes);
        o.put("is", o, new org.mozilla.javascript.BaseFunction() {

            @Override
            public Object call(Context c, Scriptable s, Scriptable thisObj, Object[] args) {
                return args.length > 0 && set.contains(Context.toString(args[0]));
            }
        });
        return o;
    }

    private static void addAll(Class<?> c, Set<Class<?>> seen) {
        if (c == null || !seen.add(c)) return;
        for (Class<?> i : c.getInterfaces()) addAll(i, seen);
    }

    private interface Check {

        boolean get() throws Throwable;
    }

    private static boolean safe(Check c) {
        try {
            return c.get();
        } catch (Throwable t) {
            return false;
        }
    }
}
