package dev.zyros.gurtedit;

import java.util.ArrayList;
import java.util.List;

/**
 * The whitelist file, pure Java (no Minecraft types) so it can be unit tested.
 *
 * <p>
 * One rule per line: {@code allow|natural|deny <pattern>}. A pattern is {@code mod:name}, {@code mod:name:meta} or
 * {@code mod:*}. {@code allow}: may be placed and removed (removal refunds the item). {@code natural}: may be placed
 * but
 * never removed, because it occurs in the world on its own (removing it would be mining). {@code deny} wins over both.
 * When allow and natural both match, natural wins. Blank lines and {@code #} comments are ignored.
 */
public final class RuleSet {

    public enum Verdict {
        /** Not on the list, or denied. */
        NO,
        /** May be placed, never removed. */
        PLACE_ONLY,
        /** May be placed and removed. */
        PLACE_AND_REMOVE
    }

    static final class Rule {

        final String kind;
        final String mod;
        final String name; // "*" = whole mod
        final int meta; // -1 = any

        Rule(String kind, String mod, String name, int meta) {
            this.kind = kind;
            this.mod = mod;
            this.name = name;
            this.meta = meta;
        }

        boolean matches(String mod, String name, int meta) {
            if (!this.mod.equals(mod)) return false;
            if (!"*".equals(this.name) && !this.name.equals(name)) return false;
            return this.meta < 0 || this.meta == meta;
        }
    }

    private final List<Rule> rules = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();

    public static RuleSet parse(Iterable<String> lines) {
        RuleSet rs = new RuleSet();
        int n = 0;
        for (String raw : lines) {
            n++;
            String line = raw;
            int hash = line.indexOf('#');
            if (hash >= 0) line = line.substring(0, hash);
            line = line.trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split("\\s+");
            if (parts.length != 2) {
                rs.errors.add("line " + n + ": expected '<allow|natural|deny> <mod:name[:meta]>'");
                continue;
            }
            String kind = parts[0].toLowerCase();
            if (!kind.equals("allow") && !kind.equals("natural") && !kind.equals("deny")) {
                rs.errors.add("line " + n + ": unknown rule '" + parts[0] + "'");
                continue;
            }
            String[] p = parts[1].split(":");
            if (p.length < 2 || p.length > 3 || p[0].isEmpty() || p[1].isEmpty()) {
                rs.errors.add("line " + n + ": bad pattern '" + parts[1] + "'");
                continue;
            }
            int meta = -1;
            if (p.length == 3 && !"*".equals(p[2])) {
                try {
                    meta = Integer.parseInt(p[2]);
                } catch (NumberFormatException e) {
                    rs.errors.add("line " + n + ": bad meta '" + p[2] + "'");
                    continue;
                }
                if (meta < 0 || meta > 15) {
                    rs.errors.add("line " + n + ": meta must be 0-15");
                    continue;
                }
            }
            rs.rules.add(new Rule(kind, p[0], p[1], meta));
        }
        return rs;
    }

    /** @param registryName {@code mod:name} as the block registry gives it */
    public Verdict verdict(String registryName, int meta) {
        if (registryName == null) return Verdict.NO;
        int c = registryName.indexOf(':');
        String mod = c < 0 ? "minecraft" : registryName.substring(0, c);
        String name = c < 0 ? registryName : registryName.substring(c + 1);
        boolean allow = false, natural = false;
        for (Rule r : rules) {
            if (!r.matches(mod, name, meta)) continue;
            switch (r.kind) {
                case "deny":
                    return Verdict.NO;
                case "natural":
                    natural = true;
                    break;
                default:
                    allow = true;
            }
        }
        if (natural) return Verdict.PLACE_ONLY;
        return allow ? Verdict.PLACE_AND_REMOVE : Verdict.NO;
    }

    public List<String> errors() {
        return errors;
    }

    public int size() {
        return rules.size();
    }
}
