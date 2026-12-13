package xin.vanilla.aotake.data.world;

import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.ListNBT;
import net.minecraft.nbt.CompressedStreamTools;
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
            if (ChunkVaultSession.inUse(id) || Files.exists(reservation(file))
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
            CompoundNBT root = CompressedStreamTools.readCompressed(file.toFile());
            ListNBT tags = root.get("Items") instanceof ListNBT ? (ListNBT) root.get("Items") : null;
            if (!id.equals(root.getString("VaultId")) || tags == null
                    || (!tags.isEmpty() && !(tags.get(0) instanceof CompoundNBT))) {
                throw new IOException("Invalid vault: " + id);
            }
            List<ItemStack> items = ChunkVaultStorage.readItemsFromRoot(root);
            if (items.size() != tags.size()) throw new IOException("Unreadable item in vault " + id);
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
            if (changed) {
                ListNBT items = new ListNBT();
                for (ItemStack stack : ChunkVaultSession.flattenInventories(pages)) {
                    items.add(stack.save(new CompoundNBT()));
                }
                root.put("Items", items);
                root.putLong("UpdatedAt", System.currentTimeMillis());
                Path temp = Files.createTempFile(file.getParent(), ".transfer-", ".tmp");
                try {
                    CompressedStreamTools.writeCompressed(root, temp.toFile());
                    Files.move(temp, held, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
            if (Files.exists(file)) throw new IOException("Conflicting vault " + file);
            Files.move(held, file, StandardCopyOption.ATOMIC_MOVE);
        }
    }
}
