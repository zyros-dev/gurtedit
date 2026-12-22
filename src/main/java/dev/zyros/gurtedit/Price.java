package dev.zyros.gurtedit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/** What one placed block costs, and gives back when removed: a list, because a Carpenter's frame holds items. */
final class Price {

    private Price() {}

    /** Blocks whose price (and whose write) depends on their tile entity NBT. */
    static boolean fromNbt(Block b) {
        return ArchCraft.isShape(b) || Carpenters.isFrame(b) || Micro.isBlock(b);
    }

    /** The items, merged (same item, damage and tag summed), or null if refused. {@code te} may be null. */
    static List<ItemStack> of(Block b, int meta, NBTTagCompound te, Rules rules, World w) {
        List<ItemStack> raw;
        if (ArchCraft.isShape(b)) {
            ItemStack s = ArchCraft.costOf(b, meta, te, rules, w);
            raw = s == null ? null : Collections.singletonList(s);
        } else if (Carpenters.isFrame(b)) {
            raw = Carpenters.costOf(b, meta, te, rules, w);
        } else if (Micro.isBlock(b)) {
            raw = Micro.costOf(b, meta, te, rules, w);
        } else {
            ItemStack s = Rules.costOf(b, meta);
            raw = s == null ? null : Collections.singletonList(s);
        }
        return raw == null ? null : merge(raw);
    }

    static NBTTagCompound teAt(World w, int x, int y, int z) {
        TileEntity te = w.getTileEntity(x, y, z);
        if (te == null) return null;
        NBTTagCompound n = new NBTTagCompound();
        te.writeToNBT(n);
        return n;
    }

    static List<ItemStack> merge(List<ItemStack> in) {
        List<ItemStack> out = new ArrayList<>();
        outer: for (ItemStack s : in) {
            for (ItemStack o : out) if (Inv.same(o, s)) {
                o.stackSize += s.stackSize;
                continue outer;
            }
            out.add(s.copy());
        }
        return out;
    }

    /** First stack in {@code want} that {@code have} lacks, or null if all are there. */
    static ItemStack missing(net.minecraft.entity.player.InventoryPlayer inv, List<ItemStack> want) {
        for (ItemStack s : want) if (Inv.count(inv, s) < s.stackSize) return s;
        return null;
    }

    /** Whether all of {@code give} fits once {@code take} (may be null) has been taken. Conservative across stacks. */
    static boolean fits(net.minecraft.entity.player.InventoryPlayer inv, List<ItemStack> give, List<ItemStack> take) {
        int freeSlots = 0;
        for (ItemStack s : inv.mainInventory) if (s == null) freeSlots++;
        int needSlots = 0;
        for (ItemStack g : give) {
            int max = Math.min(g.getMaxStackSize(), inv.getInventoryStackLimit());
            int topUp = 0;
            for (ItemStack s : inv.mainInventory) if (Inv.same(s, g)) topUp += Math.max(0, max - s.stackSize);
            if (take != null) for (ItemStack t : take) if (Inv.same(t, g)) topUp += t.stackSize;
            int rest = Math.max(0, g.stackSize - topUp);
            needSlots += (rest + max - 1) / max;
        }
        return needSlots <= freeSlots;
    }
}
