package dev.zyros.gurtedit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/**
 * What one edit skipped, by reason, then by block type, with where (players asked 20 Dec 2026 what "protected" meant:
 * a bare count says nothing about what or why). Summarised in chat after the edit; {@code /gurtedit why} lists it.
 */
final class Skips {

    /** Positions kept per reason and block type, for /gurtedit why. */
    static final int KEEP = 20;

    enum Reason {

        OUT_OF("out of blocks", "you have none of these left in your main inventory (36 slots, not backpacks or AE2)"),
        NOT_COSMETIC("not cosmetic", "functional or not whitelisted; hold one and run /gurtedit to see why"),
        NOT_PLACED("not player-placed",
            "world-generated, or built before 20 Dec 2026; WorldEdit only removes blocks players placed. Mine them by hand"),
        PROTECTED("protected", "another mod refused the break or place (claims, or that mod's own rules)"),
        FULL("inventory full", "no room in your main inventory for the blocks you would get back");

        final String label, why;

        Reason(String label, String why) {
            this.label = label;
            this.why = why;
        }
    }

    static final class Entry {

        int n;
        final List<int[]> at = new ArrayList<>();
    }

    /** reason (with detail, e.g. "protected by ServerUtilities") -> block name -> entry. Insertion ordered. */
    final Map<String, Map<String, Entry>> byReason = new LinkedHashMap<>();
    final Map<String, Reason> kind = new LinkedHashMap<>();
    int total;

    void add(Reason r, String detail, String block, int x, int y, int z) {
        String key = detail == null ? r.label : r.label + " " + detail;
        kind.putIfAbsent(key, r);
        Entry e = byReason.computeIfAbsent(key, k -> new LinkedHashMap<>())
            .computeIfAbsent(block, k -> new Entry());
        e.n++;
        if (e.at.size() < KEEP) e.at.add(new int[] { x, y, z });
        total++;
    }

    static int count(Map<String, Entry> m) {
        int n = 0;
        for (Entry e : m.values()) n += e.n;
        return n;
    }

    /** Display name of a block as the player knows it (the item's name, so concrete says its colour). */
    static String name(Block b, int meta) {
        if (b == null) return "?";
        try {
            Item it = Item.getItemFromBlock(b);
            if (it != null) {
                String n = new ItemStack(it, 1, it.getHasSubtypes() ? b.damageDropped(meta) : 0).getDisplayName();
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Throwable ignored) {}
        try {
            return b.getLocalizedName();
        } catch (Throwable t) {
            return String.valueOf(Rules.name(b));
        }
    }

    /** One line per reason: "12 not player-placed: White Concrete x10, Stone x2 (first at -11 69 16)". Top 3 types. */
    List<String> summary() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Map<String, Entry>> r : byReason.entrySet()) {
            List<Map.Entry<String, Entry>> types = new ArrayList<>(
                r.getValue()
                    .entrySet());
            types.sort((a, b) -> b.getValue().n - a.getValue().n);
            StringBuilder sb = new StringBuilder("  ").append(count(r.getValue()))
                .append(" ")
                .append(r.getKey())
                .append(": ");
            for (int i = 0; i < Math.min(3, types.size()); i++) {
                if (i > 0) sb.append(", ");
                sb.append(
                    types.get(i)
                        .getKey())
                    .append(" x")
                    .append(
                        types.get(i)
                            .getValue().n);
            }
            if (types.size() > 3) sb.append(", +")
                .append(types.size() - 3)
                .append(" more types");
            int[] p = types.get(0)
                .getValue().at.get(0);
            sb.append(" (e.g. at ")
                .append(p[0])
                .append(' ')
                .append(p[1])
                .append(' ')
                .append(p[2])
                .append(")");
            out.add(sb.toString());
        }
        return out;
    }

    /** Every line for /gurtedit why: reason headers with the explanation, then each block type with positions. */
    List<String> details() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Map<String, Entry>> r : byReason.entrySet()) {
            out.add("#" + count(r.getValue()) + " " + r.getKey() + ": " + kind.get(r.getKey()).why);
            for (Map.Entry<String, Entry> t : r.getValue()
                .entrySet()) {
                StringBuilder sb = new StringBuilder("  ").append(t.getKey())
                    .append(" x")
                    .append(t.getValue().n)
                    .append(": ");
                for (int i = 0; i < t.getValue().at.size(); i++) {
                    int[] p = t.getValue().at.get(i);
                    if (i > 0) sb.append(", ");
                    sb.append(p[0])
                        .append(' ')
                        .append(p[1])
                        .append(' ')
                        .append(p[2]);
                }
                if (t.getValue().n > t.getValue().at.size()) sb.append(", +")
                    .append(t.getValue().n - t.getValue().at.size())
                    .append(" more");
                out.add(sb.toString());
            }
        }
        return out;
    }
}
