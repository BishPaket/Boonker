package com.shardsofvoid.bunker;

import java.util.Map;
import java.util.TreeMap;

import com.shardsofvoid.bunker.registry.ModBlocks;
import com.shardsofvoid.bunker.registry.ModMisc;
import com.shardsofvoid.bunker.worldgen.BrokenBunkerFeature;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Самопроверка для CI (переменная окружения BUNKER_SELFTEST=1): ставит несколько сломанных бункеров
 * и много раз бросает их таблицу лута, пишет сводку в лог. В обычной игре не делает ничего.
 */
public final class SelfTest {
    private SelfTest() {}

    public static void onServerStarted(ServerStartedEvent event) {
        if (!"1".equals(System.getenv("BUNKER_SELFTEST"))) return;
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        RandomSource random = RandomSource.create(42);
        int placed = 0;
        for (int i = 0; i < 12; i++) {
            BlockPos origin = new BlockPos(1000 + i * 64, -20, 1000);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.getChunk((origin.getX() >> 4) + dx, (origin.getZ() >> 4) + dz);
            boolean ok = ModMisc.BROKEN_BUNKER.get().place(NoneFeatureConfiguration.INSTANCE, level,
                    level.getChunkSource().getGenerator(), random, origin);
            int metal = 0, chests = 0, other = 0;
            if (ok) {
                placed++;
                for (BlockPos p : BlockPos.betweenClosed(origin.offset(-20, -2, -20), origin.offset(36, 10, 36))) {
                    BlockState s = level.getBlockState(p);
                    if (s.is(ModBlocks.BROKEN_BUNKER_METAL.get())) metal++;
                    else if (s.is(Blocks.CHEST)) chests++;
                    else if (BuiltInRegistries.BLOCK.getKey(s.getBlock()).getNamespace().equals("simpleradio")) other++;
                }
            }
            BunkerMod.LOGGER.info("BUNKER_SELFTEST feature #{} at {}: placed={} brokenMetal={} chestBlocks={} radio={}",
                    i, origin.toShortString(), ok, metal, chests, other);
        }
        BunkerMod.LOGGER.info("BUNKER_SELFTEST features placed {}/12", placed);

        // Встроенный датапак мира: включён ли, высота мира, торговец
        BunkerMod.LOGGER.info("BUNKER_SELFTEST packs={} maxBuild={} traders={}", server.getPackRepository().getSelectedIds(),
                level.getMaxBuildHeight(), level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DO_TRADER_SPAWNING));
        tallyLoot(server, level, BrokenBunkerFeature.LOOT, "loot");
        // Переработка лута сундуков (bunker:chest_rework): ванильные таблицы с едой и слитками
        tallyLoot(server, level, net.minecraft.world.level.storage.loot.BuiltInLootTables.SIMPLE_DUNGEON, "rework simple_dungeon");
        tallyLoot(server, level, net.minecraft.world.level.storage.loot.BuiltInLootTables.VILLAGE_PLAINS_HOUSE, "rework village_plains_house");
        dirtyWater(level);
    }

    private static void tallyLoot(MinecraftServer server, ServerLevel level,
                                  net.minecraft.resources.ResourceKey<LootTable> key, String label) {
        LootTable table = server.reloadableRegistries().getLootTable(key);
        Map<String, Integer> tally = new TreeMap<>();
        int rolls = 400;
        for (int i = 0; i < rolls; i++) {
            LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                    .create(LootContextParamSets.CHEST);
            for (ItemStack s : table.getRandomItems(params)) {
                tally.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), Integer::sum);
            }
        }
        BunkerMod.LOGGER.info("BUNKER_SELFTEST {} over {} chests: {}", label, rolls, tally);
    }

    /** Загрязнённая вода: в загруженных чанках вокруг спавна не должно остаться ванильной воды. */
    public static void dirtyWater(ServerLevel level) {
        BlockPos spawn = level.getSharedSpawnPos();
        int vanilla = 0, dirty = 0, chunks = 0;
        for (int cx = -3; cx <= 3; cx++) for (int cz = -3; cz <= 3; cz++) {
            net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk((spawn.getX() >> 4) + cx, (spawn.getZ() >> 4) + cz);
            chunks++;
            for (BlockPos p : BlockPos.betweenClosed(chunk.getPos().getMinBlockX(), level.getMinBuildHeight(), chunk.getPos().getMinBlockZ(),
                    chunk.getPos().getMaxBlockX(), 100, chunk.getPos().getMaxBlockZ())) {
                BlockState st = chunk.getBlockState(p);
                if (st.is(Blocks.WATER)) {
                    if (vanilla < 6) BunkerMod.LOGGER.info("BUNKER_SELFTEST vanilla water at {} level={} pass={} below={} above={}",
                            p.toShortString(), st.getValue(net.minecraft.world.level.block.LiquidBlock.LEVEL),
                            chunk.getData(com.shardsofvoid.bunker.registry.ModAttachments.DIRTY_WATER_PASS),
                            chunk.getBlockState(p.below()), chunk.getBlockState(p.above()));
                    vanilla++;
                }
                else if (st.is(com.shardsofvoid.bunker.registry.ModFluids.BLOCK.get())) dirty++;
            }
        }
        net.minecraft.world.level.material.FluidState fs = com.shardsofvoid.bunker.registry.ModFluids.SOURCE.get().defaultFluidState();
        BunkerMod.LOGGER.info("BUNKER_SELFTEST dirty water: chunks={} vanillaWater={} dirtyWater={} inWaterTag={} canHydrate={}",
                chunks, vanilla, dirty, fs.is(net.minecraft.tags.FluidTags.WATER),
                fs.getFluidType().canHydrate(fs, level, BlockPos.ZERO, Blocks.FARMLAND.defaultBlockState(), BlockPos.ZERO));
    }
}
