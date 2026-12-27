package org.mylove.tprt.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.gui.overlay.IGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.mylove.tprt.Modifiers.re.before_i_vanish;
import org.mylove.tprt.Modifiers.re.elegy_of_world_end;
import org.mylove.tprt.Modifiers.re.even_as_the_sun_sets;
import org.mylove.tprt.Modifiers.re.happiest_girl_in_the_world;
import org.mylove.tprt.Modifiers.re.seniorious;
import org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world;
import org.mylove.tprt.Tprt;
import org.mylove.tprt.common.chtholly.ChthollyDataKeys;
import org.mylove.tprt.common.chtholly.ChthollySyncData;
import org.mylove.tprt.pool.PoolSyncData;
import org.mylove.tprt.registries.ModifierIds;
import slimeknights.tconstruct.library.modifiers.ModifierId;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.IModDataView;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * TPRT 通用《命运2》(Destiny 2) 风格状态 HUD:
 * <ul>
 *   <li><b>顶部中央复合护盾与生命状态条 (Top-Center Bar)</b>:
 *       还原《命运2》正上方扁平分段生命/护盾长条，集成「末日三问」记忆锚点刻度线、延迟伤害池预扣段、
 *       绯红狂暴脉冲以及「最幸福的女孩」超载护盾 (Overshield)。</li>
 *   <li><b>屏幕左侧纵向状态流 (Left Status Feed)</b>:
 *       还原《命运2》左侧紧凑 Buff/Debuff/CD 列表（几何菱形/三角图标 + 状态名与层数 + 右侧对齐 0:XX 倒计时 + 底边微缩进度条 + 触发闪光动效）。</li>
 *   <li><b>高性能零分配渲染架构</b>:
 *       护甲/饰品/法术书/弓弩运行态直接从 {@link ChthollySyncData#getClient()} O(1) 读取；
 *       近战武器词条扫描结果按客户端 {@code gameTime} tick (20Hz) 缓存复用，消除每帧重复反序列化 {@link ToolStack} 的开销。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = Tprt.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public class TprtDestinyHud {

    public static final IGuiOverlay OVERLAY = (gui, graphics, partialTick, width, height) ->
            render(graphics, partialTick, width, height);

    /** 状态分类 (决定左侧图标造型、配色与排序优先级) */
    public enum Category {
        /** 高光爆发/觉醒态 (绯红/曜金上三角 ▲, 置顶显示) */
        BURST(0),
        /** 正面增益/充能态 (冰青菱形 ◆, 居中显示) */
        BUFF(1),
        /** 冷却/调息/负重态 (暗红/灰蓝下三角 ▼, 底部显示) */
        COOLDOWN(2);

        public final int sortOrder;

        Category(int sortOrder) {
            this.sortOrder = sortOrder;
        }
    }

    /** 单条《命运2》左侧状态栏条目 */
    public record StatusEntry(
            String key,
            Category category,
            Component title,
            @Nullable String badge,
            int remainingSeconds,
            float progressRatio,
            int accentColor
    ) {
    }

    /** 外部词条/Buff 状态收集器接口 (供后续扩展其他材料与 Buff 使用) */
    @FunctionalInterface
    public interface StatusCollector {
        void collect(Player player, long gameTime, List<StatusEntry> out);
    }

    private static final List<StatusCollector> COLLECTORS = new CopyOnWriteArrayList<>();

    private static final DestinyHudRenderer RENDERER = new DestinyHudRenderer();

    // 按客户端逻辑 Tick (20Hz) 缓存状态列表, 避免高刷屏幕每帧重复反序列化 ToolStack
    private static long cachedGameTime = Long.MIN_VALUE;
    @Nullable
    private static UUID cachedPlayerId = null;
    private static List<StatusEntry> cachedEntries = List.of();

    // 配色常量 (Destiny 2 标志性冷冽青白 + 珂朵莉苍蓝与绯红)
    static final int COLOR_AZURE = 0xFF6EC6FF;
    static final int COLOR_CRIMSON = 0xFFFF4D6D;
    static final int COLOR_GOLD = 0xFFFFD166;
    static final int COLOR_POOL_AMBER = 0xFFFF8C42;
    static final int COLOR_COOLDOWN = 0xFF8E9AAF;
    static final int COLOR_POOL_HEAL = 0xFF34D399;
    static final int COLOR_POOL_SANITIZE = 0xFF38BDF8;

    static {
        // 默认注册「挚爱 (chtholly)」全套词条与通用双池状态收集器
        registerCollector(TprtDestinyHud::collectChthollyStatuses);
        registerCollector(TprtDestinyHud::collectPoolStatuses);
    }

    /** 注册自定义状态收集器 (供后续其他材料词条或 Buff 接入命运2 HUD) */
    public static void registerCollector(StatusCollector collector) {
        COLLECTORS.add(collector);
    }

    @SubscribeEvent
    public static void onClientLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        resetClientCache();
    }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        resetClientCache();
    }

    private static void resetClientCache() {
        ChthollySyncData.clearClient();
        PoolSyncData.clearClient();
        RENDERER.clear();
        cachedGameTime = Long.MIN_VALUE;
        cachedPlayerId = null;
        cachedEntries = List.of();
    }

    private static void render(GuiGraphics graphics, float partialTick, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        if (player == null || mc.options.hideGui || player.isSpectator() || !player.isAlive() || player.level() == null) {
            return;
        }

        long gameTime = player.level().getGameTime();

        // 1. 顶部居中《命运2》复合护盾/生命/延迟池状态条
        RENDERER.renderTopDestinyBar(graphics, mc.font, player, gameTime, width);

        // 2. 按客户端 tick (20Hz) 收集左侧状态流并在渲染帧间直接复用
        List<StatusEntry> entries = getOrCollectEntries(player, gameTime);
        if (entries.isEmpty()) {
            RENDERER.clear();
            return;
        }

        RENDERER.renderLeftStatusFeed(graphics, mc.font, entries, gameTime, height);
    }

    private static List<StatusEntry> getOrCollectEntries(Player player, long gameTime) {
        UUID playerId = player.getUUID();
        if (gameTime == cachedGameTime && playerId.equals(cachedPlayerId)) {
            return cachedEntries;
        }

        List<StatusEntry> collected = new ArrayList<>();
        for (StatusCollector collector : COLLECTORS) {
            collector.collect(player, gameTime, collected);
        }
        if (collected.size() > 1) {
            collected.sort(Comparator.comparingInt((StatusEntry e) -> e.category.sortOrder));
        }

        cachedGameTime = gameTime;
        cachedPlayerId = playerId;
        cachedEntries = collected;
        return collected;
    }

    // ============================================================
    //  C. 「挚爱 (chtholly)」6 大专属词条状态收集器
    // ============================================================

    private static void collectChthollyStatuses(Player player, long gameTime, List<StatusEntry> out) {
        ChthollySyncData sync = ChthollySyncData.getClient();

        // 1. 瑟尼欧里斯 (主/副手持有时，基于持久化时间戳直接读取)
        ItemStack snStack = findHeldStackWithModifier(player, ModifierIds.seniorious);
        if (!snStack.isEmpty()) {
            ToolStack snTool = ToolStack.from(snStack);
            IModDataView data = snTool.getPersistentData();
            String mode = data.getString(ChthollyDataKeys.SN_MODE);
            boolean isCrimson = seniorious.MODE_CRIMSON.equals(mode);
            float heartfire = data.getFloat(ChthollyDataKeys.SN_HEARTFIRE);
            float hfRatio = Mth.clamp(heartfire / seniorious.HEARTFIRE_MAX, 0.0f, 1.0f);

            if (isCrimson) {
                int combo = data.getInt(ChthollyDataKeys.SN_COMBO);
                out.add(new StatusEntry(
                        "sn_crimson",
                        Category.BURST,
                        Component.translatable("hud.tprt.destiny.sn_crimson"),
                        String.format("%d/%d · %.0f", combo, seniorious.COMBO_MAX, heartfire),
                        0,
                        Mth.clamp((float) combo / seniorious.COMBO_MAX, 0.05f, 1.0f),
                        COLOR_CRIMSON
                ));
            } else {
                out.add(new StatusEntry(
                        "sn_azure",
                        Category.BUFF,
                        Component.translatable("hud.tprt.destiny.sn_azure"),
                        String.format("%.0f/%.0f", heartfire, seniorious.HEARTFIRE_MAX),
                        0,
                        hfRatio,
                        COLOR_AZURE
                ));
            }

            // 调音掠夺层数与剩余秒数
            int stealStacks = data.getInt(ChthollyDataKeys.SN_STEAL_STACKS);
            long stealUntil = ChthollyDataKeys.getLong(data, ChthollyDataKeys.SN_STEAL_UNTIL);
            int stealTicks = ChthollyDataKeys.getRemainingTicks(gameTime, stealUntil, seniorious.STEAL_DURATION);
            if (stealStacks > 0 && stealTicks > 0) {
                int remainSec = (stealTicks + 19) / 20;
                float ratio = Mth.clamp((float) stealTicks / seniorious.STEAL_DURATION, 0.0f, 1.0f);
                out.add(new StatusEntry(
                        "sn_steal",
                        Category.BUFF,
                        Component.translatable("hud.tprt.destiny.sn_steal"),
                        "x" + stealStacks,
                        remainSec,
                        ratio,
                        COLOR_AZURE
                ));
            }

            // 余温调息倒计时
            long restUntil = ChthollyDataKeys.getLong(data, ChthollyDataKeys.SN_REST_UNTIL);
            int restTicks = ChthollyDataKeys.getRemainingTicks(gameTime, restUntil, seniorious.REST_DURATION);
            if (restTicks > 0) {
                int remainSec = (restTicks + 19) / 20;
                int tuneCount = data.getInt(ChthollyDataKeys.SN_TUNE_COUNT);
                float ratio = Mth.clamp((float) restTicks / seniorious.REST_DURATION, 0.0f, 1.0f);
                out.add(new StatusEntry(
                        "sn_rest",
                        Category.COOLDOWN,
                        Component.translatable("hud.tprt.destiny.sn_rest"),
                        tuneCount + "/" + seniorious.TUNE_REQUIRED,
                        remainSec,
                        ratio,
                        COLOR_COOLDOWN
                ));
            }
        }

        // 2. 在消失之前，我想留在某个人心中 (主手/副手/快捷栏，零每帧 NBT 写入)
        collectBeforeIVanishStatuses(player, gameTime, out);

        // 3. 末日时在做什么？有没有空？可以来拯救吗？ (护甲/盾牌快照)
        int weLevel = sync.weLevel();
        if (weLevel > 0) {
            int phase = Math.max(1, sync.wePhase());
            float pool = sync.wePoolTenths() / 10.0f;
            int berserkSec = sync.weBerserkSec();
            int cdSec = sync.weCdSec();

            if (phase == 3 && berserkSec > 0) {
                float totalSec = what_do_you_do_at_the_end_of_the_world.getBerserkDurationTicks(weLevel) / 20.0f;
                out.add(new StatusEntry(
                        "we_berserk",
                        Category.BURST,
                        Component.translatable("hud.tprt.destiny.we_berserk"),
                        pool > 0.05f ? String.format("%.1f", pool) : "Lv." + weLevel,
                        berserkSec,
                        Mth.clamp(berserkSec / Math.max(1.0f, totalSec), 0.0f, 1.0f),
                        COLOR_CRIMSON
                ));
            } else if (phase == 2) {
                out.add(new StatusEntry(
                        "we_anchor",
                        Category.BUFF,
                        Component.translatable("hud.tprt.destiny.we_anchor"),
                        "Lv." + weLevel,
                        0,
                        1.0f,
                        COLOR_AZURE
                ));
            }

            if (pool > 0.05f && phase != 3) {
                float ratio = Mth.clamp(pool / Math.max(1.0f, player.getMaxHealth()), 0.05f, 1.0f);
                out.add(new StatusEntry(
                        "we_pool",
                        Category.COOLDOWN,
                        Component.translatable("hud.tprt.destiny.we_pool"),
                        String.format("%.1f", pool),
                        0,
                        ratio,
                        COLOR_POOL_AMBER
                ));
            }

            if (cdSec > 0) {
                float maxCd = what_do_you_do_at_the_end_of_the_world.getRewindCooldownTicks(weLevel) / 20.0f;
                out.add(new StatusEntry(
                        "we_cd",
                        Category.COOLDOWN,
                        Component.translatable("hud.tprt.destiny.we_cd"),
                        null,
                        cdSec,
                        Mth.clamp(cdSec / Math.max(1.0f, maxCd), 0.0f, 1.0f),
                        COLOR_COOLDOWN
                ));
            }
        }

        // 4. 现在的我，不管别人怎么说，都一定是世界上最幸福的女孩 (Curios 护符 / 主副手战旗快照)
        if (sync.hgActive()) {
            float shield = sync.hgShieldTenths() / 10.0f;
            float peak = sync.hgPeakTenths() / 10.0f;
            int finaleSec = sync.hgFinaleSec();
            int cdSec = sync.hgCdSec();

            if (finaleSec > 0) {
                float totalSec = happiest_girl_in_the_world.FINALE_DURATION_TICKS / 20.0f;
                out.add(new StatusEntry(
                        "hg_finale",
                        Category.BURST,
                        Component.translatable("hud.tprt.destiny.hg_finale"),
                        peak > 0.05f ? String.format("%.1f", peak) : null,
                        finaleSec,
                        Mth.clamp(finaleSec / totalSec, 0.0f, 1.0f),
                        COLOR_GOLD
                ));
            } else if (shield > 0.05f) {
                float ratio = Mth.clamp(shield / Math.max(1.0f, player.getMaxHealth()), 0.05f, 1.0f);
                out.add(new StatusEntry(
                        "hg_shield",
                        Category.BUFF,
                        Component.translatable("hud.tprt.destiny.hg_shield"),
                        String.format("%.1f", shield),
                        0,
                        ratio,
                        COLOR_AZURE
                ));
            }

            if (cdSec > 0) {
                float maxCd = happiest_girl_in_the_world.FINALE_COOLDOWN_TICKS / 20.0f;
                out.add(new StatusEntry(
                        "hg_cd",
                        Category.COOLDOWN,
                        Component.translatable("hud.tprt.destiny.hg_cd"),
                        null,
                        cdSec,
                        Mth.clamp(cdSec / maxCd, 0.0f, 1.0f),
                        COLOR_COOLDOWN
                ));
            }
        }

        // 5. 终末挽歌 (法术书 / 魔杖 / 激光枪 / 炼金手套快照)
        if (sync.elActive() && sync.elActiveTargets() > 0 && sync.elMaxStoredTenths() > 0) {
            float maxStored = sync.elMaxStoredTenths() / 10.0f;
            int remainSec = sync.elRemainSec();
            float totalSec = elegy_of_world_end.ECHO_DURATION_TICKS / 20.0f;
            out.add(new StatusEntry(
                    "el_echo",
                    Category.BURST,
                    Component.translatable("hud.tprt.destiny.el_echo"),
                    String.format("x%d · %.1f", sync.elActiveTargets(), maxStored),
                    Math.max(1, remainSec),
                    Mth.clamp(remainSec / totalSec, 0.1f, 1.0f),
                    COLOR_CRIMSON
            ));
        }

        // 6. 纵使日薄西山，即便看不到未来 (守望之矢 / 不归路标 / 斜阳御剑快照)
        int hoverCount = sync.ssHoverCount();
        int hoverSec = sync.ssHoverSec();
        int waymarkCount = sync.ssWaymarkCount();
        int waymarkSec = sync.ssWaymarkSec();
        String linkedSword = sync.ssLinkedSword();

        if (hoverCount > 0) {
            out.add(new StatusEntry(
                    "ss_hover",
                    Category.BUFF,
                    Component.translatable("hud.tprt.destiny.ss_hover"),
                    "x" + hoverCount + "/" + even_as_the_sun_sets.MAX_HOVER_ARROWS,
                    hoverSec,
                    Mth.clamp((float) hoverCount / even_as_the_sun_sets.MAX_HOVER_ARROWS, 0.1f, 1.0f),
                    COLOR_AZURE
            ));
        }

        if (waymarkCount > 0) {
            boolean nearAutoRecall = waymarkCount >= even_as_the_sun_sets.AUTO_RECALL_THRESHOLD - 1;
            out.add(new StatusEntry(
                    "ss_waymark",
                    nearAutoRecall ? Category.BURST : Category.BUFF,
                    Component.translatable("hud.tprt.destiny.ss_waymark"),
                    "x" + waymarkCount + "/" + even_as_the_sun_sets.AUTO_RECALL_THRESHOLD,
                    waymarkSec,
                    Mth.clamp((float) waymarkCount / even_as_the_sun_sets.AUTO_RECALL_THRESHOLD, 0.1f, 1.0f),
                    nearAutoRecall ? COLOR_CRIMSON : COLOR_GOLD
            ));
        }

        if (!linkedSword.isEmpty() && !findHeldStackWithModifier(player, ModifierIds.even_as_the_sun_sets).isEmpty()) {
            String badge = linkedSword.length() > 8 ? linkedSword.substring(0, 8) + "..." : linkedSword;
            out.add(new StatusEntry(
                    "ss_sword",
                    Category.BUFF,
                    Component.translatable("hud.tprt.destiny.ss_sword"),
                    badge,
                    0,
                    1.0f,
                    COLOR_GOLD
            ));
        }
    }

    private static void collectBeforeIVanishStatuses(Player player, long gameTime, List<StatusEntry> out) {
        ItemStack primaryStack = findHotbarOrHandStackWithModifier(player, ModifierIds.before_i_vanish);
        if (primaryStack.isEmpty()) {
            return;
        }

        // 查找是否有任一把「在消失之前」武器正处于【消逝前夕】
        IModDataView graceData = null;
        int graceTicks = 0;

        Inventory inv = player.getInventory();
        List<ItemStack> checkList = new ArrayList<>(11);
        checkList.add(player.getMainHandItem());
        checkList.add(player.getOffhandItem());
        for (int i = 0; i < Inventory.getSelectionSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s != player.getMainHandItem()) {
                checkList.add(s);
            }
        }

        IModDataView cdData = null;
        int maxCdTicks = 0;

        for (ItemStack candidate : checkList) {
            if (!hasModifier(candidate, ModifierIds.before_i_vanish)) continue;
            IModDataView data = ToolStack.from(candidate).getPersistentData();
            int gt = before_i_vanish.getGraceRemainingTicks(data, gameTime);
            if (gt > graceTicks) {
                graceTicks = gt;
                graceData = data;
            }
            int ct = before_i_vanish.getCooldownRemainingTicks(data, gameTime);
            if (ct > maxCdTicks) {
                maxCdTicks = ct;
                cdData = data;
            }
        }

        if (graceData != null && graceTicks > 0) {
            int hits = graceData.getInt(ChthollyDataKeys.BV_VANISHING_HITS);
            int remainSec = (graceTicks + 19) / 20;
            float ratio = Mth.clamp((float) graceTicks / before_i_vanish.VANISHING_DURATION_TICKS, 0.0f, 1.0f);
            out.add(new StatusEntry(
                    "bv_grace",
                    Category.BURST,
                    Component.translatable("hud.tprt.destiny.bv_grace"),
                    hits + "/" + before_i_vanish.REFORGE_REQUIRED_HITS,
                    remainSec,
                    ratio,
                    COLOR_GOLD
            ));
        }

        if (!before_i_vanish.findFirstGuardianSwordStack(player).isEmpty()) {
            out.add(new StatusEntry(
                    "bv_guardian",
                    Category.BUFF,
                    Component.translatable("hud.tprt.destiny.bv_guardian"),
                    null,
                    0,
                    1.0f,
                    COLOR_AZURE
            ));
        }

        if (cdData != null && maxCdTicks > 0 && graceTicks <= 0) {
            int cdSec = (maxCdTicks + 19) / 20;
            float ratio = Mth.clamp((float) maxCdTicks / before_i_vanish.VANISHING_COOLDOWN_TICKS, 0.0f, 1.0f);
            out.add(new StatusEntry(
                    "bv_cd",
                    Category.COOLDOWN,
                    Component.translatable("hud.tprt.destiny.bv_cd"),
                    null,
                    cdSec,
                    ratio,
                    COLOR_COOLDOWN
            ));
        }
    }

    // ============================================================
    //  D. 通用「伤害池 / 恢复池 / 源清洗」状态收集器
    // ============================================================

    private static void collectPoolStatuses(Player player, long gameTime, List<StatusEntry> out) {
        PoolSyncData poolSync = PoolSyncData.getClient();
        float maxHp = Math.max(1.0f, player.getMaxHealth());
        float dmgPool = poolSync.damagePool();
        float healPool = poolSync.healPool();

        if (dmgPool > 0.05f) {
            boolean critical = dmgPool >= player.getHealth();
            out.add(new StatusEntry(
                    "pool_damage",
                    critical ? Category.BURST : Category.COOLDOWN,
                    Component.translatable("hud.tprt.destiny.pool_damage"),
                    String.format("%.1f", dmgPool),
                    0,
                    Mth.clamp(dmgPool / maxHp, 0.05f, 1.0f),
                    critical ? COLOR_CRIMSON : COLOR_POOL_AMBER
            ));
        }

        if (healPool > 0.05f) {
            out.add(new StatusEntry(
                    "pool_heal",
                    Category.BUFF,
                    Component.translatable("hud.tprt.destiny.pool_heal"),
                    String.format("%.1f", healPool),
                    0,
                    Mth.clamp(healPool / maxHp, 0.05f, 1.0f),
                    COLOR_POOL_HEAL
            ));
        }

        if (poolSync.active() && dmgPool <= 0.05f && healPool <= 0.05f) {
            out.add(new StatusEntry(
                    "pool_sanitize",
                    Category.BUFF,
                    Component.translatable("hud.tprt.destiny.pool_sanitize"),
                    null,
                    0,
                    1.0f,
                    COLOR_POOL_SANITIZE
            ));
        }
    }

    // ============================================================
    //  工具方法: 槽位扫描与格式化
    // ============================================================

    private static ItemStack findHeldStackWithModifier(Player player, ModifierId id) {
        ItemStack main = player.getMainHandItem();
        if (hasModifier(main, id)) return main;
        ItemStack off = player.getOffhandItem();
        if (hasModifier(off, id)) return off;
        return ItemStack.EMPTY;
    }

    private static ItemStack findHotbarOrHandStackWithModifier(Player player, ModifierId id) {
        ItemStack held = findHeldStackWithModifier(player, id);
        if (!held.isEmpty()) return held;
        Inventory inv = player.getInventory();
        for (int i = 0; i < Inventory.getSelectionSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (hasModifier(stack, id)) return stack;
        }
        return ItemStack.EMPTY;
    }

    private static boolean hasModifier(ItemStack stack, ModifierId id) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IModifiable) || !ToolStack.isInitialized(stack)) {
            return false;
        }
        ToolStack tool = ToolStack.from(stack);
        return tool.getModifierLevel(id) > 0;
    }
}
