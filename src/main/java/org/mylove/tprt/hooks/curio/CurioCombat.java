package org.mylove.tprt.hooks.curio;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;

/** Projectile modifiers fold into the event first, then the attacker's hooks, then the target's. */
final class CurioCombat {
    private CurioCombat() {}

    static void beforeDamage(LivingHurtEvent event) {
        projectileDamage(event);
        if (event.getSource().getEntity() instanceof LivingEntity attacker) {
            CurioDispatch.forEach(attacker, TprtEntityStateCache.CURIO_MASK_DMG_TARGET_PRE, (ctx, stack, tool, entry) ->
                    entry.getHook(TprtCurioHooks.CURIO_DAMAGE_TARGET_PRE)
                            .onDamageTargetPre(tool, entry, event, attacker, event.getEntity()));
        }
        CurioDispatch.forEach(event.getEntity(), TprtEntityStateCache.CURIO_MASK_TAKE_DMG_PRE, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_TAKE_DAMAGE_PRE)
                        .onCurioTakeDamagePre(tool, entry, event, event.getEntity(), event.getSource()));
    }

    private static void projectileDamage(LivingHurtEvent event) {
        if (event.getSource().getDirectEntity() instanceof Projectile proj && proj.getOwner() instanceof LivingEntity shooter) {
            AbstractArrow arrow = proj instanceof AbstractArrow a ? a : null;
            float base = event.getAmount();
            float[] dmgBox = {base};
            CurioDispatch.forEach(shooter, TprtEntityStateCache.CURIO_MASK_PROJ_DAMAGE, (ctx, stack, tool, entry) ->
                    dmgBox[0] = entry.getHook(TprtCurioHooks.CURIO_PROJECTILE_DAMAGE)
                            .getProjectileDamage(tool.getPersistentData(), entry, tool.getModifiers(), proj, arrow, shooter, event.getEntity(), base, dmgBox[0]));
            event.setAmount(dmgBox[0]);
        }
    }

    static void afterDamage(LivingDamageEvent event) {
        if (event.getSource().getEntity() instanceof LivingEntity attacker) {
            CurioDispatch.forEach(attacker, TprtEntityStateCache.CURIO_MASK_DMG_TARGET_POST, (ctx, stack, tool, entry) ->
                    entry.getHook(TprtCurioHooks.CURIO_DAMAGE_TARGET_POST)
                            .onCurioDamageTargetPost(tool, entry, event, attacker, event.getEntity()));
        }
        CurioDispatch.forEach(event.getEntity(), TprtEntityStateCache.CURIO_MASK_TAKE_DMG_POST, (ctx, stack, tool, entry) ->
                entry.getHook(TprtCurioHooks.CURIO_TAKE_DAMAGE_POST)
                        .onCurioTakeDamagePost(tool, entry, event, event.getEntity(), event.getSource()));
    }
}
