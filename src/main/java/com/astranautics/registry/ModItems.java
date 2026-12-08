package com.astranautics.registry;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModItems {
    public static final DeferredRegister<Item> REGISTER =
            DeferredRegister.create(ForgeRegistries.ITEMS, AstraNautics.MOD_ID);

    // Super Glue（スーパー接着剤）
    public static final RegistryObject<Item> SUPER_GLUE = REGISTER.register("super_glue",
            () -> new Item(new Item.Properties().stacksTo(16).tab(CreativeModeTabs.TOOLS_AND_UTILITIES)));
}
