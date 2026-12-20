package dev.zyros.gurtedit;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;

import com.sk89q.worldedit.WorldEdit;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLServerStartingEvent;

/**
 * Server-only layer on WorldEdit (GTNH fork): for players, WorldEdit may only place whitelisted cosmetic blocks, each
 * paid from the player's main inventory; removed whitelisted blocks are given back; natural and functional blocks are
 * never removed. Which WorldEdit commands a player may run is set by ServerUtilities ranks
 * (server/config/apply-commands.py).
 */
@Mod(
    modid = GurtEdit.MODID,
    name = "GurtEdit",
    version = Tags.VERSION,
    acceptableRemoteVersions = "*",
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "required-after:worldedit")
public class GurtEdit {

    public static final String MODID = "gurtedit";

    private Rules rules;
    private Gate gate;
    /** Registered at init so it sees every chunk load, including the spawn chunks loaded before server start. */
    private final Placed placed = new Placed();

    @Mod.EventHandler
    public void init(cpw.mods.fml.common.event.FMLInitializationEvent event) {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(placed);
    }

    static Path whitelistFile() {
        return Loader.instance()
            .getConfigDir()
            .toPath()
            .resolve("gurtedit-whitelist.txt");
    }

    static Path policyFile() {
        return whitelistFile().resolveSibling(Policy.FILE);
    }

    /** Loads config/gurtedit-policy.js and installs it. Null on success, else the error (old policy kept). */
    static String reloadPolicy() {
        try {
            Policy.install(Policy.load(policyFile()));
            Who.forget();
            return null;
        } catch (Policy.Bad e) {
            return "policy not loaded: " + e.getMessage();
        } catch (Throwable e) { // incl. a class-loading Error: GurtEdit then refuses edits, the server still starts
            return "policy not loaded: " + e;
        }
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        RuleSet set;
        try {
            set = Rules.load(whitelistFile());
        } catch (IOException e) {
            FMLLog.severe("[GurtEdit] cannot read whitelist, nothing is allowed: %s", e);
            set = RuleSet.parse(new ArrayList<>());
        }
        for (String err : set.errors()) FMLLog.warning("[GurtEdit] whitelist %s", err);
        String perr = reloadPolicy();
        if (perr != null) {
            FMLLog.severe("[GurtEdit] %s; using the bundled default policy", perr);
            try {
                Policy.install(Policy.compile(Policy.bundled(), "default-policy.js"));
            } catch (Throwable e) {
                FMLLog.severe("[GurtEdit] bundled policy failed, every block is refused: %s", e);
            }
        }
        rules = new Rules(set);
        placed.rules = rules;
        gate = new Gate(rules, !"false".equals(System.getProperty("gurtedit.exemptOps")), placed);
        WorldEdit.getInstance()
            .getEventBus()
            .register(gate);
        FMLCommonHandler.instance()
            .bus()
            .register(gate);
        event.registerServerCommand(new Cmd());
        FMLLog.info("[GurtEdit] %d whitelist rules, ops exempt: %s", set.size(), gate.exemptOps);
    }

    /**
     * /gurtedit [hand|item]: help, or whether a block is allowed. Operators and console only: reload, dump, status, and
     * allow|natural|deny|unlist &lt;mod:name[:meta]|hand&gt;, which edit the whitelist file and reload it (no restart).
     */
    final class Cmd extends CommandBase {

        @Override
        public String getCommandName() {
            return "gurtedit";
        }

        @Override
        public String getCommandUsage(ICommandSender s) {
            return "/gurtedit [hand|mod:block[:damage]]";
        }

        @Override
        public int getRequiredPermissionLevel() {
            return 0;
        }

        @Override
        public boolean canCommandSenderUseCommand(ICommandSender s) {
            return true;
        }

        private boolean admin(ICommandSender s) {
            return !(s instanceof EntityPlayerMP) || Gate.isOp((EntityPlayerMP) s);
        }

        private void say(ICommandSender s, String msg, EnumChatFormatting c) {
            ChatComponentText t = new ChatComponentText(msg);
            t.getChatStyle()
                .setColor(c);
            s.addChatMessage(t);
        }

        @Override
        public void processCommand(ICommandSender s, String[] args) {
            String sub = args.length == 0 ? "" : args[0];
            try {
                if (("reload".equals(sub) || "dump".equals(sub) || "status".equals(sub)) && admin(s)) {
                    admin(s, sub);
                } else if (EDITS.contains(sub) && admin(s)) {
                    edit(s, sub, args);
                } else if ("why".equals(sub) && s instanceof EntityPlayerMP) {
                    why((EntityPlayerMP) s, args);
                } else if (s instanceof EntityPlayerMP) {
                    check((EntityPlayerMP) s, args);
                } else {
                    say(s, ADMIN_USAGE, EnumChatFormatting.GRAY);
                }
            } catch (IOException e) {
                say(s, "[GurtEdit] " + e, EnumChatFormatting.RED);
            }
        }

        private final java.util.Set<String> EDITS = new java.util.HashSet<>(
            java.util.Arrays.asList("allow", "natural", "deny", "unlist"));
        private static final String ADMIN_USAGE = "/gurtedit reload|dump|status, /gurtedit allow|natural|deny|unlist <mod:name[:meta]|hand>";

        /** Appends (or for unlist removes) one whitelist line, then reloads. */
        private void edit(ICommandSender s, String kind, String[] args) throws IOException {
            if (args.length != 2) {
                say(s, ADMIN_USAGE, EnumChatFormatting.RED);
                say(
                    s,
                    "allow: place and remove; natural: place only; deny: never; unlist: drop the lines for it. hand = the block you hold, all colours/variants.",
                    EnumChatFormatting.GRAY);
                return;
            }
            String pat = args[1];
            Block probe = null;
            int probeMeta = 0;
            if ("hand".equalsIgnoreCase(pat)) {
                ItemStack held = s instanceof EntityPlayerMP ? ((EntityPlayerMP) s).getHeldItem() : null;
                int[] pl = Rules.placementOf(held);
                if (pl == null) {
                    say(s, "Hold the block you mean.", EnumChatFormatting.RED);
                    return;
                }
                probe = Block.getBlockById(pl[0]);
                probeMeta = pl[1];
                pat = Rules.name(probe);
            } else {
                if (!pat.contains(":")) pat = "minecraft:" + pat;
                String[] p = pat.split(":");
                probe = Block.getBlockFromName(p[0] + ":" + p[1]);
                if (p.length == 3 && p[2].chars()
                    .allMatch(Character::isDigit)) probeMeta = Integer.parseInt(p[2]);
                if (probe == null && !"*".equals(p[1])) {
                    say(s, "No block called " + p[0] + ":" + p[1] + ".", EnumChatFormatting.RED);
                    return;
                }
            }
            RuleSet one = RuleSet.parse(java.util.Collections.singletonList("allow " + pat));
            if (!one.errors()
                .isEmpty()) {
                say(
                    s,
                    "Bad pattern: " + one.errors()
                        .get(0),
                    EnumChatFormatting.RED);
                return;
            }
            Path f = whitelistFile();
            Rules.load(f); // writes the default if missing
            List<String> lines = new ArrayList<>(Files.readAllLines(f, StandardCharsets.UTF_8));
            String who = s.getCommandSenderName();
            if ("unlist".equals(kind)) {
                int before = lines.size();
                final String target = pat;
                lines.removeIf(l -> {
                    String body = l.contains("#") ? l.substring(0, l.indexOf('#')) : l;
                    String[] parts = body.trim()
                        .split("\\s+");
                    return parts.length == 2 && parts[1].equals(target);
                });
                int gone = before - lines.size();
                if (gone == 0) {
                    say(
                        s,
                        "No whitelist line for " + pat + " (a mod-wide rule like chisel:* may still cover it).",
                        EnumChatFormatting.YELLOW);
                    return;
                }
                say(s, "[GurtEdit] removed " + gone + " line(s) for " + pat, EnumChatFormatting.GRAY);
            } else {
                lines.add(kind + " " + pat + "   # " + who + " " + java.time.LocalDate.now());
            }
            Files.write(f, lines, StandardCharsets.UTF_8);
            RuleSet set = Rules.load(f);
            rules.replace(set);
            FMLLog.info("[GurtEdit] %s: %s %s (%d rules)", who, kind, pat, set.size());
            if (!"unlist".equals(kind))
                say(s, "[GurtEdit] " + kind + " " + pat + " added, " + set.size() + " rules", EnumChatFormatting.GRAY);
            if (probe != null) {
                World w = s.getEntityWorld();
                RuleSet.Verdict v = rules.verdict(probe, probeMeta, w);
                String n = Rules.name(probe) + ":" + probeMeta;
                if (v == RuleSet.Verdict.PLACE_AND_REMOVE)
                    say(s, n + " now: place and remove.", EnumChatFormatting.GREEN);
                else if (v == RuleSet.Verdict.PLACE_ONLY) say(s, n + " now: place only.", EnumChatFormatting.YELLOW);
                else say(s, n + " now: not allowed (" + rules.why(probe, probeMeta, w) + ").", EnumChatFormatting.RED);
            }
        }

        private void admin(ICommandSender s, String sub) throws IOException {
            switch (sub) {
                case "reload": {
                    String perr = reloadPolicy();
                    if (perr != null)
                        say(s, "[GurtEdit] " + perr + " (previous policy still in force)", EnumChatFormatting.RED);
                    else say(s, "[GurtEdit] reloaded " + Policy.FILE, EnumChatFormatting.GRAY);
                    RuleSet set = Rules.load(whitelistFile());
                    rules.replace(set);
                    say(
                        s,
                        "[GurtEdit] reloaded " + set.size()
                            + " rules, "
                            + set.errors()
                                .size()
                            + " errors",
                        EnumChatFormatting.GRAY);
                    for (String e : set.errors()) say(s, "  " + e, EnumChatFormatting.RED);
                    break;
                }
                case "dump": {
                    Path out = whitelistFile().resolveSibling("gurtedit-resolved.txt");
                    say(s, "[GurtEdit] " + dump(out) + " allowed blocks written to " + out, EnumChatFormatting.GRAY);
                    break;
                }
                default:
                    say(
                        s,
                        "[GurtEdit] " + rules.ruleCount()
                            + " rules, ops exempt: "
                            + gate.exemptOps
                            + ", "
                            + placed.count()
                            + " player-placed blocks in loaded chunks",
                        EnumChatFormatting.GRAY);
            }
        }

        /** /gurtedit why [page]: the last edit's skipped blocks, by reason, with what the reason means and where. */
        private void why(EntityPlayerMP p, String[] args) {
            Skips sk = gate.last.get(p.getUniqueID());
            if (sk == null) {
                say(
                    p,
                    "Nothing was skipped in your last edit (or you have not edited since logging in).",
                    EnumChatFormatting.GRAY);
                return;
            }
            List<String> lines = sk.details();
            int per = 9, pages = (lines.size() + per - 1) / per;
            int page = 1;
            if (args.length > 1) try {
                page = Integer.parseInt(args[1]);
            } catch (NumberFormatException ignored) {}
            page = Math.max(1, Math.min(pages, page));
            say(
                p,
                "GurtEdit, last edit: " + sk.total + " skipped (page " + page + "/" + pages + ")",
                EnumChatFormatting.LIGHT_PURPLE);
            for (String l : lines.subList((page - 1) * per, Math.min(lines.size(), page * per))) {
                if (l.startsWith("#")) say(p, l.substring(1), EnumChatFormatting.YELLOW);
                else say(p, l, EnumChatFormatting.GRAY);
            }
            if (page < pages) say(p, "/gurtedit why " + (page + 1) + " for more", EnumChatFormatting.DARK_GRAY);
        }

        private void check(EntityPlayerMP p, String[] args) {
            ItemStack stack;
            if (args.length == 0 || "hand".equalsIgnoreCase(args[0])) {
                stack = p.getHeldItem();
                if (stack == null || (args.length == 0 && Rules.placementOf(stack) == null)) {
                    say(
                        p,
                        "GurtEdit: WorldEdit for cosmetic blocks only. Every block you place comes out of your inventory;",
                        EnumChatFormatting.LIGHT_PURPLE);
                    say(
                        p,
                        "It only removes blocks players placed (given back to you); terrain, world-generated and functional blocks stay.",
                        EnumChatFormatting.LIGHT_PURPLE);
                    say(
                        p,
                        "Wooden axe: left/right click to select, then //set, //replace, //walls, //copy, //paste, //undo ...",
                        EnumChatFormatting.GRAY);
                    say(
                        p,
                        "/gurtedit while holding a block says whether it is allowed; /gurtedit why explains what your last edit skipped.",
                        EnumChatFormatting.GRAY);
                    return;
                }
            } else {
                String nm = args[0];
                int dmg = 0;
                int last = nm.lastIndexOf(':');
                if (last > 0 && last < nm.length() - 1
                    && nm.substring(last + 1)
                        .chars()
                        .allMatch(Character::isDigit)) {
                    dmg = Integer.parseInt(nm.substring(last + 1));
                    nm = nm.substring(0, last);
                }
                Object item = Item.itemRegistry.getObject(nm.contains(":") ? nm : "minecraft:" + nm);
                if (!(item instanceof Item)) {
                    say(p, "No item called " + nm + ".", EnumChatFormatting.RED);
                    return;
                }
                stack = new ItemStack((Item) item, 1, dmg);
            }
            int[] pl = Rules.placementOf(stack);
            if (pl == null) {
                say(p, stack.getDisplayName() + " does not place a block.", EnumChatFormatting.RED);
                return;
            }
            Block b = Block.getBlockById(pl[0]);
            if (b == null || b == Blocks.air) return;
            String n = stack.getDisplayName() + " (" + Rules.name(b) + ":" + pl[1] + ")";
            switch (rules.verdict(b, pl[1], p.worldObj)) {
                case PLACE_AND_REMOVE:
                    say(p, n + ": allowed, can be placed and removed.", EnumChatFormatting.GREEN);
                    break;
                case PLACE_ONLY:
                    say(p, n + ": can be placed, never removed (it occurs naturally).", EnumChatFormatting.YELLOW);
                    break;
                default:
                    say(p, n + ": not allowed (" + rules.why(b, pl[1], p.worldObj) + ").", EnumChatFormatting.RED);
            }
        }
    }

    /** Every registered block with at least one allowed meta, then the whitelist matches the fixed rules refused. */
    private int dump(Path out) throws IOException {
        World w = MinecraftServer.getServer()
            .worldServerForDimension(0);
        List<String> lines = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        RuleSet raw = Rules.load(whitelistFile());
        for (Object o : Block.blockRegistry) {
            Block b = (Block) o;
            StringBuilder both = new StringBuilder(), place = new StringBuilder();
            for (int m = 0; m < 16; m++) {
                RuleSet.Verdict v = rules.verdict(b, m, w);
                if (v == RuleSet.Verdict.PLACE_AND_REMOVE) both.append(both.length() == 0 ? "" : ",")
                    .append(m);
                else if (v == RuleSet.Verdict.PLACE_ONLY) place.append(place.length() == 0 ? "" : ",")
                    .append(m);
            }
            String name = Rules.name(b);
            if (both.length() > 0 || place.length() > 0) {
                lines.add(
                    name + (both.length() > 0 ? "  place+remove:" + both : "")
                        + (place.length() > 0 ? "  place-only:" + place : ""));
            } else if (raw.verdict(name, 0) != RuleSet.Verdict.NO) {
                refused.add(name + "  refused: " + rules.why(b, 0, w));
            }
        }
        Collections.sort(lines);
        Collections.sort(refused);
        try (Writer wr = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            for (String l : lines) wr.write(l + "\n");
            wr.write("\n# matched by the whitelist but refused by the fixed safety rules:\n");
            for (String l : refused) wr.write(l + "\n");
        }
        return lines.size();
    }
}
