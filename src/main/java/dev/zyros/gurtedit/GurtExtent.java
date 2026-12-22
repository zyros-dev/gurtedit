package dev.zyros.gurtedit;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.WorldServer;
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
        if (cur == to && !Price.fromNbt(to) && (curMeta == toMeta || to == Blocks.air)) return false;
        if (player.isDead || player.playerNetServerHandler == null) {
            skip(Skips.Reason.PROTECTED, "(you were offline or dead)", cur, curMeta, x, y, z);
            return false;
        }

        // What is there now: nothing, something soft (tall grass, snow layer: only cleared to place a block), or a
        // block a player placed (owner 20 Dec: WorldEdit removes only player-placed blocks, anyone's), given back.
        boolean air = cur.isAir(world, x, y, z);
        List<ItemStack> refund = null;
        if (!air) {
            RuleSet.Verdict v = gate.rules.verdict(cur, curMeta, world);
            if (v != RuleSet.Verdict.NO && gate.placed.has(world, x, y, z)) {
                NBTTagCompound curTe = Price.fromNbt(cur) ? Price.teAt(world, x, y, z) : null;
                refund = Price.of(cur, curMeta, curTe, gate.rules, world);
                if (refund == null) {
                    skip(Skips.Reason.NOT_COSMETIC, null, cur, curMeta, x, y, z);
                    return false;
                }
            } else if (to == Blocks.air || !isSoft(cur, curMeta, x, y, z)) {
                skip(
                    v != RuleSet.Verdict.NO ? Skips.Reason.NOT_PLACED : Skips.Reason.NOT_COSMETIC,
                    null,
                    cur,
                    curMeta,
                    x,
                    y,
                    z);
                if (DEBUG) cpw.mods.fml.common.FMLLog
                    .info("[GurtEdit] kept %s:%d at %d,%d,%d", Rules.name(cur), curMeta, x, y, z);
                return false;
            }
        }

        // What goes there: air (a removal) or a whitelisted block paid for from the inventory.
        List<ItemStack> cost = null;
        NBTTagCompound toTe = null;
        if (to != Blocks.air) {
            if (Price.fromNbt(to) && block.getNbtData() != null)
                toTe = com.sk89q.worldedit.forge.NBTConverter.toNative(block.getNbtData());
            if (gate.rules.verdict(to, toMeta, world) != RuleSet.Verdict.NO)
                cost = Price.of(to, toMeta, toTe, gate.rules, world);
            if (cost == null) {
                skip(Skips.Reason.NOT_COSMETIC, null, to, toMeta, x, y, z);
                return false;
            }
            ItemStack lack = Price.missing(player.inventory, cost);
            if (lack != null) {
                stats.skips.add(Skips.Reason.OUT_OF, null, lack.getDisplayName(), x, y, z);
                return false;
            }
        }
        if (refund != null && !Price.fits(player.inventory, refund, cost)) {
            skip(Skips.Reason.FULL, null, cur, curMeta, x, y, z);
            return false;
        }

        // Claims and logging: the same events a hand edit fires.
        if (!air && Who.post(new BlockEvent.BreakEvent(x, y, z, world, cur, curMeta, player))) {
            skip(
                Skips.Reason.PROTECTED,
                stats.who(() -> Who.cancelled(new BlockEvent.BreakEvent(x, y, z, world, cur, curMeta, player))),
                cur,
                curMeta,
                x,
                y,
                z);
            return false;
        }
        BlockSnapshot snap = BlockSnapshot.getBlockSnapshot(world, x, y, z);
        // Shapes, frames and microblocks keep their tile entity NBT (shape, material, covers, facing); everything else
        // is bare.
        BaseBlock out;
        if (ArchCraft.isShape(to) || Micro.isBlock(to)) out = block;
        else if (Carpenters.isFrame(to) && toTe != null) {
            NBTTagCompound te = (NBTTagCompound) toTe.copy();
            Carpenters.setOwner(te, player);
            out = new BaseBlock(
                Block.getIdFromBlock(to),
                toMeta,
                com.sk89q.worldedit.forge.NBTConverter.fromNative(te));
        } else out = new BaseBlock(Block.getIdFromBlock(to), toMeta);
        if (!super.setBlock(pos, out)) return false;
        if (to != Blocks.air && Who.post(new BlockEvent.PlaceEvent(snap, Blocks.air, player))) {
            String who = stats.who(() -> Who.cancelled(new BlockEvent.PlaceEvent(snap, Blocks.air, player)));
            super.setBlock(pos, new BaseBlock(Block.getIdFromBlock(cur), curMeta));
            skip(Skips.Reason.PROTECTED, who, to, toMeta, x, y, z);
            return false;
        }

        if (cost != null) {
            for (ItemStack c : cost) Inv.take(player.inventory, c);
            stats.placed++;
        }
        if (refund != null) {
            for (ItemStack r : refund) Inv.give(player.inventory, r);
            stats.removed++;
        }
        if (to == Blocks.air) gate.placed.remove(world, x, y, z);
        else gate.placed.add(world, x, y, z);
        stats.dirty = true;
        return true;
    }

    private void skip(Skips.Reason r, String detail, Block b, int meta, int x, int y, int z) {
        stats.skips.add(r, detail, Skips.name(b, meta), x, y, z);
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
