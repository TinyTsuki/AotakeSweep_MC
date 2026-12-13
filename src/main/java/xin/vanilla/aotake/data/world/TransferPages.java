package xin.vanilla.aotake.data.world;

import net.minecraft.world.SimpleContainer;
import xin.vanilla.aotake.config.CommonConfig;
import xin.vanilla.aotake.enums.EnumDustbinMode;

import java.util.BitSet;
import java.util.List;

final class TransferPages {
    static final int SIZE = 54;
    final List<SimpleContainer> pages;
    final int[] selected;
    private final WorldTrashData trash;
    private int prepared;

    TransferPages(List<SimpleContainer> pages, int[] selected, WorldTrashData trash) {
        this.pages = pages;
        this.selected = selected;
        this.trash = trash;
    }

    static TransferPages dustbin(String selection) {
        EnumDustbinMode mode = CommonConfig.get().base().dustbin().dustbinBlockMode();
        int offset = mode == EnumDustbinMode.BLOCK_VIRTUAL ? CommonConfig.get().base().dustbin().dustbinBlockPositions().size() : 0;
        int count = mode == EnumDustbinMode.BLOCK ? 0 : CommonConfig.get().base().dustbin().dustbinPageLimit();
        WorldTrashData trash = WorldTrashData.get();
        return new TransferPages(trash.getInventoryList(), select(selection, offset, count), trash);
    }

    static int[] select(String input, int offset, int count) {
        if (count < 1 || input.isEmpty() || input.length() > 256) throw new IllegalArgumentException();
        BitSet indices = new BitSet();
        if ("all".equals(input)) {
            indices.set(0, count);
        } else {
            for (String range : input.split("[+,]", -1)) {
                int split = range.indexOf('-');
                int first = Integer.parseInt(split < 0 ? range : range.substring(0, split));
                int last = split < 0 ? first : Integer.parseInt(range.substring(split + 1));
                if (first <= offset || last < first || last > offset + count) throw new IllegalArgumentException();
                indices.set(first - offset - 1, last - offset);
            }
        }
        return indices.stream().toArray();
    }

    boolean stillAvailable() {
        if (trash == null) return true;
        return CommonConfig.get().base().dustbin().dustbinBlockMode() != EnumDustbinMode.BLOCK
                && selected[selected.length - 1] < CommonConfig.get().base().dustbin().dustbinPageLimit();
    }

    // Grow the same live pages used by the menu, without discarding out-of-range saved pages.
    boolean prepare(boolean importing) {
        if (trash == null || prepared == selected.length) return true;
        int page = selected[prepared];
        if (pages.size() <= page) {
            if (!importing && trash.getDropList().size() == 0) return true;
            trash.appendPage();
            return false;
        }
        if (importing || !trash.fillOneForTransfer(pages.get(page))) prepared++;
        return false;
    }

    int slots() {
        int count = selected.length;
        while (count > 0 && selected[count - 1] >= pages.size()) count--;
        return count * SIZE;
    }

    SimpleContainer page(int slot) {
        return pages.get(selected[slot / SIZE]);
    }

    void changed() {
        if (trash != null) trash.setDirty();
    }
}
