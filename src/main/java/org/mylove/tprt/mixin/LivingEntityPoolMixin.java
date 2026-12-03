package org.mylove.tprt.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.mylove.tprt.pool.EntityPoolManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Low-level Mixin guard on {@link LivingEntity} that:
 * 1) Wraps sanctioned internal health mutations (`actuallyHurt`, `heal`, `readAdditionalSaveData`)
 *    with token guards so normal combat/healing/loading passes cleanly.
 * 2) Intercepts unlicensed external `setHealth` drops and anomalous `die()` calls on protected
 *    entities, reverting raw HP tampering and washing valid deltas into the Damage Pool.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityPoolMixin {

    @Inject(method = "actuallyHurt", at = @At("HEAD"))
    private void tprt$beginActuallyHurtToken(DamageSource source, float amount, CallbackInfo ci) {
        EntityPoolManager.beginInternalToken((LivingEntity) (Object) this);
    }

    @Inject(method = "actuallyHurt", at = @At("RETURN"))
    private void tprt$endActuallyHurtToken(DamageSource source, float amount, CallbackInfo ci) {
        EntityPoolManager.endInternalToken((LivingEntity) (Object) this);
    }

    @Inject(method = "heal", at = @At("HEAD"))
    private void tprt$beginHealToken(float amount, CallbackInfo ci) {
        EntityPoolManager.beginInternalToken((LivingEntity) (Object) this);
    }

    @Inject(method = "heal", at = @At("RETURN"))
    private void tprt$endHealToken(float amount, CallbackInfo ci) {
        EntityPoolManager.endInternalToken((LivingEntity) (Object) this);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("HEAD"))
    private void tprt$beginLoadToken(CompoundTag tag, CallbackInfo ci) {
        EntityPoolManager.beginInternalToken((LivingEntity) (Object) this);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("RETURN"))
    private void tprt$endLoadToken(CompoundTag tag, CallbackInfo ci) {
        EntityPoolManager.endInternalToken((LivingEntity) (Object) this);
    }

    @Inject(method = "setHealth", at = @At("HEAD"), cancellable = true)
    private void tprt$guardSetHealth(float health, CallbackInfo ci) {
        if (EntityPoolManager.interceptSetHealth((LivingEntity) (Object) this, health)) {
            ci.cancel();
        }
    }

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void tprt$guardDie(DamageSource cause, CallbackInfo ci) {
        if (EntityPoolManager.interceptDie((LivingEntity) (Object) this, cause)) {
            ci.cancel();
        }
    }
}
