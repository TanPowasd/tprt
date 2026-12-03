package org.mylove.tprt.hooks.curio;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.Tprt;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.module.ModuleHook;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;
import slimeknights.tconstruct.library.tools.nbt.ModifierNBT;
import top.theillusivec4.curios.api.SlotContext;

import java.util.Collection;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * TPRT native Curio modifier hooks backed by official Curios API and Forge events,
 * replacing the external tinkercuriolib dependency.
 */
public final class TprtCurioHooks {
    private TprtCurioHooks() {}

    @FunctionalInterface
    public interface CurioAttributeModifierHook {
        void modifyCurioAttribute(IToolStackView curio, ModifierEntry entry, SlotContext context,
                                  UUID uuid, BiConsumer<Attribute, AttributeModifier> consumer);
    }

    @FunctionalInterface
    public interface CurioInventoryTickModifierHook {
        void onCurioTick(IToolStackView curio, ModifierEntry entry, SlotContext context,
                         LivingEntity entity, ItemStack stack);
    }

    public interface CurioEquipmentChangeModifierHook {
        default void onCurioEquip(IToolStackView curio, ModifierEntry entry, SlotContext context,
                                  LivingEntity entity, ItemStack prevStack, ItemStack stack) {}

        default void onCurioUnequip(IToolStackView curio, ModifierEntry entry, SlotContext context,
                                    LivingEntity entity, ItemStack newStack, ItemStack stack) {}
    }

    @FunctionalInterface
    public interface CurioDamageTargetPreModifierHook {
        void onDamageTargetPre(IToolStackView curio, ModifierEntry entry, LivingHurtEvent event,
                               LivingEntity attacker, LivingEntity target);
    }

    @FunctionalInterface
    public interface CurioDamageTargetPostModifierHook {
        void onCurioDamageTargetPost(IToolStackView curio, ModifierEntry entry, LivingDamageEvent event,
                                     LivingEntity attacker, LivingEntity target);
    }

    @FunctionalInterface
    public interface CurioTakeDamagePreModifierHook {
        void onCurioTakeDamagePre(IToolStackView curio, ModifierEntry entry, LivingHurtEvent event,
                                  LivingEntity entity, DamageSource source);
    }

    @FunctionalInterface
    public interface CurioTakeDamagePostModifierHook {
        void onCurioTakeDamagePost(IToolStackView curio, ModifierEntry entry, LivingDamageEvent event,
                                   LivingEntity entity, DamageSource source);
    }

    @FunctionalInterface
    public interface CurioTakeHealModifierHook {
        void onCurioTakeHeal(IToolStackView curio, ModifierEntry entry, LivingHealEvent event,
                             LivingEntity entity);
    }

    @FunctionalInterface
    public interface CurioProjectileLaunchModifierHook {
        void onCurioProjectileLaunch(IToolStackView curio, ModifierEntry entry, LivingEntity shooter,
                                     Projectile projectile, @Nullable AbstractArrow arrow,
                                     ModDataNBT persistentData);
    }

    @FunctionalInterface
    public interface CurioProjectileDamageModifierHook {
        float getProjectileDamage(ModDataNBT persistentData, ModifierEntry entry, ModifierNBT modifiers,
                                    @NotNull Projectile projectile, @Nullable AbstractArrow arrow,
                                    @Nullable LivingEntity attacker, @NotNull Entity target,
                                    float baseDamage, float damage);
    }

    @FunctionalInterface
    public interface CurioLootingModifierHook {
        int onCurioUpdateLooting(IToolStackView curio, ModifierEntry entry, SlotContext context,
                                 DamageSource source, LivingEntity target, ItemStack stack, int looting);
    }

    @FunctionalInterface
    public interface CurioFortuneModifierHook {
        int onCurioUpdateFortune(IToolStackView curio, ModifierEntry entry, SlotContext context,
                                 LootContext lootContext, ItemStack stack, int fortune);
    }

    public static final ModuleHook<CurioAttributeModifierHook> CURIO_ATTRIBUTE = register(
            "curio_attribute", CurioAttributeModifierHook.class,
            hooks -> (curio, entry, ctx, uuid, consumer) -> hooks.forEach(h -> h.modifyCurioAttribute(curio, entry, ctx, uuid, consumer)),
            (curio, entry, ctx, uuid, consumer) -> {});

    public static final ModuleHook<CurioInventoryTickModifierHook> CURIO_TICK = register(
            "curio_tick", CurioInventoryTickModifierHook.class,
            hooks -> (curio, entry, ctx, entity, stack) -> hooks.forEach(h -> h.onCurioTick(curio, entry, ctx, entity, stack)),
            (curio, entry, ctx, entity, stack) -> {});

    public static final ModuleHook<CurioEquipmentChangeModifierHook> CURIO_EQUIPMENT_CHANGE = register(
            "curio_equipment_change", CurioEquipmentChangeModifierHook.class,
            hooks -> new CurioEquipmentChangeModifierHook() {
                @Override
                public void onCurioEquip(IToolStackView curio, ModifierEntry entry, SlotContext context,
                                         LivingEntity entity, ItemStack prevStack, ItemStack stack) {
                    hooks.forEach(h -> h.onCurioEquip(curio, entry, context, entity, prevStack, stack));
                }

                @Override
                public void onCurioUnequip(IToolStackView curio, ModifierEntry entry, SlotContext context,
                                           LivingEntity entity, ItemStack newStack, ItemStack stack) {
                    hooks.forEach(h -> h.onCurioUnequip(curio, entry, context, entity, newStack, stack));
                }
            },
            new CurioEquipmentChangeModifierHook() {});

    public static final ModuleHook<CurioDamageTargetPreModifierHook> CURIO_DAMAGE_TARGET_PRE = register(
            "curio_damage_target_pre", CurioDamageTargetPreModifierHook.class,
            hooks -> (curio, entry, ev, attacker, target) -> hooks.forEach(h -> h.onDamageTargetPre(curio, entry, ev, attacker, target)),
            (curio, entry, ev, attacker, target) -> {});

    public static final ModuleHook<CurioDamageTargetPostModifierHook> CURIO_DAMAGE_TARGET_POST = register(
            "curio_damage_target_post", CurioDamageTargetPostModifierHook.class,
            hooks -> (curio, entry, ev, attacker, target) -> hooks.forEach(h -> h.onCurioDamageTargetPost(curio, entry, ev, attacker, target)),
            (curio, entry, ev, attacker, target) -> {});

    public static final ModuleHook<CurioTakeDamagePreModifierHook> CURIO_TAKE_DAMAGE_PRE = register(
            "curio_take_damage_pre", CurioTakeDamagePreModifierHook.class,
            hooks -> (curio, entry, ev, entity, source) -> hooks.forEach(h -> h.onCurioTakeDamagePre(curio, entry, ev, entity, source)),
            (curio, entry, ev, entity, source) -> {});

    public static final ModuleHook<CurioTakeDamagePostModifierHook> CURIO_TAKE_DAMAGE_POST = register(
            "curio_take_damage_post", CurioTakeDamagePostModifierHook.class,
            hooks -> (curio, entry, ev, entity, source) -> hooks.forEach(h -> h.onCurioTakeDamagePost(curio, entry, ev, entity, source)),
            (curio, entry, ev, entity, source) -> {});

    public static final ModuleHook<CurioTakeHealModifierHook> CURIO_TAKE_HEAL = register(
            "curio_take_heal", CurioTakeHealModifierHook.class,
            hooks -> (curio, entry, ev, entity) -> hooks.forEach(h -> h.onCurioTakeHeal(curio, entry, ev, entity)),
            (curio, entry, ev, entity) -> {});

    public static final ModuleHook<CurioProjectileLaunchModifierHook> CURIO_PROJECTILE_LAUNCH = register(
            "curio_projectile_launch", CurioProjectileLaunchModifierHook.class,
            hooks -> (curio, entry, shooter, proj, arrow, data) -> hooks.forEach(h -> h.onCurioProjectileLaunch(curio, entry, shooter, proj, arrow, data)),
            (curio, entry, shooter, proj, arrow, data) -> {});

    public static final ModuleHook<CurioProjectileDamageModifierHook> CURIO_PROJECTILE_DAMAGE = register(
            "curio_projectile_damage", CurioProjectileDamageModifierHook.class,
            hooks -> (data, entry, mods, proj, arrow, attacker, target, baseDmg, dmg) -> {
                float cur = dmg;
                for (CurioProjectileDamageModifierHook h : hooks) {
                    cur = h.getProjectileDamage(data, entry, mods, proj, arrow, attacker, target, baseDmg, cur);
                }
                return cur;
            },
            (data, entry, mods, proj, arrow, attacker, target, baseDmg, dmg) -> dmg);

    public static final ModuleHook<CurioLootingModifierHook> CURIO_LOOTING = register(
            "curio_looting", CurioLootingModifierHook.class,
            hooks -> (curio, entry, ctx, source, target, stack, looting) -> {
                int best = looting;
                for (CurioLootingModifierHook h : hooks) {
                    best = Math.max(best, h.onCurioUpdateLooting(curio, entry, ctx, source, target, stack, looting));
                }
                return best;
            },
            (curio, entry, ctx, source, target, stack, looting) -> 0);

    public static final ModuleHook<CurioFortuneModifierHook> CURIO_FORTUNE = register(
            "curio_fortune", CurioFortuneModifierHook.class,
            hooks -> (curio, entry, ctx, lootCtx, stack, fortune) -> {
                int best = fortune;
                for (CurioFortuneModifierHook h : hooks) {
                    best = Math.max(best, h.onCurioUpdateFortune(curio, entry, ctx, lootCtx, stack, fortune));
                }
                return best;
            },
            (curio, entry, ctx, lootCtx, stack, fortune) -> 0);

    private static <T> ModuleHook<T> register(String path, Class<T> clazz,
                                              Function<Collection<T>, T> merger, T defaultInstance) {
        return ModifierHooks.register(ResourceLocation.fromNamespaceAndPath(Tprt.MODID, path), clazz, merger, defaultInstance);
    }
}
