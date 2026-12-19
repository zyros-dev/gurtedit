package dev.zyros.gurtedit;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.ItemStack;

/** Main-inventory accounting (36 slots: hotbar and the 27 above it; no armour, no backpacks). */
final class Inv {

    private Inv() {}

    static boolean same(ItemStack slot, ItemStack want) {
        return slot != null && slot.getItem() == want.getItem()
            && slot.getItemDamage() == want.getItemDamage()
            && ItemStack.areItemStackTagsEqual(slot, want); // plain blocks: both untagged; shapes: same NBT
    }

    static int count(InventoryPlayer inv, ItemStack want) {
        int n = 0;
        for (ItemStack s : inv.mainInventory) if (same(s, want)) n += s.stackSize;
        return n;
    }

    /** Removes {@code want.stackSize} items; caller has checked {@link #count}. */
    static void take(InventoryPlayer inv, ItemStack want) {
        int left = want.stackSize;
        // From the end so the hotbar empties last.
        for (int i = inv.mainInventory.length - 1; i >= 0 && left > 0; i--) {
            ItemStack s = inv.mainInventory[i];
            if (!same(s, want)) continue;
            int t = Math.min(left, s.stackSize);
            s.stackSize -= t;
            left -= t;
            if (s.stackSize <= 0) inv.mainInventory[i] = null;
        }
    }

    /** How many of {@code want} fit. */
    static int room(InventoryPlayer inv, ItemStack want) {
        int max = Math.min(want.getMaxStackSize(), inv.getInventoryStackLimit());
        int n = 0;
        for (ItemStack s : inv.mainInventory) {
            if (s == null) n += max;
            else if (same(s, want)) n += Math.max(0, max - s.stackSize);
        }
        return n;
    }

    /** Adds {@code want.stackSize} items; caller has checked {@link #room}. */
    static void give(InventoryPlayer inv, ItemStack want) {
        int left = want.stackSize;
        int max = Math.min(want.getMaxStackSize(), inv.getInventoryStackLimit());
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < inv.mainInventory.length && left > 0; i++) {
                ItemStack s = inv.mainInventory[i];
                if (pass == 0 && same(s, want) && s.stackSize < max) {
                    int t = Math.min(left, max - s.stackSize);
                    s.stackSize += t;
                    left -= t;
                } else if (pass == 1 && s == null) {
                    int t = Math.min(left, max);
                    ItemStack n = want.copy();
                    n.stackSize = t;
                    inv.mainInventory[i] = n;
                    left -= t;
                }
            }
        }
    }
}
