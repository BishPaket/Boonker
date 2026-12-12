package com.shardsofvoid.bunker.bunker;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.shardsofvoid.bunker.config.BunkerConfig;
import com.shardsofvoid.bunker.energy.EnergyReport;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * Бункер: область ядра, комнаты (каждая со своей областью), уровень, состояние, энергия и жизнеобеспечение.
 * Защитная зона, индексы и текущий баланс — временные, на диск не пишутся (ТЗ v3, 10.1).
 */
public final class Bunker {
    public enum State { NOT_READY, BUILDING, ACTIVE }

    public final UUID id;
    public UUID owner;
    public String ownerName;
    public final BlockPos core;
    /** Уровень для модели блока ядра (I–III): считается по сумме рангов древа, на игру не влияет. */
    public int level = 1;
    /** Ранги узлов древа улучшений: id узла → ранг. */
    public final LinkedHashMap<String, Integer> tree = new LinkedHashMap<>();
    public State state = State.NOT_READY;
    public long createdAt;
    /** Область ядра (v3, 1.3). */
    public Area coreArea;
    /** Позиция блока комнаты → область. Порядок = приоритет: первые отключаются последними (v3, 3.5). */
    public final LinkedHashMap<BlockPos, Area> rooms = new LinkedHashMap<>();
    /** Блоки комнат в состоянии «Размещение» (v3, 1.4): в бункер не входят, лимит не занимают. */
    public final Set<BlockPos> pendingRooms = new LinkedHashSet<>();
    public final Set<UUID> trusted = new HashSet<>();
    /** v3, 2.3: «Запереть гермодвери». */
    public boolean doorsLocked;
    /** Старые сохранения: уровень ядра и «Улучшить расширения» — переносятся в древо при первом расчёте. */
    int legacyLevel;
    /** v3, 8.3: воздух, %. */
    public double air = 100.0;
    /** v3, 4.2 / 10.1: время подключения энергоблоков к сети бункера (позиция → игровое время). */
    public final Long2LongOpenHashMap connectedAt = new Long2LongOpenHashMap();

    // ---- временные данные: герметичность
    /** Ячейки заливки (защищённый объём); null, если бункер не активен. Отключённые комнаты отсекаются при запросе. */
    public LongOpenHashSet zone;
    public int shellPresent;
    public int shellExpected;
    public boolean sealed;
    public BunkerValidator.Outcome lastOutcome = BunkerValidator.Outcome.LEAK;
    public final List<BlockPos> missing = new ArrayList<>();
    /** Открываемые блоки оболочки (двери, люки, калитки) → открыт ли. */
    public final Long2BooleanOpenHashMap openables = new Long2BooleanOpenHashMap();
    /** Гермодвери и гермолюки → игровое время, с которого они открыты (шлюзовой режим, v3 2.2). */
    public final Map<Long, Long> doorOpenSince = new HashMap<>();
    public boolean awaitingRestore;
    public boolean breached;
    /** Защита снята из-за гермодвери, открытой дольше шлюзового времени. */
    public boolean doorBreach;
    public long lastValidated = Long.MIN_VALUE / 2;
    public List<ActivationConditions.Result> lastConditions = List.of();

    /** Области, которые прошли проверку герметичности (временное; ядро — тоже область). */
    public final Set<Area> sealedAreas = new HashSet<>();

    // ---- временные данные: древо
    private BunkerTree.Stats stats;
    private int statsVersion;

    // ---- временные данные: энергия и жизнеобеспечение
    public EnergyReport energy = EnergyReport.EMPTY;
    public boolean stationShed;
    public boolean purifierShed;
    public boolean recyclerShed;
    /** Крафтовые станции модов отключены из-за нехватки энергии. */
    public boolean stationsShed;
    /** Последний обход зоны: станции и горящие печи (CraftingStations.scan). */
    public com.shardsofvoid.bunker.station.CraftingStations.Scan applianceScan;
    public long applianceScanAt;
    public long lastRestore;
    public int playersInZone;
    public double airWearAccumulator;
    public boolean warnedAir;
    public boolean warnedFilter;
    /** Чистая вода бункера, mB (бак активной станции водоочистки), для HUD. */
    public int waterStock;
    public int waterCapacity;

    public Bunker(UUID id, UUID owner, String ownerName, BlockPos core, Area coreArea) {
        this.id = id;
        this.owner = owner;
        this.ownerName = ownerName;
        this.core = core.immutable();
        this.coreArea = coreArea;
    }

    public boolean isActive() {
        return state == State.ACTIVE && zone != null;
    }

    // ---------------------------------------------------------------- древо

    public int rank(String node) {
        return tree.getOrDefault(node, 0);
    }

    /** Возможности бункера по древу (кэш сбрасывается при смене рангов и перезагрузке датапаков). */
    public BunkerTree.Stats stats() {
        if (stats == null || statsVersion != BunkerTree.version()) {
            if (legacyLevel > 0) migrateLegacy();
            stats = BunkerTree.compute(tree);
            statsVersion = BunkerTree.version();
        }
        return stats;
    }

    public void setRank(String node, int rank) {
        if (rank <= 0) tree.remove(node);
        else tree.put(node, rank);
        stats = null;
        refreshLevel();
    }

    private void refreshLevel() {
        int total = 0;
        for (int r : tree.values()) total += r;
        level = total >= 18 ? 3 : total >= 6 ? 2 : 1;
    }

    /** Предел внутреннего размера по X/Z для области. */
    public int maxXZ(Area a) {
        return a == coreArea ? stats().coreXZ() : stats().roomXZ();
    }

    public int maxY(Area a) {
        return a == coreArea ? stats().coreY() : stats().roomY();
    }

    public int maxRooms() {
        return stats().maxRooms();
    }

    /** Герметична ли область (проверка по комнатам): негерметичная не защищает только себя. */
    public boolean isAreaSealed(Area a) {
        return sealedAreas.contains(a);
    }

    /**
     * Перенос старого уровня ядра (I–III) и «Улучшить расширения»: ранги подбираются так, чтобы
     * существующие области и комнаты влезли в новые пределы, плюс производительность и источники по уровню.
     */
    private void migrateLegacy() {
        if (BunkerTree.nodes().isEmpty()) return;
        int old = legacyLevel;
        legacyLevel = 0;
        bump("core_power", old - 1);
        bump("power_sources", old - 1);
        bump("life", old - 1);
        for (int guard = 0; guard < 16; guard++) {
            BunkerTree.Stats s = BunkerTree.compute(tree);
            boolean changed = false;
            if (coreArea.innerX() > s.coreXZ() || coreArea.innerZ() > s.coreXZ() || coreArea.innerY() > s.coreY()) {
                changed |= bump("core_cells", rank("core_cells") + 1);
            }
            for (Area a : rooms.values()) {
                if (a.innerX() > s.roomXZ() || a.innerZ() > s.roomXZ() || a.innerY() > s.roomY()) {
                    changed |= bump("room_cells", rank("room_cells") + 1);
                    break;
                }
            }
            if (rooms.size() > s.maxRooms()) changed |= bump("room_count", rank("room_count") + 1);
            if (!changed) break;
        }
        stats = null;
        refreshLevel();
    }

    /** Поднять ранг узла до value (не выше максимума); true — изменился. */
    private boolean bump(String node, int value) {
        BunkerTree.Node n = BunkerTree.node(node);
        if (n == null) return false;
        int v = Math.min(n.maxRank(), value);
        if (v <= rank(node)) return false;
        tree.put(node, v);
        return true;
    }

    /** Все области: ядро первым, затем комнаты по приоритету. */
    public List<Area> areas() {
        List<Area> list = new ArrayList<>(1 + rooms.size());
        list.add(coreArea);
        list.addAll(rooms.values());
        return list;
    }

    /** Комната включена и запитана (область ядра — всегда). */
    public boolean isAreaOn(Area a) {
        return a == coreArea || (!a.manualOff && !a.unpowered);
    }

    /** Область, которой принадлежит ячейка; включённые области проверяются первыми (проход между вкл./выкл. — к включённой). */
    public Area areaAt(int x, int y, int z) {
        Area fallback = null;
        for (Area a : areas()) {
            if (!a.contains(x, y, z)) continue;
            if (isAreaOn(a)) return a;
            if (fallback == null) fallback = a;
        }
        return fallback;
    }

    public int roomIndex(BlockPos roomPos) {
        int i = 1;
        for (BlockPos p : rooms.keySet()) {
            if (p.equals(roomPos)) return i;
            i++;
        }
        return -1;
    }

    // ---------------------------------------------------------------- NBT

    public CompoundTag save() {
        if (legacyLevel > 0) stats(); // перенос старого уровня до записи в новом формате
        CompoundTag tag = new CompoundTag();
        tag.putInt("format", 4);
        tag.putUUID("id", id);
        tag.putUUID("owner", owner);
        tag.putString("ownerName", ownerName == null ? "" : ownerName);
        tag.put("core", NbtUtils.writeBlockPos(core));
        tag.putInt("level", level);
        tag.putString("state", state.name());
        tag.putLong("createdAt", createdAt);
        tag.put("coreArea", coreArea.save());
        ListTag roomList = new ListTag();
        for (Area a : rooms.values()) roomList.add(a.save());
        tag.put("areas", roomList);
        ListTag pending = new ListTag();
        for (BlockPos p : pendingRooms) pending.add(NbtUtils.writeBlockPos(p));
        tag.put("pending", pending);
        ListTag trustList = new ListTag();
        for (UUID t : trusted) trustList.add(StringTag.valueOf(t.toString()));
        tag.put("trusted", trustList);
        tag.putBoolean("doorsLocked", doorsLocked);
        CompoundTag treeTag = new CompoundTag();
        tree.forEach(treeTag::putInt);
        tag.put("tree", treeTag);
        tag.putDouble("air", air);
        CompoundTag conn = new CompoundTag();
        connectedAt.long2LongEntrySet().forEach(e -> conn.putLong(Long.toString(e.getLongKey()), e.getLongValue()));
        tag.put("connected", conn);
        return tag;
    }

    public static Bunker load(CompoundTag tag) {
        BlockPos core = NbtUtils.readBlockPos(tag, "core").orElse(BlockPos.ZERO);
        boolean v3 = tag.getInt("format") >= 3;
        Area coreArea = v3 && tag.contains("coreArea") ? Area.load(tag.getCompound("coreArea")) : Area.centered(core, core);
        coreArea.anchor = core;
        Bunker b = new Bunker(tag.getUUID("id"), tag.getUUID("owner"), tag.getString("ownerName"), core, coreArea);
        int oldLevel = Math.max(1, Math.min(3, tag.getInt("level")));
        try {
            b.state = State.valueOf(tag.getString("state"));
        } catch (IllegalArgumentException e) {
            b.state = State.NOT_READY;
        }
        // «Активен» восстанавливается только после успешной проверки.
        if (b.state == State.ACTIVE) {
            b.state = State.BUILDING;
            b.awaitingRestore = true;
        }
        b.createdAt = tag.getLong("createdAt");

        if (v3) {
            ListTag list = tag.getList("areas", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                Area a = Area.load(list.getCompound(i));
                b.rooms.put(a.anchor, a);
            }
            ListTag pending = tag.getList("pending", Tag.TAG_INT_ARRAY);
            for (int i = 0; i < pending.size(); i++) {
                int[] p = pending.getIntArray(i);
                if (p.length == 3) b.pendingRooms.add(new BlockPos(p[0], p[1], p[2]));
            }
            b.doorsLocked = tag.getBoolean("doorsLocked");
            b.air = tag.contains("air") ? tag.getDouble("air") : 100.0;
            CompoundTag conn = tag.getCompound("connected");
            for (String key : conn.getAllKeys()) {
                try {
                    b.connectedAt.put(Long.parseLong(key), conn.getLong(key));
                } catch (NumberFormatException ignored) {
                }
            }
        } else {
            // v3, 10.4: перенос сохранений v2 — область ядра «По центру», комнаты с прежними кубами 5×5×5,
            // имена «Комната N», приоритет по порядку создания, все включены, воздух 100%.
            ListTag roomList = tag.getList("rooms", Tag.TAG_COMPOUND);
            for (int i = 0; i < roomList.size(); i++) {
                CompoundTag r = roomList.getCompound(i);
                NbtUtils.readBlockPos(r, "pos").ifPresent(p -> {
                    Area a = Area.centered(p.immutable(), p);
                    a.level = Math.max(1, Math.min(3, r.getInt("level")));
                    b.rooms.put(a.anchor, a);
                });
            }
            b.doorsLocked = BunkerConfig.SPEC.isLoaded() && BunkerConfig.DOOR_LOCKED_BY_DEFAULT.get();
        }
        if (tag.getInt("format") >= 4) {
            CompoundTag treeTag = tag.getCompound("tree");
            for (String k : treeTag.getAllKeys()) b.tree.put(k, treeTag.getInt(k));
            b.refreshLevel();
        } else {
            b.legacyLevel = oldLevel;
            b.level = oldLevel;
        }
        ListTag trustList = tag.getList("trusted", Tag.TAG_STRING);
        for (int i = 0; i < trustList.size(); i++) {
            try {
                b.trusted.add(UUID.fromString(trustList.getString(i)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return b;
    }
}
