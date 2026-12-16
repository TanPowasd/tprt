package org.mylove.tprt.registries;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;
import org.mylove.tprt.Tprt;

public class ModDamageSource {
    private static ResourceKey<DamageType> create(String string) {
        return ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(Tprt.MODID, string));
    }

    /// 目前唯一在代码中使用的伤害类型：无视护甲/无敌帧/魔法保护/效果的"真伤"。
    public static final ResourceKey<DamageType> TPRT_PURE_DAMAGE_TYPE = create("tprt_pure_damage_type");

    // 以下三个仅在 data/tprt/damage_type/ 有定义，代码中暂无引用，保留待用。
    public static final ResourceKey<DamageType> LANCER_RICHER_DAMAGE_TYPE = create("lancer_richer_damage_type");
    public static final ResourceKey<DamageType> TPRT_FIRE_DAMAGE_TYPE = create("tprt_fire_damage_type");
    public static final ResourceKey<DamageType> TPRT_MAGIC_DAMAGE_TYPE = create("tprt_magic_damage_type");
}
