package xin.vanilla.aotake.util;

import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.apache.logging.log4j.LogManager;
import xin.vanilla.banira.common.data.WorldCoordinate;

import java.util.ArrayList;
import java.util.List;

/**
 * Deposit targets never expose extraction, remote menus or cleanup operations.
 */
public final class DepositTarget {
    private static long nextWarning;

    private DepositTarget() {
    }

    public static List<WorldCoordinate> parse(List<String> entries) {
        List<WorldCoordinate> targets = new ArrayList<>();
        for (String entry : entries) {
            String[] fields = entry.split(",", -1);
            if (fields.length != 5 || !fields[0].trim().contains(":")) continue;
            try {
                for (int i = 1; i <= 3; i++) Integer.parseInt(fields[i].trim());
                WorldCoordinate target = WorldCoordinate.fromString(entry);
                if (target != null && target.direction() != null) targets.add(target);
            } catch (NumberFormatException ignored) {
                // Never let a malformed number resolve to the origin.
            }
        }
        return targets;
    }

    private static Storage<ItemVariant> find(MinecraftServer server, WorldCoordinate target) {
        ServerLevel level = server.getLevel(target.dimension());
        BlockPos pos = target.toBlockPos();
        if (level == null || !level.isLoaded(pos)) return null;
        return ItemStorage.SIDED.find(level, pos, target.direction());
    }

    public static boolean available(MinecraftServer server, WorldCoordinate target) {
        try {
            Storage<ItemVariant> handler = find(server, target);
            return handler != null && handler.supportsInsertion();
        } catch (RuntimeException failure) {
            warn(target, failure);
            return false;
        }
    }

    public static ItemStack insert(MinecraftServer server, WorldCoordinate target, ItemStack stack) {
        try {
            Storage<ItemVariant> handler = find(server, target);
            if (handler == null) return stack;
            ItemStack remaining = stack.copy();
            try (Transaction tx = Transaction.openOuter()) {
                long inserted = handler.insert(ItemVariant.of(stack), stack.getCount(), tx);
                if (inserted <= 0 || inserted > stack.getCount()) return stack;
                remaining.shrink((int) inserted);
                tx.commit();
            }
            return remaining;
        } catch (RuntimeException failure) {
            warn(target, failure);
            return stack;
        }
    }

    private static void warn(WorldCoordinate target, RuntimeException failure) {
        long now = System.currentTimeMillis();
        if (now < nextWarning) return;
        nextWarning = now + 60000L;
        LogManager.getLogger().warn("Cannot deposit items at {}", target, failure);
    }
}
