package org.mylove.tprt.compat.Cataclysm.Modifiers;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
import org.mylove.tprt.compat.Cataclysm.CataclysmCompat;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;
import slimeknights.tconstruct.library.tools.nbt.ModifierNBT;

/** Register only through the Cataclysm integration. No injected launch or damage methods. */
public class CursedSpiritArrowModifier extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }

    public static void registerEvents() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, EntityJoinLevelEvent.class,
                CursedSpiritArrowModifier::replaceArrow);
    }

    public void onProjectileLaunch(IToolStackView tool, ModifierEntry modifier, LivingEntity shooter,
                                   Projectile projectile, AbstractArrow arrow, ModDataNBT data, boolean primary) {
        if (arrow != null && !arrow.level().isClientSide) {
            arrow.setPierceLevel((byte) Math.min(127, Math.max(0, arrow.getPierceLevel()) + 1));
            arrow.getPersistentData().putBoolean(ArrowReplacement.REPLACE, true);
            Soul_puncture.trackArrow(shooter, arrow);
        }
    }

    private static void replaceArrow(EntityJoinLevelEvent event) {
        ArrowReplacement.replaceArrow(event);
    }

    public void onInventoryTick(IToolStackView tool, ModifierEntry modifier, Level level, LivingEntity holder,
                                int slot, boolean selected, boolean correctSlot, ItemStack stack) {
        Soul_puncture.tickTracked(level, holder);
    }

    public boolean onProjectileHitEntity(ModifierNBT modifiers, ModDataNBT data, ModifierEntry modifier,
                                          Projectile projectile, EntityHitResult hit, LivingEntity attacker, LivingEntity target) {
        // Soul_puncture has its own hit hook. Do not register the same impact twice when both are present.
        if (modifiers.getLevel(CataclysmCompat.Soul_puncture.getId()) == 0 && target != null) {
            return Soul_puncture.recordHit(projectile, target);
        }
        return false;
    }
}
