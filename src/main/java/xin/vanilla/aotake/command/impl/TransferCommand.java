package xin.vanilla.aotake.command.impl;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import xin.vanilla.aotake.data.world.ChunkVaultStorage;
import xin.vanilla.aotake.data.world.WorldTransfer;
import xin.vanilla.aotake.enums.EnumCommandType;
import xin.vanilla.aotake.util.AotakeUtils;

public final class TransferCommand {
    private static final String MARK = "aotake_transfer";

    private TransferCommand() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> register() {
        return Commands.literal("transfer")
                .requires(source -> AotakeUtils.hasCommandPermission(source, EnumCommandType.TRANSFER))
                .then(Commands.literal("dustbin").then(pages(false)))
                .then(Commands.literal("vault").then(Commands.argument("id", StringArgumentType.string())
                        .suggests((ctx, builder) -> AotakeUtils.hasCommandPermission(ctx.getSource(), EnumCommandType.CHUNK_VAULT)
                                ? ChunkVaultCommand.VAULT_ID_SUGGEST.getSuggestions(ctx, builder) : builder.buildFuture())
                        .then(pages(true))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> pages(boolean vault) {
        var pages = Commands.argument("pages", StringArgumentType.string())
                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(new String[]{"all", "1", "1-2", "1+3"}, builder))
                .then(Commands.literal("tool").executes(ctx -> giveTool(ctx, vault)));
        for (boolean importing : new boolean[]{false, true}) {
            var dimension = Commands.argument("dimension", DimensionArgument.dimension())
                    .executes(ctx -> run(ctx, vault, importing, DimensionArgument.getDimension(ctx, "dimension"), Direction.UP));
            for (Direction side : Direction.values()) {
                dimension.then(Commands.literal(side.getName())
                        .executes(ctx -> run(ctx, vault, importing, DimensionArgument.getDimension(ctx, "dimension"), side)));
            }
            pages.then(Commands.literal(importing ? "import" : "export")
                    .then(Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes(ctx -> run(ctx, vault, importing, ctx.getSource().getLevel(), Direction.UP))
                            .then(dimension)));
        }
        return pages;
    }

    private static int run(CommandContext<CommandSourceStack> ctx, boolean vault, boolean importing,
                           ServerLevel level, Direction side) throws CommandSyntaxException {
        String id = vault ? StringArgumentType.getString(ctx, "id") : "";
        if (vault && id.isEmpty()) return WorldTransfer.reply(ctx.getSource(), false, "vault");
        return WorldTransfer.start(ctx.getSource(), level, BlockPosArgument.getBlockPos(ctx, "pos"),
                side, id, StringArgumentType.getString(ctx, "pages"), importing);
    }

    private static int giveTool(CommandContext<CommandSourceStack> ctx, boolean vault) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        String id = vault ? StringArgumentType.getString(ctx, "id") : "";
        String selection = StringArgumentType.getString(ctx, "pages");
        if (!WorldTransfer.allowed(source, id)) return WorldTransfer.reply(source, false, "denied");
        if (vault && (id.isEmpty() || !ChunkVaultStorage.vaultExists(id)))
            return WorldTransfer.reply(source, false, "vault");
        if (!WorldTransfer.validSelection(id, selection)) return WorldTransfer.reply(source, false, "pages");
        ItemStack tool = new ItemStack(Items.STICK);
        CompoundTag mark = new CompoundTag();
        mark.putString("Vault", id);
        mark.putString("Pages", selection);
        CompoundTag data = new CompoundTag();
        data.put(MARK, mark);
        tool.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        tool.set(DataComponents.CUSTOM_NAME, Component.literal("Aotake | " + (vault ? id : "Dustbin") + " | " + selection));
        if (!player.getInventory().add(tool)) return WorldTransfer.reply(source, false, "full");
        return WorldTransfer.reply(source, true, "tool");
    }

    private static CompoundTag marker(ItemStack item) {
        CustomData data = item.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag root = data.copyTag();
        return root.contains(MARK) ? root.getCompoundOrEmpty(MARK) : null;
    }

    public static boolean marked(ItemStack item) {
        return item.is(Items.STICK) && marker(item) != null;
    }

    public static void use(PlayerInteractEvent.RightClickBlock event) {
        if (!marked(player.getItemInHand(hand))) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CompoundTag mark = marker(player.getItemInHand(hand));
        CommandSourceStack source = player.createCommandSourceStack();
        if (mark == null || !(mark.get("Vault") instanceof net.minecraft.nbt.StringTag) || !(mark.get("Pages") instanceof net.minecraft.nbt.StringTag)
                || hit.getDirection() == null || !player.mayUseItemAt(hit.getBlockPos(), hit.getDirection(), player.getItemInHand(hand))) {
            WorldTransfer.reply(source, false, "denied");
            return InteractionResult.FAIL;
        }
        WorldTransfer.start(source, player.level(), hit.getBlockPos(), hit.getDirection(),
                mark.getStringOr("Vault", ""), mark.getStringOr("Pages", ""), player.isShiftKeyDown());
        return InteractionResult.SUCCESS;
    }
}
