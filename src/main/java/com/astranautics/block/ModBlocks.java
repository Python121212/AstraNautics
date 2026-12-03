package com.astranautics.block;

import com.astranautics.AstraNautics;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * The mod's blocks: one of them.
 *
 * <p>Everything else that used to live here - balloons, burners, propellers, the drivetrain,
 * rotators, anchors, hooks and sails - did not do its job well enough to keep, so it is gone from
 * the game. What is left is the block that makes a structure physical: everything else a ship is
 * made of is an ordinary Minecraft block.</p>
 */
public class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, AstraNautics.MODID);

    /** The single control block: turning it on detaches the connected structure. */
    public static final RegistryObject<Block> PHYSICS_SWITCH =
            BLOCKS.register("physics_switch", PhysicsSwitchBlock::new);

    public static void register(IEventBus eventBus) {
        BLOCKS.register(eventBus);
    }
}
