package xin.vanilla.aotake.internal.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import xin.vanilla.aotake.command.impl.TransferCommand;
import xin.vanilla.aotake.data.world.WorldTransfer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.server.level.ServerPlayer;
import xin.vanilla.aotake.AotakeSweep;
import xin.vanilla.aotake.command.AotakeCommand;
import xin.vanilla.aotake.data.world.ChunkVaultSession;
import xin.vanilla.aotake.event.EventHandlerProxy;
import xin.vanilla.aotake.internal.server.dev.AotakeNetworkSmokeServerRunner;
import xin.vanilla.banira.common.util.BaniraEventBus;

/**
 * Fabric 1.19.2 适配入口，只负责把加载器回调转换为 Aotake 的稳定业务方法。
 */
public final class FabricAotakeEntry implements ModInitializer {
    @Override
    public void onInitialize() {
        AotakeSweep.bootstrapCommon();
        AotakeNetworkSmokeServerRunner.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> AotakeCommand.register(dispatcher));
        UseItemCallback.EVENT.register(EventHandlerProxy::onPlayerUseItem);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> TransferCommand.marked(player.getItemInHand(hand))
                ? TransferCommand.use(player, hand, hit) : EventHandlerProxy.onRightBlock(player, level, hand, hit));
        ServerTickEvents.END_SERVER_TICK.register(server -> WorldTransfer.tick(server, false));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> WorldTransfer.tick(server, true));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> EventHandlerProxy.onServerStopped());
        UseEntityCallback.EVENT.register(EventHandlerProxy::onRightEntity);
        ServerTickEvents.START_WORLD_TICK.register(EventHandlerProxy::onWorldTick);
        BaniraEventBus.PlayerEvents.onLoggedOut(event -> {
            ServerPlayer player = event.playerAs(ServerPlayer.class);
            if (player != null) ChunkVaultSession.onPlayerCloseContainer(player);
        });
    }
}
