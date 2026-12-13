package xin.vanilla.aotake.data.world;

import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

interface TransferPort {
    int getSlots();

    ItemStack getStackInSlot(int slot);

    ItemStack insertItem(int slot, ItemStack stack, boolean simulate);

    ItemStack extractItem(int slot, int count, boolean simulate);

    static TransferPort find(ServerLevel level, BlockPos pos, Direction side, boolean importing) {
        Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, pos, side);
        return storage == null ? null : new Port(storage, importing);
    }

    boolean refresh(ServerLevel level, BlockPos pos, Direction side);

    final class Port implements TransferPort {
        private Storage<ItemVariant> storage;
        private final List<ItemStack> sources = new ArrayList<>();

        Port(Storage<ItemVariant> storage, boolean importing) {
            this.storage = storage;
            if (!importing) return;
            // Only retain identities and upper bounds. Views expire when their transaction closes.
            int scanned = 0;
            try (Transaction tx = Transaction.openOuter()) {
                var views = storage.iterator(tx);
                while (views.hasNext()) {
                    StorageView<ItemVariant> view = views.next();
                    if (++scanned > 65536) throw new IllegalStateException("Too many views");
                    if (view.getAmount() > 0 && !view.isResourceBlank()) {
                        sources.add(view.getResource().toStack((int) Math.min(Integer.MAX_VALUE, view.getAmount())));
                    }
                }
            }
        }

        public boolean refresh(ServerLevel level, BlockPos pos, Direction side) {
            storage = ItemStorage.SIDED.find(level, pos, side);
            return storage != null;
        }

        public int getSlots() {
            return Math.max(1, sources.size());
        }

        public ItemStack getStackInSlot(int slot) {
            return sources.isEmpty() ? ItemStack.EMPTY : sources.get(slot);
        }

        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            try (Transaction tx = Transaction.openOuter()) {
                long accepted = storage.insert(ItemVariant.of(stack), stack.getCount(), tx);
                if (accepted < 0 || accepted > stack.getCount()) throw new IllegalStateException("Invalid insertion");
                stack.shrink((int) accepted);
                if (!simulate && accepted > 0) tx.commit();
                return stack;
            }
        }

        public ItemStack extractItem(int slot, int count, boolean simulate) {
            ItemStack source = sources.get(slot);
            ItemVariant variant = ItemVariant.of(source);
            try (Transaction tx = Transaction.openOuter()) {
                long taken = storage.extract(variant, count, tx);
                if (taken < 0 || taken > count) throw new IllegalStateException("Invalid extraction");
                ItemStack result = taken == 0 ? ItemStack.EMPTY : variant.toStack((int) taken);
                if (!simulate && taken > 0) {
                    tx.commit();
                    source.shrink((int) taken);
                }
                return result;
            }
        }
    }
}
