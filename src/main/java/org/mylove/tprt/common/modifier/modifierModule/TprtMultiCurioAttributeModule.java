package org.mylove.tprt.common.modifier.modifierModule;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import slimeknights.mantle.client.TooltipKey;
import slimeknights.mantle.data.loadable.Loadables;
import slimeknights.mantle.data.loadable.primitive.FloatLoadable;
import slimeknights.mantle.data.loadable.primitive.StringLoadable;
import slimeknights.mantle.data.loadable.record.RecordLoadable;
import slimeknights.tconstruct.library.json.TinkerLoadables;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.hook.display.TooltipModifierHook;
import slimeknights.tconstruct.library.modifiers.modules.ModifierModule;
import slimeknights.tconstruct.library.modifiers.modules.behavior.AttributeModule;
import slimeknights.tconstruct.library.module.HookProvider;
import slimeknights.tconstruct.library.module.ModuleHook;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import top.theillusivec4.curios.api.SlotContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Self-contained replacement for tinkercuriolib:multi_curio_attribute JSON modifier module.
 */
public record TprtMultiCurioAttributeModule(String name, List<CurioAttrEntry> attributes)
        implements ModifierModule, TprtCurioHooks.CurioAttributeModifierHook, TooltipModifierHook {

    private static final List<ModuleHook<?>> DEFAULT_HOOKS =
            HookProvider.defaultHooks(TprtCurioHooks.CURIO_ATTRIBUTE, ModifierHooks.TOOLTIP);

    public record CurioAttrEntry(
            Attribute attribute,
            AttributeModifier.Operation operation,
            float value,
            AttributeModule.TooltipStyle tooltipStyle) {

        public static final RecordLoadable<CurioAttrEntry> LOADABLE = RecordLoadable.create(
                Loadables.ATTRIBUTE.requiredField("attribute", CurioAttrEntry::attribute),
                TinkerLoadables.OPERATION.requiredField("operation", CurioAttrEntry::operation),
                FloatLoadable.ANY.requiredField("value", CurioAttrEntry::value),
                AttributeModule.TooltipStyle.LOADABLE.defaultField("tooltip_style", AttributeModule.TooltipStyle.ATTRIBUTE, CurioAttrEntry::tooltipStyle),
                CurioAttrEntry::new
        );
    }

    public static final RecordLoadable<TprtMultiCurioAttributeModule> LOADER = RecordLoadable.create(
            StringLoadable.DEFAULT.requiredField("name", TprtMultiCurioAttributeModule::name),
            CurioAttrEntry.LOADABLE.list(1).requiredField("attributes", TprtMultiCurioAttributeModule::attributes),
            TprtMultiCurioAttributeModule::new
    );

    @Override
    public RecordLoadable<? extends ModifierModule> getLoader() {
        return LOADER;
    }

    @Override
    public List<ModuleHook<?>> getDefaultHooks() {
        return DEFAULT_HOOKS;
    }

    @Override
    public void modifyCurioAttribute(IToolStackView curio, ModifierEntry entry, SlotContext context,
                                     UUID slotUuid, BiConsumer<Attribute, AttributeModifier> consumer) {
        int level = entry.getLevel();
        if (level <= 0 || context.cosmetic()) return;
        for (CurioAttrEntry attr : attributes) {
            var key = ForgeRegistries.ATTRIBUTES.getKey(attr.attribute());
            String seed = name + ":" + (key != null ? key.toString() : attr.attribute().getDescriptionId())
                    + ":" + context.identifier() + ":" + context.index();
            UUID id = UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
            consumer.accept(attr.attribute(),
                    new AttributeModifier(id, name, attr.value() * level, attr.operation()));
        }
    }

    @Override
    public void addTooltip(IToolStackView tool, ModifierEntry modifier, @Nullable Player player,
                           List<Component> tooltip, TooltipKey tooltipKey, TooltipFlag flag) {
        float lvl = modifier.getEffectiveLevel();
        for (CurioAttrEntry attr : attributes) {
            AttributeModule.addTooltip(modifier.getModifier(), attr.attribute(), attr.operation(),
                    attr.tooltipStyle(), attr.value() * lvl, null, player, tooltip);
        }
    }
}
