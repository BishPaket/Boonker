package com.shardsofvoid.bunker.bunker;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.shardsofvoid.bunker.config.BunkerConfig;
import com.shardsofvoid.bunker.network.HighlightPayload;
import com.shardsofvoid.bunker.registry.ModMisc;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Проверка герметичности по областям. Ожидаемая оболочка — объединение оболочек областей без проходов между ними
 * (BunkerGeometry.expectedShell). Область герметична, если на месте все ожидаемые блоки её оболочки (закрытые двери
 * и люки считаются оболочкой). Защищённый объём — свободные ячейки герметичных областей; негерметичная комната
 * защиту теряет только сама. Работает только по загруженным чанкам.
 */
public final class BunkerValidator {
    /** PARTIAL — часть областей герметична, часть нет. */
    public enum Outcome { SEALED, PARTIAL, LEAK, UNLOADED, NO_VOLUME }

    /** sealed — области, прошедшие проверку; zone — защищённые ячейки только этих областей (null — ни одной). */
    public record Result(Outcome outcome, LongOpenHashSet zone, int shellPresent, int shellExpected,
                         List<BlockPos> missing, Long2BooleanOpenHashMap openables, Set<Area> sealed) {
        public boolean complete() {
            return shellPresent >= shellExpected;
        }
    }

    private BunkerValidator() {}

    /** Блок считается оболочкой: он в теге и не открыт (двери/люки/калитки — только закрытые). */
    public static boolean isShell(BlockState state) {
        if (!state.is(ModMisc.SHELL_BLOCKS)) return false;
        return !(state.hasProperty(BlockStateProperties.OPEN) && state.getValue(BlockStateProperties.OPEN));
    }

    /** Оболочка с учётом шлюзового режима: открытая гермодверь в пределах door.graceSeconds считается закрытой. */
    private static boolean isShell(BlockState state, long key, Bunker bunker, long now) {
        if (isShell(state)) return true;
        if (!state.is(ModMisc.AIRLOCKS) || !state.is(ModMisc.SHELL_BLOCKS)) return false;
        Long since = bunker.doorOpenSince.get(key);
        return since != null && now - since < BunkerConfig.DOOR_GRACE_SECONDS.get() * 20L;
    }

    /** Кэш чанков на время одной проверки; null — чанк не загружен. */
    private static final class ChunkCache {
        private final ServerLevel level;
        private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
        private final LongOpenHashSet missingChunks = new LongOpenHashSet();

        ChunkCache(ServerLevel level) {
            this.level = level;
        }

        BlockState get(int x, int y, int z) {
            int cx = SectionPos.blockToSectionCoord(x);
            int cz = SectionPos.blockToSectionCoord(z);
            long key = ChunkPos.asLong(cx, cz);
            LevelChunk chunk = chunks.get(key);
            if (chunk == null) {
                if (missingChunks.contains(key)) return null;
                if (!level.hasChunk(cx, cz)) {
                    missingChunks.add(key);
                    return null;
                }
                chunk = level.getChunk(cx, cz);
                chunks.put(key, chunk);
            }
            return chunk.getBlockState(new BlockPos(x, y, z));
        }
    }

    public static Result validate(ServerLevel level, Bunker bunker) {
        List<Area> areas = bunker.areas();
        ChunkCache cache = new ChunkCache(level);
        long now = level.getGameTime();

        // 1. Оболочка: присутствует / ожидается, недостающие позиции, открываемые блоки.
        LongLinkedOpenHashSet expected = BunkerGeometry.expectedShell(areas);
        LongOpenHashSet absent = new LongOpenHashSet();
        int present = 0;
        List<BlockPos> missing = new ArrayList<>();
        Long2BooleanOpenHashMap openables = new Long2BooleanOpenHashMap();
        boolean unloaded = false;
        for (LongIterator it = expected.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            BlockState state = cache.get(BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
            if (state == null) {
                unloaded = true;
                continue;
            }
            if (state.hasProperty(BlockStateProperties.OPEN) && state.is(ModMisc.SHELL_BLOCKS)) {
                openables.put(key, state.getValue(BlockStateProperties.OPEN).booleanValue());
            }
            if (isShell(state, key, bunker, now)) {
                present++;
            } else {
                absent.add(key);
                if (missing.size() < HighlightPayload.MAX_MARKERS) missing.add(BlockPos.of(key));
            }
        }
        if (unloaded) {
            return new Result(Outcome.UNLOADED, null, present, expected.size(), missing, openables, Set.of());
        }

        // 2. Каждая область проверяется отдельно: герметична, если на месте вся её часть оболочки.
        //    Негерметичная область перестаёт защищать только себя, остальные работают.
        LongOpenHashSet pass = BunkerGeometry.passages(areas);
        Set<Area> sealed = new HashSet<>();
        for (Area a : areas) {
            if (areaComplete(a, absent)) sealed.add(a);
        }

        // 3. Защищённый объём: свободные ячейки внутреннего объёма герметичных областей и проходы в их стенах.
        LongOpenHashSet zone = new LongOpenHashSet();
        boolean coreHasVolume = false;
        for (Area a : areas) {
            boolean on = sealed.contains(a);
            for (int x = a.minX; x <= a.maxX; x++) {
                for (int y = a.minY; y <= a.maxY; y++) {
                    for (int z = a.minZ; z <= a.maxZ; z++) {
                        boolean interior = a.isInterior(x, y, z);
                        long key = BlockPos.asLong(x, y, z);
                        if (!interior && !pass.contains(key)) continue;
                        if (!on && !(interior && a == bunker.coreArea)) continue;
                        BlockState state = cache.get(x, y, z);
                        if (state == null) {
                            return new Result(Outcome.UNLOADED, null, present, expected.size(), missing, openables, Set.of());
                        }
                        if (isShell(state, key, bunker, now)) continue;
                        if (interior && a == bunker.coreArea) coreHasVolume = true;
                        if (on) zone.add(key);
                    }
                }
            }
        }
        if (!coreHasVolume) {
            return new Result(Outcome.NO_VOLUME, null, present, expected.size(), missing, openables, Set.of());
        }
        Outcome outcome = sealed.size() == areas.size() ? Outcome.SEALED : sealed.isEmpty() ? Outcome.LEAK : Outcome.PARTIAL;
        return new Result(outcome, sealed.isEmpty() ? null : zone, present, expected.size(), missing, openables, Set.copyOf(sealed));
    }

    /** Все ожидаемые блоки оболочки области на месте. */
    private static boolean areaComplete(Area a, LongOpenHashSet absent) {
        if (absent.isEmpty()) return true;
        for (LongIterator it = absent.iterator(); it.hasNext(); ) {
            long key = it.nextLong();
            if (a.isShell(BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key))) return false;
        }
        return true;
    }
}
