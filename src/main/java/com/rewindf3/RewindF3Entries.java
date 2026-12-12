package com.rewindf3;

import com.google.common.collect.Maps;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceType;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.gui.components.debug.DebugFact;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.TypedInstance;
import net.minecraft.network.Connection;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.ServerTickRateManager;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.clock.ClockManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.timeline.Timeline;
import net.minecraft.world.timeline.Timelines;
import org.jspecify.annotations.Nullable;
import net.minecraft.client.gui.components.debug.DebugEntrySystemSpecs;

public final class RewindF3Entries {
    @FunctionalInterface
    public interface RewindF3Entry {
        void display(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk);
    }

    private static final Identifier GROUP_POSITION = Identifier.withDefaultNamespace("position");
    private static final Identifier GROUP_MEMORY = Identifier.withDefaultNamespace("memory");
    private static final Identifier GROUP_SYSTEM = Identifier.withDefaultNamespace("system");
    private static final Identifier GROUP_LOOKING_AT_BLOCK = Identifier.withDefaultNamespace("looking_at_block");
    private static final Identifier GROUP_LOOKING_AT_FLUID = Identifier.withDefaultNamespace("looking_at_fluid");
    private static final Identifier GROUP_LOOKING_AT_ENTITY = Identifier.withDefaultNamespace("looking_at_entity");
    private static final Identifier GROUP_CHUNK_GENERATION = Identifier.withDefaultNamespace("chunk_generation");
    private static final Identifier GROUP_HEIGHTMAPS = Identifier.withDefaultNamespace("heightmaps");
    private static final Identifier GROUP_LIGHT = Identifier.withDefaultNamespace("light");
    private static final Identifier GROUP_BIOME = Identifier.withDefaultNamespace("biome");

    private static final Map<Heightmap.Types, String> HEIGHTMAP_NAMES = Maps.newEnumMap(
            Map.of(
                    Heightmap.Types.WORLD_SURFACE_WG, "SW",
                    Heightmap.Types.WORLD_SURFACE, "S",
                    Heightmap.Types.OCEAN_FLOOR_WG, "OW",
                    Heightmap.Types.OCEAN_FLOOR, "O",
                    Heightmap.Types.MOTION_BLOCKING, "M",
                    Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, "ML"
            )
    );

    private static final Map<ResourceKey<DebugScreenEntry>, RewindF3Entry> ENTRIES = new HashMap<>();
    private static final MemoryMXBean MEMORY_BEAN = ManagementFactory.getMemoryMXBean();
    private static final AllocationRateCalculator ALLOCATION_RATE = new AllocationRateCalculator();
    private static final List<String> CHUNK_GEN_CACHE = new ArrayList<>();
    private static @Nullable BlockPos chunkGenLastPos = null;

    static {
        ENTRIES.put(DebugScreenEntries.TPS, RewindF3Entries::displayTps);
        ENTRIES.put(DebugScreenEntries.MEMORY, RewindF3Entries::displayMemory);
        ENTRIES.put(DebugScreenEntries.DETAILED_MEMORY, RewindF3Entries::displayDetailedMemory);
        ENTRIES.put(DebugScreenEntries.SYSTEM_SPECS, RewindF3Entries::displaySystemSpecs);
        ENTRIES.put(DebugScreenEntries.LOOKING_AT_BLOCK_STATE, RewindF3Entries::displayLookingAtBlockState);
        ENTRIES.put(DebugScreenEntries.LOOKING_AT_BLOCK_TAGS, RewindF3Entries::displayLookingAtBlockTags);
        ENTRIES.put(DebugScreenEntries.LOOKING_AT_FLUID_STATE, RewindF3Entries::displayLookingAtFluidState);
        ENTRIES.put(DebugScreenEntries.LOOKING_AT_FLUID_TAGS, RewindF3Entries::displayLookingAtFluidTags);
        ENTRIES.put(DebugScreenEntries.LOOKING_AT_ENTITY, RewindF3Entries::displayLookingAtEntity);
        ENTRIES.put(DebugScreenEntries.LOOKING_AT_ENTITY_TAGS, RewindF3Entries::displayLookingAtEntityTags);
        ENTRIES.put(DebugScreenEntries.CHUNK_RENDER_STATS, RewindF3Entries::displayChunkRenderStats);
        ENTRIES.put(DebugScreenEntries.CHUNK_GENERATION_STATS, RewindF3Entries::displayChunkGeneration);
        ENTRIES.put(DebugScreenEntries.CHUNK_SOURCE_STATS, RewindF3Entries::displayChunkSourceStats);
        ENTRIES.put(DebugScreenEntries.ENTITY_RENDER_STATS, RewindF3Entries::displayEntityRenderStats);
        ENTRIES.put(DebugScreenEntries.PARTICLE_RENDER_STATS, RewindF3Entries::displayParticleRenderStats);
        ENTRIES.put(DebugScreenEntries.PLAYER_POSITION, RewindF3Entries::displayPosition);
        ENTRIES.put(DebugScreenEntries.PLAYER_SECTION_POSITION, RewindF3Entries::displaySectionPosition);
        ENTRIES.put(DebugScreenEntries.PLAYER_SPEED, RewindF3Entries::displayPlayerSpeed);
        ENTRIES.put(DebugScreenEntries.LIGHT_LEVELS, RewindF3Entries::displayLight);
        ENTRIES.put(DebugScreenEntries.HEIGHTMAP, RewindF3Entries::displayHeightmap);
        ENTRIES.put(DebugScreenEntries.BIOME, RewindF3Entries::displayBiome);
        ENTRIES.put(DebugScreenEntries.LOCAL_DIFFICULTY, RewindF3Entries::displayLocalDifficulty);
        ENTRIES.put(DebugScreenEntries.DAY_COUNT, RewindF3Entries::displayDayCount);
        ENTRIES.put(DebugScreenEntries.ENTITY_SPAWN_COUNTS, RewindF3Entries::displaySpawnCounts);
        ENTRIES.put(DebugScreenEntries.SOUND_MOOD, RewindF3Entries::displaySoundMood);
        ENTRIES.put(DebugScreenEntries.SOUND_CACHE, RewindF3Entries::displaySoundCache);
        ENTRIES.put(DebugScreenEntries.POST_EFFECTS, RewindF3Entries::displayPostEffects);
        ENTRIES.put(DebugScreenEntries.GPU_UTILIZATION, RewindF3Entries::displayGpuUtilization);
        ENTRIES.put(DebugScreenEntries.SIMPLE_PERFORMANCE_IMPACTORS, RewindF3Entries::displaySimplePerformanceImpactors);
    }

    private RewindF3Entries() {}

    public static @Nullable RewindF3Entry get(final ResourceKey<DebugScreenEntry> key) {
        return ENTRIES.get(key);
    }

    private static void displayTps(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        IntegratedServer server = minecraft.getSingleplayerServer();
        ClientPacketListener connectionListener = minecraft.getConnection();
        if (connectionListener != null && serverOrClientLevel != null) {
            Connection connection = connectionListener.getConnection();
            float averageSentPackets = connection.getAverageSentPackets();
            float averageReceivedPackets = connection.getAverageReceivedPackets();
            TickRateManager tickRateManager = serverOrClientLevel.tickRateManager();
            String runStatus;
            if (tickRateManager.isSteppingForward()) {
                runStatus = " (frozen - stepping)";
            } else if (tickRateManager.isFrozen()) {
                runStatus = " (frozen)";
            } else {
                runStatus = "";
            }

            String tps;
            if (server != null) {
                ServerTickRateManager serverTickRateManager = server.tickRateManager();
                boolean isSprinting = serverTickRateManager.isSprinting();
                if (isSprinting) {
                    runStatus = " (sprinting)";
                }

                String tpsTarget = isSprinting ? "-" : String.format(Locale.ROOT, "%.1f", tickRateManager.millisecondsPerTick());
                tps = String.format(
                        Locale.ROOT,
                        "Integrated server @ %.1f/%s ms%s, %.0f tx, %.0f rx",
                        server.getCurrentSmoothedTickTime(),
                        tpsTarget,
                        runStatus,
                        averageSentPackets,
                        averageReceivedPackets
                );
            } else {
                tps = String.format(
                        Locale.ROOT,
                        "\"%s\" server%s, %.0f tx, %.0f rx",
                        connectionListener.serverBrand(),
                        runStatus,
                        averageSentPackets,
                        averageReceivedPackets
                );
            }

            displayer.addLine(tps);
        }
    }

    private static void displayMemory(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        long max = Runtime.getRuntime().maxMemory();
        long total = Runtime.getRuntime().totalMemory();
        long free = Runtime.getRuntime().freeMemory();
        long used = total - free;
        displayer.addToGroup(
                GROUP_MEMORY,
                List.of(
                        String.format(Locale.ROOT, "Mem: %2d%% %03d/%03dMiB", used * 100L / max, bytesToMebibytes(used), bytesToMebibytes(max)),
                        String.format(Locale.ROOT, "Allocation rate: %03dMiB/s", bytesToMebibytes(ALLOCATION_RATE.bytesAllocatedPerSecond(used))),
                        String.format(Locale.ROOT, "Allocated: %2d%% %03dMiB", total * 100L / max, bytesToMebibytes(total))
                )
        );
    }

    private static void displayDetailedMemory(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        displayer.addToGroup(
                GROUP_MEMORY,
                List.of(
                        printMemoryUsage(MEMORY_BEAN.getHeapMemoryUsage(), "heap"),
                        printMemoryUsage(MEMORY_BEAN.getNonHeapMemoryUsage(), "non-heap")
                )
        );
    }

    private static String printMemoryUsage(MemoryUsage memoryUsage, String type) {
        return String.format(
                Locale.ROOT,
                "Memory (%s): i=%03dMiB u=%03dMiB c=%03dMiB m=%03dMiB",
                type,
                bytesToMebibytes(memoryUsage.getInit()),
                bytesToMebibytes(memoryUsage.getUsed()),
                bytesToMebibytes(memoryUsage.getCommitted()),
                bytesToMebibytes(memoryUsage.getMax())
        );
    }

    private static long bytesToMebibytes(long used) {
        return used / 1024L / 1024L;
    }

    private static String getCpuInfo() {
        return DebugEntrySystemSpecs.getCpuInfo();
    }

    private static void displaySystemSpecs(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        DeviceInfo deviceInfo = RenderSystem.getDevice().getDeviceInfo();
        Window window = Minecraft.getInstance().getWindow();
        displayer.addToGroup(
                GROUP_SYSTEM,
                List.of(
                        String.format(Locale.ROOT, "Java: %s", System.getProperty("java.version")),
                        String.format(Locale.ROOT, "CPU: %s", getCpuInfo()),
                        String.format(Locale.ROOT, "Display: %dx%d (%s)", window.getWidth(), window.getHeight(), deviceInfo.vendorName()),
                        String.format(Locale.ROOT, "Window: %dx%d (%.2fx pixel density)", window.getScreenWidth(), window.getScreenHeight(), window.getPixelDensity()),
                        String.format(Locale.ROOT, "%s%s", deviceInfo.name(), typeName(deviceInfo.type())),
                        String.format(Locale.ROOT, "%s %s", deviceInfo.backendName(), firstLine(deviceInfo.driverInfo()))
                )
        );
    }

    private static String firstLine(String value) {
        return value.lines().findFirst().orElse(value);
    }

    private static String typeName(DeviceType type) {
        return switch (type) {
            case OTHER -> "";
            case INTEGRATED -> " (iGPU)";
            case DISCRETE -> " (dGPU)";
            case VIRTUAL -> " (vGPU)";
            case CPU -> " (software)";
        };
    }

    private static void displayLookingAtBlockState(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity cameraEntity = Minecraft.getInstance().getCameraEntity();
        Level level = SharedConstants.DEBUG_SHOW_SERVER_DEBUG_VALUES ? serverOrClientLevel : Minecraft.getInstance().level;
        if (cameraEntity != null && level != null) {
            HitResult hit = cameraEntity.pick(20.0, 0.0F, false);
            List<String> result = new ArrayList<>();
            if (hit.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = ((BlockHitResult) hit).getBlockPos();
                BlockState state = level.getBlockState(pos);
                result.add(ChatFormatting.UNDERLINE + "Targeted Block: " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
                result.add(state.typeHolder().getRegisteredName());
                addStateProperties(result, state);
            }
            displayer.addToGroup(GROUP_LOOKING_AT_BLOCK, result);
        }
    }

    private static void displayLookingAtBlockTags(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity cameraEntity = Minecraft.getInstance().getCameraEntity();
        Level level = SharedConstants.DEBUG_SHOW_SERVER_DEBUG_VALUES ? serverOrClientLevel : Minecraft.getInstance().level;
        if (cameraEntity != null && level != null) {
            HitResult hit = cameraEntity.pick(20.0, 0.0F, false);
            List<String> result = new ArrayList<>();
            if (hit.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = ((BlockHitResult) hit).getBlockPos();
                addTagEntries(result, level.getBlockState(pos));
            }
            displayer.addToGroup(GROUP_LOOKING_AT_BLOCK, result);
        }
    }

    private static void displayLookingAtFluidState(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity cameraEntity = Minecraft.getInstance().getCameraEntity();
        Level level = SharedConstants.DEBUG_SHOW_SERVER_DEBUG_VALUES ? serverOrClientLevel : Minecraft.getInstance().level;
        if (cameraEntity != null && level != null) {
            HitResult hit = cameraEntity.pick(20.0, 0.0F, true);
            List<String> result = new ArrayList<>();
            if (hit.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = ((BlockHitResult) hit).getBlockPos();
                FluidState state = level.getFluidState(pos);
                result.add(ChatFormatting.UNDERLINE + "Targeted Fluid: " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
                result.add(state.typeHolder().getRegisteredName());
                addStateProperties(result, state);
            }
            displayer.addToGroup(GROUP_LOOKING_AT_FLUID, result);
        }
    }

    private static void displayLookingAtFluidTags(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity cameraEntity = Minecraft.getInstance().getCameraEntity();
        Level level = SharedConstants.DEBUG_SHOW_SERVER_DEBUG_VALUES ? serverOrClientLevel : Minecraft.getInstance().level;
        if (cameraEntity != null && level != null) {
            HitResult hit = cameraEntity.pick(20.0, 0.0F, true);
            List<String> result = new ArrayList<>();
            if (hit.getType() == HitResult.Type.BLOCK) {
                BlockPos pos = ((BlockHitResult) hit).getBlockPos();
                addTagEntries(result, level.getFluidState(pos));
            }
            displayer.addToGroup(GROUP_LOOKING_AT_FLUID, result);
        }
    }

    private static void displayLookingAtEntity(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity entity = Minecraft.getInstance().crosshairPickEntity;
        List<String> result = new ArrayList<>();
        if (entity != null) {
            result.add(ChatFormatting.UNDERLINE + "Targeted Entity");
            result.add(entity.typeHolder().getRegisteredName());
        }
        displayer.addToGroup(GROUP_LOOKING_AT_ENTITY, result);
    }

    private static void displayLookingAtEntityTags(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity entity = Minecraft.getInstance().crosshairPickEntity;
        List<String> result = new ArrayList<>();
        if (entity != null) {
            addTagEntries(result, entity);
        }
        displayer.addToGroup(GROUP_LOOKING_AT_ENTITY, result);
    }

    private static void addStateProperties(List<String> result, StateHolder<?, ?> stateHolder) {
        stateHolder.getValues().forEach(entry -> result.add(getPropertyValueString((Property.Value<?>) entry)));
    }

    private static String getPropertyValueString(Property.Value<?> entry) {
        String valueString = entry.valueName();
        if (Boolean.TRUE.equals(entry.value())) {
            valueString = ChatFormatting.GREEN + valueString;
        } else if (Boolean.FALSE.equals(entry.value())) {
            valueString = ChatFormatting.RED + valueString;
        }
        return entry.property().getName() + ": " + valueString;
    }

    private static void addTagEntries(List<String> result, TypedInstance<?> instance) {
        instance.tags().map(e -> "#" + e.location()).forEach(result::add);
    }

    private static void displayChunkRenderStats(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        List<String> parts = new ArrayList<>();
        Minecraft.getInstance().levelExtractor.sectionStatistics((name, provider) -> {
            DebugFact fact = new DebugFact();
            provider.accept(fact);
            parts.add(name + ": " + fact.result().getString());
        });
        if (!parts.isEmpty()) {
            displayer.addLine("C: " + String.join(", ", parts));
        }
    }

    private static void displayChunkGeneration(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity entity = Minecraft.getInstance().getCameraEntity();
        ServerLevel serverLevel = serverOrClientLevel instanceof ServerLevel level ? level : null;
        if (entity != null && serverLevel != null) {
            BlockPos feetPos = entity.blockPosition();
            if (!feetPos.equals(chunkGenLastPos)) {
                CHUNK_GEN_CACHE.clear();
                chunkGenLastPos = feetPos;
                ServerChunkCache chunkSource = serverLevel.getChunkSource();
                SamplerContext samplerContext = SamplerContext.builder().enableCaches().build();
                ChunkGenerator generator = chunkSource.getGenerator();
                RandomState randomState = chunkSource.randomState();
                BiConsumer<String, String> addLine = (k, v) -> CHUNK_GEN_CACHE.add(k + ": " + v);
                generator.addDebugScreenInfo(addLine, randomState, feetPos, samplerContext);
                Climate.Sampler sampler = randomState.createClimateSampler(samplerContext);
                BiomeSource biomeSource = generator.getBiomeSource();
                biomeSource.addDebugInfo(addLine, feetPos, sampler);
                if (serverChunk != null && serverChunk.isOldNoiseGeneration()) {
                    CHUNK_GEN_CACHE.add("Blending: Old");
                }
            }
            displayer.addToGroup(GROUP_CHUNK_GENERATION, CHUNK_GEN_CACHE);
        }
    }

    private static void displayChunkSourceStats(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            displayer.addLine(
                    "MultiplayerChunkCache: "
                            + minecraft.level.getChunkSource().getMaxChunksCount()
                            + ", "
                            + minecraft.level.getChunkSource().getLoadedChunksCount()
            );
        }
        if (serverOrClientLevel instanceof ServerLevel serverLevel) {
            displayer.addLine("ServerChunkCache: " + serverLevel.getChunkSource().getLoadedChunksCount());
        }
    }

    private static void displayEntityRenderStats(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        ClientLevel clientLevel = Minecraft.getInstance().level;
        if (clientLevel != null) {
            LevelExtractor levelExtractor = Minecraft.getInstance().levelExtractor;
            displayer.addLine(
                    "E: "
                            + levelExtractor.getRenderedEntityCount()
                            + "/"
                            + levelExtractor.getTotalEntityCount()
                            + ", SD: "
                            + clientLevel.getServerSimulationDistance()
            );
        }
    }

    private static void displayParticleRenderStats(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        displayer.addLine("P: " + Minecraft.getInstance().particleEngine.countParticles());
    }

    private static void displayPosition(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity entity = minecraft.getCameraEntity();
        if (entity != null && minecraft.level != null) {
            BlockPos feetPos = entity.blockPosition();
            ChunkPos chunkPos = ChunkPos.containing(feetPos);
            Direction direction = entity.getDirection();
            String faceString = switch (direction) {
                case NORTH -> "Towards negative Z";
                case SOUTH -> "Towards positive Z";
                case WEST -> "Towards negative X";
                case EAST -> "Towards positive X";
                default -> "Invalid";
            };
            LongSet chunks = serverOrClientLevel instanceof ServerLevel serverLevel
                    ? serverLevel.getForceLoadedChunks()
                    : LongSets.EMPTY_SET;
            displayer.addToGroup(
                    GROUP_POSITION,
                    List.of(
                            String.format(Locale.ROOT, "XYZ: %.3f / %.5f / %.3f", entity.getX(), entity.getY(), entity.getZ()),
                            String.format(Locale.ROOT, "Block: %d %d %d", feetPos.getX(), feetPos.getY(), feetPos.getZ()),
                            String.format(
                                    Locale.ROOT,
                                    "Chunk: %d %d %d [%d %d in r.%d.%d.mca]",
                                    chunkPos.x(),
                                    SectionPos.blockToSectionCoord(feetPos.getY()),
                                    chunkPos.z(),
                                    chunkPos.getRegionLocalX(),
                                    chunkPos.getRegionLocalZ(),
                                    chunkPos.getRegionX(),
                                    chunkPos.getRegionZ()
                            ),
                            String.format(
                                    Locale.ROOT,
                                    "Facing: %s (%s) (%.1f / %.1f)",
                                    direction,
                                    faceString,
                                    Mth.wrapDegrees(entity.getYRot()),
                                    Mth.wrapDegrees(entity.getXRot())
                            ),
                            minecraft.level.dimension().identifier() + " FC: " + chunks.size()
                    )
            );
        }
    }

    private static void displaySectionPosition(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity entity = Minecraft.getInstance().getCameraEntity();
        if (entity != null) {
            BlockPos feetPos = entity.blockPosition();
            displayer.addToGroup(
                    GROUP_POSITION,
                    String.format(Locale.ROOT, "Section-relative: %02d %02d %02d", feetPos.getX() & 15, feetPos.getY() & 15, feetPos.getZ() & 15)
            );
        }
    }

    private static void displayPlayerSpeed(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity entity = Minecraft.getInstance().getCameraEntity();
        if (entity != null) {
            displayer.addToGroup(
                    GROUP_POSITION,
                    String.format(Locale.ROOT, "Speed: %.3f blocks/tick", entity.getKnownSpeed().length())
            );
        }
    }

    private static void displayLight(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity entity = minecraft.getCameraEntity();
        if (entity != null && minecraft.level != null) {
            BlockPos feetPos = entity.blockPosition();
            int rawBrightness = minecraft.level.getChunkSource().getLightEngine().getRawBrightness(feetPos, 0);
            int sky = minecraft.level.getBrightness(LightLayer.SKY, feetPos);
            int block = minecraft.level.getBrightness(LightLayer.BLOCK, feetPos);
            String clientLight = "Client Light: " + rawBrightness + " (" + sky + " sky, " + block + " block)";
            if (SharedConstants.DEBUG_SHOW_SERVER_DEBUG_VALUES) {
                String serverLight;
                if (serverChunk != null) {
                    LevelLightEngine lightEngine = serverChunk.getLevel().getLightEngine();
                    serverLight = "Server Light: ("
                            + lightEngine.getLayerListener(LightLayer.SKY).getLightValue(feetPos)
                            + " sky, "
                            + lightEngine.getLayerListener(LightLayer.BLOCK).getLightValue(feetPos)
                            + " block)";
                } else {
                    serverLight = "Server Light: (?? sky, ?? block)";
                }
                displayer.addToGroup(GROUP_LIGHT, List.of(clientLight, serverLight));
            } else {
                displayer.addToGroup(GROUP_LIGHT, clientLight);
            }
        }
    }

    private static void displayHeightmap(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity entity = minecraft.getCameraEntity();
        if (entity != null && minecraft.level != null && clientChunk != null) {
            BlockPos feetPos = entity.blockPosition();
            List<String> result = new ArrayList<>();
            StringBuilder heightmaps = new StringBuilder("CH");
            for (Heightmap.Types type : Heightmap.Types.values()) {
                if (type.sendToClient()) {
                    heightmaps.append(" ").append(HEIGHTMAP_NAMES.get(type)).append(": ").append(clientChunk.getHeight(type, feetPos.getX(), feetPos.getZ()));
                }
            }
            result.add(heightmaps.toString());

            heightmaps.setLength(0);
            heightmaps.append("SH");
            for (Heightmap.Types type : Heightmap.Types.values()) {
                if (type.keepAfterWorldgen()) {
                    heightmaps.append(" ").append(HEIGHTMAP_NAMES.get(type)).append(": ");
                    if (serverChunk != null) {
                        heightmaps.append(serverChunk.getHeight(type, feetPos.getX(), feetPos.getZ()));
                    } else {
                        heightmaps.append("??");
                    }
                }
            }
            result.add(heightmaps.toString());
            displayer.addToGroup(GROUP_HEIGHTMAPS, result);
        }
    }

    private static void displayBiome(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        Entity entity = minecraft.getCameraEntity();
        if (entity != null && minecraft.level != null) {
            BlockPos feetPos = entity.blockPosition();
            if (minecraft.level.isInsideBuildHeight(feetPos.getY())) {
                if (SharedConstants.DEBUG_SHOW_SERVER_DEBUG_VALUES && serverOrClientLevel instanceof ServerLevel) {
                    displayer.addToGroup(
                            GROUP_BIOME,
                            List.of(
                                    "Biome: " + printBiome(minecraft.level.getBiome(feetPos)),
                                    "Server Biome: " + printBiome(serverOrClientLevel.getBiome(feetPos))
                            )
                    );
                } else {
                    displayer.addLine("Biome: " + printBiome(minecraft.level.getBiome(feetPos)));
                }
            }
        }
    }

    private static String printBiome(Holder<Biome> biome) {
        return biome.unwrap().map(key -> key.identifier().toString(), l -> "[unregistered " + l + "]");
    }

    private static void displayLocalDifficulty(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity entity = Minecraft.getInstance().getCameraEntity();
        if (entity != null && serverChunk != null && serverOrClientLevel instanceof ServerLevel serverLevel) {
            BlockPos feetPos = entity.blockPosition();
            if (serverLevel.isInsideBuildHeight(feetPos.getY())) {
                float moonBrightness = serverLevel.getMoonBrightness(feetPos);
                long localTime = serverChunk.getInhabitedTime();
                DifficultyInstance localDifficulty = new DifficultyInstance(
                        serverLevel.getDifficulty(), serverLevel.getOverworldClockTime(), localTime, moonBrightness
                );
                displayer.addLine(
                        String.format(Locale.ROOT, "Local Difficulty: %.2f // %.2f", localDifficulty.getEffectiveDifficulty(), localDifficulty.getSpecialMultiplier())
                );
            }
        }
    }

    private static void displayDayCount(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        if (serverOrClientLevel != null) {
            ClockManager clockManager = serverOrClientLevel.clockManager();
            serverOrClientLevel.registryAccess()
                    .get(Timelines.OVERWORLD_DAY)
                    .ifPresent(timeline -> displayer.addLine("Day #" + ((Timeline) timeline.value()).getPeriodCount(clockManager)));
        }
    }

    private static void displaySpawnCounts(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Entity entity = Minecraft.getInstance().getCameraEntity();
        ServerLevel serverLevel = serverOrClientLevel instanceof ServerLevel level ? level : null;
        if (entity != null && serverLevel != null) {
            ServerChunkCache chunkSource = serverLevel.getChunkSource();
            NaturalSpawner.SpawnState lastSpawnState = chunkSource.getLastSpawnState();
            if (lastSpawnState != null) {
                Object2IntMap<MobCategory> mobCategoryCounts = lastSpawnState.getMobCategoryCounts();
                int chunkCount = lastSpawnState.getSpawnableChunkCount();
                displayer.addLine(
                        "SC: "
                                + chunkCount
                                + ", "
                                + Stream.of(MobCategory.values())
                                .map(c -> mobCategoryAbbrev(c) + ": " + mobCategoryCounts.getInt(c))
                                .collect(Collectors.joining(", "))
                );
            }
        }
    }


    private static String mobCategoryAbbrev(MobCategory category) {
        return switch (category) {
            case MONSTER -> "M";
            case CREATURE -> "C";
            case AMBIENT -> "A";
            case AXOLOTLS -> "AX";
            case UNDERGROUND_WATER_CREATURE -> "U";
            case WATER_CREATURE -> "W";
            case WATER_AMBIENT -> "WA";
            case MISC -> "M";
        };
    }

    private static void displaySoundMood(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            DebugFact soundFact = new DebugFact();
            minecraft.getSoundManager().fillChannelDebug(soundFact);
            displayer.addLine(
                    "Sounds: " + soundFact.result().getString()
                            + String.format(Locale.ROOT, " (Mood %d%%)", Math.round(minecraft.player.getCurrentMood() * 100.0F))
            );
        }
    }

    private static void displaySoundCache(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        SoundBufferLibrary.DebugOutput.Counter counter = new SoundBufferLibrary.DebugOutput.Counter();
        Minecraft.getInstance().getSoundManager().getSoundCacheDebugStats(counter);
        displayer.addLine(
                String.format(Locale.ROOT, "Sound cache: %d buffers, %d MiB", counter.totalCount(), Mth.ceilLong(counter.totalSize() / 1024.0 / 1024.0))
        );
    }

    private static void displayPostEffects(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        List<Identifier> effectIds = Minecraft.getInstance().gameRenderer.getAppliedPostEffects();
        if (!effectIds.isEmpty()) {
            displayer.addLine("Post: " + effectIds.stream().map(Identifier::toString).collect(Collectors.joining(", ")));
        }
    }

    private static void displayGpuUtilization(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        String gpuUtilizationString = "GPU: "
                + (minecraft.getGpuUtilization() > 100.0 ? ChatFormatting.RED + "100%" : Math.round(minecraft.getGpuUtilization()) + "%");
        displayer.addLine(gpuUtilizationString);
    }

    private static void displaySimplePerformanceImpactors(RewindF3Displayer displayer, @Nullable Level serverOrClientLevel, @Nullable LevelChunk clientChunk, @Nullable LevelChunk serverChunk) {
        Minecraft minecraft = Minecraft.getInstance();
        Options options = minecraft.options;
        displayer.addLine(
                String.format(
                        Locale.ROOT,
                        "%s%sB: %d",
                        options.improvedTransparency().get() ? "improved-transparency " : "",
                        options.cloudStatus().get() == CloudStatus.OFF
                                ? ""
                                : (options.cloudStatus().get() == CloudStatus.FAST ? "fast-clouds " : "fancy-clouds "),
                        options.biomeBlendRadius().get()
                )
        );
        TextureFilteringMethod filteringMethod = options.textureFiltering().get();
        if (filteringMethod == TextureFilteringMethod.ANISOTROPIC) {
            displayer.addLine(String.format(Locale.ROOT, "Filtering: %s %dx", filteringMethod.caption().getString(), options.maxAnisotropyValue()));
        } else {
            displayer.addLine(String.format(Locale.ROOT, "Filtering: %s", filteringMethod.caption().getString()));
        }

        boolean isMultiDrawIndirect = minecraft.levelRenderer.isChunkRenderingUsingMultiDrawIndirect();
        displayer.addLine(String.format(Locale.ROOT, "Terrain Rendering: %s", isMultiDrawIndirect ? "multidrawindirect" : "naive"));
    }

    private static class AllocationRateCalculator {
        private static final int UPDATE_INTERVAL_MS = 500;
        private static final List<GarbageCollectorMXBean> GC_MBEANS = ManagementFactory.getGarbageCollectorMXBeans();
        private long lastTime = 0L;
        private long lastHeapUsage = -1L;
        private long lastGcCounts = -1L;
        private long lastRate = 0L;

        private long bytesAllocatedPerSecond(long currentHeapUsage) {
            long time = System.currentTimeMillis();
            if (time - this.lastTime < UPDATE_INTERVAL_MS) {
                return this.lastRate;
            }
            long gcCounts = gcCounts();
            if (this.lastTime != 0L && gcCounts == this.lastGcCounts) {
                double multiplier = (double) TimeUnit.SECONDS.toMillis(1L) / (time - this.lastTime);
                long delta = currentHeapUsage - this.lastHeapUsage;
                this.lastRate = Math.round(delta * multiplier);
            }
            this.lastTime = time;
            this.lastHeapUsage = currentHeapUsage;
            this.lastGcCounts = gcCounts;
            return this.lastRate;
        }

        private static long gcCounts() {
            long total = 0L;
            for (GarbageCollectorMXBean gcBean : GC_MBEANS) {
                total += gcBean.getCollectionCount();
            }
            return total;
        }
    }
}
