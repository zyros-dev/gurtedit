package dev.zyros.gurtedit;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockIce;
import net.minecraft.block.BlockLadder;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.BlockPortal;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockSoulSand;
import net.minecraft.block.BlockTrapDoor;
import net.minecraft.block.BlockVine;
import net.minecraft.block.BlockWeb;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;
import net.minecraftforge.common.IPlantable;
import net.minecraftforge.fluids.IFluidBlock;

/** Whitelist plus the fixed safety exclusions, resolved per block and meta (cached). */
public final class Rules {

    private static final Random RAND = new Random();

    private volatile RuleSet set;
    private final Map<Block, RuleSet.Verdict[]> cache = new IdentityHashMap<>();
    private final Map<Block, String> whyCache = new IdentityHashMap<>();

    public Rules(RuleSet set) {
        this.set = set;
    }

    /** Reads {@code file}, writing the bundled default there first if it does not exist. */
    public static RuleSet load(Path file) throws IOException {
        if (!Files.exists(file)) {
            try (InputStream in = Rules.class.getResourceAsStream("/assets/gurtedit/default-whitelist.txt")) {
                if (in == null) throw new IOException("default whitelist missing from jar");
                Files.createDirectories(file.getParent());
                Files.copy(in, file);
            }
        }
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        return RuleSet.parse(lines);
    }

    public synchronized void replace(RuleSet s) {
        set = s;
        cache.clear();
        whyCache.clear();
    }

    public static String name(Block b) {
        Object n = Block.blockRegistry.getNameForObject(b);
        return n == null ? null : n.toString();
    }

    /** Null when the block is not excluded by the fixed rules, else the reason. */
    public static String fixedExclusion(Block b, int meta, World w) {
        if (b == Blocks.air) return "air";
        if (b.hasTileEntity(meta)) return "has a tile entity";
        if (b instanceof BlockFalling) return "falls";
        if (b instanceof BlockLiquid || b instanceof IFluidBlock
            || b.getMaterial()
                .isLiquid())
            return "fluid";
        if (b instanceof IPlantable || b instanceof BlockBush) return "plant";
        if (b.canProvidePower()) return "redstone";
        if (b instanceof BlockPortal) return "portal";
        if (b instanceof BlockIce) return "melts into water";
        if (b instanceof BlockSoulSand) return "functional (soul sand)";
        if (b instanceof BlockLadder || b instanceof BlockVine) return "climbable";
        if (b instanceof BlockWeb) return "trap";
        if (b instanceof BlockDoor || b instanceof BlockFenceGate || b instanceof BlockTrapDoor) return "door or gate";
        if (b.getBlockHardness(w, 0, 0, 0) < 0) return "unbreakable";
        try {
            if (b.isBeaconBase(w, 0, 0, 0, 0, 0, 0)) return "beacon base";
        } catch (Throwable ignored) {}
        try {
            if (b.getEnchantPowerBonus(w, 0, 0, 0) > 0) return "enchanting power";
        } catch (Throwable ignored) {}
        if (!(Item.getItemFromBlock(b) instanceof ItemBlock) && !isDoubleSlab(b)) return "no block item";
        return null;
    }

    public synchronized RuleSet.Verdict verdict(Block b, int meta, World w) {
        if (b == null || meta < 0 || meta > 15) return RuleSet.Verdict.NO;
        RuleSet.Verdict[] v = cache.get(b);
        if (v == null) {
            v = new RuleSet.Verdict[16];
            cache.put(b, v);
        }
        if (v[meta] == null) {
            String why;
            try {
                // ArchitectureCraft shapes and Carpenter's frames are tile entities but purely cosmetic; priced by
                // their
                // NBT (Price).
                why = Price.fromNbt(b) ? null : fixedExclusion(b, meta, w);
            } catch (Throwable t) {
                why = "error: " + t;
            }
            v[meta] = why != null ? RuleSet.Verdict.NO : set.verdict(name(b), meta);
            if (why != null && meta == 0) whyCache.put(b, why);
        }
        return v[meta];
    }

    /** Why a block is refused, for /gurtedit. */
    public String why(Block b, int meta, World w) {
        String fixed = Price.fromNbt(b) ? null : fixedExclusion(b, meta, w);
        if (fixed != null) return fixed;
        RuleSet.Verdict v = set.verdict(name(b), meta);
        return v == RuleSet.Verdict.NO ? "not on the whitelist" : null;
    }

    static boolean isDoubleSlab(Block b) {
        return b instanceof BlockSlab && b.isOpaqueCube();
    }

    /**
     * The inventory item (with count) that pays for one placed block, or null if there is none. Double slabs cost two
     * single slabs.
     */
    public static ItemStack costOf(Block b, int meta) {
        if (Price.fromNbt(b)) return null; // priced from the tile entity NBT: Price.of
        return baseCostOf(b, meta);
    }

    /** {@link #costOf} without the tile entity check: the block's own item. */
    static ItemStack baseCostOf(Block b, int meta) {
        if (isDoubleSlab(b)) {
            Item drop = b.getItemDropped(meta, RAND, 0);
            if (drop == null) return null;
            return new ItemStack(drop, 2, b.damageDropped(meta));
        }
        Item item = Item.getItemFromBlock(b);
        if (!(item instanceof ItemBlock)) return null;
        int dmg = item.getHasSubtypes() ? b.damageDropped(meta) : 0;
        return new ItemStack(item, 1, dmg);
    }

    /** The block and meta an inventory item places (as plain right-click would, facing ignored). */
    public static int[] placementOf(ItemStack stack) {
        if (stack == null || !(stack.getItem() instanceof ItemBlock)) return null;
        Block b = Block.getBlockFromItem(stack.getItem());
        if (b == null || b == Blocks.air) return null;
        int meta = stack.getItem()
            .getMetadata(stack.getItemDamage());
        return new int[] { Block.getIdFromBlock(b), meta & 15 };
    }

    public List<String> errors() {
        return set.errors();
    }

    public int ruleCount() {
        return set.size();
    }
}
