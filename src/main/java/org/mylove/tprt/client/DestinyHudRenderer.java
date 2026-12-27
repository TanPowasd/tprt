package org.mylove.tprt.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import org.mylove.tprt.Modifiers.re.what_do_you_do_at_the_end_of_the_world;
import org.mylove.tprt.client.TprtDestinyHud.Category;
import org.mylove.tprt.client.TprtDestinyHud.StatusEntry;
import org.mylove.tprt.common.chtholly.ChthollySyncData;
import org.mylove.tprt.pool.PoolSyncData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static org.mylove.tprt.client.TprtDestinyHud.*;

/** Render-thread state only. Vitals, screen dimensions, text widths and translations stay live. */
final class DestinyHudRenderer {
    private final Map<String, Long> activeSince = new HashMap<>();
    private final List<String> lastKeys = new ArrayList<>();
    // Eight visible rows, plus the independent top banner. Never retain entities or stacks.
    private final int[] seconds = new int[9];
    private final String[] clocks = new String[9];
    private final int[] values = new int[2];
    private final String[] amounts = new String[2];
    private Locale formatLocale;

    void clear() {
        if (!lastKeys.isEmpty()) {
            activeSince.clear();
            lastKeys.clear();
        }
    }

    private void updateKeys(List<StatusEntry> entries, long now) {
        int count = entries.size();
        if (lastKeys.size() == count) {
            int i = 0;
            while (i < count && Objects.equals(lastKeys.get(i), entries.get(i).key())) i++;
            if (i == count) return;
        }
        // Hidden rows and duplicate keys participate in the original eight-tick flash clock too.
        lastKeys.clear();
        for (StatusEntry entry : entries) {
            lastKeys.add(entry.key());
            activeSince.putIfAbsent(entry.key(), now);
        }
        activeSince.keySet().retainAll(new HashSet<>(lastKeys));
    }

    private void checkLocale() {
        Locale locale = Locale.getDefault(Locale.Category.FORMAT);
        if (!locale.equals(formatLocale)) {
            formatLocale = locale;
            Arrays.fill(clocks, null);
            Arrays.fill(amounts, null);
        }
    }

    private String time(int slot, int totalSeconds) {
        checkLocale();
        int sec = Math.max(0, totalSeconds);
        if (clocks[slot] == null || seconds[slot] != sec) {
            clocks[slot] = String.format(formatLocale, "%d:%02d", sec / 60, sec % 60);
            seconds[slot] = sec;
        }
        return clocks[slot];
    }

    private String tenths(int slot, float value) {
        checkLocale();
        int bits = Float.floatToIntBits(value);
        if (amounts[slot] == null || values[slot] != bits) {
            amounts[slot] = String.format(formatLocale, "%.1f", value);
            values[slot] = bits;
        }
        return amounts[slot];
    }

    // ============================================================
    //  A. 顶部中央《命运2》分段式生命/超载护盾/延迟池状态条
    // ============================================================

    void renderTopDestinyBar(GuiGraphics graphics, Font font, Player player, long gameTime, int screenWidth) {
        ChthollySyncData sync = ChthollySyncData.getClient();
        PoolSyncData poolSync = PoolSyncData.getClient();
        int worldEndLevel = sync.weLevel();
        boolean charmActive = sync.hgActive();
        float genericDmgPool = poolSync.damagePool();
        float genericHealPool = poolSync.healPool();
        boolean poolHudActive = poolSync.active() || genericDmgPool > 0.05f || genericHealPool > 0.05f;

        if (worldEndLevel <= 0 && !charmActive && !poolHudActive) {
            return;
        }

        int wePhase = worldEndLevel > 0 ? Math.max(1, sync.wePhase()) : 1;
        float delayedPool = (worldEndLevel > 0 ? sync.wePoolTenths() / 10.0f : 0.0f) + genericDmgPool;
        int berserkSec = worldEndLevel > 0 ? sync.weBerserkSec() : 0;

        float hgShield = charmActive ? sync.hgShieldTenths() / 10.0f : 0.0f;
        int hgFinaleSec = charmActive ? sync.hgFinaleSec() : 0;
        float overshield = Math.max(hgShield, player.getAbsorptionAmount());

        float maxHp = Math.max(1.0f, player.getMaxHealth());
        float hp = Mth.clamp(player.getHealth(), 0.0f, maxHp);
        float hpRatio = Mth.clamp(hp / maxHp, 0.0f, 1.0f);

        // 记忆锚点/红血临界分界线 (穿戴末日三问时对应第二问锚点血线, 否则为命运2标准 1/3 临界线)
        float anchorRatio = worldEndLevel > 0
                ? what_do_you_do_at_the_end_of_the_world.getSecondQuestionHpRatio(worldEndLevel)
                : 0.33f;

        int barWidth = 172;
        int barHeight = 5;
        int x0 = (screenWidth - barWidth) / 2;
        int y0 = 10;

        // 1) 外框与命运2斜切端帽背景
        graphics.fill(x0 - 2, y0 - 1, x0 + barWidth + 2, y0 + barHeight + 1, 0x90090D14);
        graphics.fill(x0 - 1, y0 - 1, x0 + barWidth + 1, y0, 0x889CC5E8);
        graphics.fill(x0 - 1, y0 + barHeight, x0 + barWidth + 1, y0 + barHeight + 1, 0x66567896);
        // 左右端帽高亮竖线
        graphics.fill(x0 - 2, y0 - 1, x0 - 1, y0 + barHeight + 1, 0xCC9CC5E8);
        graphics.fill(x0 + barWidth + 1, y0 - 1, x0 + barWidth + 2, y0 + barHeight + 1, 0xCC9CC5E8);

        // 2) 主生命条填充
        int hpFillWidth = Math.round(barWidth * hpRatio);
        boolean pulseFast = (gameTime % 10) < 5;
        int hpColor;
        if (wePhase == 3) {
            // 第三问【绯红狂暴】: 绯红脉冲
            hpColor = pulseFast ? 0xFFFF3B5C : 0xFFFF758F;
        } else if (hpRatio <= anchorRatio) {
            // 跌入锚点/红血临界区: 命运2警报红
            hpColor = pulseFast ? 0xFFE63946 : 0xFFC1121F;
        } else {
            // 常规状态: 命运2冷白微青
            hpColor = 0xFFEAF6FF;
        }
        if (hpFillWidth > 0) {
            graphics.fill(x0, y0, x0 + hpFillWidth, y0 + barHeight, hpColor);
            // 顶部 1px 高光边
            graphics.fill(x0, y0, x0 + hpFillWidth, y0 + 1, 0x55FFFFFF);
        }

        // 3) 延迟伤害池预扣段 (画在主条下半部分, 直观展示待结算池量与当前血量的直接水位对比)
        if (delayedPool > 0.05f) {
            float poolRatio = Mth.clamp(delayedPool / maxHp, 0.0f, 1.0f);
            int poolWidth = Math.max(2, Math.round(barWidth * poolRatio));
            int poolColor = (delayedPool >= hp) ? 0xDDFF2A55 : 0xDDFF8C42;
            graphics.fill(x0, y0 + barHeight - 2, x0 + Math.min(barWidth, poolWidth), y0 + barHeight, poolColor);
        }

        // 4) 第二问「记忆锚点」分界刻度竖线
        int splitX = x0 + Math.round(barWidth * anchorRatio);
        int splitColor = (wePhase == 2) ? COLOR_AZURE : 0xAA090D14;
        graphics.fill(splitX, y0 - 1, splitX + 1, y0 + barHeight + 1, splitColor);
        if (wePhase == 2) {
            // 记忆锚点已立时在刻度线顶端绘制一枚小菱形标记
            graphics.fill(splitX - 1, y0 - 3, splitX + 2, y0 - 1, COLOR_AZURE);
        }

        // 5) 上方超载护盾条 (Overshield —— 幸福护盾 / 金心)
        if (overshield > 0.05f) {
            float shieldRatio = Mth.clamp(overshield / maxHp, 0.0f, 1.0f);
            int shieldWidth = Math.max(2, Math.round(barWidth * shieldRatio));
            int osColor = hgFinaleSec > 0 ? COLOR_GOLD : COLOR_AZURE;
            graphics.fill(x0, y0 - 4, x0 + barWidth, y0 - 2, 0x66090D14);
            graphics.fill(x0, y0 - 4, x0 + shieldWidth, y0 - 2, osColor);
        }

        // 5.5) 下方恢复池蓄能条 (Recovery Pool)
        boolean hasHealStrip = genericHealPool > 0.05f;
        if (hasHealStrip) {
            float healRatio = Mth.clamp(genericHealPool / maxHp, 0.0f, 1.0f);
            int healWidth = Math.max(2, Math.round(barWidth * healRatio));
            graphics.fill(x0, y0 + barHeight + 1, x0 + barWidth, y0 + barHeight + 3, 0x66090D14);
            graphics.fill(x0, y0 + barHeight + 1, x0 + healWidth, y0 + barHeight + 3, COLOR_POOL_HEAL);
        }

        // 6) 条下居中微缩状态副标题
        Component bannerText;
        int bannerColor;
        if (wePhase == 3) {
            bannerText = Component.translatable("hud.tprt.destiny.top.phase_3", time(8, berserkSec));
            bannerColor = COLOR_CRIMSON;
        } else if (wePhase == 2) {
            bannerText = delayedPool > 0.05f
                    ? Component.translatable("hud.tprt.destiny.top.phase_2_pool", tenths(0, delayedPool))
                    : Component.translatable("hud.tprt.destiny.top.phase_2");
            bannerColor = COLOR_AZURE;
        } else if (worldEndLevel > 0) {
            bannerText = delayedPool > 0.05f
                    ? Component.translatable("hud.tprt.destiny.top.phase_1_pool", worldEndLevel, tenths(0, delayedPool))
                    : Component.translatable("hud.tprt.destiny.top.phase_1", worldEndLevel);
            bannerColor = 0xFFD0E8FF;
        } else if (hgFinaleSec > 0) {
            bannerText = Component.translatable("hud.tprt.destiny.top.finale", time(8, hgFinaleSec));
            bannerColor = COLOR_GOLD;
        } else if (overshield > 0.05f) {
            bannerText = Component.translatable("hud.tprt.destiny.top.overshield", tenths(0, overshield));
            bannerColor = COLOR_AZURE;
        } else if (genericDmgPool > 0.05f && genericHealPool > 0.05f) {
            bannerText = Component.translatable("hud.tprt.destiny.top.pools_both",
                    tenths(0, genericDmgPool), tenths(1, genericHealPool));
            bannerColor = COLOR_POOL_SANITIZE;
        } else if (genericDmgPool > 0.05f) {
            bannerText = Component.translatable("hud.tprt.destiny.top.pool_damage", tenths(0, genericDmgPool));
            bannerColor = (genericDmgPool >= hp) ? COLOR_CRIMSON : COLOR_POOL_AMBER;
        } else if (genericHealPool > 0.05f) {
            bannerText = Component.translatable("hud.tprt.destiny.top.pool_heal", tenths(1, genericHealPool));
            bannerColor = COLOR_POOL_HEAL;
        } else if (poolSync.active()) {
            bannerText = Component.translatable("hud.tprt.destiny.top.pool_sanitize");
            bannerColor = COLOR_POOL_SANITIZE;
        } else {
            return;
        }

        graphics.pose().pushPose();
        float scale = 0.85f;
        graphics.pose().scale(scale, scale, 1.0f);
        int textWidth = font.width(bannerText);
        int drawX = Math.round((screenWidth / 2.0f - (textWidth * scale) / 2.0f) / scale);
        int drawY = Math.round((y0 + barHeight + (hasHealStrip ? 5 : 3)) / scale);
        graphics.drawString(font, bannerText, drawX, drawY, bannerColor, true);
        graphics.pose().popPose();
    }

    // ============================================================
    //  B. 屏幕左侧《命运2》纵向状态流 (Left-Side Status Feed)
    // ============================================================

    void renderLeftStatusFeed(GuiGraphics graphics, Font font, List<StatusEntry> entries, long gameTime, int screenHeight) {
        updateKeys(entries, gameTime);

        int baseX = 10;
        int rowHeight = 14;
        int rowGap = 2;
        int maxVisible = Math.min(entries.size(), 8);
        // 置于屏幕左侧偏中下 (经典《命运2》Buff 栏位置)
        int startY = Math.max(46, (screenHeight / 2) - (maxVisible * (rowHeight + rowGap)) / 2 + 12);

        for (int i = 0; i < maxVisible; i++) {
            StatusEntry entry = entries.get(i);
            int y = startY + i * (rowHeight + rowGap);

            long ageTicks = Math.max(0L, gameTime - activeSince.get(entry.key()));
            // 刚触发前 8 ticks 的《命运2》高光扫掠动画
            float flashAlpha = ageTicks < 8L ? (1.0f - ageTicks / 8.0f) : 0.0f;

            String timerStr = entry.remainingSeconds() > 0 ? time(i, entry.remainingSeconds()) : null;
            String badgeStr = entry.badge() != null && !entry.badge().isEmpty() ? entry.badge() : null;

            int titleWidth = font.width(entry.title());
            int badgeWidth = badgeStr != null ? font.width(badgeStr) + 6 : 0;
            int timerPixels = timerStr != null ? font.width(timerStr) : 0;
            int timerWidth = timerStr != null ? timerPixels + 8 : 0;
            int totalWidth = Math.max(118, 18 + titleWidth + badgeWidth + timerWidth + 8);

            // 1) 半透明渐变底条与最左侧 2px 状态色竖条
            int bgColor = entry.category() == Category.BURST ? 0xB01E0D16 : 0x980B1118;
            graphics.fill(baseX, y, baseX + totalWidth, y + rowHeight, bgColor);
            graphics.fill(baseX + totalWidth, y, baseX + totalWidth + 6, y + rowHeight, 0x380B1118);
            graphics.fill(baseX, y, baseX + 2, y + rowHeight, entry.accentColor());

            if (flashAlpha > 0.01f) {
                int flashAlphaInt = Mth.clamp(Math.round(flashAlpha * 110.0f), 0, 255);
                int flashOverlay = (flashAlphaInt << 24) | (entry.accentColor() & 0x00FFFFFF);
                graphics.fill(baseX + 2, y, baseX + totalWidth, y + rowHeight, flashOverlay);
            }

            // 2) 底边 1px 微缩进度条 (心火比例/连击进度/剩余时间进度)
            if (entry.progressRatio() > 0.0f) {
                int progW = Math.round((totalWidth - 2) * Mth.clamp(entry.progressRatio(), 0.0f, 1.0f));
                if (progW > 0) {
                    graphics.fill(baseX + 2, y + rowHeight - 1, baseX + 2 + progW, y + rowHeight, entry.accentColor());
                }
            }

            // 3) 左侧《命运2》几何状态图标 (10x10)
            int iconX = baseX + 4;
            int iconY = y + 2;
            renderDestinyIcon(graphics, iconX, iconY, entry.category(), entry.accentColor());

            // 4) 状态标题文字
            int textX = iconX + 13;
            int textY = y + 3;
            int titleColor = entry.category() == Category.COOLDOWN ? 0xFFCBD5E1 : 0xFFF8FAFC;
            graphics.drawString(font, entry.title(), textX, textY, titleColor, true);

            // 5) 层数 / 数值徽标
            int cursorX = textX + titleWidth + 4;
            if (badgeStr != null) {
                graphics.drawString(font, badgeStr, cursorX, textY, entry.accentColor(), true);
            }

            // 6) 右端对齐的 0:XX 倒计时 (最后 3 秒跳红闪烁)
            if (timerStr != null) {
                int timeX = baseX + totalWidth - timerPixels - 4;
                boolean urgent = entry.remainingSeconds() <= 3 && entry.category() != Category.COOLDOWN;
                int timeColor = urgent
                        ? ((gameTime % 8 < 4) ? 0xFFFF4D6D : 0xFFFFB3C1)
                        : 0xFFE2E8F0;
                graphics.drawString(font, timerStr, timeX, textY, timeColor, true);
            }
        }
    }

    /** 绘制《命运2》风格几何图标 (菱形 ◆ / 爆发上三角 ▲ / 冷却下三角 ▼) */
    private static void renderDestinyIcon(GuiGraphics graphics, int x, int y, Category category, int color) {
        int darkBg = 0xCC070B10;
        graphics.fill(x, y, x + 10, y + 10, darkBg);
        // 外框微光
        int borderColor = (0x88 << 24) | (color & 0x00FFFFFF);
        graphics.fill(x, y, x + 10, y + 1, borderColor);
        graphics.fill(x, y + 9, x + 10, y + 10, borderColor);
        graphics.fill(x, y, x + 1, y + 10, borderColor);
        graphics.fill(x + 9, y, x + 10, y + 10, borderColor);

        int cx = x + 5;
        int cy = y + 5;
        switch (category) {
            case BURST -> {
                // 上三角 ▲ (爆发/觉醒)
                graphics.fill(cx - 1, cy - 3, cx + 1, cy - 2, color);
                graphics.fill(cx - 2, cy - 2, cx + 2, cy, color);
                graphics.fill(cx - 3, cy, cx + 3, cy + 2, color);
            }
            case BUFF -> {
                // 菱形 ◆ (常驻/增益/充能)
                graphics.fill(cx - 1, cy - 3, cx + 1, cy + 3, color);
                graphics.fill(cx - 2, cy - 2, cx + 2, cy + 2, color);
                graphics.fill(cx - 3, cy - 1, cx + 3, cy + 1, color);
            }
            case COOLDOWN -> {
                // 下三角 ▼ (冷却/调息/延迟池)
                graphics.fill(cx - 3, cy - 2, cx + 3, cy, color);
                graphics.fill(cx - 2, cy, cx + 2, cy + 2, color);
                graphics.fill(cx - 1, cy + 2, cx + 1, cy + 3, color);
            }
        }
    }
}
