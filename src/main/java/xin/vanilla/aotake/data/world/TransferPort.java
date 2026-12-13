package xin.vanilla.aotake.data.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

interface TransferPort {
    int getSlots();

    ItemStack getStackInSlot(int slot);

    ItemStack insertItem(int slot, ItemStack stack, boolean simulate);

    ItemStack extractItem(int slot, int count, boolean simulate);

    static TransferPort find(ServerLevel level, BlockPos pos, Direction side) {
        ResourceHandler<ItemResource> storage = level.getCapability(Capabilities.Item.BLOCK, pos, side);
        return storage == null ? null : new Port(storage);
    }

    record Port(ResourceHandler<ItemResource> storage) implements TransferPort {
        public int getSlots() {
            return storage.size();
        }

        public ItemStack getStackInSlot(int slot) {
            return storage.getResource(slot).toStack(storage.getAmountAsInt(slot));
        }

        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            try (Transaction tx = Transaction.openRoot()) {
                int count = storage.insert(slot, ItemResource.of(stack), stack.getCount(), tx);
                if (count < 0 || count > stack.getCount()) throw new IllegalStateException("Invalid insertion");
                stack.shrink(count);
                if (!simulate && count > 0) tx.commit();
                return stack;
            }
        }

        public ItemStack extractItem(int slot, int count, boolean simulate) {
            ItemResource resource = storage.getResource(slot);
            if (resource.isEmpty()) return ItemStack.EMPTY;
            try (Transaction tx = Transaction.openRoot()) {
                int taken = storage.extract(slot, resource, count, tx);
                if (taken < 0 || taken > count) throw new IllegalStateException("Invalid extraction");
                ItemStack result = resource.toStack(taken);
                if (!simulate && taken > 0) tx.commit();
                return result;
            }
        }
    }
}
