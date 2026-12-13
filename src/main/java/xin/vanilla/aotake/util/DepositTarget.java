package xin.vanilla.aotake.util;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemUtil;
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

    private static ResourceHandler<ItemResource> find(MinecraftServer server, WorldCoordinate target) {
        ServerLevel level = server.getLevel(target.dimension());
        BlockPos pos = target.toBlockPos();
        if (level == null || !level.isLoaded(pos)) return null;
        return level.getCapability(Capabilities.Item.BLOCK, pos, target.direction());
    }

    public static boolean available(MinecraftServer server, WorldCoordinate target) {
        try {
            ResourceHandler<ItemResource> handler = find(server, target);
            return handler != null;
        } catch (RuntimeException failure) {
            warn(target, failure);
            return false;
        }
    }

    public static ItemStack insert(MinecraftServer server, WorldCoordinate target, ItemStack stack) {
        try {
            ResourceHandler<ItemResource> handler = find(server, target);
            if (handler == null) return stack;
            return ItemUtil.insertItemReturnRemaining(handler, stack.copy(), false, null);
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
