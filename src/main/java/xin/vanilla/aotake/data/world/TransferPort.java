package xin.vanilla.aotake.data.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

interface TransferPort {
    int getSlots();

    ItemStack getStackInSlot(int slot);

    ItemStack insertItem(int slot, ItemStack stack, boolean simulate);

    ItemStack extractItem(int slot, int count, boolean simulate);

    static TransferPort find(ServerLevel level, BlockPos pos, Direction side) {
        Container container = HopperBlockEntity.getContainerAt(level, pos);
        return container == null ? null : new Port(container, side);
    }

    final class Port implements TransferPort {
        private final Container container;
        private final Direction side;
        private final WorldlyContainer sided;
        private final int[] slots;

        Port(Container container, Direction side) {
            this.container = container;
            this.side = side;
            this.sided = container instanceof WorldlyContainer ? (WorldlyContainer) container : null;
            this.slots = sided == null ? null : sided.getSlotsForFace(side);
        }

        public int getSlots() {
            return sided == null ? container.getContainerSize() : slots.length;
        }

        private int index(int slot) {
            return sided == null ? slot : slots[slot];
        }

        public ItemStack getStackInSlot(int slot) {
            return container.getItem(index(slot));
        }

        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            int i = index(slot);
            if (!container.canPlaceItem(i, stack) || (sided != null && !sided.canPlaceItemThroughFace(i, stack, side)))
                return stack;
            ItemStack previous = container.getItem(i);
            if (!previous.isEmpty() && (!ItemStack.isSame(previous, stack) || !ItemStack.tagMatches(previous, stack)))
                return stack;
            int room = Math.min(container.getMaxStackSize(), stack.getMaxStackSize()) - previous.getCount();
            int count = Math.min(room, stack.getCount());
            if (count <= 0) return stack;
            if (!simulate) {
                ItemStack result = stack.copy();
                result.setCount(previous.getCount() + count);
                container.setItem(i, result);
                container.setChanged();
            }
            stack.shrink(count);
            return stack;
        }

        public ItemStack extractItem(int slot, int count, boolean simulate) {
            int i = index(slot);
            ItemStack item = container.getItem(i);
            if (item.isEmpty() || (sided != null && !sided.canTakeItemThroughFace(i, item, side)))
                return ItemStack.EMPTY;
            if (simulate) {
                ItemStack result = item.copy();
                result.setCount(Math.min(count, item.getCount()));
                return result;
            }
            ItemStack extracted = container.removeItem(i, count);
            if (!extracted.isEmpty()) container.setChanged();
            return extracted;
        }
    }
}
