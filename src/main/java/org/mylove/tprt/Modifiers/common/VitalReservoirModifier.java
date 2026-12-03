package org.mylove.tprt.Modifiers.common;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.EntityHitResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.hooks.PoolModifierHook;
import org.mylove.tprt.hooks.TprtHooks;
import org.mylove.tprt.pool.EntityPoolManager;
import org.mylove.tprt.pool.PoolSyncData;
import slimeknights.mantle.client.TooltipKey;
import slimeknights.tconstruct.library.modifiers.Modifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.hook.combat.MeleeHitModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.display.TooltipModifierHook;
import slimeknights.tconstruct.library.modifiers.hook.ranged.ProjectileHitModifierHook;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.context.ToolAttackContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;
import slimeknights.tconstruct.library.tools.nbt.ModifierNBT;

import java.util.List;

/**
 * General ability modifier ("生息蓄池 / Vital Reservoir"):
 * Enables source sanitization, routes part of healing and overflow healing into the
 * Recovery Pool, charges the Recovery Pool on melee/ranged hits, and offsets incoming
 * damage or neutralizes the Damage Pool 1:1.
 */
public class VitalReservoirModifier extends Modifier implements
        PoolModifierHook,
        MeleeHitModifierHook,
        ProjectileHitModifierHook,
        TooltipModifierHook {

    public static final float DIRECT_HEAL_TO_POOL_PER_LEVEL = 0.15f;
    public static final float MAX_DIRECT_HEAL_TO_POOL = 0.50f;
    public static final float BASE_OVERFLOW_TO_POOL = 0.50f;
    public static final float OVERFLOW_PER_EXTRA_LEVEL = 0.25f;
    public static final float BASE_EMERGENCY_RATIO = 0.50f;
    public static final float EMERGENCY_PER_EXTRA_LEVEL = 0.25f;
    public static final float COMBAT_CHARGE_RATIO_PER_LEVEL = 0.05f;
    public static final float COMBAT_CHARGE_CAP_PER_LEVEL = 4.0f;

    @Override
    protected void registerHooks(ModuleHookMap.@NotNull Builder hookBuilder) {
        super.registerHooks(hookBuilder);
        hookBuilder.addHook(
                this,
                TprtHooks.POOL_HOOK,
                ModifierHooks.MELEE_HIT,
                ModifierHooks.PROJECTILE_HIT,
                ModifierHooks.TOOLTIP
        );
    }

    @Override
    public void contributePoolPolicy(
            IToolStackView tool,
            ModifierEntry modifier,
            LivingEntity entity,
            PoolAggregationContext context
    ) {
        int lvl = Math.max(1, modifier.getLevel());
        int extra = lvl - 1;
        context.hasPoolModifier = true;
        context.sanitizeEnabled = true;

        context.directHealToPoolRatio = Math.min(
                MAX_DIRECT_HEAL_TO_POOL,
                context.directHealToPoolRatio + DIRECT_HEAL_TO_POOL_PER_LEVEL * lvl
        );
        context.overflowHealToPoolRatio = Math.min(
                1.0f,
                Math.max(context.overflowHealToPoolRatio, BASE_OVERFLOW_TO_POOL + OVERFLOW_PER_EXTRA_LEVEL * extra)
        );
        context.emergencyHealRatio = Math.min(
                1.0f,
                Math.max(context.emergencyHealRatio, BASE_EMERGENCY_RATIO + EMERGENCY_PER_EXTRA_LEVEL * extra)
        );
    }

    @Override
    public void afterMeleeHit(
            @NotNull IToolStackView tool,
            @NotNull ModifierEntry modifier,
            @NotNull ToolAttackContext context,
            float damageDealt
    ) {
        if (damageDealt <= 0.0f) {
            return;
        }
        LivingEntity attacker = context.getAttacker();
        if (attacker == null || attacker.level().isClientSide || !attacker.isAlive()) {
            return;
        }
        grantCombatCharge(attacker, modifier.getLevel(), damageDealt);
    }

    @Override
    public boolean onProjectileHitEntity(
            @NotNull ModifierNBT modifiers,
            @NotNull ModDataNBT persistentData,
            @NotNull ModifierEntry modifier,
            @NotNull Projectile projectile,
            @NotNull EntityHitResult hit,
            @Nullable LivingEntity attacker,
            @Nullable LivingEntity target,
            boolean notBlocked
    ) {
        if (attacker != null && !attacker.level().isClientSide && attacker.isAlive() && target != null && notBlocked) {
            float est = (float) Math.max(2.0, projectile.getDeltaMovement().length() * 6.0);
            grantCombatCharge(attacker, modifier.getLevel(), est);
        }
        return notBlocked;
    }

    private static void grantCombatCharge(LivingEntity attacker, int level, float damageDealt) {
        int lvl = Math.max(1, level);
        float charge = Math.min(COMBAT_CHARGE_CAP_PER_LEVEL * lvl, damageDealt * COMBAT_CHARGE_RATIO_PER_LEVEL * lvl);
        if (charge > 0.0f) {
            EntityPoolManager.addHealPool(attacker, charge);
        }
    }

    @Override
    public void addTooltip(
            @NotNull IToolStackView tool,
            @NotNull ModifierEntry modifier,
            @Nullable Player player,
            @NotNull List<Component> tooltip,
            @NotNull TooltipKey tooltipKey,
            net.minecraft.world.item.@NotNull TooltipFlag tooltipFlag
    ) {
        int lvl = Math.max(1, modifier.getLevel());
        int extra = lvl - 1;
        float overflowPct = Math.min(1.0f, BASE_OVERFLOW_TO_POOL + OVERFLOW_PER_EXTRA_LEVEL * extra) * 100.0f;
        float siphonPct = COMBAT_CHARGE_RATIO_PER_LEVEL * lvl * 100.0f;

        tooltip.add(Component.translatable(
                "tooltip.tprt.vital_reservoir.summary",
                String.format("%.0f", overflowPct),
                String.format("%.0f", siphonPct)
        ));

        if (player != null) {
            float healPool = player.level().isClientSide
                    ? PoolSyncData.getClient().healPool()
                    : EntityPoolManager.getPools(player).healPool();
            if (healPool > 0.05f) {
                tooltip.add(Component.translatable("tooltip.tprt.vital_reservoir.pool", String.format("%.1f", healPool)));
            }
        }
    }
}
