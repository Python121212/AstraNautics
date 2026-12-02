package com.astranautics.item;

import com.astranautics.AstraNautics;
import com.astranautics.block.ModBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, AstraNautics.MODID);

    public static final RegistryObject<Item> PHYSICS_SWITCH = ITEMS.register("physics_switch",
            () -> new BlockItem(ModBlocks.PHYSICS_SWITCH.get(), new Item.Properties()));

    public static final RegistryObject<Item> BALLOON = ITEMS.register("balloon",
            () -> new BlockItem(ModBlocks.BALLOON.get(), new Item.Properties()));

    public static final RegistryObject<Item> HOT_AIR_BURNER = ITEMS.register("hot_air_burner",
            () -> new BlockItem(ModBlocks.HOT_AIR_BURNER.get(), new Item.Properties()));

    public static final RegistryObject<Item> PROPELLER = ITEMS.register("propeller",
            () -> new BlockItem(ModBlocks.PROPELLER.get(), new Item.Properties()));

    public static final RegistryObject<Item> STEAM_ENGINE = ITEMS.register("steam_engine",
            () -> new BlockItem(ModBlocks.STEAM_ENGINE.get(), new Item.Properties()));

    public static final RegistryObject<Item> SHAFT = ITEMS.register("shaft",
            () -> new BlockItem(ModBlocks.SHAFT.get(), new Item.Properties()));

    public static final RegistryObject<Item> COGWHEEL = ITEMS.register("cogwheel",
            () -> new BlockItem(ModBlocks.COGWHEEL.get(), new Item.Properties()));

    public static final RegistryObject<Item> FLYWHEEL = ITEMS.register("flywheel",
            () -> new BlockItem(ModBlocks.FLYWHEEL.get(), new Item.Properties()));

    public static final RegistryObject<Item> YAW_ROTATOR = ITEMS.register("yaw_rotator",
            () -> new BlockItem(ModBlocks.YAW_ROTATOR.get(), new Item.Properties()));

    public static final RegistryObject<Item> PITCH_ROTATOR = ITEMS.register("pitch_rotator",
            () -> new BlockItem(ModBlocks.PITCH_ROTATOR.get(), new Item.Properties()));

    public static final RegistryObject<Item> ANCHOR = ITEMS.register("anchor",
            () -> new BlockItem(ModBlocks.ANCHOR.get(), new Item.Properties()));

    public static final RegistryObject<Item> HOOK = ITEMS.register("hook",
            () -> new BlockItem(ModBlocks.HOOK.get(), new Item.Properties()));

    public static final RegistryObject<Item> SAIL = ITEMS.register("sail",
            () -> new BlockItem(ModBlocks.SAIL.get(), new Item.Properties()));

    /** A recorded ship design: right-click puts the ship down as a physical hull. */
    public static final RegistryObject<Item> BLUEPRINT = ITEMS.register("blueprint", BlueprintItem::new);

    /** The all-iron ship: a hull heavy enough that only its sealed inside keeps it afloat. */
    public static final RegistryObject<Item> BLUEPRINT_IRON = ITEMS.register("blueprint_iron",
            () -> new BlueprintItem(TestShipDesigns::ironShip));

    /** Glue for hull cells: keeps a hull in one piece across gaps. */
    public static final RegistryObject<Item> GLUE = ITEMS.register("glue", GlueItem::new);

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}
