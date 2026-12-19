package dev.zyros.gurtedit;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.forge.ForgeWorld;
import com.sk89q.worldedit.util.eventbus.Subscribe;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Wraps every player edit session in a {@link GurtExtent} and reports each edit's totals once per tick. */
public final class Gate {

    static final class Stats {

        int placed, removed, missing, notCosmetic, notPlaced, denied, full, entities;
        ItemStack lastMissing;
        Block lastRefused;
        boolean dirty;

        boolean any() {
            return dirty || placed + removed + missing + notCosmetic + notPlaced + denied + full + entities > 0;
        }
    }

    final Rules rules;
    final boolean exemptOps;
    private final Map<UUID, Stats> stats = new HashMap<>();
    final Placed placed;

    Gate(Rules rules, boolean exemptOps, Placed placed) {
        this.rules = rules;
        this.exemptOps = exemptOps;
        this.placed = placed;
    }

    static boolean isOp(EntityPlayerMP p) {
        return MinecraftServer.getServer()
            .getConfigurationManager()
            .func_152596_g(p.getGameProfile());
    }

    @Subscribe
    public void onEditSession(EditSessionEvent e) {
        if (e.getStage() != EditSession.Stage.BEFORE_CHANGE) return;
        Actor actor = e.getActor();
        if (actor == null || !actor.isPlayer() || !(e.getWorld() instanceof ForgeWorld)) return;
        EntityPlayerMP p = find(actor.getUniqueId());
        World w = ((ForgeWorld) e.getWorld()).getWorld();
        if (p == null || !(w instanceof WorldServer)) {
            // A player we cannot find must not edit for free: drop everything.
            e.setExtent(new com.sk89q.worldedit.extent.NullExtent());
            return;
        }
        if (exemptOps && isOp(p)) return;
        e.setExtent(new GurtExtent(e.getExtent(), (WorldServer) w, p, this));
    }

    private static EntityPlayerMP find(UUID id) {
        if (id == null) return null;
        for (Object o : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            EntityPlayerMP p = (EntityPlayerMP) o;
            if (!(p instanceof FakePlayer) && id.equals(p.getUniqueID())) return p;
        }
        return null;
    }

    Stats stats(EntityPlayerMP p) {
        return stats.computeIfAbsent(p.getUniqueID(), k -> new Stats());
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || stats.isEmpty()) return;
        for (Map.Entry<UUID, Stats> en : stats.entrySet()) {
            Stats s = en.getValue();
            if (!s.any()) continue;
            EntityPlayerMP p = find(en.getKey());
            if (p != null) {
                p.inventoryContainer.detectAndSendChanges();
                report(p, s);
            }
            en.setValue(new Stats());
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        stats.remove(e.player.getUniqueID());
    }

    private static void report(EntityPlayerMP p, Stats s) {
        StringBuilder sb = new StringBuilder("GurtEdit: ").append(s.placed)
            .append(" placed from your inventory");
        if (s.removed > 0) sb.append(", ")
            .append(s.removed)
            .append(" given back");
        if (s.missing > 0) sb.append(", ")
            .append(s.missing)
            .append(" skipped (out of ")
            .append(s.lastMissing == null ? "blocks" : s.lastMissing.getDisplayName())
            .append(")");
        if (s.notCosmetic > 0) {
            sb.append(", ")
                .append(s.notCosmetic)
                .append(" skipped (not cosmetic");
            if (s.lastRefused != null) sb.append(": ")
                .append(s.lastRefused.getLocalizedName());
            sb.append(")");
        }
        if (s.notPlaced > 0) sb.append(", ")
            .append(s.notPlaced)
            .append(" skipped (not player-placed)");
        if (s.denied > 0) sb.append(", ")
            .append(s.denied)
            .append(" skipped (protected)");
        if (s.full > 0) sb.append(", ")
            .append(s.full)
            .append(" skipped (inventory full)");
        if (s.entities > 0) sb.append(", ")
            .append(s.entities)
            .append(" entities not pasted");
        ChatComponentText t = new ChatComponentText(sb.toString());
        t.getChatStyle()
            .setColor(EnumChatFormatting.LIGHT_PURPLE);
        p.addChatMessage(t);
    }
}
