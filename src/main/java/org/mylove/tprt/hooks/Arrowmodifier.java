package org.mylove.tprt.hooks;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
import slimeknights.tconstruct.library.modifiers.Modifier;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.hook.armor.EquipmentChangeModifierHook;
import slimeknights.tconstruct.library.module.ModuleHookMap;
import slimeknights.tconstruct.library.tools.nbt.IToolContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ToolDataNBT;

import java.util.List;

public class Arrowmodifier extends TprtAllInOneModifier implements Arrow, EquipmentChangeModifierHook {
    public Arrowmodifier() {
        MinecraftForge.EVENT_BUS.addListener(this::LivingHurtEvent);
        MinecraftForge.EVENT_BUS.addListener(this::LivingAttackEvent);
        MinecraftForge.EVENT_BUS.addListener(this::LivingDamageEvent);
    }

    @Override
    protected void registerFallbackHooks(ModuleHookMap.@NotNull Builder builder) {
        this.initarrowinterface(builder);
    }

    public void LivingDamageEvent(LivingDamageEvent event) {
    }

    public void LivingHurtEvent(LivingHurtEvent event) {
    }

    public void LivingAttackEvent(LivingAttackEvent event) {
    }

    public boolean havenolevel() {
        return false;
    }

    @Override
    public boolean isNoLevels() {
        return this.havenolevel();
    }

    public boolean hidden() {
        return false;
    }

    public boolean shouldDisplay(boolean advanced) {
        return this.hidden() ? advanced : true;
    }

    public void processLoot(IToolStackView iToolStackView, ModifierEntry modifierEntry, List<ItemStack> list, LootContext lootContext) {
    }

    public @Nullable Component onRemoved(IToolStackView iToolStackView, Modifier modifier) {
        return null;
    }

    @Override
    public void addVolatileData(IToolContext iToolContext, ModifierEntry modifierEntry, ToolDataNBT toolDataNBT) {

    }
}
