package com.astranautics.registry;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModEntities {
    public static final DeferredRegister<EntityType<?>> REGISTER =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, AstraNautics.MOD_ID);

    // Ship Entity（船エンティティ）
    // 物理演算は自作コアで行うため、EntityType はベース（空）として登録
    public static final RegistryObject<EntityType<?>> SHIP = REGISTER.register("ship",
            () -> EntityType.Builder.of(ShipEntity::new, MobCategory.MISC)
                    .sized(1.0f, 1.0f)
                    .clientTrackingRange(128)
                    .updateInterval(1) // サーバー主導で物理を同期
                    .build(AstraNautics.MOD_ID + ":ship"));
}
