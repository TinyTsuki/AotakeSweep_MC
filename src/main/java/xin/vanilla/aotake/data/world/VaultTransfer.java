package xin.vanilla.aotake.data.world;

import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.ListNBT;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * A stash is absent from list/open/prune while its inventory is checked out.
 */
final class VaultTransfer {
    private final Path file;
    private final CompoundNBT root;
    final List<Inventory> pages;

    private VaultTransfer(Path file, CompoundNBT root, List<Inventory> pages) {
        this.file = file;
        this.root = root;
        this.pages = pages;
    }

    static Path reservation(Path file) {
        return file.resolveSibling(file.getFileName() + ".moving");
    }

    static VaultTransfer open(String id, String selection) throws IOException {
        synchronized (ChunkVaultStorage.lockFor(id)) {
            Path file = ChunkVaultStorage.getVaultDir().resolve(id + ".nbt");
            if (ChunkVaultSession.inUse(id) || !Files.notExists(reservation(file), LinkOption.NOFOLLOW_LINKS)
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
            CompoundNBT root = ChunkVaultStorage.readVault(file, id);
            List<ItemStack> items = ChunkVaultStorage.readItemsFromRoot(root);
            List<Inventory> pages = ChunkVaultSession.distributeIntoPages(items);
            TransferPages.select(selection, 0, pages.size());
            VaultTransfer vault = new VaultTransfer(file, root, pages);
            // A failed save or unclean stop must never expose a second copy of exported items.
            Files.move(file, reservation(file), StandardCopyOption.ATOMIC_MOVE);
            return vault;
        }
    }

    void finish(boolean changed) throws IOException {
        synchronized (ChunkVaultStorage.lockFor(root.getString("VaultId"))) {
            Path held = reservation(file);
            if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Conflicting vault " + file);
            ChunkVaultStorage.readVault(held, root.getString("VaultId"));
            if (changed) {
                ListNBT items = new ListNBT();
                for (ItemStack stack : ChunkVaultSession.flattenInventories(pages)) {
                    items.add(stack.save(new CompoundNBT()));
                }
                root.put("Items", items);
                root.putLong("UpdatedAt", System.currentTimeMillis());
                ChunkVaultStorage.writeVault(held, root);
            }
            Files.move(held, file, StandardCopyOption.ATOMIC_MOVE);
        }
    }
}
