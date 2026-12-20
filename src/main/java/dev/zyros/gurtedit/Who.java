package dev.zyros.gurtedit;

import java.lang.reflect.Field;
import java.net.URL;
import java.security.CodeSource;

import net.minecraftforge.common.MinecraftForge;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventBus;
import cpw.mods.fml.common.eventhandler.IEventListener;

/**
 * Which mod cancelled a Forge event. Forge only says "cancelled", so this replays the listeners in priority order on a
 * fresh copy of the event until one cancels it, and names that listener's mod (from its jar). Called only after a
 * real cancel, at most a few times per edit (the replay re-runs listeners, e.g. block-break logging, up to the one
 * that cancels).
 */
final class Who {

    private Who() {}

    private static int busId = -2;

    private static int busId() {
        if (busId == -2) {
            busId = -1;
            try {
                Field f = EventBus.class.getDeclaredField("busID");
                f.setAccessible(true);
                busId = f.getInt(MinecraftForge.EVENT_BUS);
            } catch (Throwable ignored) {}
        }
        return busId;
    }

    /**
     * Listeners the policy script ignores (e.g. WorldEdit's own wand veto: GurtEdit's edits are WorldEdit commands).
     */
    private static final java.util.Map<IEventListener, Boolean> IGNORED = new java.util.concurrent.ConcurrentHashMap<>();

    /** Clears the per-listener answers after the policy is reloaded. */
    static void forget() {
        IGNORED.clear();
    }

    /** Whether the policy script (ignoreVeto) says to skip this listener's cancel. Cached per listener. */
    static boolean ignored(IEventListener l) {
        Boolean v = IGNORED.get(l);
        if (v == null) {
            Policy p = Policy.current();
            String[] cm = classAndMethod(l);
            v = p != null && p.ignoreVeto(cm[0] + (cm[1].isEmpty() ? "" : "." + cm[1]), modOf(cm[0]));
            IGNORED.put(l, v);
        }
        return v;
    }

    /** Like EVENT_BUS.post, minus {@link #ignored} listeners. True if the event ended cancelled. */
    static boolean post(Event e) {
        int id = busId();
        if (id < 0) return MinecraftForge.EVENT_BUS.post(e);
        try {
            for (IEventListener l : e.getListenerList()
                .getListeners(id)) {
                if (!ignored(l)) l.invoke(e);
            }
        } catch (Throwable t) {
            return true; // a listener threw: refuse, as a failed check
        }
        return e.isCancelable() && e.isCanceled();
    }

    /** "by ServerUtilities" style detail, or null if it cannot be told. {@code fresh} must not have been posted. */
    static String cancelled(Event fresh) {
        int id = busId();
        if (id < 0) return null;
        try {
            for (IEventListener l : fresh.getListenerList()
                .getListeners(id)) {
                if (ignored(l)) continue;
                l.invoke(fresh);
                if (fresh.isCancelable() && fresh.isCanceled()) return "by " + describe(l);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** [class name, method name] from an ASMEventHandler's toString "ASM: <target> <method>(<desc>)". */
    static String[] classAndMethod(IEventListener l) {
        String s = String.valueOf(l);
        String rest = s.startsWith("ASM: ") ? s.substring(5) : s;
        if (rest.startsWith("class ")) rest = rest.substring(6);
        int sp = rest.indexOf(' ');
        String target = sp < 0 ? rest : rest.substring(0, sp);
        String method = sp < 0 ? "" : rest.substring(sp + 1);
        int at = target.indexOf('@');
        if (at >= 0) target = target.substring(0, at);
        int paren = method.indexOf('(');
        if (paren >= 0) method = method.substring(0, paren);
        return new String[] { target, method.trim() };
    }

    /** The mod a class comes from, by its jar name ("worldedit"), or "" if unknown. */
    static String modOf(String cls) {
        try {
            CodeSource src = Class.forName(cls, false, Who.class.getClassLoader())
                .getProtectionDomain()
                .getCodeSource();
            URL u = src == null ? null : src.getLocation();
            if (u != null) {
                String p = u.getPath();
                int bang = p.indexOf('!');
                if (bang >= 0) p = p.substring(0, bang);
                String jar = p.substring(p.lastIndexOf('/') + 1)
                    .replaceAll("\\.jar$", "");
                return jar.replaceAll("[-_ ]?\\d.*$", "");
            }
        } catch (Throwable ignored) {}
        return "";
    }

    static String describe(IEventListener l) {
        String cls = classAndMethod(l)[0];
        String mod = modOf(cls);
        return mod.isEmpty() ? cls : mod + " (" + cls.substring(cls.lastIndexOf('.') + 1) + ")";
    }
}
