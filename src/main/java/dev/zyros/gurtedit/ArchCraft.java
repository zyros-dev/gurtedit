package dev.zyros.gurtedit;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

/**
 * ArchitectureCraft shapes (players asked 20 Dec 2026: slopes, roof tiles, cylinders... cut on the sawbench). Purely
 * cosmetic, but each placed shape is a tile entity whose NBT says which shape and which material, so its price is the
 * exact shape item with that NBT, as the mod's own drop builds it (ShapeKind.newStack: the block's item, damage 0, tag
 * {Shape:int, BaseName:string, BaseData:int}). The material does not matter for safety: a shape cut from an iron block
 * is a BlockShape, not a beacon base, and the player pays with the item they cut.
 *
 * <p>
 * Refused: a shape with no NBT (//set ArchitectureCraft:shape, //set hand: WorldEdit builds those without a tile
 * entity tag, so they would place a free default shape), a shape with cladding on it (Name2: the refund would lose the
 * cladding), and the cladding sheet (id 60, an item, not a block).
 */
final class ArchCraft {

    static final String MOD = "ArchitectureCraft";
    static final String SHAPE = MOD + ":shape";
    static final String SHAPE_GLOW = MOD + ":shapeSE";
    private static final int CLADDING_SHEET = 60;

    private ArchCraft() {}

    static boolean isShape(Block b) {
        if (b == null) return false;
        String n = Rules.name(b);
        return SHAPE.equals(n) || SHAPE_GLOW.equals(n);
    }

    /**
     * The shape item that pays for (or is refunded by) one placed shape, or null if refused. {@code teNbt}: the tile
     * entity NBT (WorldEdit's BaseBlock NBT converted to native, or {@code TileEntity.writeToNBT} of the block in the
     * world). Rules decide whether shapes are allowed at all (whitelist {@code allow ArchitectureCraft:shape}).
     */
    static ItemStack costOf(Block b, int meta, NBTTagCompound teNbt, Rules rules, World w) {
        if (!isShape(b) || teNbt == null) return null;
        if (rules != null && rules.verdict(b, meta, w) == RuleSet.Verdict.NO) return null;
        return itemFor(Item.getItemFromBlock(b), teNbt);
    }

    /** Pure part of {@link #costOf}, testable without a world. Null if the NBT does not describe a plain shape. */
    static ItemStack itemFor(Item item, NBTTagCompound te) {
        if (item == null || te == null) return null;
        if (!te.hasKey("Shape") || !te.hasKey("BaseName")) return null;
        int shape = te.getInteger("Shape");
        String base = te.getString("BaseName");
        if (shape == CLADDING_SHEET || base.isEmpty()) return null;
        if (te.hasKey("Name2") && !te.getString("Name2")
            .isEmpty()) return null;
        if (Block.getBlockFromName(base) == null) return null;
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Shape", shape);
        tag.setString("BaseName", base);
        tag.setInteger("BaseData", te.getInteger("BaseData"));
        ItemStack s = new ItemStack(item, 1, 0);
        s.setTagCompound(tag);
        return s;
    }
}
