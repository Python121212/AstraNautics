package com.astranautics.item;

import com.astranautics.AstraNautics;
import com.astranautics.block.ModBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * The mod's items: the physics switch, the glue and the blueprint. Nothing else survived.
 */
public class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, AstraNautics.MODID);

    public static final RegistryObject<Item> PHYSICS_SWITCH = ITEMS.register("physics_switch",
            () -> new BlockItem(ModBlocks.PHYSICS_SWITCH.get(), new Item.Properties()));

    /** A recorded ship design: right-click puts the ship down as a physical hull. */
    public static final RegistryObject<Item> BLUEPRINT = ITEMS.register("blueprint", BlueprintItem::new);

    /** Glue for hull cells: keeps a hull in one piece across gaps. */
    public static final RegistryObject<Item> GLUE = ITEMS.register("glue", GlueItem::new);

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}
