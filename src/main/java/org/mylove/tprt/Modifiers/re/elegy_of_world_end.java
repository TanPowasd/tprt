package org.mylove.tprt.Modifiers.re;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.common.chtholly.ChthollyCombatHelper;
import org.mylove.tprt.common.chtholly.ChthollySyncData;
import org.mylove.tprt.common.modifier.TprtAllInOneModifier;
import org.mylove.tprt.perf.cache.TprtEntityStateCache;
import slimeknights.mantle.client.TooltipKey;
import slimeknights.tconstruct.library.modifiers.ModifierEntry;
import slimeknights.tconstruct.library.tools.nbt.IToolStackView;

import java.util.List;
import java.util.Locale;

/*
  ============================================================
  终末挽歌 (elegy_of_world_end) —— 挚爱 (chtholly) · 法术书/魔导工具核心词条

  单一核心机制 —— 【挽歌余音】:
    - 挂印记: 佩戴或手持含本词条的法术书/工具时, 造成的任何法术/魔法伤害
      (支持铁魔法 Iron's Spellbooks、诡厄巫法、新生魔艺、灾变法术与原版魔法等跨模组法术伤害),
      以及手持含本词条的激光枪/炼金手套/暗黑魔杖直接造成的攻击伤害,
      会在目标身上烙印持续 5 秒的「挽歌余音」
    - 全伤害汇入: 「挽歌余音」存在期间, 你对该目标造成的一切伤害 (包括法术、近战、远程、召唤物)
      都会把 40% 的伤害额存入余音之中
    - 每秒余音共振: 余音每秒对目标跳一次已存伤害 30% 的跨模组纯粹真伤 (无视无敌帧、护甲与魔抗)
    - 终末引爆与回温: 在 5 秒结束 (或目标当前生命值 ≤ 已存余音伤害足以斩杀) 时一次性全额引爆,
      造成 100% 已存余音伤害的纯粹真伤, 同时按引爆量的 20% 回复生命值、50% 恢复法力值 (含客户端法力同步)

  数值均为顶部常量, 可自由调整
  ============================================================
 */
public class elegy_of_world_end extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }

    // ===== 挽歌余音核心参数 =====
    public static final int ECHO_DURATION_TICKS = 5 * 20;            // 挽歌余音持续时间 (5 秒 = 100 ticks)
    public static final int ECHO_PULSE_INTERVAL_TICKS = 20;          // 余音每秒共振间隔 (1 秒 = 20 ticks)
    public static final float DAMAGE_STORE_RATIO = 0.40f;            // 全伤害存入余音的比例 (40%)
    public static final float PULSE_TRUE_DAMAGE_RATIO = 0.30f;       // 每秒共振真伤占已存伤害比例 (30%)
    public static final float DETONATE_TRUE_DAMAGE_RATIO = 1.00f;    // 终末引爆真伤占已存伤害比例 (100%)
    public static final float DETONATE_HEAL_RATIO = 0.20f;           // 引爆量转化为生命回复的比例 (20%)
    public static final float DETONATE_MANA_RATIO = 0.50f;           // 引爆量转化为法力回复的比例 (50%)
    public static final float MIN_MANA_RESTORE = 15.0f;              // 每次引爆保底恢复法力值
    public static final float MAX_MANA_RESTORE_RATIO = 0.35f;        // 单次引爆法力恢复上限占最大法力比例 (35%)

    private static final ElegyMarks MARKS = new ElegyMarks();

    static {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, false, LivingDamageEvent.class, elegy_of_world_end::onLivingDamage);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.PlayerTickEvent.class, elegy_of_world_end::onPlayerTick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDeathEvent.class, elegy_of_world_end::onLivingDeath);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerEvent.PlayerLoggedOutEvent.class, elegy_of_world_end::onPlayerLogout);
    }

    public static void clearServerState() {
        MARKS.clear();
    }

    // ============================================================
    //  1. 挂印记与全伤害汇入 (法术或本词条载体开启余音 -> 全流派伤害 40% 存入 + 斩杀判定)
    // ============================================================

    private static void onLivingDamage(LivingDamageEvent event) {
        LivingEntity rawTarget = event.getEntity();
        if (rawTarget == null || rawTarget.level().isClientSide) return;

        // 防止挚爱体系纯粹真伤（余音共振/终末引爆/幸福星火）互相嵌套无限递归
        if (ChthollyCombatHelper.isDealingPureDamage() || ChthollyCombatHelper.isDealingPureDamage(rawTarget)) {
            return;
        }

        LivingEntity target = ChthollyCombatHelper.resolveLivingTarget(rawTarget);
        if (target == null || !target.isAlive()) return;

        float dealt = event.getAmount();
        if (dealt <= 0.0f || !Float.isFinite(dealt)) return;

        DamageSource source = event.getSource();
        Player attacker = ChthollyCombatHelper.resolvePlayerAttacker(source);
        if (attacker == null || attacker == target || !isWearingOrHoldingElegy(attacker)) return;
        if (!ChthollyCombatHelper.isValidHostileTarget(attacker, target)) return;

        MARKS.store(attacker, target, source, dealt);
    }

    // ============================================================
    //  2. 每秒余音共振 (30% 纯粹真伤) 与 5 秒到期终末引爆 (100% 纯粹真伤)
    // ============================================================

    private static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Player player = event.player;
        if (player.level().isClientSide || !(player.level() instanceof ServerLevel serverLevel)) return;

        MARKS.tick(player, serverLevel);
    }

    private static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead == null || dead.level().isClientSide || event.isCanceled()) return;

        MARKS.onDeath(dead);
    }

    private static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        Player player = event.getEntity();
        if (player != null) {
            MARKS.forget(player);
        }
    }

    // ============================================================
    //  3. 动态 Tooltip 面板展示 & HUD 快照导出 (零 ItemStack NBT 污染)
    // ============================================================

    public record ElegyHudSnapshot(boolean equipped, int activeTargets, int maxStoredTenths, int remainSec) {
    }

    public static ElegyHudSnapshot getHudSnapshot(Player player) {
        boolean equipped = isWearingOrHoldingElegy(player);
        return MARKS.snapshot(player, equipped);
    }

    public void addTooltip(@NotNull IToolStackView tool, @NotNull ModifierEntry modifier, @Nullable Player player,
                           @NotNull List<Component> tooltip, @NotNull TooltipKey tooltipKey, @NotNull TooltipFlag tooltipFlag) {
        ChthollySyncData sync = ChthollySyncData.getClient();
        int activeTargets = sync.elActiveTargets();
        float maxStored = sync.elMaxStoredTenths() / 10.0f;

        if (activeTargets > 0) {
            tooltip.add(Component.translatable("modifier.tprt.elegy_of_world_end.tooltip.active",
                    activeTargets, String.format("%.1f", maxStored)));
        } else {
            tooltip.add(Component.translatable("modifier.tprt.elegy_of_world_end.tooltip.standby"));
        }

        if (tooltipKey == TooltipKey.SHIFT) {
            tooltip.add(Component.translatable("modifier.tprt.elegy_of_world_end.tooltip.detail_imprint",
                    (int) (ECHO_DURATION_TICKS / 20.0f), (int) (DAMAGE_STORE_RATIO * 100)));
            tooltip.add(Component.translatable("modifier.tprt.elegy_of_world_end.tooltip.detail_resonance",
                    (int) (PULSE_TRUE_DAMAGE_RATIO * 100),
                    (int) (DETONATE_TRUE_DAMAGE_RATIO * 100),
                    (int) (DETONATE_HEAL_RATIO * 100),
                    (int) (DETONATE_MANA_RATIO * 100)));
        } else {
            tooltip.add(Component.translatable("modifier.tprt.elegy_of_world_end.tooltip.shift_hint"));
        }
    }

    // ============================================================
    //  跨模组法术伤害识别与槽位检测
    // ============================================================

    static boolean canImprint(DamageSource source, Player attacker) {
        return isCrossModSpellOrMagicDamage(source) || isHoldingElegyInHands(attacker);
    }

    private static boolean isCrossModSpellOrMagicDamage(DamageSource source) {
        if (source == null) return false;
        if (source.is(DamageTypeTags.WITCH_RESISTANT_TO) || source.is(DamageTypeTags.AVOIDS_GUARDIAN_THORNS)) {
            return true;
        }
        String className = source.getClass().getName().toLowerCase(Locale.ROOT);
        if (className.contains("spell") || className.contains("magic")) {
            return true;
        }
        String msgId = source.getMsgId().toLowerCase(Locale.ROOT);
        if (msgId.contains("spell") || msgId.contains("magic") || msgId.contains("arcane")
                || msgId.contains("eldritch") || msgId.contains("holy") || msgId.contains("ender")
                || msgId.contains("evocation") || msgId.contains("blood") || msgId.contains("nature")
                || msgId.contains("fire_field") || msgId.contains("poison_cloud") || msgId.contains("dragon_breath")
                || msgId.contains("sonic_boom") || msgId.contains("wither_skull") || msgId.contains("indirectmagic")
                || msgId.contains("laser") || msgId.contains("alchem") || msgId.contains("dark_wand")
                || msgId.contains("sakuratinker")) {
            return true;
        }
        return source.typeHolder().unwrapKey()
                .map(key -> {
                    String ns = key.location().getNamespace().toLowerCase(Locale.ROOT);
                    String path = key.location().getPath().toLowerCase(Locale.ROOT);
                    return ns.equals("irons_spellbooks")
                            || ns.equals("ars_nouveau")
                            || ns.equals("goety")
                            || ns.equals("sakuratinker")
                            || path.contains("spell")
                            || path.contains("magic")
                            || path.contains("arcane")
                            || path.contains("eldritch")
                            || path.contains("holy")
                            || path.contains("laser")
                            || path.contains("dark_wand")
                            || path.contains("alchemical");
                })
                .orElse(false);
    }

    private static boolean isHoldingElegyInHands(Player player) {
        return hasElegyModifier(player.getMainHandItem()) || hasElegyModifier(player.getOffhandItem());
    }

    public static boolean isWearingOrHoldingElegy(Player player) {
        if (isHoldingElegyInHands(player)) {
            return true;
        }
        var curioSlots = TprtEntityStateCache.getCurioSlots(player, false);
        for (int i = 0, size = curioSlots.size(); i < size; i++) {
            var rec = curioSlots.get(i);
            if (!rec.isCosmetic && hasElegyModifier(rec.stack)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasElegyModifier(ItemStack stack) {
        return ChthollyCarrier.ELEGY.isPresentOn(stack);
    }

}
