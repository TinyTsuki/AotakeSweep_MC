package xin.vanilla.aotake.data.world;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NonNull;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.ReportedNbtException;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;
import xin.vanilla.aotake.AotakeComponent;
import xin.vanilla.aotake.AotakeLang;
import xin.vanilla.aotake.config.CommonConfig;
import xin.vanilla.aotake.data.ConcurrentShuffleList;
import xin.vanilla.aotake.data.DropStatistics;
import xin.vanilla.aotake.internal.common.AotakeServerRuntime;
import xin.vanilla.aotake.internal.fabric.NativeStorageData;
import xin.vanilla.banira.common.data.Component;
import xin.vanilla.banira.common.data.KeyValue;
import xin.vanilla.banira.common.data.WorldCoordinate;
import xin.vanilla.banira.common.enums.EnumMCColor;
import xin.vanilla.banira.common.util.DateUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;

/**
 * 世界垃圾数据
 */
@Getter
@SuppressWarnings("resource")
public class WorldTrashData extends SavedData {
    private static final String DATA_NAME = "world_trash_data";
    private static final java.util.Map<SavedDataStorage, SavedDataType<WorldTrashData>> TYPES = new java.util.WeakHashMap<>();

    @Getter(AccessLevel.NONE)
    private final List<SimpleContainer> savedPages = new ArrayList<>();

    // Sweep jobs retain this view across config reloads. Only persistence sees hidden pages.
    private final List<SimpleContainer> inventoryList = new AbstractList<>() {
        @Override
        public SimpleContainer get(int index) {
            return savedPages.get(Objects.checkIndex(index, size()));
        }

        @Override
        public int size() {
            return Math.min(savedPages.size(), CommonConfig.get().base().dustbin().dustbinPageLimit());
        }
    };

    /**
     * 掉落物列表
     */
    private ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> dropList = new ConcurrentShuffleList<>();
    private final DropStatisticsStorage statistics = new DropStatisticsStorage();
    private ListTag legacyStatistics;

    public WorldTrashData() {
    }

    public static WorldTrashData load(CompoundTag nbt, HolderLookup.Provider provider) {
        WorldTrashData data = new WorldTrashData();
        // 未开启持久化直接返回
        try {
            if (!CommonConfig.get().base().dustbin().dustbinPersistent()) return data;
        } catch (Throwable ignored) {
        }

        data.dropList = new ConcurrentShuffleList<>();
        ListTag dropListNBT = nbt.getListOrEmpty("dropList");
        ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> drops = new ConcurrentShuffleList<>();
        for (int i = 0; i < dropListNBT.size(); i++) {
            CompoundTag drop = dropListNBT.getCompoundOrEmpty(i);
            ItemStack item = NativeStorageData.item(drop.get("item"), provider);
            drops.add(new KeyValue<>(
                    WorldCoordinate.fromTag(drop.getCompoundOrEmpty("coordinate"))
                    , item
            ));
        }
        data.setDrops(drops);

        if (nbt.contains("dropCount")) {
            ListTag dropCountNBT = nbt.getListOrEmpty("dropCount");
            MinecraftServer server = AotakeServerRuntime.isRunning() ? AotakeServerRuntime.currentServer() : null;
            if (!DropStatisticsStorage.migrate(server, DateUtils.toString(new Date()), dropCountNBT.size(),
                    i -> DropStatistics.deserializeNBT(dropCountNBT.getCompoundOrEmpty(i)))) {
                data.legacyStatistics = dropCountNBT;
            }
        }

        ListTag inventoryListNBT = nbt.getListOrEmpty("inventoryList");
        for (Tag inbt : inventoryListNBT) {
            SimpleContainer inventory = data.appendPage();
            NativeStorageData.inventory(inventory, (ListTag) inbt, provider);
        }
        return data;
    }

    @NonNull
    public CompoundTag save(CompoundTag nbt, HolderLookup.Provider provider) {
        // 未开启持久化直接返回
        try {
            if (!CommonConfig.get().base().dustbin().dustbinPersistent()) return nbt;
        } catch (Throwable ignored) {
        }

        ListTag dropsNBT = new ListTag();
        for (KeyValue<WorldCoordinate, ItemStack> drop : this.getDropList()) {
            if (drop == null || drop.value() == null) continue;
            CompoundTag dropTag = new CompoundTag();
            dropTag.put("item", NativeStorageData.item(drop.value(), provider));
            dropTag.put("coordinate", drop.key().toTag());
            dropsNBT.add(dropTag);
        }
        nbt.put("dropList", dropsNBT);

        if (legacyStatistics != null) nbt.put("dropCount", legacyStatistics);
        statistics.flush(AotakeServerRuntime.isRunning() ? AotakeServerRuntime.currentServer() : null);

        ListTag inventoryNBT = new ListTag();
        for (SimpleContainer inventory : savedPages) {
            inventoryNBT.add(NativeStorageData.inventory(inventory, provider));
        }
        nbt.put("inventoryList", inventoryNBT);

        return nbt;
    }

    private void setDrops(ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> drops) {
        this.dropList = drops;
        super.setDirty();
    }

    public void recordDrop(MinecraftServer server, DropStatistics stat) {
        statistics.record(server, stat);
        super.setDirty();
    }

    public static WorldTrashData get() {
        return get(AotakeServerRuntime.currentServer().getAllLevels().iterator().next());
    }

    public static WorldTrashData get(ServerPlayer player) {
        return get(player.level());
    }

    public static synchronized WorldTrashData get(ServerLevel world) {
        return get(world.getDataStorage(), world.registryAccess(),
                world.getServer().getWorldPath(LevelResource.ROOT), world.dimension());
    }

    static synchronized WorldTrashData get(SavedDataStorage storage, HolderLookup.Provider registries,
                                           Path worldRoot, ResourceKey<Level> dimension) {
        SavedDataType<WorldTrashData> type = TYPES.computeIfAbsent(storage, ignored -> type(registries));
        WorldTrashData existing = storage.get(type);
        if (existing != null) return existing;

        Path dataDir = DimensionType.getStorageFolder(dimension, worldRoot).resolve("data");
        Path current = type.id().withSuffix(".dat").resolveAgainst(dataDir);
        if (!Files.notExists(current, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalStateException("Cannot read trash storage: " + current);
        }

        Path flatFile = dataDir.resolve(DATA_NAME + ".dat");
        Path legacy = Files.notExists(flatFile, LinkOption.NOFOLLOW_LINKS)
                ? legacyDataFile(worldRoot, dimension, flatFile) : flatFile;
        if (!Files.notExists(legacy, LinkOption.NOFOLLOW_LINKS)) {
            try {
                var root = storage.readTagFromDisk(legacy, type.dataFixType(),
                        SharedConstants.getCurrentVersion().dataVersion().version());
                var data = root.getCompound("data")
                        .orElseThrow(() -> new IOException("Missing trash data in " + legacy));
                WorldTrashData imported = load(data, registries);
                imported.setDirty();
                storage.set(type, imported);
                return imported;
            } catch (IOException | ReportedNbtException e) {
                throw new IllegalStateException("Cannot read legacy trash storage: " + legacy, e);
            }
        }
        return storage.computeIfAbsent(type);
    }

    private static Path legacyDataFile(Path root, ResourceKey<Level> dimension, Path flatFile) {
        if (Level.OVERWORLD.equals(dimension)) return root.resolve("data").resolve(flatFile.getFileName());
        if (Level.NETHER.equals(dimension)) return root.resolve("DIM-1/data").resolve(flatFile.getFileName());
        if (Level.END.equals(dimension)) return root.resolve("DIM1/data").resolve(flatFile.getFileName());
        return flatFile;
    }

    private static SavedDataType<WorldTrashData> type(HolderLookup.Provider registries) {
        return new SavedDataType<>(net.minecraft.resources.Identifier.withDefaultNamespace(DATA_NAME), WorldTrashData::new,
                CompoundTag.CODEC.xmap(tag -> load(tag, registries), data -> data.save(new CompoundTag(), registries)),
                DataFixTypes.SAVED_DATA_MAP_DATA);
    }

    SimpleContainer appendPage() {
        int index = savedPages.size();
        SimpleContainer inventory = new SimpleContainer(TransferPages.SIZE) {
            @Override
            public boolean stillValid(Player player) {
                return index < inventoryList.size() && super.stillValid(player);
            }
        };
        savedPages.add(inventory);
        return inventory;
    }

    public static MenuProvider getTrashContainer(ServerPlayer player, int page) {
        int limit = CommonConfig.get().base().dustbin().dustbinPageLimit();
        if (page < 1 || page > limit) {
            return null;
        }

        WorldTrashData trash = get();
        while (trash.savedPages.size() < limit) trash.appendPage();

        // 将当前页垃圾箱填充满
        SimpleContainer inventory = trash.getInventoryList().get(page - 1);
        ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> drops = trash.getDropList();

        fillInventory(inventory, drops);

        return new MenuProvider() {
            @NonNull
            @Override
            public net.minecraft.network.chat.Component getDisplayName() {
                Component title = AotakeComponent.get().transAuto("title")
                        .color(0x5DA530);
                Component vComponent = AotakeComponent.get().literal(String.format("(%s/%s)", page, limit))
                        .color(0x5DA530);
                Component bComponent = AotakeComponent.get().literal(String.format("(%s)", CommonConfig.get().base().dustbin().dustbinBlockPositions().size()))
                        .color(EnumMCColor.RED.getColor());
                Component plusComponent = AotakeComponent.get().literal("+")
                        .color(EnumMCColor.BLACK.getColor());
                switch (CommonConfig.get().base().dustbin().dustbinBlockMode()) {
                    case VIRTUAL: {
                        title.append(String.format("(%s/%s)", page, limit));
                    }
                    break;
                    case VIRTUAL_BLOCK: {
                        title.append(vComponent.append(plusComponent).append(bComponent));
                    }
                    break;
                    case BLOCK_VIRTUAL: {
                        title.append(bComponent.append(plusComponent).append(vComponent));
                    }
                    break;
                }
                return title.toVanilla(AotakeLang.getPlayerLanguage(player));
            }

            @Override
            public AbstractContainerMenu createMenu(int id, @NonNull Inventory playerInventory, @NonNull Player p) {
                return ChestMenu.sixRows(id, playerInventory, inventory);
            }
        };
    }

    // As with opening a page, make cached drops available, but only one stack per work unit.
    boolean fillOneForTransfer(SimpleContainer inventory) {
        KeyValue<WorldCoordinate, ItemStack> entry = dropList.pollLast();
        if (entry == null) return false;
        ItemStack stack = entry.value();
        try {
            tryFillInventory(inventory, stack);
            return stack.isEmpty();
        } finally {
            if (!stack.isEmpty()) dropList.add(entry);
            setDirty();
        }
    }

    private static void fillInventory(SimpleContainer inventory, ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> drops) {
        List<KeyValue<WorldCoordinate, ItemStack>> leftovers = new ArrayList<>();

        for (KeyValue<WorldCoordinate, ItemStack> drop : drops.snapshot()) {
            ItemStack stack = drop.value();
            if (stack == null || stack.isEmpty()) continue;

            ItemStack remaining = tryFillInventory(inventory, stack);

            drops.remove(drop);

            if (!remaining.isEmpty()) {
                leftovers.add(new KeyValue<>(drop.key(), remaining));
            }
        }

        // 剩余部分重新塞回去
        drops.addAll(leftovers);
    }

    private static ItemStack tryFillInventory(SimpleContainer inventory, ItemStack stack) {
        // 合并到已有的相同物品槽
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack slot = inventory.getItem(i);
            if (ItemStack.isSameItemSameComponents(slot, stack) && slot.getCount() < slot.getMaxStackSize()) {
                int transferable = Math.min(stack.getCount(), slot.getMaxStackSize() - slot.getCount());
                slot.grow(transferable);
                stack.shrink(transferable);
                if (stack.isEmpty()) return ItemStack.EMPTY;
            }
        }
        // 填入空槽
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).isEmpty()) {
                int transferable = Math.min(stack.getCount(), stack.getMaxStackSize());
                ItemStack toInsert = stack.copy();
                toInsert.setCount(transferable);
                inventory.setItem(i, toInsert);
                stack.shrink(transferable);
                if (stack.isEmpty()) return ItemStack.EMPTY;
            }
        }
        return stack;
    }

}
