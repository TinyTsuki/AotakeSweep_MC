package xin.vanilla.aotake.data.world;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

import java.util.function.Consumer;

/**
 * Server thread only. No inventory snapshots are written back between ticks.
 */
final class TransferBatch {
    private final TransferPages bin;
    private final boolean importing;
    private final int worldSlots;
    private final Consumer<ItemStack> recover;
    private int binSlots = -1;
    private int source;
    private int destination;
    private int probes;
    private int remaining;
    private long moved;

    TransferBatch(TransferPages bin, boolean importing, int worldSlots, Consumer<ItemStack> recover) {
        this.bin = bin;
        this.importing = importing;
        this.worldSlots = worldSlots;
        this.recover = recover;
    }

    long moved() {
        return moved;
    }

    boolean step(IItemHandler handler) {
        if (binSlots < 0) {
            if (!bin.prepare(importing)) return false;
            binSlots = bin.slots();
        }
        int sources = importing ? worldSlots : binSlots;
        int targets = importing ? binSlots : worldSlots;
        if (source >= sources || targets == 0) return true;

        int index = importing ? destination : source;
        SimpleContainer page = bin.page(index);
        int slot = index % TransferPages.SIZE;
        ItemStack current = page.getItem(slot);
        ItemStack stack = importing ? handler.getStackInSlot(source) : current;
        if (stack.isEmpty()) {
            advance();
            return source >= sources;
        }
        // Even a continuously replenished source may only supply its initial quantity.
        if (remaining == 0) remaining = stack.getCount();
        int amount = Math.min(remaining, Math.min(stack.getCount(), stack.getMaxStackSize()));
        int accepted = importing ? take(handler, page, slot, current, stack, amount)
                : put(handler, page, slot, current, amount);
        if (accepted > 0) {
            bin.changed();
            moved += accepted;
            remaining -= accepted;
            if (remaining == 0) advance();
        } else if (accepted == 0) {
            destination = (destination + 1) % targets;
            if (++probes >= targets) advance();
        }
        return source >= sources;
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return ItemStack.isSame(a, b) && ItemStack.tagMatches(a, b);
    }

    private static ItemStack copy(ItemStack stack, int count) {
        ItemStack result = stack.copy();
        result.setCount(count);
        return result;
    }

    private void advance() {
        source++;
        probes = 0;
        remaining = 0;
    }

    private int put(IItemHandler handler, SimpleContainer page, int slot, ItemStack current, int amount) {
        int planned = accepted(handler, current, amount, true);
        if (planned == 0) return 0;
        int actual = accepted(handler, current, planned, false);
        if (actual > 0) page.removeItem(slot, actual);
        return actual;
    }

    private int accepted(IItemHandler handler, ItemStack stack, int count, boolean simulate) {
        ItemStack returned = handler.insertItem(destination, copy(stack, count), simulate);
        if (!returned.isEmpty() && (returned.getCount() > count || !same(stack, returned))) {
            throw new IllegalStateException("Invalid insertion remainder");
        }
        return count - returned.getCount();
    }

    private int take(IItemHandler handler, SimpleContainer page, int slot, ItemStack current,
                     ItemStack item, int amount) {
        if (!current.isEmpty() && !same(current, item)) return 0;
        int room = Math.min(page.getMaxStackSize(), item.getMaxStackSize()) - current.getCount();
        if (room <= 0) return 0;
        ItemStack preview = handler.extractItem(source, Math.min(amount, room), true);
        if (preview.isEmpty() || !same(preview, item)) {
            advance();
            return -1;
        }
        int requested = Math.min(Math.min(amount, room), preview.getCount());
        ItemStack extracted = handler.extractItem(source, requested, false);
        if (extracted.isEmpty()) return 0;
        ItemStack live = page.getItem(slot);
        if (extracted.getCount() > requested || (!live.isEmpty() &&
                (!same(live, extracted)
                        || live.getCount() + extracted.getCount() > Math.min(page.getMaxStackSize(), live.getMaxStackSize())))) {
            recover.accept(extracted);
            throw new IllegalStateException("Unexpected extraction; returned items at container");
        }
        page.setItem(slot, copy(extracted, live.getCount() + extracted.getCount()));
        return extracted.getCount();
    }
}
