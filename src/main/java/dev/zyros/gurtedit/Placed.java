package dev.zyros.gurtedit;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ChunkDataEvent;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * Which blocks players placed (owner, 20 Dec 2026: WorldEdit may only remove player-placed blocks, anyone's). Records
 * every cosmetic block placed by hand or through GurtEdit, forgets it when it is broken, and keeps the record in the
 * chunk's own NBT so it survives restarts and moves with the world's backups. Blocks placed before GurtEdit 1.1 are
 * not recorded.
 *
 * <p>
 * Per chunk a sorted {@code short[]} of local positions ({@code x | z << 4 | y << 8}), 2 bytes per block. Server thread
 * only (block and chunk events fire there), so no locking.
 */
public final class Placed {

    static final String TAG = "gurtedit_placed";
    private static final short[] NONE = new short[0];

    /** Set at server start; until then (spawn chunks loading) hand placements are not recorded. */
    volatile Rules rules;
    /** dim -> chunk key -> sorted local positions. */
    private final Map<Integer, Map<Long, short[]>> dims = new HashMap<>();

    Placed() {}

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private static short local(int x, int y, int z) {
        return (short) ((x & 15) | (z & 15) << 4 | (y & 255) << 8);
    }

    private Map<Long, short[]> dim(World w) {
        return dims.computeIfAbsent(w.provider.dimensionId, k -> new HashMap<>());
    }

    boolean has(World w, int x, int y, int z) {
        Map<Long, short[]> m = dims.get(w.provider.dimensionId);
        if (m == null) return false;
        short[] a = m.get(chunkKey(x >> 4, z >> 4));
        return a != null && Arrays.binarySearch(a, local(x, y, z)) >= 0;
    }

    void add(World w, int x, int y, int z) {
        if (y < 0 || y > 255) return;
        Map<Long, short[]> m = dim(w);
        long k = chunkKey(x >> 4, z >> 4);
        short[] a = m.getOrDefault(k, NONE);
        short s = local(x, y, z);
        int i = Arrays.binarySearch(a, s);
        if (i >= 0) return;
        i = -i - 1;
        short[] b = new short[a.length + 1];
        System.arraycopy(a, 0, b, 0, i);
        b[i] = s;
        System.arraycopy(a, i, b, i + 1, a.length - i);
        m.put(k, b);
        modified(w, x, z);
    }

    void remove(World w, int x, int y, int z) {
        Map<Long, short[]> m = dims.get(w.provider.dimensionId);
        if (m == null) return;
        long k = chunkKey(x >> 4, z >> 4);
        short[] a = m.get(k);
        if (a == null) return;
        int i = Arrays.binarySearch(a, local(x, y, z));
        if (i < 0) return;
        if (a.length == 1) {
            m.put(k, NONE); // kept (empty) so the next save clears the chunk's tag
        } else {
            short[] b = new short[a.length - 1];
            System.arraycopy(a, 0, b, 0, i);
            System.arraycopy(a, i + 1, b, i, a.length - i - 1);
            m.put(k, b);
        }
        modified(w, x, z);
    }

    private static void modified(World w, int x, int z) {
        if (w.getChunkProvider()
            .chunkExists(x >> 4, z >> 4))
            w.getChunkFromChunkCoords(x >> 4, z >> 4)
                .setChunkModified();
    }

    int count() {
        int n = 0;
        for (Map<Long, short[]> m : dims.values()) for (short[] a : m.values()) n += a.length;
        return n;
    }

    // Hand placement and breaking. LOWEST and not on cancelled events, so claims and other mods have decided first.

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlace(BlockEvent.PlaceEvent e) {
        Rules r = rules;
        if (r == null || e.world.isRemote || e.player == null) return;
        if (r.verdict(e.placedBlock, e.blockMetadata, e.world) == RuleSet.Verdict.NO) return;
        add(e.world, e.x, e.y, e.z);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onBreak(BlockEvent.BreakEvent e) {
        if (e.world.isRemote || Micro.staysAfterBreak(e.world, e.x, e.y, e.z, e.block)) return;
        remove(e.world, e.x, e.y, e.z);
    }

    // Persistence in the chunk NBT. Unload fires before the last save, so an unloaded chunk's entry is dropped only
    // after that save has written it.

    @SubscribeEvent
    public void onLoad(ChunkDataEvent.Load e) {
        World w = e.world;
        if (w == null || w.isRemote) return;
        NBTTagCompound d = e.getData();
        if (d == null || !d.hasKey(TAG)) return;
        byte[] raw = d.getByteArray(TAG);
        short[] a = new short[raw.length / 2];
        for (int i = 0; i < a.length; i++) a[i] = (short) ((raw[2 * i] & 0xFF) << 8 | (raw[2 * i + 1] & 0xFF));
        Arrays.sort(a);
        Chunk c = e.getChunk();
        if (a.length > 0) dim(w).put(chunkKey(c.xPosition, c.zPosition), a);
    }

    @SubscribeEvent
    public void onSave(ChunkDataEvent.Save e) {
        World w = e.world;
        if (w == null || w.isRemote) return;
        Map<Long, short[]> m = dims.get(w.provider.dimensionId);
        if (m == null) return;
        Chunk c = e.getChunk();
        long k = chunkKey(c.xPosition, c.zPosition);
        short[] a = m.get(k);
        if (a == null) return;
        NBTTagCompound d = e.getData();
        if (a.length == 0) {
            d.removeTag(TAG);
        } else {
            byte[] raw = new byte[a.length * 2];
            for (int i = 0; i < a.length; i++) {
                raw[2 * i] = (byte) (a[i] >> 8);
                raw[2 * i + 1] = (byte) a[i];
            }
            d.setByteArray(TAG, raw);
        }
        if (!c.isChunkLoaded || a.length == 0) m.remove(k);
    }
}
