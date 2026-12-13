package xin.vanilla.aotake.data.world;

import com.mojang.datafixers.util.Pair;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NonNull;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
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
import net.minecraft.world.level.saveddata.SavedData;
import xin.vanilla.aotake.AotakeComponent;
import xin.vanilla.aotake.AotakeLang;
import xin.vanilla.aotake.config.CommonConfig;
import xin.vanilla.aotake.data.ConcurrentShuffleList;
import xin.vanilla.aotake.data.DropStatistics;
import xin.vanilla.banira.api.BaniraServer;
import xin.vanilla.banira.common.data.Component;
import xin.vanilla.banira.common.data.KeyValue;
import xin.vanilla.banira.common.data.WorldCoordinate;
import xin.vanilla.banira.common.enums.EnumMCColor;
import xin.vanilla.banira.common.util.DateUtils;

import javax.annotation.ParametersAreNonnullByDefault;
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
        ListTag dropListTag = nbt.getList("dropList", 10);
        ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> drops = new ConcurrentShuffleList<>();
        for (int i = 0; i < dropListTag.size(); i++) {
            CompoundTag drop = dropListTag.getCompound(i);
            ItemStack item = ItemStack.CODEC.decode(NbtOps.INSTANCE, drop.getCompound("item")).result().orElse(new Pair<>(null, null)).getFirst();
            drops.add(new KeyValue<>(
                    WorldCoordinate.fromTag(drop.getCompound("coordinate"))
                    , item
            ));
        }
        data.setDrops(drops);

        if (nbt.contains("dropCount")) {
            ListTag dropCountNBT = nbt.getList("dropCount", 10);
            MinecraftServer server = BaniraServer.currentAs(MinecraftServer.class);
            if (!DropStatisticsStorage.migrate(server, DateUtils.toString(new Date()), dropCountNBT.size(),
                    i -> DropStatistics.deserializeNBT(dropCountNBT.getCompound(i)))) {
                data.legacyStatistics = dropCountNBT;
            }
        }

        ListTag inventoryListTag = nbt.getList("inventoryList", 9);
        for (Tag inbt : inventoryListTag) {
            SimpleContainer inventory = data.appendPage();
            inventory.fromTag((ListTag) inbt, provider);
        }
        return data;
    }

    @NonNull
    @Override
    @ParametersAreNonnullByDefault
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
            dropTag.put("item", ItemStack.CODEC.encodeStart(NbtOps.INSTANCE, drop.value()).result().orElse(new CompoundTag()));
            dropTag.put("coordinate", drop.key().toTag());
            dropsNBT.add(dropTag);
        }
        nbt.put("dropList", dropsNBT);

        if (legacyStatistics != null) nbt.put("dropCount", legacyStatistics);
        statistics.flush(BaniraServer.currentAs(MinecraftServer.class));

        ListTag inventoryNBT = new ListTag();
        for (SimpleContainer inventory : savedPages) {
            inventoryNBT.add(inventory.createTag(provider));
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
        return get(BaniraServer.require(MinecraftServer.class).getAllLevels().iterator().next());
    }

    public static WorldTrashData get(ServerPlayer player) {
        return get(player.serverLevel());
    }

    public static WorldTrashData get(ServerLevel world) {
        return world.getDataStorage().computeIfAbsent(new Factory<>(WorldTrashData::new, WorldTrashData::load, DataFixTypes.SAVED_DATA_MAP_DATA), DATA_NAME);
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
