package xin.vanilla.aotake.data.world;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import xin.vanilla.aotake.AotakeSweep;
import xin.vanilla.aotake.config.CommonConfig;
import xin.vanilla.aotake.data.ChunkKey;
import xin.vanilla.aotake.data.SweepResult;
import xin.vanilla.aotake.internal.common.AotakeServerRuntime;
import xin.vanilla.banira.api.BaniraDataPaths;
import xin.vanilla.banira.common.util.NBTUtils;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;


public final class ChunkVaultStorage {
    private static final Logger LOGGER = LogManager.getLogger();
    private static final String SUBDIR = "chunk_vault";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter HOUR_BUCKET = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH");

    private static final Map<String, Object> FILE_LOCKS = new ConcurrentHashMap<>();
    private static final Map<Path, List<Tag>> PENDING = new LinkedHashMap<>();

    private ChunkVaultStorage() {
    }

    @Nullable
    public static Path getVaultDirOrNull() {
        if (!AotakeServerRuntime.isRunning()) return null;
        MinecraftServer bound = AotakeServerRuntime.currentServer();
        if (bound == null) return null;
        return BaniraDataPaths.worldDataPath().resolve(AotakeSweep.MODID).resolve(SUBDIR);
    }

    public static Path getVaultDir() {
        Path p = getVaultDirOrNull();
        if (p == null) {
            throw new IllegalStateException("Banira world data path is not available yet");
        }
        return p;
    }

    public static Object lockFor(String vaultId) {
        return FILE_LOCKS.computeIfAbsent(vaultId, k -> new Object());
    }

    public static String vaultIdFor(String timePrefix, ChunkKey key) {
        String dim = sanitizePathSegment(key.dimension());
        return timePrefix + "_" + dim + "_" + key.chunkX() + "_" + key.chunkZ();
    }

    /**
     * 生成一次区块过载扫地对应的 vault 运行号（写入文件名后缀）。
     */
    public static String newVaultRunId() {
        return System.currentTimeMillis() + "_" + Integer.toHexString(ThreadLocalRandom.current().nextInt() & 0xffff);
    }

    private static String resolveVaultId(ChunkKey key, @Nullable SweepResult batchContext) {
        String timePrefix;
        if (batchContext != null && batchContext.getChunkVaultTimePrefix() != null
                && !batchContext.getChunkVaultTimePrefix().isEmpty()) {
            timePrefix = batchContext.getChunkVaultTimePrefix();
        } else {
            timePrefix = vaultTimePrefix();
        }
        String base = vaultIdFor(timePrefix, key);
        if (batchContext != null && batchContext.getChunkVaultRunId() != null
                && !batchContext.getChunkVaultRunId().isEmpty()) {
            return base + "_" + sanitizePathSegment(batchContext.getChunkVaultRunId());
        }
        return base;
    }

    /**
     * 文件名用时间前缀（受 {@link CommonConfig.ChunkSection#chunkVaultBucketHours()} 控制）。
     */
    public static String vaultTimePrefix() {
        int bucketHours = 1;
        try {
            bucketHours = CommonConfig.get().base().chunk().chunkVaultBucketHours();
        } catch (Throwable ignored) {
        }
        if (bucketHours < 1) {
            bucketHours = 1;
        }
        ZoneId zone = ZoneId.systemDefault();
        if (bucketHours >= 24) {
            return LocalDate.now(zone).format(DAY);
        }
        ZonedDateTime now = ZonedDateTime.now(zone);
        int hour = now.getHour();
        int startHour = (hour / bucketHours) * bucketHours;
        ZonedDateTime bucketStart = now.withHour(startHour).withMinute(0).withSecond(0).withNano(0);
        return bucketStart.format(HOUR_BUCKET);
    }

    public static ChunkKey chunkKeyFromEntity(net.minecraft.world.entity.Entity entity) {
        return ChunkKey.of(entity);
    }

    /**
     * 将实体对应分组的回收物加入待写入队列（在批次全部结束后 {@link #flushPending(MinecraftServer)}）。
     *
     * @param batchContext 非空且含 {@link SweepResult#getChunkVaultRunId()} 时，按「本轮清理」分文件；否则沿用仅时间桶+区块的旧 vault 名（兼容）。
     */
    public static void queueRecycledItem(net.minecraft.world.entity.Entity sourceEntity, ItemStack stack, @Nullable SweepResult batchContext) {
        if (stack == null || stack.isEmpty()) return;
        if (!CommonConfig.get().base().chunk().chunkVaultEnabled()) return;
        if (AotakeServerRuntime.currentServer() == null) return;
        ChunkKey key = chunkKeyFromEntity(sourceEntity);
        String vaultId = resolveVaultId(key, batchContext);
        if (batchContext != null) batchContext.getChunkVaultIds().add(vaultId);
        queueRecycledItem(getVaultDir(), vaultId, stack, sourceEntity.registryAccess());
    }

    static synchronized void queueRecycledItem(Path directory, String vaultId, ItemStack stack, HolderLookup.Provider provider) {
        Path file = directory.toAbsolutePath().normalize().resolve(vaultId + ".nbt");
        PENDING.computeIfAbsent(file, ignored -> new ArrayList<>()).add(xin.vanilla.aotake.internal.fabric.NativeStorageData.item(stack, provider));
    }

    public static void flushPending(@Nullable MinecraftServer server) {
        flushPending();
    }

    public static synchronized void flushPending() {
        Iterator<Map.Entry<Path, List<Tag>>> entries = PENDING.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<Path, List<Tag>> entry = entries.next();
            try {
                if (!Files.notExists(VaultTransfer.reservation(entry.getKey()), LinkOption.NOFOLLOW_LINKS)) continue;
                appendItemsToFile(entry.getKey(), entry.getValue());
                entries.remove();
            } catch (IOException | RuntimeException failure) {
                LOGGER.error("Chunk vault write failed; retaining output at {}", entry.getKey(), failure);
            }
        }
    }

    public static synchronized boolean hasPending(Set<String> vaultIds) {
        if (vaultIds.isEmpty()) return false;
        Path directory = getVaultDir().toAbsolutePath().normalize();
        for (String id : vaultIds) {
            if (PENDING.containsKey(directory.resolve(id + ".nbt"))) return true;
        }
        return false;
    }

    private static void appendItemsToFile(Path file, List<Tag> stacks) throws IOException {
        String name = file.getFileName().toString();
        String vaultId = name.substring(0, name.length() - 4);
        synchronized (lockFor(vaultId)) {
            if (!Files.notExists(VaultTransfer.reservation(file), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Vault reserved: " + vaultId);
            }
            Files.createDirectories(file.getParent());
            CompoundTag root = Files.notExists(file, LinkOption.NOFOLLOW_LINKS)
                    ? new CompoundTag() : readVault(file, vaultId);
            root.putString("VaultId", vaultId);
            root.putLong("UpdatedAt", System.currentTimeMillis());
            if (!root.contains("CreatedAt")) root.putLong("CreatedAt", System.currentTimeMillis());
            if (!root.contains("Kind")) root.putString("Kind", "chunk_overload");
            ListTag list = root.getListOrEmpty("Items");
            for (Tag saved : stacks) list.add(saved);
            root.put("Items", list);
            writeVault(file, root);
        }
    }

    static CompoundTag readVault(Path file, String vaultId) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing vault: " + file);
        CompoundTag root = NBTUtils.readCompressed(file.toFile());
        if (!vaultId.equals(root.getStringOr("VaultId", "")) || !(root.get("Items") instanceof ListTag)) {
            throw new IOException("Invalid vault: " + file);
        }
        for (Object tag : (ListTag) root.get("Items")) {
            if (!(tag instanceof CompoundTag)) throw new IOException("Invalid item in vault: " + file);
        }
        return root;
    }

    static void writeVault(Path file, CompoundTag root) throws IOException {
        if (!NBTUtils.writeCompressed(root, file.toFile())) throw new IOException("Failed to write vault: " + file);
    }

    @Nullable
    static List<ItemStack> readAllItems(MinecraftServer server, String vaultId) {
        synchronized (lockFor(vaultId)) {
            try {
                CompoundTag root = readVault(getVaultDir().resolve(vaultId + ".nbt"), vaultId);
                return readItemsFromRoot(root, server.registryAccess());
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Failed to read chunk vault {}", vaultId, e);
                return null;
            }
        }
    }

    static List<ItemStack> readItemsFromRoot(CompoundTag root, HolderLookup.Provider provider) throws IOException {
        ListTag list = root.getListOrEmpty("Items");
        List<ItemStack> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            ItemStack st = xin.vanilla.aotake.internal.fabric.NativeStorageData.item(list.get(i), provider);
            if (st.isEmpty()) throw new IOException("Unreadable item at index " + i);
            out.add(st);
        }
        return out;
    }

    static void writeAllItems(MinecraftServer server, String vaultId, List<ItemStack> stacks) throws IOException {
        Path file = getVaultDir().resolve(vaultId + ".nbt");
        synchronized (lockFor(vaultId)) {
            if (!Files.notExists(VaultTransfer.reservation(file), LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Vault in transfer: " + file);
            }
            CompoundTag root = readVault(file, vaultId);
            // 旧物品无法解码时不能以空箱覆盖或删除原文件。
            readItemsFromRoot(root, server.registryAccess());
            ListTag list = new ListTag();
            for (ItemStack s : stacks) {
                if (s.isEmpty()) continue;
                list.add(xin.vanilla.aotake.internal.fabric.NativeStorageData.item(s, server.registryAccess()));
            }
            if (list.isEmpty()) {
                Files.delete(file);
            } else {
                root.putLong("UpdatedAt", System.currentTimeMillis());
                root.put("Items", list);
                writeVault(file, root);
            }
        }
    }

    public static List<String> listVaultIds(MinecraftServer server) {
        Path dir = getVaultDirOrNull();
        if (dir == null || !Files.isDirectory(dir)) {
            return Collections.emptyList();
        }
        try {
            List<Path> paths = new ArrayList<>();
            try (java.util.stream.Stream<Path> stream = Files.list(dir)) {
                stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".nbt"))
                        .forEach(paths::add);
            }
            paths.sort((a, b) -> {
                try {
                    long ta = Files.getLastModifiedTime(a).toMillis();
                    long tb = Files.getLastModifiedTime(b).toMillis();
                    int cmp = Long.compare(tb, ta);
                    if (cmp != 0) {
                        return cmp;
                    }
                    return b.getFileName().toString().compareTo(a.getFileName().toString());
                } catch (IOException e) {
                    return 0;
                }
            });
            List<String> ids = new ArrayList<>(paths.size());
            for (Path p : paths) {
                String name = p.getFileName().toString();
                ids.add(name.substring(0, name.length() - 4));
            }
            return ids;
        } catch (IOException e) {
            LOGGER.warn("Failed to list chunk vault dir: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    public static boolean vaultExists(String vaultId) {
        Path dir = getVaultDirOrNull();
        return dir != null && Files.isRegularFile(dir.resolve(vaultId + ".nbt"));
    }

    public static void pruneExpired(MinecraftServer server) {
        int days;
        try {
            days = CommonConfig.get().base().chunk().chunkVaultRetentionDays();
        } catch (Throwable ignored) {
            days = 2;
        }
        if (days <= 0) return;
        Path dir = getVaultDirOrNull();
        if (dir == null || !Files.isDirectory(dir)) return;
        LocalDate cutoff = LocalDate.now().minusDays(days);
        try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.nbt")) {
            for (Path p : files) {
                String name = p.getFileName().toString();
                if (!name.endsWith(".nbt")) continue;
                String id = name.substring(0, name.length() - 4);
                if (ChunkVaultSession.inUse(id) || !Files.notExists(VaultTransfer.reservation(p), LinkOption.NOFOLLOW_LINKS))
                    continue;
                LocalDate fileDay = parseLeadingDate(id);
                if (fileDay != null && fileDay.isBefore(cutoff)) {
                    try {
                        CompoundTag root = readVault(p, id);
                        readItemsFromRoot(root, server.registryAccess());
                        Files.delete(p);
                    } catch (IOException | RuntimeException e) {
                        LOGGER.warn("Cannot safely prune chunk vault {}", id, e);
                        continue;
                    }
                    LOGGER.debug("Pruned expired chunk vault file {}", name);
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Chunk vault prune failed: {}", e.getMessage());
        }
    }

    @Nullable
    private static LocalDate parseLeadingDate(String vaultId) {
        int u = vaultId.indexOf('_');
        if (u < 0) return null;
        String prefix = vaultId.substring(0, u);
        try {
            return LocalDate.parse(prefix, DAY);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String sanitizePathSegment(String raw) {
        if (raw == null) return "unknown";
        return raw.replace(':', '_').replace('/', '_').replace('\\', '_').replace(' ', '_');
    }
}
