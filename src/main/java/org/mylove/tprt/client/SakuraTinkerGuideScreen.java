package org.mylove.tprt.client;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.mylove.tprt.client.SakuraTinkerGuideHelper.ModuleStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * First-launch optional companion guide screen for the 4-part SakuraTinker mod suite.
 * Never downloads binaries or edits mods/ automatically; lets players inspect installed status
 * and explicitly open official CurseForge project pages or skip / silence permanently.
 */
public class SakuraTinkerGuideScreen extends Screen {

    private static final int ROW_HEIGHT = 36;
    private static final int ACTION_BUTTON_WIDTH = 86;

    private final Screen parentScreen;
    private final List<ModuleStatus> statuses;

    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int rowsTop;

    private MultiLineLabel subtitleLabel = MultiLineLabel.EMPTY;
    private MultiLineLabel footerNoteLabel = MultiLineLabel.EMPTY;

    public SakuraTinkerGuideScreen(Screen parentScreen, List<ModuleStatus> statuses) {
        super(Component.translatable("gui.tprt.sakura_guide.title"));
        this.parentScreen = parentScreen;
        this.statuses = List.copyOf(statuses);
    }

    @Override
    protected void init() {
        this.panelWidth = Math.min(476, this.width - 24);
        int textMaxWidth = this.panelWidth - 28;

        this.subtitleLabel = MultiLineLabel.create(
                this.font,
                Component.translatable("gui.tprt.sakura_guide.subtitle"),
                textMaxWidth
        );
        this.footerNoteLabel = MultiLineLabel.create(
                this.font,
                Component.translatable("gui.tprt.sakura_guide.note"),
                textMaxWidth
        );

        int subtitleLines = Math.max(1, this.subtitleLabel.getLineCount());
        int noteLines = Math.max(1, this.footerNoteLabel.getLineCount());

        int headerHeight = 28 + subtitleLines * 11 + 8;
        int listHeight = this.statuses.size() * ROW_HEIGHT;
        int footerHeight = noteLines * 11 + 38;
        this.panelHeight = Math.min(this.height - 16, headerHeight + listHeight + footerHeight);
        this.panelLeft = (this.width - this.panelWidth) / 2;
        this.panelTop = Math.max(8, (this.height - this.panelHeight) / 2);
        this.rowsTop = this.panelTop + headerHeight;

        int rightEdge = this.panelLeft + this.panelWidth - 14;
        for (int i = 0; i < this.statuses.size(); i++) {
            ModuleStatus status = this.statuses.get(i);
            int rowY = this.rowsTop + i * ROW_HEIGHT;
            Button openBtn = Button.builder(
                            Component.translatable(status.loaded()
                                    ? "gui.tprt.sakura_guide.btn.installed"
                                    : "gui.tprt.sakura_guide.btn.open_page"),
                            ConfirmLinkScreen.confirmLink(status.resolvedUrl(), this, true)
                    )
                    .bounds(rightEdge - ACTION_BUTTON_WIDTH, rowY + 6, ACTION_BUTTON_WIDTH, 20)
                    .build();
            openBtn.active = !status.loaded();
            this.addRenderableWidget(openBtn);
        }

        int bottomY = this.panelTop + this.panelHeight - 28;
        int gap = 6;
        int btnWidth = (this.panelWidth - 28 - gap * 2) / 3;
        int btnX1 = this.panelLeft + 14;
        int btnX2 = btnX1 + btnWidth + gap;
        int btnX3 = btnX2 + btnWidth + gap;

        int missingCount = SakuraTinkerGuideHelper.countMissingModules(this.statuses);
        Button openAllBtn = Button.builder(
                        Component.translatable("gui.tprt.sakura_guide.btn.open_all_missing", missingCount),
                        btn -> confirmOpenAllMissing()
                )
                .bounds(btnX1, bottomY, btnWidth, 20)
                .build();
        openAllBtn.active = missingCount > 0;
        this.addRenderableWidget(openAllBtn);

        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.tprt.sakura_guide.btn.skip"),
                        btn -> closeToParent()
                )
                .bounds(btnX2, bottomY, btnWidth, 20)
                .build());

        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.tprt.sakura_guide.btn.dont_show_again"),
                        btn -> {
                            TprtClientConfig.setShowSakuraGuide(false);
                            closeToParent();
                        }
                )
                .bounds(btnX3, bottomY, btnWidth, 20)
                .build());
    }

    private void confirmOpenAllMissing() {
        List<String> urls = new ArrayList<>();
        for (ModuleStatus status : this.statuses) {
            if (!status.loaded()) {
                urls.add(status.resolvedUrl());
            }
        }
        if (urls.isEmpty() || this.minecraft == null) {
            return;
        }
        this.minecraft.setScreen(new ConfirmScreen(
                confirmed -> {
                    if (confirmed) {
                        for (String url : urls) {
                            Util.getPlatform().openUri(url);
                        }
                    }
                    if (this.minecraft != null) {
                        this.minecraft.setScreen(this);
                    }
                },
                Component.translatable("gui.tprt.sakura_guide.confirm_all.title"),
                Component.translatable("gui.tprt.sakura_guide.confirm_all.body", urls.size()),
                Component.translatable("gui.tprt.sakura_guide.confirm_all.yes"),
                CommonComponents.GUI_CANCEL
        ));
    }

    private void closeToParent() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parentScreen);
        }
    }

    @Override
    public void onClose() {
        closeToParent();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);

        // Panel backdrop + thin border
        int left = this.panelLeft;
        int top = this.panelTop;
        int right = left + this.panelWidth;
        int bottom = top + this.panelHeight;
        graphics.fill(left, top, right, bottom, 0xCC141418);
        graphics.fill(left, top, right, top + 1, 0xFF6E5A7E);
        graphics.fill(left, bottom - 1, right, bottom, 0xFF6E5A7E);
        graphics.fill(left, top, left + 1, bottom, 0xFF6E5A7E);
        graphics.fill(right - 1, top, right, bottom, 0xFF6E5A7E);

        graphics.drawCenteredString(this.font, this.title, this.width / 2, top + 10, 0xFFF3D5E6);
        this.subtitleLabel.renderCentered(graphics, this.width / 2, top + 26, 11, 0xFFD0D0D8);

        int badgeRight = right - 14 - ACTION_BUTTON_WIDTH - 8;
        for (int i = 0; i < this.statuses.size(); i++) {
            ModuleStatus status = this.statuses.get(i);
            int rowY = this.rowsTop + i * ROW_HEIGHT;
            int rowBg = (i % 2 == 0) ? 0x55202028 : 0x33181820;
            graphics.fill(left + 12, rowY + 1, right - 12, rowY + ROW_HEIGHT - 2, rowBg);

            Component nameComp = Component.translatable(status.info().titleKey());
            Component hintComp = Component.translatable(status.info().hintKey());
            graphics.drawString(this.font, nameComp, left + 18, rowY + 5, 0xFFFFFFFF);
            graphics.drawString(this.font, hintComp, left + 18, rowY + 17, 0xFFA5A5B2);

            Component statusBadge = Component.translatable(
                    status.loaded() ? "gui.tprt.sakura_guide.status.loaded" : "gui.tprt.sakura_guide.status.missing"
            );
            int badgeColor = status.loaded() ? 0xFF55FF77 : 0xFFFFB84D;
            int badgeWidth = this.font.width(statusBadge);
            graphics.drawString(this.font, statusBadge, badgeRight - badgeWidth, rowY + 11, badgeColor);
        }

        int noteY = this.rowsTop + this.statuses.size() * ROW_HEIGHT + 6;
        this.footerNoteLabel.renderCentered(graphics, this.width / 2, noteY, 11, 0xFF9E9EAB);

        super.render(graphics, mouseX, mouseY, partialTick);
    }
}
