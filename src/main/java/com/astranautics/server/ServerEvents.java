package com.astranautics.server;

import com.astranautics.AstraNautics;
import com.astranautics.ship.Ship;
import com.astranautics.ship.ShipManager;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.LinkedHashMap;
import java.util.Map;

/** サーバー側イベント（物理 tick・コマンド・後始末）。 */
@Mod.EventBusSubscriber(modid = AstraNautics.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ServerEvents {

    private ServerEvents() {
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (event.level instanceof ServerLevel serverLevel) {
            ShipManager.get(serverLevel).tick();
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ShipManager.clearAll();
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        ModCommands.register(event.getDispatcher());
    }

    /**
     * テスト用の構造体（板 2 層）を作る。
     *
     * @param radius 半径（1 なら 3x3）
     */
    public static Ship spawnTestPlatform(ServerLevel level, Vec3 origin, int radius) {
        Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        BlockState deck = Blocks.OAK_PLANKS.defaultBlockState();
        BlockState hull = Blocks.STONE.defaultBlockState();
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                blocks.put(new BlockPos(x, -1, z), deck);
                blocks.put(new BlockPos(x, -2, z), hull);
            }
        }
        return ShipManager.get(level).spawn(null, origin, blocks);
    }
}
