package xin.vanilla.aotake.util;

import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.server.ServerWorld;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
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

    private static IItemHandler find(MinecraftServer server, WorldCoordinate target) {
        ServerWorld level = server.getLevel(target.dimension());
        BlockPos pos = target.toBlockPos();
        if (level == null || !level.isLoaded(pos)) return null;
        TileEntity block = level.getBlockEntity(pos);
        return block == null ? null : block.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, target.direction()).resolve().orElse(null);
    }

    public static boolean available(MinecraftServer server, WorldCoordinate target) {
        try {
            IItemHandler handler = find(server, target);
            return handler != null && handler.getSlots() > 0;
        } catch (RuntimeException failure) {
            warn(target, failure);
            return false;
        }
    }

    public static ItemStack insert(MinecraftServer server, WorldCoordinate target, ItemStack stack) {
        ItemStack remaining = stack;
        try {
            IItemHandler handler = find(server, target);
            if (handler == null) return stack;
            int slots = handler.getSlots();
            for (int slot = 0; slot < slots && !remaining.isEmpty(); slot++) {
                remaining = handler.insertItem(slot, remaining.copy(), false);
            }
            return remaining;
        } catch (RuntimeException failure) {
            warn(target, failure);
            return remaining;
        }
    }

    private static void warn(WorldCoordinate target, RuntimeException failure) {
        long now = System.currentTimeMillis();
        if (now < nextWarning) return;
        nextWarning = now + 60000L;
        LogManager.getLogger().warn("Cannot deposit items at {}", target, failure);
    }
}
