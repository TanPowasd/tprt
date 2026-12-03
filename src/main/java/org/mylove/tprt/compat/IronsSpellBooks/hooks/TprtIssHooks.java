package org.mylove.tprt.compat.IronsSpellBooks.hooks;

import io.redspace.ironsspellbooks.api.spells.CastSource;
import io.redspace.ironsspellbooks.api.spells.SchoolType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.mylove.tprt.Tprt;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.modifiers.ModifierHooks;
import slimeknights.tconstruct.library.module.ModuleHook;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import java.util.Collection;

/** Native TPRT Iron's Spellbooks hooks, replacing sakuratinker_tools ISSHooks. */
public final class TprtIssHooks {
    private TprtIssHooks() {}

    public static final class SpellAttackContext {
        private final LivingEntity attacker;
        private final SchoolType schoolType;

        public SpellAttackContext(LivingEntity attacker, SchoolType schoolType) {
            this.attacker = attacker;
            this.schoolType = schoolType;
        }

        public LivingEntity getAttacker() {
            return attacker;
        }

        public SchoolType getSchoolType() {
            return schoolType;
        }
    }

    @FunctionalInterface
    public interface SpellLevelModifierHook {
        int getSpellLevel(IToolStackView tool, ModifierEntry entry, SpellAttackContext context,
                          int baseLevel, int currentLevel);
    }

    @FunctionalInterface
    public interface SpellCastModifierHook {
        void onCast(IToolStackView tool, ModifierEntry entry, SpellAttackContext context, CastSource source);
    }

    public static final ModuleHook<SpellLevelModifierHook> SPELL_LEVEL = ModifierHooks.register(
            ResourceLocation.fromNamespaceAndPath(Tprt.MODID, "iss_spell_level"),
            SpellLevelModifierHook.class,
            (Collection<SpellLevelModifierHook> hooks) -> (tool, entry, ctx, baseLvl, curLvl) -> {
                int lvl = curLvl;
                for (SpellLevelModifierHook h : hooks) {
                    lvl = h.getSpellLevel(tool, entry, ctx, baseLvl, lvl);
                }
                return lvl;
            },
            (tool, entry, ctx, baseLvl, curLvl) -> curLvl);

    public static final ModuleHook<SpellCastModifierHook> ON_SPELL_CAST = ModifierHooks.register(
            ResourceLocation.fromNamespaceAndPath(Tprt.MODID, "iss_on_spell_cast"),
            SpellCastModifierHook.class,
            (Collection<SpellCastModifierHook> hooks) -> (tool, entry, ctx, src) -> hooks.forEach(h -> h.onCast(tool, entry, ctx, src)),
            (tool, entry, ctx, src) -> {});
}
