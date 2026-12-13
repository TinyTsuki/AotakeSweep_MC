package xin.vanilla.aotake.command.impl;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.command.CommandSource;
import net.minecraft.command.Commands;
import net.minecraft.command.ISuggestionProvider;
import net.minecraft.command.arguments.DimensionArgument;
import net.minecraft.command.arguments.BlockPosArgument;
import net.minecraft.util.Direction;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.util.ActionResultType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import xin.vanilla.aotake.data.world.ChunkVaultStorage;
import xin.vanilla.aotake.data.world.WorldTransfer;
import xin.vanilla.aotake.enums.EnumCommandType;
import xin.vanilla.aotake.util.AotakeUtils;

public final class TransferCommand {
    private static final String MARK = "aotake_transfer";

    private TransferCommand() {
    }

    public static LiteralArgumentBuilder<CommandSource> register() {
        return Commands.literal("transfer")
                .requires(source -> AotakeUtils.hasCommandPermission(source, EnumCommandType.TRANSFER))
                .then(Commands.literal("dustbin").then(pages(false)))
                .then(Commands.literal("vault").then(Commands.argument("id", StringArgumentType.string())
                        .suggests((ctx, builder) -> AotakeUtils.hasCommandPermission(ctx.getSource(), EnumCommandType.CHUNK_VAULT)
                                ? ChunkVaultCommand.VAULT_ID_SUGGEST.getSuggestions(ctx, builder) : builder.buildFuture())
                        .then(pages(true))));
    }

    private static RequiredArgumentBuilder<CommandSource, String> pages(boolean vault) {
        RequiredArgumentBuilder<CommandSource, String> pages = Commands.argument("pages", StringArgumentType.string())
                .suggests((ctx, builder) -> ISuggestionProvider.suggest(new String[]{"all", "1", "1-2", "1+3"}, builder))
                .then(Commands.literal("tool").executes(ctx -> giveTool(ctx, vault)));
        for (boolean importing : new boolean[]{false, true}) {
            RequiredArgumentBuilder<CommandSource, ?> dimension = Commands.argument("dimension", DimensionArgument.dimension())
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

    private static int run(CommandContext<CommandSource> ctx, boolean vault, boolean importing,
                           ServerWorld level, Direction side) throws CommandSyntaxException {
        String id = vault ? StringArgumentType.getString(ctx, "id") : "";
        if (vault && id.isEmpty()) return WorldTransfer.reply(ctx.getSource(), false, "vault");
        return WorldTransfer.start(ctx.getSource(), level, ctx.getArgument("pos", net.minecraft.command.arguments.ILocationArgument.class).getBlockPos(ctx.getSource()),
                side, id, StringArgumentType.getString(ctx, "pages"), importing);
    }

    private static int giveTool(CommandContext<CommandSource> ctx, boolean vault) throws CommandSyntaxException {
        CommandSource source = ctx.getSource();
        ServerPlayerEntity player = source.getPlayerOrException();
        String id = vault ? StringArgumentType.getString(ctx, "id") : "";
        String selection = StringArgumentType.getString(ctx, "pages");
        if (!WorldTransfer.allowed(source, id)) return WorldTransfer.reply(source, false, "denied");
        if (vault && (id.isEmpty() || !ChunkVaultStorage.vaultExists(id)))
            return WorldTransfer.reply(source, false, "vault");
        if (!WorldTransfer.validSelection(id, selection)) return WorldTransfer.reply(source, false, "pages");
        ItemStack tool = new ItemStack(Items.STICK);
        CompoundNBT mark = tool.getOrCreateTagElement(MARK);
        mark.putString("Vault", id);
        mark.putString("Pages", selection);
        tool.setHoverName(new net.minecraft.util.text.StringTextComponent("Aotake | " + (vault ? id : "Dustbin") + " | " + selection));
        if (!player.inventory.add(tool)) return WorldTransfer.reply(source, false, "full");
        return WorldTransfer.reply(source, true, "tool");
    }

    public static boolean marked(ItemStack item) {
        return item.getItem() == Items.STICK && item.getTagElement(MARK) != null;
    }

    public static void use(PlayerInteractEvent.RightClickBlock event) {
        if (!marked(event.getItemStack())) return;
        event.setCanceled(true);
        event.setCancellationResult(ActionResultType.SUCCESS);
        if (!(event.getPlayer() instanceof ServerPlayerEntity)) return;
        ServerPlayerEntity player = (ServerPlayerEntity) event.getPlayer();
        CompoundNBT mark = event.getItemStack().getTagElement(MARK);
        CommandSource source = player.createCommandSourceStack();
        if (mark == null || !mark.contains("Vault", 8) || !mark.contains("Pages", 8)
                || event.getFace() == null || !player.mayUseItemAt(event.getPos(), event.getFace(), event.getItemStack())) {
            WorldTransfer.reply(source, false, "denied");
            return;
        }
        WorldTransfer.start(source, player.getLevel(), event.getPos(), event.getFace(),
                mark.getString("Vault"), mark.getString("Pages"), player.isShiftKeyDown());
    }
}
