package dev.zyros.gurtedit;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fluids.IFluidBlock;

import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.Vector2D;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.blocks.BaseBlock;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.entity.Entity;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.util.Location;
import com.sk89q.worldedit.world.biome.BaseBiome;

/**
 * Sits at WorldEdit's {@code BEFORE_CHANGE} stage, the last step before the world, which every block write of an
 * edit session passes (commands, brushes, paste, undo and redo alike). For a non-exempt player each block must be
 * whitelisted and is paid for from the main inventory; a whitelisted block that is removed is given back; natural and
 * non-cosmetic blocks are never removed; entities and biomes are never changed. Each change also fires the Forge
 * break/place events as the player, so claim protection and block logging see it.
 */
final class GurtExtent extends AbstractDelegateExtent {

    private final WorldServer world;
    private final EntityPlayerMP player;
    private final Gate gate;
    private final Gate.Stats stats;
    private final int dim;

    GurtExtent(Extent extent, WorldServer world, EntityPlayerMP player, Gate gate) {
        super(extent);
        this.world = world;
        this.player = player;
        this.gate = gate;
        this.stats = gate.stats(player);
        this.dim = world.provider.dimensionId;
    }

    private static final boolean DEBUG = Boolean.getBoolean("gurtedit.debug");

    @Override
    public boolean setBlock(Vector pos, BaseBlock block) throws WorldEditException {
        int x = pos.getBlockX(), y = pos.getBlockY(), z = pos.getBlockZ();
        if (y < 0 || y > 255) return false;
        Block to = Block.getBlockById(block.getId());
        int toMeta = block.getData() & 15;
        if (to == null) to = Blocks.air;
        Block cur = world.getBlock(x, y, z);
        int curMeta = world.getBlockMetadata(x, y, z);
        if (cur == to && (curMeta == toMeta || to == Blocks.air)) return false;
        if (player.isDead || player.playerNetServerHandler == null) {
            stats.denied++;
            return false;
        }

        // What is there now: nothing, something soft (tall grass, snow layer), or a block we take back.
        boolean air = cur.isAir(world, x, y, z);
        ItemStack refund = null;
        if (!air) {
            RuleSet.Verdict v = gate.rules.verdict(cur, curMeta, world);
            boolean ownNatural = v == RuleSet.Verdict.PLACE_ONLY && gate.isOwnNatural(player, dim, x, y, z);
            if (v == RuleSet.Verdict.PLACE_AND_REMOVE || ownNatural) {
                refund = Rules.costOf(cur, curMeta);
                if (refund == null) {
                    stats.notCosmetic++;
                    stats.lastRefused = cur;
                    return false;
                }
            } else if (!isSoft(cur, curMeta, x, y, z)) {
                stats.notCosmetic++;
                stats.lastRefused = cur;
                if (DEBUG) cpw.mods.fml.common.FMLLog.info("[GurtEdit] kept %s:%d at %d,%d,%d", Rules.name(cur), curMeta, x, y, z);
                return false;
            }
        }

        // What goes there: air (a removal) or a whitelisted block paid for from the inventory.
        ItemStack cost = null;
        RuleSet.Verdict toVerdict = RuleSet.Verdict.NO;
        if (to != Blocks.air) {
            toVerdict = gate.rules.verdict(to, toMeta, world);
            cost = toVerdict == RuleSet.Verdict.NO ? null : Rules.costOf(to, toMeta);
            if (cost == null) {
                stats.notCosmetic++;
                stats.lastRefused = to;
                return false;
            }
            if (Inv.count(player.inventory, cost) < cost.stackSize) {
                stats.missing++;
                stats.lastMissing = cost;
                return false;
            }
        }
        if (refund != null) {
            int room = Inv.room(player.inventory, refund);
            if (cost != null && Inv.same(refund, cost)) room += cost.stackSize;
            if (room < refund.stackSize) {
                stats.full++;
                return false;
            }
        }

        // Claims and logging: the same events a hand edit fires.
        if (!air && MinecraftForge.EVENT_BUS.post(new BlockEvent.BreakEvent(x, y, z, world, cur, curMeta, player))) {
            stats.denied++;
            return false;
        }
        BlockSnapshot snap = BlockSnapshot.getBlockSnapshot(world, x, y, z);
        if (!super.setBlock(pos, new BaseBlock(Block.getIdFromBlock(to), toMeta))) return false;
        if (to != Blocks.air
            && MinecraftForge.EVENT_BUS.post(new BlockEvent.PlaceEvent(snap, Blocks.air, player))) {
            super.setBlock(pos, new BaseBlock(Block.getIdFromBlock(cur), curMeta));
            stats.denied++;
            return false;
        }

        if (cost != null) {
            Inv.take(player.inventory, cost);
            stats.placed++;
        }
        if (refund != null) {
            Inv.give(player.inventory, refund);
            stats.removed++;
        }
        gate.forgetNatural(player, dim, x, y, z);
        if (toVerdict == RuleSet.Verdict.PLACE_ONLY) gate.rememberNatural(player, dim, x, y, z);
        stats.dirty = true;
        return true;
    }

    /** Clearable without a refund: replaceable plants and snow layers, never fluids or tile entities. */
    private boolean isSoft(Block cur, int meta, int x, int y, int z) {
        if (cur.getMaterial()
            .isLiquid() || cur instanceof IFluidBlock) return false;
        if (cur.hasTileEntity(meta)) return false;
        return cur.isReplaceable(world, x, y, z);
    }

    @Override
    public Entity createEntity(Location location, BaseEntity entity) {
        stats.entities++;
        return null;
    }

    @Override
    public boolean setBiome(Vector2D position, BaseBiome biome) {
        return false;
    }
}
