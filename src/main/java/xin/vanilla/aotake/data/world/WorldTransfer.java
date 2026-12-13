package xin.vanilla.aotake.data.world;

import net.minecraft.command.CommandSource;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.inventory.InventoryHelper;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import xin.vanilla.aotake.AotakeComponent;
import xin.vanilla.aotake.AotakeSweep;
import xin.vanilla.aotake.enums.EnumCommandType;
import xin.vanilla.aotake.util.AotakeUtils;
import xin.vanilla.banira.common.enums.EnumI18nType;
import xin.vanilla.banira.common.util.CommandUtils;
import xin.vanilla.banira.common.util.MessageUtils;

import java.io.IOException;

/**
 * One server-thread operation at a time, including a possible retry of the final file commit.
 */
public final class WorldTransfer {
    private static final Logger LOGGER = LogManager.getLogger();
    private static WorldTransfer active;
    private final CommandSource source;
    private final ServerWorld level;
    private final TileEntity block;
    private final Direction side;
    private final String id;
    private final int slots;
    private final boolean importing;
    private final TransferPages pages;
    private final TransferBatch batch;
    private final VaultTransfer vault;
    private int ticks;
    private int retry;
    private boolean stopped;

    private WorldTransfer(CommandSource source, ServerWorld level, TileEntity block, Direction side,
                          String id, boolean importing, int slots, TransferPages pages, VaultTransfer vault) {
        this.source = source;
        this.level = level;
        this.block = block;
        this.side = side;
        this.id = id;
        this.importing = importing;
        this.pages = pages;
        this.slots = slots;
        this.vault = vault;
        BlockPos pos = block.getBlockPos();
        this.batch = new TransferBatch(pages, importing, slots,
                stack -> InventoryHelper.dropItemStack(level, pos.getX(), pos.getY() + 1, pos.getZ(), stack));
    }

    public static boolean allowed(CommandSource source, String id) {
        if (AotakeSweep.isDisable() || !AotakeUtils.hasCommandPermission(source, EnumCommandType.TRANSFER))
            return false;
        if (id.isEmpty()) return true;
        if (!id.matches("[a-zA-Z0-9_.-]{1,200}")) return false;
        return source.getEntity() instanceof ServerPlayerEntity ? ChunkVaultGrants.canOpen((ServerPlayerEntity) source.getEntity(), id)
                : AotakeUtils.hasCommandPermission(source, EnumCommandType.CHUNK_VAULT);
    }

    public static int reply(CommandSource source, boolean success, String key, Object... args) {
        MessageUtils.sendMessage(source, success, AotakeComponent.get().transLang(
                CommandUtils.getLanguage(source), EnumI18nType.FORMAT, "transfer_" + key, args));
        return success ? 1 : 0;
    }

    public static boolean validSelection(String id, String pages) {
        try {
            if (id.isEmpty()) TransferPages.dustbin(pages);
            else TransferPages.select(pages, 0, 65536);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public static int start(CommandSource source, ServerWorld level, BlockPos pos, Direction side,
                            String id, String selection, boolean importing) {
        if (!allowed(source, id)) return reply(source, false, "denied");
        if (active != null) return reply(source, false, "busy");
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) return reply(source, false, "target");
        ServerPlayerEntity player = source.getEntity() instanceof ServerPlayerEntity ? (ServerPlayerEntity) source.getEntity() : null;
        if (player != null && (player.isSpectator() || !level.mayInteract(player, pos)))
            return reply(source, false, "denied");
        try {
            TileEntity block = level.getBlockEntity(pos);
            if (block == null || block.isRemoved()) return reply(source, false, "target");
            IItemHandler handler = block.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, side).resolve().orElse(null);
            int slots = handler == null ? 0 : handler.getSlots();
            if (slots <= 0) return reply(source, false, "target");
            if (!validSelection(id, selection)) return reply(source, false, "pages");
            VaultTransfer vault = null;
            TransferPages pages;
            if (id.isEmpty()) {
                pages = TransferPages.dustbin(selection);
            } else {
                vault = VaultTransfer.open(id, selection);
                if (vault == null) return reply(source, false, "vault");
                pages = new TransferPages(vault.pages, TransferPages.select(selection, 0, vault.pages.size()), null);
            }
            active = new WorldTransfer(source, level, block, side, id, importing, slots, pages, vault);
        } catch (IllegalArgumentException ex) {
            return reply(source, false, "pages");
        } catch (IOException | RuntimeException | LinkageError ex) {
            LOGGER.error("Cannot start transfer at {} {}", level.dimension(), pos, ex);
            return reply(source, false, "failed");
        }
        return reply(source, true, "started");
    }

    public static void tick(MinecraftServer server, boolean stopping) {
        WorldTransfer job = active;
        if (job == null || job.source.getServer() != server) return;
        if (stopping) job.stopped = true;
        try {
            if (job.retry > 0) {
                if (!stopping && --job.retry > 0) return;
            } else if (!stopping && !job.runSlice()) return;
        } catch (RuntimeException | LinkageError ex) {
            job.stopped = true;
            LOGGER.error("Stopped transfer at {}", job.block.getBlockPos(), ex);
        }
        try {
            if (job.vault != null) job.vault.finish(job.batch.moved() > 0);
        } catch (IOException | RuntimeException | LinkageError ex) {
            LOGGER.error("Cannot commit stash {}; leaving it reserved", job.id, ex);
            if (stopping) active = null;
            job.retry = 200;
            if (!job.stopped) reply(job.source, false, "save");
            job.stopped = true;
            return;
        }
        active = null;
        if (!stopping) reply(job.source, !job.stopped, job.stopped ? "stopped" : job.importing ? "in" : "out",
                job.batch.moved());
    }

    private boolean runSlice() {
        BlockPos pos = block.getBlockPos();
        ServerPlayerEntity player = source.getEntity() instanceof ServerPlayerEntity ? (ServerPlayerEntity) source.getEntity() : null;
        boolean playerLost = player != null
                && (player.removed || player.isSpectator() || source.getServer().getPlayerList().getPlayer(player.getUUID()) != player
                || !AotakeUtils.hasCommandPermission(player, EnumCommandType.TRANSFER) || !level.mayInteract(player, pos));
        if (++ticks > 1200 || playerLost || !allowed(source, id) || !pages.stillAvailable() || block.isRemoved()
                || source.getServer().getLevel(level.dimension()) != level || !level.isLoaded(pos)
                || level.getBlockEntity(pos) != block) {
            stopped = true;
            return true;
        }
        IItemHandler handler = block.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, side).resolve().orElse(null);
        if (handler == null || handler.getSlots() != slots) {
            stopped = true;
            return true;
        }
        long start = System.nanoTime();
        for (int i = 0; i < 512; i++) {
            if (batch.step(handler)) return true;
            if (block.isRemoved() || System.nanoTime() - start >= 2_000_000L) break;
        }
        return false;
    }
}
