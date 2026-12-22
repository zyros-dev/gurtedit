package dev.zyros.gurtedit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * Forge Microblocks: covers, panels, slabs, strips, posts, nooks, hollow covers (players asked 22 Dec 2026). Every one
 * is a part inside the single block ForgeMultipart:block, whose tile entity NBT lists {@code parts:[{id, shape,
 * material}]}. A block is priced as breaking all its parts drops it (Microblock.getDrops): size {@code shape >> 4} is
 * split into items of size 4, 2 and 1, damage {@code class << 8 | size}, tag {@code {mat:<material>}}.
 *
 * <p>
 * A block holding any other part (cables, pipes, wires, torches...) is refused whole, both ways: those are functional
 * and their contents cannot be priced. Without NBT (//set ForgeMultipart:block) there is nothing to price: refused.
 */
final class Micro {

    static final String BLOCK = "ForgeMultipart:block";
    static final String ITEM = "ForgeMicroblock:microblock";
    /** Part id to the class id in the item damage. A post is an edge that runs through the middle: it drops strips. */
    private static final Map<String, Integer> CLASSES = new HashMap<>();
    static {
        CLASSES.put("mcr_face", 0);
        CLASSES.put("mcr_hllw", 1);
        CLASSES.put("mcr_cnr", 2);
        CLASSES.put("mcr_edge", 3);
        CLASSES.put("mcr_post", 3);
    }

    private Micro() {}

    static boolean isBlock(Block b) {
        return b != null && BLOCK.equals(Rules.name(b));
    }

    static boolean isItem(ItemStack s) {
        return s != null && ITEM.equals(Item.itemRegistry.getNameForObject(s.getItem()));
    }

    /** Every item the block's parts drop, or null if refused. */
    static List<ItemStack> costOf(Block b, int meta, NBTTagCompound te, Rules rules, World w) {
        if (!isBlock(b) || te == null) return null;
        if (rules != null && rules.verdict(b, meta, w) == RuleSet.Verdict.NO) return null;
        Object item = Item.itemRegistry.getObject(ITEM);
        List<Drop> drops = dropsOf(te);
        if (!(item instanceof Item) || drops == null) return null;
        List<ItemStack> out = new ArrayList<>();
        for (Drop d : drops) {
            ItemStack s = new ItemStack((Item) item, d.count, d.damage);
            NBTTagCompound tag = new NBTTagCompound();
            tag.setString("mat", d.material);
            s.setTagCompound(tag);
            out.add(s);
        }
        return out;
    }

    static final class Drop {

        final int damage, count;
        final String material;

        Drop(int damage, int count, String material) {
            this.damage = damage;
            this.count = count;
            this.material = material;
        }
    }

    /** Pure part of {@link #costOf}, testable without a world. Null unless every part is a microblock. */
    static List<Drop> dropsOf(NBTTagCompound te) {
        NBTTagList parts = te.getTagList("parts", 10);
        if (parts.tagCount() == 0) return null;
        List<Drop> out = new ArrayList<>();
        for (int i = 0; i < parts.tagCount(); i++) {
            NBTTagCompound p = parts.getCompoundTagAt(i);
            Integer cls = CLASSES.get(p.getString("id"));
            String mat = p.getString("material");
            int size = p.getByte("shape") >> 4;
            if (cls == null || mat.isEmpty() || size < 1 || size > 7) return null;
            for (int unit = 4; unit > 0; unit >>= 1) {
                int n = size / unit;
                size -= n * unit;
                if (n > 0) out.add(new Drop(cls << 8 | unit, n, mat));
            }
        }
        return out;
    }

    /** Breaking by hand takes one part; the block stays while others remain. */
    static boolean staysAfterBreak(World w, int x, int y, int z, Block b) {
        if (!isBlock(b)) return false;
        TileEntity te = w.getTileEntity(x, y, z);
        if (te == null) return false;
        NBTTagCompound n = new NBTTagCompound();
        te.writeToNBT(n);
        return n.getTagList("parts", 10)
            .tagCount() > 1;
    }
}
