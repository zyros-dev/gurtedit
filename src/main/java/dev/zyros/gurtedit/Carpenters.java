package dev.zyros.gurtedit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;

/**
 * Carpenter's Blocks frames (cowfishh asked 20 Dec 2026 for the wedge slope). A frame is a tile entity holding items:
 * covers (a block per side), dyes, overlays and a glowstone illuminator, all dropped when it is broken
 * (BlockCoverable.getDrops). So one placed frame costs exactly what breaking it drops: the frame item plus every
 * attribute item, and removing one gives all of them back. Copy and paste can therefore never make an item.
 *
 * <p>
 * Only the purely cosmetic frames: block, slope, stairs (doors, levers, safes, beds... are functional). A cover must
 * itself be a whitelisted cosmetic block (no bedrock covers: the frame takes its cover's hardness). Overlays (vines,
 * webs, snow...) are refused. A pasted frame's owner (who may edit it) becomes the pasting player.
 */
final class Carpenters {

    static final String MOD = "CarpentersBlocks";
    private static final Set<String> FRAMES = new HashSet<>(
        Arrays.asList(MOD + ":blockCarpentersBlock", MOD + ":blockCarpentersSlope", MOD + ":blockCarpentersStairs"));
    // TEBase attribute ids: covers 0-6, dyes 7-13, overlays 14-20, illuminator 21; 22+ flower pot only.
    private static final int LAST_COVER = 6, LAST_DYE = 13, ILLUMINATOR = 21;

    private Carpenters() {}

    static boolean isFrame(Block b) {
        return b != null && FRAMES.contains(Rules.name(b));
    }

    /** The frame item plus every attribute item, or null if refused. {@code te} may be null (a bare frame). */
    static List<ItemStack> costOf(Block b, int meta, NBTTagCompound te, Rules rules, World w) {
        if (!isFrame(b)) return null;
        if (rules != null && rules.verdict(b, meta, w) == RuleSet.Verdict.NO) return null;
        ItemStack frame = Rules.baseCostOf(b, meta);
        if (frame == null) return null;
        List<ItemStack> out = new ArrayList<>();
        out.add(frame);
        if (te == null) return out;
        NBTTagList attrs = te.getTagList("cbAttrList", 10);
        for (int i = 0; i < attrs.tagCount(); i++) {
            NBTTagCompound a = attrs.getCompoundTagAt(i);
            int id = a.getByte("cbAttribute") & 255;
            ItemStack s = ItemStack.loadItemStackFromNBT(a);
            if (s == null || s.getItem() == null) return null;
            s = s.copy();
            s.stackSize = 1;
            if (id <= LAST_COVER) {
                if (!(s.getItem() instanceof ItemBlock)) return null;
                Block cover = Block.getBlockFromItem(s.getItem());
                if (cover == null || cover == Blocks.air || isFrame(cover)) return null;
                int cm = s.getItem()
                    .getMetadata(s.getItemDamage()) & 15;
                if (rules == null || rules.verdict(cover, cm, w) == RuleSet.Verdict.NO) return null;
            } else if (id > LAST_DYE && id != ILLUMINATOR) {
                return null; // overlays, plant, soil, fertilizer, upgrade
            }
            out.add(s);
        }
        return out;
    }

    /** Makes {@code p} the owner, as hand placement would (ProtectedObject.toString). */
    static void setOwner(NBTTagCompound te, EntityPlayerMP p) {
        MinecraftServer srv = MinecraftServer.getServer();
        te.setString(
            "cbOwner",
            srv != null && srv.isServerInOnlineMode() ? p.getUniqueID()
                .toString() : p.getDisplayName());
    }
}
