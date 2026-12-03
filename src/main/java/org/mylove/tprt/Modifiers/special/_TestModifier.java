package org.mylove.tprt.Modifiers.special;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.common.util.Lazy;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.stat.ModifierStatsBuilder;
import slimeknights.tconstruct.library.tools.stat.ToolStats;

import java.util.UUID;
import java.util.function.BiConsumer;

import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
public class _TestModifier extends TprtAllInOneModifier {
    private final Lazy<UUID> uuid = Lazy.of(() -> UUID.nameUUIDFromBytes(getId().toString().getBytes()));

    public void addToolStats(IToolContext context, ModifierEntry modifier, ModifierStatsBuilder builder) {
        /// {@link com.ssakura49.sakuratinker.common.tinkering.modifiers.armor.DragonSoulModifier}
        int level = modifier.getLevel();
        ToolStats.DURABILITY.add(builder, 500f * level);
        ToolStats.ARMOR.add(builder, (double) 3.0f * level);
        ToolStats.ARMOR_TOUGHNESS.add(builder, (double) 2.0f * level);
    }

    public void addAttributes(IToolStackView tool, ModifierEntry modifier, EquipmentSlot slot, BiConsumer<Attribute, AttributeModifier> consumer) {
        consumer.accept(Attributes.ATTACK_DAMAGE, new AttributeModifier(uuid.get(), "__description__", 1f, AttributeModifier.Operation.ADDITION));
    }
}
