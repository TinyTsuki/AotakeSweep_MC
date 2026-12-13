package xin.vanilla.aotake.data.world;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NonNull;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.container.ChestContainer;
import net.minecraft.inventory.container.Container;
import net.minecraft.inventory.container.INamedContainerProvider;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.INBT;
import net.minecraft.nbt.ListNBT;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.world.server.ServerWorld;
import net.minecraftforge.common.util.WorldCapabilityData;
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

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 世界垃圾数据
 */
@Getter
@SuppressWarnings("resource")
public class WorldTrashData extends WorldCapabilityData {
    private static final String DATA_NAME = "world_trash_data";

    @Getter(AccessLevel.NONE)
    private final List<Inventory> savedPages = new ArrayList<>();

    // Sweep jobs retain this view across config reloads. Only persistence sees hidden pages.
    private final List<Inventory> inventoryList = new AbstractList<Inventory>() {
        @Override
        public Inventory get(int index) {
            if (index < 0 || index >= size()) throw new IndexOutOfBoundsException(String.valueOf(index));
            return savedPages.get(index);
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
    private ListNBT legacyStatistics;

    public WorldTrashData() {
        super(DATA_NAME);
    }

    public void load(CompoundNBT nbt) {
        // 未开启持久化直接返回
        try {
            if (!CommonConfig.get().base().dustbin().dustbinPersistent()) return;
        } catch (Throwable ignored) {
        }

        this.dropList = new ConcurrentShuffleList<>();
        ListNBT dropListNBT = nbt.getList("dropList", 10);
        ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> drops = new ConcurrentShuffleList<>();
        for (int i = 0; i < dropListNBT.size(); i++) {
            CompoundNBT drop = dropListNBT.getCompound(i);
            ItemStack item = ItemStack.of(drop.getCompound("item"));
            drops.add(new KeyValue<>(
                    WorldCoordinate.fromTag(drop.getCompound("coordinate"))
                    , item
            ));
        }
        this.setDrops(drops);

        if (nbt.contains("dropCount")) {
            ListNBT dropCountNBT = nbt.getList("dropCount", 10);
            MinecraftServer server = BaniraServer.currentAs(MinecraftServer.class);
            if (!DropStatisticsStorage.migrate(server, DateUtils.toString(new Date()), dropCountNBT.size(),
                    i -> DropStatistics.deserializeNBT(dropCountNBT.getCompound(i)))) {
                this.legacyStatistics = dropCountNBT;
            }
        }

        savedPages.clear();
        ListNBT inventoryListNBT = nbt.getList("inventoryList", 9);
        for (INBT inbt : inventoryListNBT) {
            Inventory inventory = appendPage();
            inventory.fromTag((ListNBT) inbt);
        }

    }

    @Override
    @NonNull
    public CompoundNBT save(CompoundNBT nbt) {
        // 未开启持久化直接返回
        try {
            if (!CommonConfig.get().base().dustbin().dustbinPersistent()) return nbt;
        } catch (Throwable ignored) {
        }

        ListNBT dropsNBT = new ListNBT();
        for (KeyValue<WorldCoordinate, ItemStack> drop : this.getDropList()) {
            if (drop == null || drop.value() == null) continue;
            CompoundNBT dropTag = new CompoundNBT();
            dropTag.put("item", drop.value().serializeNBT());
            dropTag.put("coordinate", drop.key().toTag());
            dropsNBT.add(dropTag);
        }
        nbt.put("dropList", dropsNBT);

        if (legacyStatistics != null) nbt.put("dropCount", legacyStatistics);
        statistics.flush(BaniraServer.currentAs(MinecraftServer.class));

        ListNBT inventoryNBT = new ListNBT();
        for (Inventory inventory : savedPages) {
            inventoryNBT.add(inventory.createTag());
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

    public static WorldTrashData get(ServerPlayerEntity player) {
        return get(player.getLevel());
    }

    public static WorldTrashData get(ServerWorld world) {
        return world.getDataStorage().computeIfAbsent(WorldTrashData::new, DATA_NAME);
    }

    Inventory appendPage() {
        int index = savedPages.size();
        Inventory inventory = new Inventory(TransferPages.SIZE) {
            @Override
            public boolean stillValid(PlayerEntity player) {
                return index < inventoryList.size() && super.stillValid(player);
            }
        };
        savedPages.add(inventory);
        return inventory;
    }

    public static INamedContainerProvider getTrashContainer(ServerPlayerEntity player, int page) {
        int limit = CommonConfig.get().base().dustbin().dustbinPageLimit();
        if (page < 1 || page > limit) {
            return null;
        }

        WorldTrashData trash = get();
        while (trash.savedPages.size() < limit) trash.appendPage();

        // 将当前页垃圾箱填充满
        Inventory inventory = trash.getInventoryList().get(page - 1);
        ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> drops = trash.getDropList();

        fillInventory(inventory, drops);

        return new INamedContainerProvider() {
            @NonNull
            @Override
            public ITextComponent getDisplayName() {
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
            public Container createMenu(int id, @NonNull PlayerInventory playerInventory, @NonNull PlayerEntity p) {
                return ChestContainer.sixRows(id, playerInventory, inventory);
            }
        };
    }

    // As with opening a page, make cached drops available, but only one stack per work unit.
    boolean fillOneForTransfer(Inventory inventory) {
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

    private static void fillInventory(Inventory inventory, ConcurrentShuffleList<KeyValue<WorldCoordinate, ItemStack>> drops) {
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

    private static ItemStack tryFillInventory(Inventory inventory, ItemStack stack) {
        // 合并到已有的相同物品槽
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack slot = inventory.getItem(i);
            if (ItemStack.isSame(slot, stack) && ItemStack.tagMatches(slot, stack) && slot.getCount() < slot.getMaxStackSize()) {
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
