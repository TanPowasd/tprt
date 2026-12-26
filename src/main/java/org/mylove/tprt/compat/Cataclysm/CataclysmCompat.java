package org.mylove.tprt.compat.Cataclysm;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraftforge.fluids.ForgeFlowingFluid;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.compat.Cataclysm.ModEffects.Soul_casting_blade;
import org.mylove.tprt.compat.Cataclysm.Modifiers.*;
import org.mylove.tprt.registries.ModFluids;
import slimeknights.mantle.registration.deferred.FluidDeferredRegister;
import slimeknights.mantle.registration.object.FlowingFluidObject;
import slimeknights.mantle.registration.object.ItemObject;
import slimeknights.tconstruct.common.registration.ItemDeferredRegisterExtension;
import slimeknights.tconstruct.library.modifiers.util.ModifierDeferredRegister;
import slimeknights.tconstruct.library.modifiers.util.StaticModifier;

public class CataclysmCompat {
    public static ModifierDeferredRegister Cataclysm_MODIFIERS = ModifierDeferredRegister.create(Tprt.MODID);
    public static final DeferredRegister<net.minecraft.world.item.crafting.RecipeSerializer<?>> CATACLYSM_RECIPE_SERIALIZERS =
            DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, Tprt.MODID);
    public static final RegistryObject<org.mylove.tprt.compat.Cataclysm.recipe.AmethystToolBlessingRecipe.Serializer> AMETHYST_TOOL_BLESSING =
            CATACLYSM_RECIPE_SERIALIZERS.register("amethyst_tool_blessing",
                    org.mylove.tprt.compat.Cataclysm.recipe.AmethystToolBlessingRecipe.Serializer::new);
    public static final DeferredRegister<net.minecraft.world.entity.EntityType<?>> CATACLYSM_ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Tprt.MODID);
    public static final RegistryObject<net.minecraft.world.entity.EntityType<org.mylove.tprt.compat.Cataclysm.entity.TprtDeathLaser>> TPRT_DEATH_LASER =
            CATACLYSM_ENTITIES.register("tprt_death_laser", () -> net.minecraft.world.entity.EntityType.Builder
                    .<org.mylove.tprt.compat.Cataclysm.entity.TprtDeathLaser>of(org.mylove.tprt.compat.Cataclysm.entity.TprtDeathLaser::new,
                            net.minecraft.world.entity.MobCategory.MISC)
                    .sized(0.5F, 0.5F).clientTrackingRange(32).updateInterval(1)
                    .build("tprt_death_laser"));
    public static final RegistryObject<net.minecraft.world.entity.EntityType<org.mylove.tprt.compat.Cataclysm.entity.TprtPhantomArrow>> TPRT_PHANTOM_ARROW =
            CATACLYSM_ENTITIES.register("phantom_arrow", () -> net.minecraft.world.entity.EntityType.Builder
                    .<org.mylove.tprt.compat.Cataclysm.entity.TprtPhantomArrow>of(org.mylove.tprt.compat.Cataclysm.entity.TprtPhantomArrow::new,
                            net.minecraft.world.entity.MobCategory.MISC)
                    .sized(0.5F, 0.5F).clientTrackingRange(4).updateInterval(1)
                    .build("tprt:phantom_arrow"));
    public static final RegistryObject<net.minecraft.world.entity.EntityType<org.mylove.tprt.compat.Cataclysm.entity.TprtCursedSandstormArrow>> TPRT_CURSED_SANDSTORM =
            CATACLYSM_ENTITIES.register("cursed_sandstorm", () -> net.minecraft.world.entity.EntityType.Builder
                    .<org.mylove.tprt.compat.Cataclysm.entity.TprtCursedSandstormArrow>of(org.mylove.tprt.compat.Cataclysm.entity.TprtCursedSandstormArrow::new,
                            net.minecraft.world.entity.MobCategory.MISC)
                    .sized(0.5F, 0.5F).clientTrackingRange(4).updateInterval(1)
                    .build("tprt:cursed_sandstorm"));
    public static final StaticModifier<org.mylove.tprt.common.modifier.AmethystProtectionModifier> AMETHYST_PROTECTION =
            Cataclysm_MODIFIERS.register("amethyst_protection", org.mylove.tprt.common.modifier.AmethystProtectionModifier::new);
    public static final StaticModifier<CursedSandstormModifier> CURSED_SANDSTORM =
            Cataclysm_MODIFIERS.register("cursed_sandstorm", CursedSandstormModifier::new);
    public static final StaticModifier<CursedSpiritArrowModifier> CURSED_SPIRIT_ARROW =
            Cataclysm_MODIFIERS.register("cursed_spirit_arrow", CursedSpiritArrowModifier::new);
    public static final DeferredRegister<MobEffect> Cataclysm_MODEFFECTS=DeferredRegister.create(ForgeRegistries.MOB_EFFECTS, Tprt.MODID);

    /** 灾变联动物品专用注册器: 只在装了灾变时才会在 Tprt 里挂到事件总线上 (没装就不注册, 也不进创造栏) */
    public static final ItemDeferredRegisterExtension CATACLYSM_ITEMS = new ItemDeferredRegisterExtension(Tprt.MODID);
    //lr特供 风暴之泪 / 深渊残片 / 虚空动力合金锭 / 沙暴骨骸 / 恶兽合金锭
    public static final ItemObject<Item> Tears_of_the_storm = CATACLYSM_ITEMS.register("tears_of_the_storm", () -> new Item(new Item.Properties()));
    public static final ItemObject<Item> Abyss_fragment = CATACLYSM_ITEMS.register("abyss_fragment", () -> new Item(new Item.Properties()));
    public static final ItemObject<Item> Void_power_alloy = CATACLYSM_ITEMS.register("void_power_alloy", () -> new Item(new Item.Properties()));
    public static final ItemObject<Item> Sandstorm_skeleton = CATACLYSM_ITEMS.register("sandstorm_skeleton", () -> new Item(new Item.Properties()));
    public static final ItemObject<Item> EVIL_BEAST_ALLOY_INGOT = CATACLYSM_ITEMS.register("evil_beast_alloy_ingot", () -> new Item(new Item.Properties()));

    /** 灾变联动流体专用注册器 (熔融黑钢 / 熔融远古金属) */
    public static final FluidDeferredRegister CATACLYSM_FLUIDS = new FluidDeferredRegister(Tprt.MODID);
    public static final FlowingFluidObject<ForgeFlowingFluid> MOLTEN_BLACK_STEEL = ModFluids.registerHotFluid(CATACLYSM_FLUIDS,"molten_black_steel",1000,4,5,2,false);
    public static final FlowingFluidObject<ForgeFlowingFluid> MOLTEN_ANCIENT_METAL = ModFluids.registerHotFluid(CATACLYSM_FLUIDS,"molten_ancient_metal",1250,4,5,2,false);

    /** 创造物品栏条目: 由 ItemsRegistry 在检测到灾变时调用 */
    public static void addCommonTabItems(CreativeModeTab.Output tab) {
        tab.accept(Tears_of_the_storm);
        tab.accept(Abyss_fragment);
        tab.accept(Void_power_alloy);
        tab.accept(Sandstorm_skeleton);
        tab.accept(EVIL_BEAST_ALLOY_INGOT);
    }

    public static final StaticModifier<ancient_sandstorm> ancient_sandstorm;
    public static final StaticModifier<burning_flames> burning_flames;
    public static final StaticModifier<wrath_of_flames> wrath_of_flames;
    public static final StaticModifier<cinder_slash> cinder_slash;
    public static final StaticModifier<Monstrous> Monstrous;
    public static final StaticModifier<cursed_spirit> cursed_spirit;
    public static final StaticModifier<machine_iron_casting> machine_iron_casting;
    public static final StaticModifier<mechanical_star_arm> mechanical_star_arm;
    public static final StaticModifier<mechanical_star_att> mechanical_star_att;
    public static final StaticModifier<mechanical_star_range> mechanical_star_range;
    public static final StaticModifier<soul_dodge> soul_dodge;
    public static final StaticModifier<Undead_Revive> Undead_Revive;
    public static final StaticModifier<Soul_puncture> Soul_puncture;
    public static final StaticModifier<strong_but_pliable> strong_but_pliable;
    public static final StaticModifier<Storm_incarnation_att> Storm_incarnation_att;
    public static final StaticModifier<Storm_incarnation_arm> Storm_incarnation_arm;
    public static final StaticModifier<Tidal_surge> Tidal_surge;
    public static final StaticModifier<Thunder> Thunder;
    public static final StaticModifier<Soul_render> Soul_render;
    public static final StaticModifier<Meat_Shredder> Meat_Shredder;
    public static final StaticModifier<Infernal_Forge> Infernal_Forge;
    public static final StaticModifier<The_Incinerator> The_Incinerator;
    public static final StaticModifier<Bulwark_of_The_Flame> Bulwark_of_The_Flame;
    public static final StaticModifier<Ancient_Spear> Ancient_Spear;
    public static final StaticModifier<Gauntlet_of_Guard> Gauntlet_of_Guard;
    public static final StaticModifier<Breath_of_the_Abyss> Breath_of_the_Abyss;
    public static final StaticModifier<Dimension_Fragmentation> Dimension_Fragmentation;
    public static final StaticModifier<Void_Scatter> Void_Scatter;
    public static final StaticModifier<Amethyst_of_the_Earth> Amethyst_of_the_Earth;
    public static final StaticModifier<Void_Power> Void_Power;
    public static final StaticModifier<Void_Armed> Void_Armed;
    public static final StaticModifier<Ender_Armor> Ender_Armor;

    public static final StaticModifier<soul_surge> soul_surge;
    /** 海之珠泪: 完美格挡 (举盾 0.2 秒内挡下攻击) */
    public static final StaticModifier<tears_of_the_pearl_of_the_sea> tears_of_the_pearl_of_the_sea;
    /** 潮汐行者: 风暴之泪的护甲特性 (免疫摔落 / 水面行走 / 水中飞行 / 雨中短暂飞行) */
    public static final StaticModifier<Tide_walker> tide_walker;


    public static final RegistryObject<Soul_casting_blade> Soul_casting_blade;
    static {
        ancient_sandstorm = Cataclysm_MODIFIERS.register("ancient_sandstorm", ancient_sandstorm::new);
        burning_flames = Cataclysm_MODIFIERS.register("burning_flames", burning_flames::new);
        wrath_of_flames = Cataclysm_MODIFIERS.register("wrath_of_flames", wrath_of_flames::new);
        cinder_slash = Cataclysm_MODIFIERS.register("cinder_slash", cinder_slash::new);
        Monstrous = Cataclysm_MODIFIERS.register("monstrous", Monstrous::new);
        cursed_spirit = Cataclysm_MODIFIERS.register("cursed_spirit", cursed_spirit::new);
        machine_iron_casting = Cataclysm_MODIFIERS.register("machine_iron_casting", machine_iron_casting::new);
        mechanical_star_arm = Cataclysm_MODIFIERS.register("mechanical_star_arm", mechanical_star_arm::new);
        mechanical_star_att = Cataclysm_MODIFIERS.register("mechanical_star_att", mechanical_star_att::new);
        mechanical_star_range = Cataclysm_MODIFIERS.register("mechanical_star_range", mechanical_star_range::new);
        soul_dodge = Cataclysm_MODIFIERS.register("soul_dodge", soul_dodge::new);
        Undead_Revive = Cataclysm_MODIFIERS.register("undead_revive", Undead_Revive::new);
        Soul_puncture = Cataclysm_MODIFIERS.register("soul_puncture", Soul_puncture::new);
        strong_but_pliable = Cataclysm_MODIFIERS.register("strong_but_pliable", strong_but_pliable::new);
        Storm_incarnation_att = Cataclysm_MODIFIERS.register("storm_incarnation_att", Storm_incarnation_att::new);
        Storm_incarnation_arm = Cataclysm_MODIFIERS.register("storm_incarnation_arm", Storm_incarnation_arm::new);
        Tidal_surge = Cataclysm_MODIFIERS.register("tidal_surge", Tidal_surge::new);
        Thunder = Cataclysm_MODIFIERS.register("thunder", Thunder::new);
        Soul_render = Cataclysm_MODIFIERS.register("soul_render", Soul_render::new);
        Meat_Shredder = Cataclysm_MODIFIERS.register("meat_shredder", Meat_Shredder::new);
        Infernal_Forge = Cataclysm_MODIFIERS.register("infernal_forge", Infernal_Forge::new);
        The_Incinerator = Cataclysm_MODIFIERS.register("the_incinerator", The_Incinerator::new);
        Bulwark_of_The_Flame = Cataclysm_MODIFIERS.register("bulwark_of_the_flame", Bulwark_of_The_Flame::new);
        Ancient_Spear = Cataclysm_MODIFIERS.register("ancient_spear", Ancient_Spear::new);
        Gauntlet_of_Guard = Cataclysm_MODIFIERS.register("gauntlet_of_guard", Gauntlet_of_Guard::new);
        Breath_of_the_Abyss = Cataclysm_MODIFIERS.register("breath_of_the_abyss", Breath_of_the_Abyss::new);
        Dimension_Fragmentation = Cataclysm_MODIFIERS.register("dimension_fragmentation", Dimension_Fragmentation::new);
        Void_Scatter = Cataclysm_MODIFIERS.register("void_scatter", Void_Scatter::new);
        Amethyst_of_the_Earth = Cataclysm_MODIFIERS.register("amethyst_of_the_earth", Amethyst_of_the_Earth::new);
        Void_Power = Cataclysm_MODIFIERS.register("void_power", Void_Power::new);
        Void_Armed = Cataclysm_MODIFIERS.register("void_armed", Void_Armed::new);
        Ender_Armor = Cataclysm_MODIFIERS.register("ender_armor", Ender_Armor::new);

        soul_surge = Cataclysm_MODIFIERS.register("soul_surge", soul_surge::new);
        tears_of_the_pearl_of_the_sea = Cataclysm_MODIFIERS.register("tears_of_the_pearl_of_the_sea", tears_of_the_pearl_of_the_sea::new);
        tide_walker = Cataclysm_MODIFIERS.register("tide_walker", Tide_walker::new);


        Soul_casting_blade=Cataclysm_MODEFFECTS.register("soul_casting_blade", Soul_casting_blade::new);
    }

    public static void register(IEventBus modEventBus) {
        Cataclysm_MODIFIERS.register(modEventBus);
        CATACLYSM_RECIPE_SERIALIZERS.register(modEventBus);
        CATACLYSM_ENTITIES.register(modEventBus);
        CursedSpiritArrowModifier.registerEvents();
        Cataclysm_MODEFFECTS.register(modEventBus);
        CATACLYSM_ITEMS.register(modEventBus);
        CATACLYSM_FLUIDS.register(modEventBus);
    }
}
