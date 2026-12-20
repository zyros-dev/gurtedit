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

        int placed, removed, entities;
        final Skips skips = new Skips();
        boolean dirty;
        private int lookups;
        private String lastWho;

        boolean any() {
            return dirty || placed + removed + entities + skips.total > 0;
        }

        /** Who cancelled: looked up for the first few cancels of an edit, then the last answer is reused. */
        String who(java.util.function.Supplier<String> lookup) {
            if (lookups < 3) {
                lookups++;
                String w = lookup.get();
                if (w != null) lastWho = w;
            }
            return lastWho;
        }
    }

    final Rules rules;
    final boolean exemptOps;
    private final Map<UUID, Stats> stats = new HashMap<>();
    /** The last edit's skips per player, for /gurtedit why. */
    final Map<UUID, Skips> last = new HashMap<>();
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
                if (s.skips.total > 0) last.put(en.getKey(), s.skips);
            }
            en.setValue(new Stats());
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        stats.remove(e.player.getUniqueID());
        last.remove(e.player.getUniqueID());
    }

    private static void report(EntityPlayerMP p, Stats s) {
        StringBuilder sb = new StringBuilder("GurtEdit: ").append(s.placed)
            .append(" placed from your inventory");
        if (s.removed > 0) sb.append(", ")
            .append(s.removed)
            .append(" given back");
        if (s.skips.total > 0) sb.append(", ")
            .append(s.skips.total)
            .append(" skipped:");
        if (s.entities > 0) sb.append(" (")
            .append(s.entities)
            .append(" entities not pasted)");
        say(p, sb.toString(), EnumChatFormatting.LIGHT_PURPLE);
        if (s.skips.total == 0) return;
        for (String line : s.skips.summary()) say(p, line, EnumChatFormatting.GRAY);
        say(p, "  /gurtedit why: what each reason means and every position", EnumChatFormatting.DARK_GRAY);
    }

    static void say(EntityPlayerMP p, String msg, EnumChatFormatting c) {
        ChatComponentText t = new ChatComponentText(msg);
        t.getChatStyle()
            .setColor(c);
        p.addChatMessage(t);
    }
}
