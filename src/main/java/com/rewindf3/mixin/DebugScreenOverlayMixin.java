package com.rewindf3.mixin;

import com.rewindf3.RewindF3Displayer;
import com.rewindf3.RewindF3Entries;
import com.google.common.base.Strings;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.components.debug.DebugColumn;
import net.minecraft.client.gui.components.debug.DebugCustomRenderer;
import net.minecraft.client.gui.components.debug.DebugFact;
import net.minecraft.client.gui.components.debug.DebugGroup;
import net.minecraft.client.gui.components.debug.DebugGroups;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debugchart.BandwidthDebugChart;
import net.minecraft.client.gui.components.debugchart.FpsDebugChart;
import net.minecraft.client.gui.components.debugchart.PingDebugChart;
import net.minecraft.client.gui.components.debugchart.ProfilerPieChart;
import net.minecraft.client.gui.components.debugchart.TpsDebugChart;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.progress.ChunkLoadStatusView;
import net.minecraft.util.debugchart.LocalSampleLogger;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.util.profiling.Zone;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DebugScreenOverlay.class)
public abstract class DebugScreenOverlayMixin {
    @Unique
    private static final int REWIND_MARGIN_LEFT = 2;
    @Unique
    private static final int REWIND_MARGIN_RIGHT = 2;
    @Unique
    private static final int REWIND_MARGIN_TOP = 2;
    @Unique
    private static final int REWIND_LINE_HEIGHT = 9;
    @Unique
    private static final int REWIND_BG_COLOR = -1873784752; // 0x90505050
    @Unique
    private static final int REWIND_TEXT_COLOR = -2039584;  // 0xFFE0E0E0

    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private Font font;
    @Shadow private @Nullable ChunkPos lastPos;
    @Shadow private boolean renderProfilerChart;
    @Shadow private boolean renderFpsCharts;
    @Shadow private boolean renderNetworkCharts;
    @Shadow @Final private LocalSampleLogger tickTimeLogger;
    @Shadow @Final private FpsDebugChart fpsChart;
    @Shadow @Final private TpsDebugChart tpsChart;
    @Shadow @Final private PingDebugChart pingChart;
    @Shadow @Final private BandwidthDebugChart bandwidthChart;
    @Shadow @Final private ProfilerPieChart profilerPieChart;

    @Shadow public abstract void clearChunkCache();
    @Shadow protected abstract @Nullable Level getLevel();
    @Shadow protected abstract @Nullable LevelChunk getClientChunk();
    @Shadow protected abstract @Nullable LevelChunk getServerChunk();
    @Shadow public abstract boolean showFpsCharts();
    @Shadow public abstract boolean showNetworkCharts();
    @Shadow public abstract boolean showLightmapTexture();

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void rewindf3$extractRenderState263(final GuiGraphicsExtractor graphics, final CallbackInfo ci) {
        ci.cancel();

        Options options = this.minecraft.options;
        if (!this.minecraft.isGameLoadFinished() || (this.minecraft.gui.hud.isHidden() && this.minecraft.gui.screen() == null)) {
            return;
        }

        Collection<ResourceKey<DebugScreenEntry>> visibleEntries = this.minecraft.debugEntries.getCurrentlyEnabled();
        if (visibleEntries.isEmpty()) {
            return;
        }

        graphics.nextStratum();
        ProfilerFiller profiler = Profiler.get();
        profiler.push("debug");

        ChunkPos chunkPos;
        if (this.minecraft.getCameraEntity() != null && this.minecraft.level != null) {
            BlockPos feetPos = this.minecraft.getCameraEntity().blockPosition();
            chunkPos = ChunkPos.containing(feetPos);
        } else {
            chunkPos = null;
        }

        if (!Objects.equals(this.lastPos, chunkPos)) {
            this.lastPos = chunkPos;
            this.clearChunkCache();
        }

        final List<String> leftLines = new ArrayList<>();
        final List<String> rightLines = new ArrayList<>();
        final Map<Identifier, Collection<String>> groups = new LinkedHashMap<>();
        final List<String> regularLines = new ArrayList<>();
        final List<DebugCustomRenderer> extraCustomRenderers = new ArrayList<>();

        RewindF3Displayer rewindDisplayer = new RewindF3Displayer() {
            @Override
            public void addPriorityLine(final String line) {
                if (leftLines.size() > rightLines.size()) {
                    rightLines.add(line);
                } else {
                    leftLines.add(line);
                }
            }

            @Override
            public void addLine(final String line) {
                regularLines.add(line);
            }

            @Override
            public void addToGroup(final Identifier group, final Collection<String> lines) {
                groups.computeIfAbsent(group, k -> new ArrayList<>()).addAll(lines);
            }

            @Override
            public void addToGroup(final Identifier group, final String line) {
                groups.computeIfAbsent(group, k -> new ArrayList<>()).add(line);
            }
        };

        // Bridge for unchanged entries (GAME_VERSION, FPS), 26.4-only entries, and third-party modded entries
        DebugScreenDisplayer bridgeDisplayer = new DebugScreenDisplayer() {
            @Override
            public void addPriorityLine(final String line) {
                rewindDisplayer.addPriorityLine(line);
            }

            @Override
            public void addToGroup(final DebugGroup group, final Collection<String> lines) {
                if (group == DebugGroups.MISC) {
                    regularLines.addAll(lines);
                } else {
                    rewindDisplayer.addToGroup(groupToId(group), lines);
                }
            }

            @Override
            public void addToGroup(final DebugGroup group, final String line) {
                if (group == DebugGroups.MISC) {
                    regularLines.add(line);
                } else {
                    rewindDisplayer.addToGroup(groupToId(group), line);
                }
            }

            @Override
            public void addFactToGroup(final DebugGroup group, final String name, final Consumer<DebugFact> builder) {
                DebugFact fact = new DebugFact();
                builder.accept(fact);
                String line = name + ": " + fact.result().getString();
                if (group == DebugGroups.MISC) {
                    regularLines.add(line);
                } else {
                    rewindDisplayer.addToGroup(groupToId(group), line);
                }
            }

            @Override
            public void addToGroup(final DebugGroup group, final DebugCustomRenderer customRenderer) {
                extraCustomRenderers.add(customRenderer);
            }
        };

        Level level = this.getLevel();
        LevelChunk clientChunk = this.getClientChunk();
        LevelChunk serverChunk = this.getServerChunk();

        for (ResourceKey<DebugScreenEntry> id : visibleEntries) {
            // Handled below in exact 26.3 screen positions (bottom-right lightmap / center chunk map)
            if (id.equals(DebugScreenEntries.LIGHTMAP_TEXTURE) || id.equals(DebugScreenEntries.CHUNK_LOAD_STATUS)) {
                continue;
            }
            RewindF3Entries.RewindF3Entry rewindEntry = RewindF3Entries.get(id);
            if (rewindEntry != null) {
                rewindEntry.display(rewindDisplayer, level, clientChunk, serverChunk);
            } else {
                DebugScreenEntry entry = BuiltInClientRegistries.DEBUG_SCREEN_ENTRY.getValue(id);
                if (entry != null) {
                    entry.display(bridgeDisplayer, level, clientChunk, serverChunk);
                }
            }
        }

        // Exact 26.3 column splitting logic
        if (!leftLines.isEmpty()) {
            leftLines.add("");
        }
        if (!rightLines.isEmpty()) {
            rightLines.add("");
        }

        if (!regularLines.isEmpty()) {
            int mid = (regularLines.size() + 1) / 2;
            leftLines.addAll(regularLines.subList(0, mid));
            rightLines.addAll(regularLines.subList(mid, regularLines.size()));
            leftLines.add("");
            if (mid < regularLines.size()) {
                rightLines.add("");
            }
        }

        List<Collection<String>> finalGroups = new ArrayList<>(groups.values());
        if (!finalGroups.isEmpty()) {
            int mid = (finalGroups.size() + 1) / 2;
            for (int i = 0; i < finalGroups.size(); i++) {
                Collection<String> lines = finalGroups.get(i);
                if (!lines.isEmpty()) {
                    if (i < mid) {
                        leftLines.addAll(lines);
                        leftLines.add("");
                    } else {
                        rightLines.addAll(lines);
                        rightLines.add("");
                    }
                }
            }
        }

        if (this.minecraft.debugEntries.isOverlayVisible()) {
            leftLines.add("");
            boolean hasServer = this.minecraft.getSingleplayerServer() != null;
            KeyMapping keyDebugModifier = options.keyDebugModifier;
            leftLines.add(
                    "Debug charts: "
                            + rewindFormatChart(keyDebugModifier, options.keyDebugPofilingChart, "Profiler", this.renderProfilerChart)
                            + "; "
                            + rewindFormatChart(keyDebugModifier, options.keyDebugFpsCharts, hasServer ? "fps + tps" : "fps", this.renderFpsCharts)
                            + ";"
            );
            leftLines.add(
                    rewindFormatChart(
                            keyDebugModifier,
                            options.keyDebugNetworkCharts,
                            !this.minecraft.isLocalServer() ? "Bandwidth + Ping" : "Ping",
                            this.renderNetworkCharts
                    )
                            + "; "
                            + rewindFormatChart(keyDebugModifier, options.keyDebugLightmapTexture, "Lightmap", this.showLightmapTexture())
            );
            leftLines.add("To edit: press " + rewindFormatKeybind(keyDebugModifier, options.keyDebugDebugOptions));
        }

        Window window = this.minecraft.getWindow();
        int standardGuiScale = window.getGuiScale();
        int newScale = this.minecraft.options.debugGuiScale().get();
        if (newScale == -1) {
            newScale = standardGuiScale;
        } else if (newScale == 0) {
            int maxGuiScale = window.calculateScale(0, this.minecraft.isEnforceUnicode());
            newScale = maxGuiScale / 2;
        } else {
            newScale = window.calculateScale(newScale, this.minecraft.isEnforceUnicode());
        }

        graphics.pose().pushMatrix();
        int scaledScreenHeight;
        int scaledScreenWidth;
        if (newScale < standardGuiScale && newScale > 0) {
            graphics.pose().scale((float) newScale / standardGuiScale, (float) newScale / standardGuiScale);
            scaledScreenWidth = window.getWidth() / newScale;
            scaledScreenHeight = window.getHeight() / newScale;
        } else {
            scaledScreenWidth = graphics.guiWidth();
            scaledScreenHeight = graphics.guiHeight();
        }

        this.rewindExtractLines(graphics, leftLines, true, scaledScreenWidth);
        this.rewindExtractLines(graphics, rightLines, false, scaledScreenWidth);

        // Render any extra 26.4-only custom renderers (e.g., chunk_section_status or environment_attribute swatches) cleanly below right column
        if (!extraCustomRenderers.isEmpty()) {
            int customY = REWIND_MARGIN_TOP + rightLines.size() * REWIND_LINE_HEIGHT;
            for (DebugCustomRenderer renderer : extraCustomRenderers) {
                int w = renderer.width(0);
                int h = renderer.height();
                int x = scaledScreenWidth - REWIND_MARGIN_RIGHT - w;
                graphics.fill(x - 1, customY - 1, x + w + 1, customY + h - (h == REWIND_LINE_HEIGHT ? 1 : 0), REWIND_BG_COLOR);
                renderer.extract(graphics, x, customY, DebugColumn.Side.RIGHT);
                customY += h;
            }
        }

        graphics.nextStratum();
        this.profilerPieChart.setBottomOffset(10);
        if (this.showFpsCharts()) {
            int maxWidth = scaledScreenWidth / 2;
            this.fpsChart.extractRenderState(graphics, 0, this.fpsChart.getWidth(maxWidth), scaledScreenHeight);
            if (this.tickTimeLogger.size() > 0) {
                int width = this.tpsChart.getWidth(maxWidth);
                this.tpsChart.extractRenderState(graphics, scaledScreenWidth - width, width, scaledScreenHeight);
            }
            this.profilerPieChart.setBottomOffset(this.tpsChart.getFullHeight());
        }

        if (this.showNetworkCharts() && this.minecraft.getConnection() != null) {
            int maxWidth = scaledScreenWidth / 2;
            if (!this.minecraft.isLocalServer()) {
                this.bandwidthChart.extractRenderState(graphics, 0, this.bandwidthChart.getWidth(maxWidth), scaledScreenHeight);
            }
            int width = this.pingChart.getWidth(maxWidth);
            this.pingChart.extractRenderState(graphics, scaledScreenWidth - width, width, scaledScreenHeight);
            this.profilerPieChart.setBottomOffset(this.pingChart.getFullHeight());
        }

        // Exact 26.3 bottom-right lightmap texture overlay
        if (this.showLightmapTexture()) {
            GpuTextureView lightmapTextureView = this.minecraft.gameRenderer.levelLightmap();
            int displaySize = 64;
            int x = scaledScreenWidth - displaySize - REWIND_MARGIN_RIGHT;
            int y = scaledScreenHeight - displaySize - 2;
            graphics.fill(x - 1, y - 1, x + displaySize + 1, y + displaySize + 1, -16777216);
            graphics.blit(
                    lightmapTextureView,
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST),
                    x,
                    y,
                    x + displaySize,
                    y + displaySize,
                    0.0F,
                    1.0F,
                    1.0F,
                    0.0F
            );
        }

        // Exact 26.3 center-screen chunk load status visualizer
        if (this.minecraft.debugEntries.isCurrentlyEnabled(DebugScreenEntries.VISUALIZE_CHUNKS_ON_SERVER)
                || this.minecraft.debugEntries.isCurrentlyEnabled(DebugScreenEntries.CHUNK_LOAD_STATUS)) {
            IntegratedServer singleplayerServer = this.minecraft.getSingleplayerServer();
            if (singleplayerServer != null && this.minecraft.player != null) {
                ChunkLoadStatusView statusView = singleplayerServer.createChunkLoadStatusView(16 + ChunkLevel.RADIUS_AROUND_FULL_CHUNK);
                statusView.moveTo(this.minecraft.player.level().dimension(), this.minecraft.player.chunkPosition());
                LevelLoadingScreen.extractChunksForRendering(graphics, scaledScreenWidth / 2, scaledScreenHeight / 2, 4, 1, statusView, false);
            }
        }

        try (Zone ignored = profiler.zone("profilerPie")) {
            this.profilerPieChart.extractRenderState(graphics, scaledScreenWidth, scaledScreenHeight);
        }

        graphics.pose().popMatrix();
        profiler.pop();
    }

    @Unique
    private void rewindExtractLines(final GuiGraphicsExtractor graphics, final List<String> lines, final boolean alignLeft, final int scaledScreenWidth) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!Strings.isNullOrEmpty(line)) {
                int width = this.font.width(line);
                int left = alignLeft ? REWIND_MARGIN_LEFT : scaledScreenWidth - REWIND_MARGIN_RIGHT - width;
                int top = REWIND_MARGIN_TOP + REWIND_LINE_HEIGHT * i;
                graphics.fill(left - 1, top - 1, left + width + 1, top + REWIND_LINE_HEIGHT - 1, REWIND_BG_COLOR);
            }
        }

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!Strings.isNullOrEmpty(line)) {
                int width = this.font.width(line);
                int left = alignLeft ? REWIND_MARGIN_LEFT : scaledScreenWidth - REWIND_MARGIN_RIGHT - width;
                int top = REWIND_MARGIN_TOP + REWIND_LINE_HEIGHT * i;
                graphics.text(this.font, line, left, top, REWIND_TEXT_COLOR, false);
            }
        }
    }

    @Unique
    private static Identifier groupToId(final DebugGroup group) {
        String raw = group.title().getString().toLowerCase().replaceAll("[^a-z0-9_.-]+", "_");
        if (raw.isEmpty()) {
            raw = "group_" + System.identityHashCode(group);
        }
        return Identifier.withDefaultNamespace(raw);
    }

    @Unique
    private static String rewindFormatChart(final KeyMapping keyDebugModifier, final KeyMapping keybind, final String name, final boolean status) {
        return rewindFormatKeybind(keyDebugModifier, keybind) + " " + name + " " + (status ? "visible" : "hidden");
    }

    @Unique
    private static String rewindFormatKeybind(final KeyMapping keyDebugModifier, final KeyMapping keybind) {
        return "["
                + (keyDebugModifier.isUnbound() ? "" : keyDebugModifier.getTranslatedKeyMessage().getString() + "+")
                + keybind.getTranslatedKeyMessage().getString()
                + "]";
    }
}
