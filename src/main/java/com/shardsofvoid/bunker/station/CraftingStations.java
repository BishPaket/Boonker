package com.shardsofvoid.bunker.station;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.shardsofvoid.bunker.bunker.Area;
import com.shardsofvoid.bunker.bunker.Bunker;
import com.shardsofvoid.bunker.bunker.BunkerManager;
import com.shardsofvoid.bunker.bunker.BunkerTree;
import com.shardsofvoid.bunker.config.BunkerConfig;
import com.shardsofvoid.bunker.registry.ModAttachments;
import com.shardsofvoid.bunker.safezone.SafeZoneData;

import it.unimi.dsi.fastutil.longs.LongIterator;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Крафтовые станции других модов (TACZ и аддоны, прочие моды; кроме ванилы, Create и его аддонов, Simple Radio):
 * <ul>
 *   <li>станция — блок, подходящий под craftingStations.include или keywords (и не под exclude), который хоть раз
 *       открыл окно. Такие блоки запоминаются (SavedData на верхнем мире), поэтому мебель-«столы» без окна не считаются;</li>
 *   <li>работает только в защитной зоне активного бункера с питанием: каждая станция ест energyPerStation FE/t,
 *       при нехватке энергии станции отключаются первыми;</li>
 *   <li>игрок должен открыть категорию станции в импланте (вкладка «Имплант» пульта ядра, с 3 уровня ядра).</li>
 * </ul>
 * Творческий режим и безопасные зоны (worksInSafeZones) — без ограничений.
 */
public final class CraftingStations {
    private CraftingStations() {}

    // ================================================================ какие блоки — станции

    private static final Map<Block, Boolean> CANDIDATES = new IdentityHashMap<>();
    private static Object cacheKey;

    /** namespace, префикс* (по namespace), mod:block, #тег блоков, * — всё. */
    public static boolean matches(Block block, ResourceLocation id, String pattern) {
        if (pattern.isEmpty()) return false;
        if (pattern.equals("*")) return true;
        if (pattern.startsWith("#")) {
            ResourceLocation tag = ResourceLocation.tryParse(pattern.substring(1));
            return tag != null && block.defaultBlockState().is(TagKey.create(Registries.BLOCK, tag));
        }
        if (pattern.contains(":")) return id.toString().equals(pattern);
        if (pattern.endsWith("*")) return id.getNamespace().startsWith(pattern.substring(0, pattern.length() - 1));
        return id.getNamespace().equals(pattern);
    }

    private static boolean any(Block block, ResourceLocation id, List<? extends String> patterns) {
        for (String p : patterns) if (matches(block, id, p)) return true;
        return false;
    }

    /** Подходит ли блок под правила (без учёта того, открывал ли он окно). */
    public static boolean candidate(Block block) {
        if (!BunkerConfig.SPEC.isLoaded() || !BunkerConfig.STATIONS_ENABLED.get()) return false;
        List<?> key = List.of(BunkerConfig.STATIONS_INCLUDE.get(), BunkerConfig.STATIONS_EXCLUDE.get(), BunkerConfig.STATIONS_KEYWORDS.get());
        synchronized (CANDIDATES) {
            if (!key.equals(cacheKey)) {
                CANDIDATES.clear();
                cacheKey = key;
            }
            return CANDIDATES.computeIfAbsent(block, CraftingStations::computeCandidate);
        }
    }

    private static boolean computeCandidate(Block block) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        if (any(block, id, BunkerConfig.STATIONS_EXCLUDE.get())) return false;
        if (any(block, id, BunkerConfig.STATIONS_INCLUDE.get())) return true;
        String path = id.getPath();
        for (String k : BunkerConfig.STATIONS_KEYWORDS.get()) if (!k.isEmpty() && path.contains(k)) return true;
        return false;
    }

    /** Станция: подходит под правила и уже открывала окно. */
    public static boolean isStation(MinecraftServer server, Block block) {
        return candidate(block) && learned(server).ids.contains(BuiltInRegistries.BLOCK.getKey(block).toString());
    }

    // ================================================================ запомненные станции

    public static final class Learned extends SavedData {
        public static final String NAME = "bunker_crafting_stations";
        final Set<String> ids = new HashSet<>();

        static Learned load(CompoundTag tag, HolderLookup.Provider registries) {
            Learned d = new Learned();
            ListTag list = tag.getList("ids", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) d.ids.add(list.getString(i));
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (String id : ids) list.add(StringTag.valueOf(id));
            tag.put("ids", list);
            return tag;
        }

        public Set<String> ids() {
            return ids;
        }
    }

    private static final SavedData.Factory<Learned> FACTORY = new SavedData.Factory<>(Learned::new, Learned::load, null);

    public static Learned learned(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, Learned.NAME);
    }

    // ================================================================ имплант

    /** Узел импланта, который открывает станцию: первый по порядку узел, чьи stations подходят. null — узлов нет. */
    @Nullable
    public static BunkerTree.Node category(Block block) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        for (BunkerTree.Node n : BunkerTree.nodes(BunkerTree.TAB_IMPLANT)) {
            if (any(block, id, n.stations())) return n;
        }
        return null;
    }

    public static int implantRank(Player player, String node) {
        return player.getData(ModAttachments.IMPLANT).getOrDefault(node, 0);
    }

    public static void setImplantRank(Player player, String node, int rank) {
        Map<String, Integer> map = new HashMap<>(player.getData(ModAttachments.IMPLANT));
        map.put(node, rank);
        player.setData(ModAttachments.IMPLANT, Map.copyOf(map));
    }

    // ================================================================ можно ли пользоваться

    /** null — можно, иначе причина отказа. */
    @Nullable
    public static Component denyReason(ServerPlayer player, BlockPos pos, Block block) {
        if (player.isCreative() || player.isSpectator()) return null;
        ServerLevel level = player.serverLevel();
        if (BunkerConfig.STATIONS_SAFE_ZONES.get() && SafeZoneData.isSafe(level, pos)) return null;
        BunkerManager m = BunkerManager.get(level);
        Bunker bunker = null;
        for (Bunker b : m.all()) {
            if (m.servesZone(b, pos)) {
                bunker = b;
                break;
            }
        }
        if (bunker == null) return Component.translatable("message.bunker.station.no_bunker");
        Area a = bunker.areaAt(pos.getX(), pos.getY(), pos.getZ());
        if (!bunker.isActive() || bunker.stationsShed || (a != null && !bunker.isAreaOn(a))) {
            return Component.translatable("message.bunker.station.no_power");
        }
        if (BunkerConfig.STATIONS_REQUIRE_IMPLANT.get()) {
            BunkerTree.Node cat = category(block);
            if (cat != null && implantRank(player, cat.id()) < 1) {
                return Component.translatable("message.bunker.station.no_implant", cat.title());
            }
        }
        return null;
    }

    // ================================================================ события

    private record Click(BlockPos pos, Block block, long time) {}

    private static final Map<UUID, Click> LAST = new HashMap<>();

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        Block block = player.serverLevel().getBlockState(pos).getBlock();
        if (!candidate(block)) return;
        // Shift с предметом в руке — ставим блок рядом, окно не откроется
        if (player.isSecondaryUseActive() && !player.getMainHandItem().isEmpty()) return;
        LAST.put(player.getUUID(), new Click(pos.immutable(), block, player.serverLevel().getGameTime()));
        if (!isStation(player.server, block)) return;
        Component reason = denyReason(player, pos, block);
        if (reason != null) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
            player.displayClientMessage(reason.copy().withStyle(ChatFormatting.RED), true);
        }
    }

    /** Окно открылось от правого клика по блоку-кандидату: запомнить станцию и при необходимости закрыть окно. */
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Click c = LAST.remove(player.getUUID());
        if (c == null || player.serverLevel().getGameTime() - c.time() > 1) return;
        if (event.getContainer() == player.inventoryMenu) return;
        if (player.serverLevel().getBlockState(c.pos()).getBlock() != c.block()) return;
        Learned learned = learned(player.server);
        if (learned.ids.add(BuiltInRegistries.BLOCK.getKey(c.block()).toString())) learned.setDirty();
        Component reason = denyReason(player, c.pos(), c.block());
        if (reason != null) {
            player.closeContainer();
            player.displayClientMessage(reason.copy().withStyle(ChatFormatting.RED), true);
        }
    }

    public static void onLogout(UUID player) {
        LAST.remove(player);
    }

    // ================================================================ обход зоны бункера

    /** Что стоит в защитной зоне бункера: станций и горящих обычных печей. */
    public record Scan(int stations, int litFurnaces) {
        public static final Scan EMPTY = new Scan(0, 0);
    }

    private static final int SCAN_PERIOD = 200;

    /** Обход зоны раз в 10 секунд (результат кэшируется в бункере). */
    public static Scan scan(BunkerManager m, Bunker b) {
        ServerLevel level = m.level();
        long now = level.getGameTime();
        if (b.applianceScan != null && now - b.applianceScanAt < SCAN_PERIOD) return b.applianceScan;
        Scan result = Scan.EMPTY;
        if (b.isActive() && b.zone != null) {
            Learned learned = learned(level.getServer());
            List<? extends String> furnaces = BunkerConfig.AIR_FURNACE_BLOCKS.get();
            Map<Block, Boolean> furnaceCache = new IdentityHashMap<>();
            int stations = 0, lit = 0;
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (LongIterator it = b.zone.iterator(); it.hasNext(); ) {
                pos.set(it.nextLong());
                if (!level.isLoaded(pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (state.isAir()) continue;
                Block block = state.getBlock();
                if (candidate(block) && learned.ids.contains(BuiltInRegistries.BLOCK.getKey(block).toString())) {
                    Area a = b.areaAt(pos.getX(), pos.getY(), pos.getZ());
                    if (a == null || b.isAreaOn(a)) stations++;
                }
                boolean furnace = furnaceCache.computeIfAbsent(block, blk -> any(blk, BuiltInRegistries.BLOCK.getKey(blk), furnaces));
                if (furnace && state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT)) lit++;
            }
            result = new Scan(stations, lit);
        }
        b.applianceScan = result;
        b.applianceScanAt = now;
        return result;
    }
}
