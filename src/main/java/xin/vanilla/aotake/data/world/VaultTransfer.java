package xin.vanilla.aotake.data.world;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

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
    private final HolderLookup.Provider provider;
    private final Path file;
    private final CompoundTag root;
    final List<SimpleContainer> pages;

    private VaultTransfer(Path file, CompoundTag root, List<SimpleContainer> pages, HolderLookup.Provider provider) {
        this.provider = provider;
        this.file = file;
        this.root = root;
        this.pages = pages;
    }

    static Path reservation(Path file) {
        return file.resolveSibling(file.getFileName() + ".moving");
    }

    static VaultTransfer open(String id, String selection, HolderLookup.Provider provider) throws IOException {
        synchronized (ChunkVaultStorage.lockFor(id)) {
            Path file = ChunkVaultStorage.getVaultDir().resolve(id + ".nbt");
            if (ChunkVaultSession.inUse(id) || !Files.notExists(reservation(file), LinkOption.NOFOLLOW_LINKS)
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
            CompoundTag root = ChunkVaultStorage.readVault(file, id);
            List<ItemStack> items = ChunkVaultStorage.readItemsFromRoot(root, provider);
            List<SimpleContainer> pages = ChunkVaultSession.distributeIntoPages(items);
            TransferPages.select(selection, 0, pages.size());
            VaultTransfer vault = new VaultTransfer(file, root, pages, provider);
            // A failed save or unclean stop must never expose a second copy of exported items.
            Files.move(file, reservation(file), StandardCopyOption.ATOMIC_MOVE);
            return vault;
        }
    }

    void finish(boolean changed) throws IOException {
        synchronized (ChunkVaultStorage.lockFor(root.getStringOr("VaultId", ""))) {
            Path held = reservation(file);
            if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Conflicting vault " + file);
            ChunkVaultStorage.readVault(held, root.getStringOr("VaultId", ""));
            if (changed) {
                ListTag items = new ListTag();
                for (ItemStack stack : ChunkVaultSession.flattenInventories(pages)) {
                    items.add(xin.vanilla.aotake.internal.fabric.NativeStorageData.item(stack, provider));
                }
                root.put("Items", items);
                root.putLong("UpdatedAt", System.currentTimeMillis());
                ChunkVaultStorage.writeVault(held, root);
            }
            Files.move(held, file, StandardCopyOption.ATOMIC_MOVE);
        }
    }
}
