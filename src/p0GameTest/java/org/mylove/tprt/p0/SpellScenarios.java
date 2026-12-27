package org.mylove.tprt.p0;

import io.redspace.ironsspellbooks.api.events.SpellOnCastEvent;
import io.redspace.ironsspellbooks.api.item.curios.AffinityData;
import io.redspace.ironsspellbooks.api.registry.AttributeRegistry;
import io.redspace.ironsspellbooks.api.registry.SchoolRegistry;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import io.redspace.ironsspellbooks.api.spells.ISpellContainer;
import io.redspace.ironsspellbooks.api.spells.SchoolType;
import io.redspace.ironsspellbooks.compat.Curios;
import io.redspace.ironsspellbooks.damage.ISSDamageTypes;
import io.redspace.ironsspellbooks.registries.MobEffectRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import org.mylove.tprt.compat.IronsSpellBooks.AffinityConfig;
import org.mylove.tprt.compat.IronsSpellBooks.IssCompat;
import org.mylove.tprt.compat.IronsSpellBooks.Modifiers.Arcane_echo;
import org.mylove.tprt.compat.IronsSpellBooks.Modifiers.SpellGreed;
import org.mylove.tprt.compat.IronsSpellBooks.Modifiers.enchanting;
import org.mylove.tprt.compat.IronsSpellBooks.hooks.TprtIssHooks;
import org.mylove.tprt.hooks.curio.TprtCurioHooks;
import org.mylove.tprt.registries.ModBuffRegistry;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.modifiers.hook.interaction.InteractionSource;
import slimeknights.tconstruct.library.tools.context.EquipmentChangeContext;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import top.theillusivec4.curios.api.SlotContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.mylove.tprt.p0.EquippedTrait.hold;

final class SpellScenarios {
    private static int bonus(EquippedTrait trait, SchoolType school, int current) {
        var context = new TprtIssHooks.SpellAttackContext(trait.player(), school);
        return trait.entry().getHook(TprtIssHooks.SPELL_LEVEL).getSpellLevel(trait.tool(), trait.entry(), context, 1, current);
    }

    static void schools(GameTestHelper h) throws Exception {
        try (var f = new ServerPlayerFixture(h)) {
            var p = f.player;
            var blood = hold(p, "bloodstain", 2);
            h.assertTrue(bonus(blood, SchoolRegistry.FIRE.get(), 5) == 5
                    && bonus(blood, SchoolRegistry.BLOOD.get(), 5) == 7, "blood school filter");
            var invisible = hold(p, "breakphantom", 1);
            p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 100));
            h.assertTrue(bonus(invisible, SchoolRegistry.FIRE.get(), 3) == 5 && !p.hasEffect(MobEffects.INVISIBILITY)
                    && bonus(invisible, SchoolRegistry.FIRE.get(), 3) == 3, "invisibility consumed once");
            var flame = hold(p, "flame_paradise", 1);
            h.assertTrue(bonus(flame, SchoolRegistry.BLOOD.get(), 5) == 5 && !p.hasEffect(MobEffects.DAMAGE_BOOST),
                    "wrong school");
            h.assertTrue(bonus(flame, SchoolRegistry.FIRE.get(), 5) == 7
                    && p.getEffect(MobEffects.DAMAGE_BOOST).getAmplifier() == 3
                    && p.getEffect(MobEffects.ABSORPTION).getAmplifier() == 1, "fire level and rewards");
            var thorough = hold(p, "thorough", 1);
            var pos = p.getOnPos().above();
            int light = Math.max(p.level().getBrightness(LightLayer.SKY, pos) - p.level().getSkyDarken(),
                    p.level().getBrightness(LightLayer.BLOCK, pos)) + 1;
            h.assertTrue(bonus(thorough, SchoolRegistry.FIRE.get(), 1) == (light >= 11 ? 2 : 1)
                    && bonus(thorough, SchoolRegistry.HOLY.get(), 1) == (light >= 11 ? 5 : 1), "light / holy");
            var flow = hold(p, "fire_flow", 1);
            var target = new Cow(EntityType.COW, h.getLevel());
            var event = new LivingHurtEvent(target, p.damageSources().playerAttack(p), 9);
            flow.entry().getHook(TprtCurioHooks.CURIO_DAMAGE_TARGET_PRE)
                    .onDamageTargetPre(flow.tool(), flow.entry(), event, p, target);
            int fire = (int) Math.sqrt(p.getAttributeValue(AttributeRegistry.FIRE_SPELL_POWER.get()) + 3);
            h.assertTrue(event.getAmount() == (9 + fire) * (int) Math.sqrt(fire), "fire power truncation");
            var source = p.damageSources().generic();
            var negative = new LivingHurtEvent(p, source, 1);
            flow.entry().getHook(TprtCurioHooks.CURIO_TAKE_DAMAGE_PRE)
                    .onCurioTakeDamagePre(flow.tool(), flow.entry(), negative, p, source);
            h.assertTrue(negative.getAmount() == -1, "pre-hook amount must remain unclamped");
        }
    }

    static void gear(GameTestHelper h) throws Exception {
        try (var f = new HudFixture(h.getLevel(), 1)) {
            var p = f.player;
            var ctx = new SlotContext("charm", p, 0, false, true);
            for (String name : List.of("necronomicon_spell_book", "bloodstain", "source_alloy_charm")) {
                var trait = hold(p, name, 2);
                var result = new ArrayList<Double>();
                trait.entry().getHook(TprtCurioHooks.CURIO_ATTRIBUTE).modifyCurioAttribute(trait.tool(), trait.entry(),
                        ctx, UUID.randomUUID(), (attribute, mod) -> result.add(mod.getAmount()));
                var expected = switch (name) {
                    case "necronomicon_spell_book" -> List.of(400.0, .2);
                    case "bloodstain" -> List.of(400.0);
                    default -> List.of(.35);
                };
                h.assertTrue(expected.equals(result), name + " amounts " + result);
            }
            var lightning = hold(p, "lightning_upgrade", 2);
            var charge = SpellRegistry.CHARGE_SPELL.get();
            var focus = p.getMainHandItem();
            for (int n = 0; n < 2; n++) {
                lightning.entry().getHook(TprtCurioHooks.CURIO_TICK)
                        .onCurioTick(lightning.tool(), lightning.entry(), ctx, p, focus);
                h.assertTrue(AffinityData.getAffinityData(focus).getBonusFor(charge) == 2, "lightning affinity");
            }
            var affinity = hold(p, "affinity", 2);
            var book = p.getMainHandItem();
            var spell = SpellRegistry.FIREBALL_SPELL.get();
            var hook = affinity.entry().getHook(TprtCurioHooks.CURIO_TICK);
            hook.onCurioTick(affinity.tool(), affinity.entry(), ctx, p, book);
            h.assertTrue(!book.getOrCreateTag().contains("irons_spellbooks:affinity_data"), "unexpected fallback affinity");
            book.getOrCreateTag().putString("tprt_affinity", spell.getSpellResource().toString());
            hook.onCurioTick(affinity.tool(), affinity.entry(), ctx, p, book);
            var data = book.getTag().get("irons_spellbooks:affinity_data");
            h.assertTrue(AffinityData.getAffinityData(book).getBonusFor(spell) == 2 * AffinityConfig.bonus(), "affinity scaling");
            hook.onCurioTick(affinity.tool(), affinity.entry(), ctx, p, book);
            h.assertTrue(data != null && data == book.getTag().get("irons_spellbooks:affinity_data"), "redundant affinity write");
            var imbued = hold(p, "imbued", 2);
            var weapon = p.getMainHandItem();
            var change = new EquipmentChangeContext(p, EquipmentSlot.MAINHAND, ItemStack.EMPTY, weapon);
            var equipment = imbued.entry().getHook(ModifierHooks.EQUIPMENT_CHANGE);
            equipment.onEquip(imbued.tool(), imbued.entry(), change);
            h.assertTrue(ISpellContainer.isSpellContainer(weapon)
                    && ISpellContainer.getOrCreate(weapon).getMaxSpellCount() == 2, "spell slots");
            var tag = weapon.getTag().copy();
            equipment.onEquip(imbued.tool(), imbued.entry(), change);
            h.assertTrue(tag.equals(weapon.getTag()), "second equip overwrote spell container");

            var release = hold(p, "release_spells", 1);
            var action = release.entry().getHook(ModifierHooks.GENERAL_INTERACT);
            h.assertTrue(action.getUseDuration(release.tool(), release.entry()) == 7200
                    && action.onToolUse(release.tool(), release.entry(), p, InteractionHand.MAIN_HAND,
                    InteractionSource.RIGHT_CLICK) != InteractionResult.CONSUME, "empty spell selection");

            // P5 has both definitions. Manager enumeration exposes no hooks, but a held entry resolves the Java hooks.
            var ench = hold(p, "enchanting", 1);
            var hookNames = ench.entry().getModifier().getHooks().getAllModules().keySet().stream()
                    .map(m -> m.getId().toString()).sorted().toList();
            h.assertTrue(hookNames.equals(List.of("tconstruct:melee_hit", "tconstruct:remove"))
                    && ench.entry().getModifier() instanceof enchanting, "held enchanting hooks " + hookNames);
            var get = enchanting.class.getDeclaredMethod("getSetting", IToolStackView.class, ModifierEntry.class);
            get.setAccessible(true);
            var persistent = ench.tool().getPersistentData();
            for (var school : List.of("fire", "ice", "aqua", "ender", "lightning", "holy", "eldritch", "evocation", "blood", "nature")) {
                persistent.putString(ench.entry().getId(), school);
                var bare = get.invoke(null, ench.tool(), ench.entry());
                persistent.putString(ench.entry().getId(), "tprt:" + school);
                h.assertTrue(bare != null && bare.equals(get.invoke(null, ench.tool(), ench.entry())), "school " + school);
            }
            var target = new Cow(EntityType.COW, h.getLevel());
            var melee = ench.entry().getHook(ModifierHooks.MELEE_HIT);
            float health = target.getHealth();
            persistent.putString(ench.entry().getId(), "invalid:?");
            h.assertTrue(get.invoke(null, ench.tool(), ench.entry()) == null, "invalid school");
            melee.beforeMeleeHit(ench.tool(), ench.entry(), ench.attack(target), 4, 1, 1);
            h.assertTrue(target.getHealth() == health, "missing school did damage");
            persistent.putString(ench.entry().getId(), "fire");
            target.invulnerableTime = 15;
            float kb = melee.beforeMeleeHit(ench.tool(), ench.entry(), ench.attack(target), 4, 1, 1);
            h.assertTrue(target.getHealth() < health && kb == 1 && target.invulnerableTime == 0,
                    "fire spell damage before melee");
        }
    }

    static void magic(GameTestHelper h) throws Exception {
        try (var f = new ServerPlayerFixture(h)) {
            var p = f.player;
            var target = new Cow(EntityType.COW, h.getLevel());
            target.setPos(p.position().add(0, 0, 2));
            try (var armor = ArmorGameplayTests.Worn.wear(p, "immolate", 1)) {
                var normal = new LivingDamageEvent(target, p.damageSources().playerAttack(p), 10);
                MinecraftForge.EVENT_BUS.post(normal);
                h.assertTrue(normal.getAmount() == 10 && !target.hasEffect(MobEffectRegistry.IMMOLATE.get()), "non fire spell");
                var holder = p.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                        .getHolderOrThrow(ISSDamageTypes.FIRE_MAGIC);
                for (int i = 0; i < 2; i++) {
                    var hit = new LivingDamageEvent(target, new DamageSource(holder, p, p), 10);
                    MinecraftForge.EVENT_BUS.post(hit);
                    h.assertTrue(hit.getAmount() == 12 && target.getEffect(MobEffectRegistry.IMMOLATE.get()).getAmplifier() == i,
                            "fire school multiplier or stacks");
                }
            }

            RangedGameplayTests.bow(p, "magic_arrow");
            var method = org.mylove.tprt.compat.IronsSpellBooks.Modifiers.Magic_arrow.class
                    .getDeclaredMethod("onImpact", ProjectileImpactEvent.class);
            method.setAccessible(true);
            try (var spawns = new RangedGameplayTests.Spawns()) {
                var arrow = new Arrow(p.level(), p);
                var result = new EntityHitResult(target);
                arrow.setDeltaMovement(0, 0, .001);
                method.invoke(null, new ProjectileImpactEvent(arrow, result));
                h.assertTrue(!arrow.isRemoved() && spawns.entities.isEmpty(), "low-speed conversion");
                arrow.setDeltaMovement(0, 0, 2);
                var impact = new ProjectileImpactEvent(arrow, result);
                method.invoke(null, impact);
                h.assertTrue(arrow.isRemoved() && spawns.entities.size() == 1
                        && impact.getImpactResult() == ProjectileImpactEvent.ImpactResult.SKIP_ENTITY
                        && spawns.entities.get(0).getDeltaMovement().z == 2
                        && p.getEffect(IssCompat.SOURCE_CHARGE.get()).getAmplifier() == 0, "magic arrow conversion");
            }
        }
    }

    static void echo(GameTestHelper h) throws Exception {
        try (var f = new HudFixture(h.getLevel(), 1)) {
            var p = f.player;
            f.replace(0, HudFixture.item("arcane_echo"));
            var cast = Arcane_echo.class.getDeclaredMethod("onCast", SpellOnCastEvent.class);
            var tick = Arcane_echo.class.getDeclaredMethod("onTick", TickEvent.PlayerTickEvent.class);
            cast.setAccessible(true);
            tick.setAccessible(true);
            var spell = SpellRegistry.FIREBALL_SPELL.get();
            for (int i = 0; i <= 5; i++) {
                p.setYRot(10 * i);
                var event = new SpellOnCastEvent(p, spell.getSpellResource().toString(), 1, 0,
                        SchoolRegistry.FIRE.get(), i == 0 ? CastSource.COMMAND : CastSource.SPELLBOOK);
                cast.invoke(null, event);
                var effect = p.getEffect(IssCompat.SOURCE_CHARGE.get());
                h.assertTrue(i == 0 || i == 5 ? effect == null : effect != null && effect.getAmplifier() == i - 1,
                        "echo cast " + i);
            }
            try (var spawns = new RangedGameplayTests.Spawns()) {
                var end = new TickEvent.PlayerTickEvent(TickEvent.Phase.END, p);
                tick.invoke(null, end);
                tick.invoke(null, end);
                h.assertTrue(spawns.entities.isEmpty(), "early spell echo");
                tick.invoke(null, end);
                tick.invoke(null, end);
                var angles = spawns.entities.stream().map(e -> e.getYRot()).toList();
                h.assertTrue(angles.equals(List.of(30f, 40f, 50f)), "record order or duplicate " + angles);
            }
        }
    }

    static void book(GameTestHelper h) throws Exception {
        var f = new HudFixture(h.getLevel(), 1, UUID.randomUUID(), Curios.SPELLBOOK_SLOT);
        var p = f.player;
        var spellbook = HudFixture.item("spell_greed");
        var tool = ToolStack.from(spellbook);
        var entry = tool.getModifiers().getEntry(new ModifierId("tprt", "spell_greed"));
        var ctx = new TprtIssHooks.SpellAttackContext(p, SchoolRegistry.FIRE.get());
        var hook = entry.getHook(TprtIssHooks.ON_SPELL_CAST);
        f.replace(0, spellbook);
        for (int i = 0; i < 6; i++) hook.onCast(tool, entry, ctx, CastSource.SPELLBOOK);
        SpellGreed.tick(p);
        h.assertTrue(!p.hasEffect(ModBuffRegistry.SPELL_GREED.get()), "stacks applied on cast tick");
        h.runAfterDelay(1, () -> {
            try (f) {
                SpellGreed.tick(p);
                var effect = p.getEffect(ModBuffRegistry.SPELL_GREED.get());
                h.assertTrue(effect != null && effect.getAmplifier() == 4, "five stack limit");
                f.replace(0, ItemStack.EMPTY);
                SpellGreed.tick(p);
                h.assertTrue(!p.hasEffect(ModBuffRegistry.SPELL_GREED.get()), "book removed but effect retained");
                h.succeed();
            }
        });
    }
}
