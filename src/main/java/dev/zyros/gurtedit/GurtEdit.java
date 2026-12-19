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

    /** /gurtedit [hand|item]: help, or whether a block is allowed. reload|dump|status: operators and console only. */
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
                } else if (s instanceof EntityPlayerMP) {
                    check((EntityPlayerMP) s, args);
                } else {
                    say(s, "/gurtedit reload|dump|status", EnumChatFormatting.GRAY);
                }
            } catch (IOException e) {
                say(s, "[GurtEdit] " + e, EnumChatFormatting.RED);
            }
        }

        private void admin(ICommandSender s, String sub) throws IOException {
            switch (sub) {
                case "reload": {
                    RuleSet set = Rules.load(whitelistFile());
                    rules.replace(set);
                    say(s, "[GurtEdit] reloaded " + set.size() + " rules, " + set.errors().size() + " errors", EnumChatFormatting.GRAY);
                    for (String e : set.errors()) say(s, "  " + e, EnumChatFormatting.RED);
                    break;
                }
                case "dump": {
                    Path out = whitelistFile().resolveSibling("gurtedit-resolved.txt");
                    say(s, "[GurtEdit] " + dump(out) + " allowed blocks written to " + out, EnumChatFormatting.GRAY);
                    break;
                }
                default:
                    say(s, "[GurtEdit] " + rules.ruleCount() + " rules, ops exempt: " + gate.exemptOps + ", " + placed.count() + " player-placed blocks in loaded chunks", EnumChatFormatting.GRAY);
            }
        }

        private void check(EntityPlayerMP p, String[] args) {
            ItemStack stack;
            if (args.length == 0 || "hand".equalsIgnoreCase(args[0])) {
                stack = p.getHeldItem();
                if (stack == null || (args.length == 0 && Rules.placementOf(stack) == null)) {
                    say(p, "GurtEdit: WorldEdit for cosmetic blocks only. Every block you place comes out of your inventory;", EnumChatFormatting.LIGHT_PURPLE);
                    say(p, "It only removes blocks players placed (given back to you); terrain, world-generated and functional blocks stay.", EnumChatFormatting.LIGHT_PURPLE);
                    say(p, "Wooden axe: left/right click to select, then //set, //replace, //walls, //copy, //paste, //undo ...", EnumChatFormatting.GRAY);
                    say(p, "/gurtedit while holding a block says whether it is allowed.", EnumChatFormatting.GRAY);
                    return;
                }
            } else {
                String nm = args[0];
                int dmg = 0;
                int last = nm.lastIndexOf(':');
                if (last > 0 && last < nm.length() - 1 && nm.substring(last + 1)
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
