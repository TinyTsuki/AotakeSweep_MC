package xin.vanilla.aotake.command.impl;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.command.CommandSource;
import net.minecraft.command.Commands;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.RayTraceResult;
import xin.vanilla.aotake.AotakeComponent;
import xin.vanilla.aotake.config.CommonConfig;
import xin.vanilla.aotake.enums.EnumCommandType;
import xin.vanilla.aotake.util.AotakeUtils;
import xin.vanilla.aotake.util.DepositTarget;
import xin.vanilla.banira.common.config.BaniraConfig;
import xin.vanilla.banira.common.config.ConfigCommitResult;
import xin.vanilla.banira.common.config.ConfigEditOrigin;
import xin.vanilla.banira.common.config.ConfigEditSnapshot;
import xin.vanilla.banira.common.config.ConfigHolder;
import xin.vanilla.banira.common.data.WorldCoordinate;
import xin.vanilla.banira.common.enums.EnumI18nType;
import xin.vanilla.banira.common.util.CommandUtils;
import xin.vanilla.banira.common.util.MessageUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class DepositCommand {
    private static final String KEY = "base.dustbin.depositTargets";

    private DepositCommand() {
    }

    static LiteralArgumentBuilder<CommandSource> register() {
        return Commands.literal("container")
                .requires(source -> AotakeUtils.hasCommandPermission(source, EnumCommandType.CONFIG))
                .then(Commands.literal("bind").executes(ctx -> edit(ctx.getSource(), 0)))
                .then(Commands.literal("unbind").then(Commands.argument("index", IntegerArgumentType.integer(1))
                        .executes(ctx -> edit(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "index")))))
                .then(Commands.literal("list").executes(ctx -> {
                    List<String> entries = CommonConfig.get().base().dustbin().depositTargets();
                    if (entries.isEmpty()) return reply(ctx.getSource(), true, "empty");
                    for (int i = 0; i < entries.size(); i++)
                        reply(ctx.getSource(), true, "entry", i + 1, entries.get(i));
                    return entries.size();
                }));
    }

    private static int edit(CommandSource source, int index) throws CommandSyntaxException {
        ConfigHolder holder = BaniraConfig.holder(CommonConfig.class);
        if (holder == null) return reply(source, false, "failed");
        ConfigEditSnapshot snapshot = holder.snapshotForEdit(Collections.singleton(KEY));
        List<String> entries = new ArrayList<>();
        for (Object item : (List<?>) snapshot.getValues().get(KEY)) entries.add((String) item);
        String entry;
        if (index == 0) {
            RayTraceResult hit = source.getPlayerOrException().pick(5.0D, 1.0F, false);
            if (hit.getType() != RayTraceResult.Type.BLOCK) return reply(source, false, "aim");
            BlockRayTraceResult block = (BlockRayTraceResult) hit;
            String dimension = new WorldCoordinate(source.getPlayerOrException()).dimensionId();
            entry = dimension + "," + block.getBlockPos().getX() + "," + block.getBlockPos().getY()
                    + "," + block.getBlockPos().getZ() + "," + block.getDirection().getName();
            WorldCoordinate target = WorldCoordinate.fromString(entry);
            if (target == null || target.direction() == null || !DepositTarget.available(source.getServer(), target)) {
                return reply(source, false, "unavailable");
            }
            for (WorldCoordinate existing : DepositTarget.parse(entries)) {
                if (sameBlock(existing, target)) return reply(source, false, "duplicate");
            }
            for (String raw : CommonConfig.get().base().dustbin().dustbinBlockPositions()) {
                WorldCoordinate legacy = WorldCoordinate.fromString(raw);
                if (legacy != null && sameBlock(legacy, target)) return reply(source, false, "duplicate");
            }
            entries.add(entry);
        } else {
            if (index > entries.size()) return reply(source, false, "index");
            entry = entries.remove(index - 1);
        }
        ConfigCommitResult result = holder.compareAndSetAll(snapshot, Collections.singletonMap(KEY, entries), ConfigEditOrigin.COMMAND);
        if (result != ConfigCommitResult.APPLIED) return reply(source, false, "failed");
        return reply(source, true, index == 0 ? "bound" : "removed", entry);
    }

    private static boolean sameBlock(WorldCoordinate a, WorldCoordinate b) {
        return a.dimension().equals(b.dimension()) && a.toBlockPos().equals(b.toBlockPos());
    }

    private static int reply(CommandSource source, boolean success, String key, Object... args) {
        MessageUtils.sendMessage(source, success, AotakeComponent.get().transLang(
                CommandUtils.getLanguage(source), EnumI18nType.FORMAT, "deposit_" + key, args));
        return success ? 1 : 0;
    }
}
