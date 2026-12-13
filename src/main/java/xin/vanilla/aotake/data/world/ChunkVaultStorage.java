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
import xin.vanilla.aotake.internal.common.NativeStorageData;
import xin.vanilla.banira.api.BaniraDataPaths;
import xin.vanilla.banira.api.BaniraServer;
import xin.vanilla.banira.common.util.NBTUtils;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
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
        if (!BaniraServer.isRunning()) return null;
        MinecraftServer bound = BaniraServer.currentAs(MinecraftServer.class);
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
     * 回收物绑定来源世界目录，每个批次结束或取消时写入。
     *
     * @param batchContext 非空且含 {@link SweepResult#getChunkVaultRunId()} 时，按「本轮清理」分文件；否则沿用仅时间桶+区块的旧 vault 名（兼容）。
     */
    public static void queueRecycledItem(net.minecraft.world.entity.Entity sourceEntity, ItemStack stack, @Nullable SweepResult batchContext) {
        if (stack == null || stack.isEmpty()) return;
        ChunkKey key = chunkKeyFromEntity(sourceEntity);
        String vaultId = resolveVaultId(key, batchContext);
        if (batchContext != null) batchContext.getChunkVaultIds().add(vaultId);
        queueRecycledItem(getVaultDir(), vaultId, stack, sourceEntity.registryAccess());
    }

    static synchronized void queueRecycledItem(Path directory, String vaultId, ItemStack stack, HolderLookup.Provider provider) {
        Path file = directory.toAbsolutePath().normalize().resolve(vaultId + ".nbt");
        PENDING.computeIfAbsent(file, ignored -> new ArrayList<>()).add(NativeStorageData.item(stack, provider));
    }

    public static void flushPending(@Nullable MinecraftServer server) {
        flushPending();
    }

    public static synchronized void flushPending() {
        Iterator<Map.Entry<Path, List<Tag>>> entries = PENDING.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<Path, List<Tag>> entry = entries.next();
            try {
                if (Files.exists(VaultTransfer.reservation(entry.getKey()))) continue;
                appendItemsToFile(entry.getKey(), entry.getValue());
                entries.remove();
            } catch (IOException failure) {
                LOGGER.error("Chunk vault write failed; retaining output at {}", entry.getKey(), failure);
            }
        }
    }

    public static void appendItemsToFile(MinecraftServer server, String vaultId, List<ItemStack> stacks) {
        Path dir = getVaultDirOrNull();
        if (dir == null) {
            LOGGER.warn("Skip chunk vault write (path not ready): {}", vaultId);
            return;
        }
        try {
            List<Tag> saved = new ArrayList<>();
            for (ItemStack stack : stacks)
                if (!stack.isEmpty()) saved.add(NativeStorageData.item(stack, server.registryAccess()));
            appendItemsToFile(dir.resolve(vaultId + ".nbt"), saved);
        } catch (IOException failure) {
            LOGGER.error("Failed to append chunk vault {}", vaultId, failure);
        }
    }

    private static void appendItemsToFile(Path file, List<Tag> stacks) throws IOException {
        String name = file.getFileName().toString();
        String vaultId = name.substring(0, name.length() - 4);
        synchronized (lockFor(vaultId)) {
            if (Files.exists(VaultTransfer.reservation(file))) throw new IOException("Vault reserved: " + vaultId);
            Files.createDirectories(file.getParent());
            CompoundTag root = Files.exists(file)
                    ? NBTUtils.readCompressed(file.toFile())
                    : new CompoundTag();
            root.putString("VaultId", vaultId);
            root.putLong("UpdatedAt", System.currentTimeMillis());
            if (!root.contains("CreatedAt")) root.putLong("CreatedAt", System.currentTimeMillis());
            if (!root.contains("Kind")) root.putString("Kind", "chunk_overload");
            ListTag list = root.getListOrEmpty("Items");
            for (Tag saved : stacks) list.add(saved);
            root.put("Items", list);
            Path temporary = Files.createTempFile(file.getParent(), ".vault-", ".tmp");
            try {
                NBTUtils.writeCompressed(root, temporary.toFile());
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    public static List<ItemStack> readAllItems(MinecraftServer server, String vaultId) {
        Path dir = getVaultDirOrNull();
        if (dir == null) {
            return Collections.emptyList();
        }
        Path file = dir.resolve(vaultId + ".nbt");
        if (!Files.exists(file)) {
            return Collections.emptyList();
        }
        synchronized (lockFor(vaultId)) {
            try {
                CompoundTag root = NBTUtils.readCompressed(file.toFile());
                return readItemsFromRoot(root, server.registryAccess());
            } catch (Exception e) {
                LOGGER.warn("Failed to read chunk vault {}: {}", vaultId, e.getMessage());
                return Collections.emptyList();
            }
        }
    }

    public static List<ItemStack> readItemsFromRoot(CompoundTag root, HolderLookup.Provider provider) {
        ListTag list = root.getListOrEmpty("Items");
        List<ItemStack> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            ItemStack st = NativeStorageData.item(list.get(i), provider);
            if (!st.isEmpty()) {
                out.add(st);
            }
        }
        return out;
    }

    public static void writeAllItems(MinecraftServer server, String vaultId, List<ItemStack> stacks) {
        Path dir = getVaultDirOrNull();
        if (dir == null) {
            LOGGER.warn("Skip chunk vault rewrite (path not ready): {}", vaultId);
            return;
        }
        Path file = dir.resolve(vaultId + ".nbt");
        synchronized (lockFor(vaultId)) {
            try {
                if (Files.exists(VaultTransfer.reservation(file))) throw new IOException("Vault in transfer");
                Files.createDirectories(dir);
                CompoundTag root = Files.exists(file)
                        ? NBTUtils.readCompressed(file.toFile())
                        : new CompoundTag();
                root.putString("VaultId", vaultId);
                root.putLong("UpdatedAt", System.currentTimeMillis());
                if (!root.contains("CreatedAt")) {
                    root.putLong("CreatedAt", System.currentTimeMillis());
                }
                ListTag list = new ListTag();
                for (ItemStack s : stacks) {
                    if (s.isEmpty()) continue;
                    list.add(NativeStorageData.item(s, server.registryAccess()));
                }
                root.put("Items", list);
                if (list.isEmpty()) {
                    Files.deleteIfExists(file);
                } else {
                    NBTUtils.writeCompressed(root, file.toFile());
                }
            } catch (Exception e) {
                LOGGER.warn("Failed to rewrite chunk vault {}: {}", vaultId, e.getMessage());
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
        try {
            for (Path p : Files.newDirectoryStream(dir, "*.nbt")) {
                String name = p.getFileName().toString();
                if (!name.endsWith(".nbt")) continue;
                String id = name.substring(0, name.length() - 4);
                if (ChunkVaultSession.inUse(id) || Files.exists(VaultTransfer.reservation(p))) continue;
                LocalDate fileDay = parseLeadingDate(id);
                if (fileDay != null && fileDay.isBefore(cutoff)) {
                    Files.deleteIfExists(p);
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
