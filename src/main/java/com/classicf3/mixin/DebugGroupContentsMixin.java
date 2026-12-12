package com.classicf3.mixin;

import com.google.common.base.Strings;
import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugColumn;
import net.minecraft.client.gui.components.debug.DebugCustomRenderer;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugGroupContents;
import net.minecraft.client.gui.components.debug.DebugGroups;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DebugGroupContents.class)
public abstract class DebugGroupContentsMixin {
    @Unique
    private static final int CLASSIC_MARGIN = 2;
    @Unique
    private static final int CLASSIC_LINE_HEIGHT = 9;
    @Unique
    private static final int CLASSIC_BG_COLOR = -1873784752; // 0x90505050
    @Unique
    private static final int CLASSIC_TEXT_COLOR = -2039584;  // 0xFFE0E0E0

    @Shadow
    @Final
    private DebugGroup group;

    @Shadow
    @Final
    private List<String> lines;

    @Shadow
    @Final
    private List<Pair<String, Component>> facts;

    @Shadow
    @Final
    private List<DebugCustomRenderer> customRenderers;

    @Inject(method = "extract", at = @At("HEAD"), cancellable = true)
    private void classicf3$extractClassicStyle(
            final GuiGraphicsExtractor graphics,
            final int top,
            final Font font,
            final DebugColumn.Side side,
            final int scaledScreenWidth,
            final CallbackInfoReturnable<Rect2i> cir
    ) {
        final boolean alignLeft = side == DebugColumn.Side.LEFT;
        final List<String> classicLines = new ArrayList<>(this.facts.size() + this.lines.size() + 1);

        final boolean isLookingAtBlock = this.group == DebugGroups.LOOKING_AT_BLOCK;
        final boolean isLookingAtFluid = this.group == DebugGroups.LOOKING_AT_FLUID;
        final boolean isLookingAtEntity = this.group == DebugGroups.LOOKING_AT_ENTITY;

        if (isLookingAtEntity) {
            classicLines.add(ChatFormatting.UNDERLINE + "Targeted Entity");
        } else if (isLookingAtBlock || isLookingAtFluid) {
            String coords = null;
            for (Pair<String, Component> fact : this.facts) {
                if ("Coordinates".equals(fact.getFirst())) {
                    coords = fact.getSecond().getString();
                    break;
                }
            }
            String label = isLookingAtBlock ? "Targeted Block" : "Targeted Fluid";
            classicLines.add(ChatFormatting.UNDERLINE + (coords != null ? label + ": " + coords : label));
        }

        for (Pair<String, Component> fact : this.facts) {
            String name = fact.getFirst();
            String value = fact.getSecond().getString();
            if ((isLookingAtBlock || isLookingAtFluid) && "Coordinates".equals(name)) {
                continue;
            }
            if ((isLookingAtBlock || isLookingAtFluid || isLookingAtEntity) && "Type".equals(name)) {
                classicLines.add(value);
                continue;
            }
            classicLines.add(name + ": " + value);
        }

        classicLines.addAll(this.lines);

        int maxWidth = 0;

        // Pass 1: per-line tight backgrounds (exact 26.3 DebugScreenOverlay#extractLines style)
        for (int i = 0; i < classicLines.size(); i++) {
            String line = classicLines.get(i);
            if (!Strings.isNullOrEmpty(line)) {
                int width = font.width(line);
                if (width > maxWidth) {
                    maxWidth = width;
                }
                int left = alignLeft ? CLASSIC_MARGIN : scaledScreenWidth - CLASSIC_MARGIN - width;
                int lineTop = top + CLASSIC_LINE_HEIGHT * i;
                graphics.fill(left - 1, lineTop - 1, left + width + 1, lineTop + CLASSIC_LINE_HEIGHT - 1, CLASSIC_BG_COLOR);
            }
        }

        // Pass 2: uniform light-gray unshadowed text
        for (int i = 0; i < classicLines.size(); i++) {
            String line = classicLines.get(i);
            if (!Strings.isNullOrEmpty(line)) {
                int width = font.width(line);
                int left = alignLeft ? CLASSIC_MARGIN : scaledScreenWidth - CLASSIC_MARGIN - width;
                int lineTop = top + CLASSIC_LINE_HEIGHT * i;
                graphics.text(font, line, left, lineTop, CLASSIC_TEXT_COLOR, false);
            }
        }

        int y = top + classicLines.size() * CLASSIC_LINE_HEIGHT;

        // Render any 26.4 custom renderers (lightmap, chunk load/section maps, color swatches) with tight backgrounds
        for (DebugCustomRenderer customRenderer : this.customRenderers) {
            int w = customRenderer.width(0);
            int h = customRenderer.height();
            if (w > maxWidth) {
                maxWidth = w;
            }
            int itemLeft = alignLeft ? CLASSIC_MARGIN : scaledScreenWidth - CLASSIC_MARGIN - w;
            int bgBottom = h == CLASSIC_LINE_HEIGHT ? y + h - 1 : y + h + 1;
            graphics.fill(itemLeft - 1, y - 1, itemLeft + w + 1, bgBottom, CLASSIC_BG_COLOR);
            customRenderer.extract(graphics, itemLeft, y, side);
            y += h;
        }

        int totalHeight = y - top;
        int rectLeft = alignLeft ? CLASSIC_MARGIN : scaledScreenWidth - CLASSIC_MARGIN - maxWidth;
        cir.setReturnValue(new Rect2i(rectLeft, top, maxWidth, totalHeight));
    }
}
