package xin.vanilla.aotake.data.world;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import xin.vanilla.aotake.AotakeSweep;
import xin.vanilla.aotake.config.CommonConfig;
import xin.vanilla.aotake.data.DropStatistics;
import xin.vanilla.banira.api.BaniraDataPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 掉落物统计
 */
public class DropStatisticsStorage {
    private static final Logger LOGGER = LogManager.getLogger();

    private static final Object LEGACY_MIGRATE_LOCK = new Object();

    /**
     * 获取当日统计文件的存储路径
     */
    public static Path getStatsDir(MinecraftServer server) {
        Path newDir = BaniraDataPaths.worldDataPath().resolve(AotakeSweep.MODID).resolve("drop_stats");
        if (server != null) {
            migrateLegacyStatsDirAndDelete(server, newDir);
        }
        return newDir;
    }

    /**
     * 自原 {@code stats/} 下本 mod 子目录迁移至 Banira世界数据根下的同名子目录，并删除旧目录
     */
    private static void migrateLegacyStatsDirAndDelete(MinecraftServer server, Path newDir) {
        Path oldDir = server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(AotakeSweep.MODID);
        synchronized (LEGACY_MIGRATE_LOCK) {
            try {
                if (!Files.exists(oldDir) || !Files.isDirectory(oldDir)) {
                    return;
                }
                Files.createDirectories(newDir);
                try (Stream<Path> list = Files.list(oldDir)) {
                    for (Path oldFile : list.collect(Collectors.toList())) {
                        if (!Files.isRegularFile(oldFile)) {
                            continue;
                        }
                        String name = oldFile.getFileName().toString();
                        if (!name.endsWith(".json")) {
                            continue;
                        }
                        Path dest = newDir.resolve(name);
                        if (!Files.exists(dest)) {
                            Files.move(oldFile, dest, StandardCopyOption.REPLACE_EXISTING);
                        } else {
                            Files.deleteIfExists(oldFile);
                        }
                    }
                }
                try (Stream<Path> walk = Files.walk(oldDir)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException e) {
                            LOGGER.warn("Failed to delete legacy stats path {}: {}", p, e.getMessage());
                        }
                    });
                }
                LOGGER.info("Migrated drop statistics from {} to {} and removed legacy directory", oldDir, newDir);
            } catch (IOException e) {
                LOGGER.warn("Failed to migrate drop statistics from {} to {}: {}", oldDir, newDir, e.getMessage());
            }
        }
    }

    /**
     * 获取指定日期的统计文件路径
     */
    public static Path getStatsFile(MinecraftServer server, String dateStr) {
        return getStatsDir(server).resolve(dateStr + ".json");
    }

    /**
     * Explicit history queries may materialize a day. World loading never does.
     */
    public static Queue<DropStatistics> loadByDate(MinecraftServer server, String dateStr) {
        Queue<DropStatistics> result = new ConcurrentLinkedQueue<>();
        if (server == null || !enabled()) return result;
        try {
            DailyDropLog.read(getStatsFile(server, dateStr), result::add);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Failed to read drop statistics for {}", dateStr, e);
        }
        return result;
    }

    public static void saveByDate(MinecraftServer server, String dateStr, Queue<DropStatistics> rows) {
        if (server != null && enabled() && rows != null && !rows.isEmpty()) {
            write(server, dateStr, rows, false);
        }
    }

    private static boolean enabled() {
        return CommonConfig.get().base().dustbin().dustbinPersistent()
                && CommonConfig.get().base().dustbin().dropStatsFileLimit() >= 0;
    }

    static boolean migrate(MinecraftServer server, String date, int count, java.util.function.IntFunction<DropStatistics> read) {
        if (count == 0) return true;
        if (server == null || !enabled()) return false;
        Path file = getStatsFile(server, date);
        if (Files.isRegularFile(file)) return true;
        return write(server, date, () -> java.util.stream.IntStream.range(0, count).mapToObj(read).iterator(), false);
    }

    private static boolean write(MinecraftServer server, String date, Iterable<DropStatistics> rows, boolean append) {
        try {
            Path file = getStatsFile(server, date);
            DailyDropLog.write(file, date, rows, append);
            // Once staged, a failed replay must not cause the caller to submit this batch again.
            try {
                DailyDropLog.replay(file);
            } catch (IOException | RuntimeException delayed) {
                LOGGER.warn("Drop statistics batch saved for retry: {}", file, delayed);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Cannot store drop statistics for {}", date, e);
            return false;
        }
    }

    private static final int BATCH_SIZE = 2048;
    private final List<DropStatistics> pending = new java.util.ArrayList<>();
    private String lastPruned;
    private long retryAfter;
    private int skipped;

    synchronized void record(MinecraftServer server, DropStatistics stat) {
        if (pending.size() == BATCH_SIZE) {
            flush(server);
            if (pending.size() == BATCH_SIZE) {
                if (skipped++ == 0)
                    LOGGER.warn("Statistics buffer full; skipping new statistics until storage recovers");
                return;
            }
        }
        pending.add(stat);
    }

    synchronized void flush(MinecraftServer server) {
        if (pending.isEmpty() || server == null) return;
        if (!enabled()) {
            pending.clear();
            return;
        }
        if (System.currentTimeMillis() < retryAfter) return;
        while (!pending.isEmpty()) {
            java.time.ZoneId zone = java.time.ZoneId.systemDefault();
            java.time.LocalDate date = java.time.Instant.ofEpochMilli(pending.get(0).getTime()).atZone(zone).toLocalDate();
            long end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            long start = date.atStartOfDay(zone).toInstant().toEpochMilli();
            int count = 1;
            while (count < pending.size()) {
                long time = pending.get(count).getTime();
                if (time < start || time >= end) break;
                count++;
            }
            List<DropStatistics> batch = pending.subList(0, count);
            String day = date.toString();
            if (!write(server, day, batch, true)) {
                retryAfter = System.currentTimeMillis() + 30000L;
                return;
            }
            batch.clear();
            if (skipped != 0) {
                LOGGER.warn("Storage recovered; skipped {} drop statistics", skipped);
                skipped = 0;
            }
            if (!day.equals(lastPruned)) {
                pruneOldFiles(server);
                lastPruned = day;
            }
        }
    }

    /**
     * 根据配置删除超出数量上限的旧统计文件
     */
    private static void pruneOldFiles(MinecraftServer server) {
        int limit;
        try {
            limit = CommonConfig.get().base().dustbin().dropStatsFileLimit();
        } catch (Throwable ignored) {
            return;
        }
        if (limit < 0 || limit == 0) return;

        Path dir = getStatsDir(server);
        if (!Files.exists(dir)) return;

        try (Stream<Path> paths = Files.list(dir)) {
            List<Path> files = paths
                    .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}\\.json"))
                    .sorted(Comparator.comparing(Path::getFileName, Comparator.naturalOrder()))
                    .collect(Collectors.toList());

            int toDelete = files.size() - limit;
            if (toDelete <= 0) return;

            for (int i = 0; i < toDelete; i++) {
                DailyDropLog.replay(files.get(i));
                Files.deleteIfExists(files.get(i));
                LOGGER.debug("Pruned old drop statistics file: {}", files.get(i).getFileName());
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to prune old drop statistics files: {}", e.getMessage());
        }
    }

}
