package dev.zyros.gurtedit;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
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
        if (cur == to && !ArchCraft.isShape(to) && (curMeta == toMeta || to == Blocks.air)) return false;
        if (player.isDead || player.playerNetServerHandler == null) {
            stats.denied++;
            return false;
        }

        // What is there now: nothing, something soft (tall grass, snow layer: only cleared to place a block), or a
        // block a player placed (owner 20 Dec: WorldEdit removes only player-placed blocks, anyone's), given back.
        boolean air = cur.isAir(world, x, y, z);
        ItemStack refund = null;
        if (!air) {
            RuleSet.Verdict v = gate.rules.verdict(cur, curMeta, world);
            if (v != RuleSet.Verdict.NO && gate.placed.has(world, x, y, z)) {
                if (ArchCraft.isShape(cur)) {
                    TileEntity te = world.getTileEntity(x, y, z);
                    NBTTagCompound curTe = null;
                    if (te != null) {
                        curTe = new NBTTagCompound();
                        te.writeToNBT(curTe);
                    }
                    refund = ArchCraft.costOf(cur, curMeta, curTe, gate.rules, world);
                } else {
                    refund = Rules.costOf(cur, curMeta);
                }
                if (refund == null) {
                    stats.notCosmetic++;
                    stats.lastRefused = cur;
                    return false;
                }
            } else if (to == Blocks.air || !isSoft(cur, curMeta, x, y, z)) {
                if (v != RuleSet.Verdict.NO) stats.notPlaced++;
                else {
                    stats.notCosmetic++;
                    stats.lastRefused = cur;
                }
                if (DEBUG) cpw.mods.fml.common.FMLLog.info("[GurtEdit] kept %s:%d at %d,%d,%d", Rules.name(cur), curMeta, x, y, z);
                return false;
            }
        }

        // What goes there: air (a removal) or a whitelisted block paid for from the inventory.
        ItemStack cost = null;
        RuleSet.Verdict toVerdict = RuleSet.Verdict.NO;
        if (to != Blocks.air) {
            toVerdict = gate.rules.verdict(to, toMeta, world);
            if (toVerdict == RuleSet.Verdict.NO) cost = null;
            else if (ArchCraft.isShape(to)) {
                NBTTagCompound toTe = block.getNbtData() == null ? null
                    : com.sk89q.worldedit.forge.NBTConverter.toNative(block.getNbtData());
                cost = ArchCraft.costOf(to, toMeta, toTe, gate.rules, world);
            } else cost = Rules.costOf(to, toMeta);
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
        // Shapes keep their tile entity NBT (shape and material); everything else is written bare.
        BaseBlock out = ArchCraft.isShape(to) ? block : new BaseBlock(Block.getIdFromBlock(to), toMeta);
        if (!super.setBlock(pos, out)) return false;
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
        if (to == Blocks.air) gate.placed.remove(world, x, y, z);
        else gate.placed.add(world, x, y, z);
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
