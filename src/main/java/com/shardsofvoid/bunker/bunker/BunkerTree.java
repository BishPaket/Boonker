package com.shardsofvoid.bunker.bunker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.shardsofvoid.bunker.BunkerMod;
import com.shardsofvoid.bunker.config.BunkerConfig;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Древо улучшений бункера. Узлы — data/&lt;namespace&gt;/bunker_tree/&lt;узел&gt;.json:
 * <pre>
 * { "icon": "minecraft:redstone", "x": 0, "y": 0, "order": 10,
 *   "base":   { "generation": 22 },                       // значения при ранге 0
 *   "levels": [
 *     { "cost": [ {"item": "bunker:bunker_metal", "count": 16} ],
 *       "requires": { "core_power": 2 },                   // ранги других узлов, нужные для этого уровня
 *       "effects": { "generation": 37 } }                  // значения на этом уровне (не прибавка)
 *   ] }
 * </pre>
 * Эффекты (значение берётся из текущего ранга узла; если ключ есть у нескольких узлов — максимум):
 * generation (FE/t ядра), generators (генераторов каждого типа), batteries, inlets (энерговводы),
 * core_xz / core_y, room_xz / room_y (пределы внутреннего размера), max_rooms, dose_decay (ед./с), mob_effects.
 * Узел из другого namespace с тем же путём перекрывает встроенный; пустой levels убирает узел.
 * Название и описание — ключи bunker.tree.&lt;узел&gt; и bunker.tree.&lt;узел&gt;.desc.
 */
public final class BunkerTree extends SimpleJsonResourceReloadListener {
    private static final Gson GSON = new GsonBuilder().create();

    public record Cost(Optional<Item> item, Optional<TagKey<Item>> tag, int count) {
        public boolean test(ItemStack stack) {
            if (item.isPresent()) return stack.is(item.get());
            return tag.isPresent() && stack.is(tag.get());
        }

        public ItemStack displayStack() {
            Item display = item.orElseGet(() -> tag.flatMap(t -> BuiltInRegistries.ITEM.getTag(t)
                    .flatMap(set -> set.stream().findFirst().map(Holder::value))).orElse(Items.BARRIER));
            return new ItemStack(display, Math.max(1, Math.min(99, count)));
        }

        public int countIn(Player player) {
            int total = 0;
            for (ItemStack s : player.getInventory().items) if (!s.isEmpty() && test(s)) total += s.getCount();
            for (ItemStack s : player.getInventory().offhand) if (!s.isEmpty() && test(s)) total += s.getCount();
            return total;
        }
    }

    public record EffectDef(Holder<MobEffect> effect, int amplifier) {
        public MobEffectInstance create(int duration) {
            return new MobEffectInstance(effect, duration, amplifier, true, false, true);
        }
    }

    /** Значения эффектов одного ранга узла. Отсутствующий ключ — null / пусто. */
    public record Effects(Map<String, Double> numbers, List<EffectDef> mobEffects) {
        static final Effects NONE = new Effects(Map.of(), List.of());
    }

    public record Level(List<Cost> cost, Map<String, Integer> requires, Effects effects) {}

    /**
     * Узел. tab — вкладка: "bunker" (древо бункера, ранги у бункера) или "implant" (имплант, ранги у игрока).
     * stations — для импланта: какие крафтовые станции открывает узел (namespace, префикс*, mod:block, #тег, *).
     */
    public record Node(String id, Item icon, int x, int y, int order, Effects base, List<Level> levels, String tab, List<String> stations) {
        public int maxRank() {
            return levels.size();
        }

        /** Эффекты при ранге rank (0 — base). */
        public Effects at(int rank) {
            if (rank <= 0 || levels.isEmpty()) return base;
            return levels.get(Math.min(rank, levels.size()) - 1).effects();
        }

        public MutableComponent title() {
            return Component.translatableWithFallback("bunker.tree." + id, id);
        }

        public MutableComponent description() {
            return Component.translatableWithFallback("bunker.tree." + id + ".desc", "");
        }
    }

    /** Итоговые возможности бункера по рангам древа. */
    public record Stats(int generation, int generators, int batteries, int inlets, int coreXZ, int coreY, int roomXZ, int roomY,
                        int maxRooms, double doseDecay, List<EffectDef> effects) {}

    /** Ключи числовых эффектов и значения, если ни один узел их не задаёт. */
    public static final Map<String, Double> DEFAULTS;

    static {
        Map<String, Double> d = new LinkedHashMap<>();
        d.put("generation", 13.0);
        d.put("generators", 1.0);
        d.put("batteries", 1.0);
        d.put("inlets", 1.0);
        d.put("core_xz", 5.0);
        d.put("core_y", 5.0);
        d.put("room_xz", 5.0);
        d.put("room_y", 5.0);
        d.put("max_rooms", 0.0);
        d.put("dose_decay", 0.0);
        DEFAULTS = Map.copyOf(d);
    }

    private static Map<String, Node> nodes = Map.of();
    /** Растёт при каждой перезагрузке датапаков — кэш Stats в бункерах сбрасывается. */
    private static int version = 1;

    public BunkerTree() {
        super(GSON, "bunker_tree");
    }

    public static int version() {
        return version;
    }

    /** Узлы в порядке order, затем id. */
    public static List<Node> nodes() {
        return nodes(TAB_BUNKER);
    }

    public static final String TAB_BUNKER = "bunker";
    public static final String TAB_IMPLANT = "implant";

    /** Узлы вкладки в порядке order, затем id. */
    public static List<Node> nodes(String tab) {
        List<Node> list = new ArrayList<>();
        for (Node n : nodes.values()) if (n.tab().equals(tab)) list.add(n);
        list.sort(Comparator.comparingInt(Node::order).thenComparing(Node::id));
        return list;
    }

    @Nullable
    public static Node node(String id) {
        return nodes.get(id);
    }

    // ================================================================ расчёт

    public static Stats compute(Map<String, Integer> ranks) {
        Map<String, Double> values = new LinkedHashMap<>();
        List<EffectDef> mob = new ArrayList<>();
        for (Node n : nodes.values()) {
            if (!n.tab().equals(TAB_BUNKER)) continue;
            Effects e = n.at(ranks.getOrDefault(n.id(), 0));
            for (Map.Entry<String, Double> v : e.numbers().entrySet()) values.merge(v.getKey(), v.getValue(), Math::max);
            mob.addAll(e.mobEffects());
        }
        java.util.function.ToDoubleFunction<String> get = k -> values.getOrDefault(k, DEFAULTS.getOrDefault(k, 0.0));
        int coreXZ = clamp((int) get.applyAsDouble("core_xz"), Area.BASE_INNER, BunkerConfig.CORE_CAP_HORIZONTAL.get());
        int coreY = clamp((int) get.applyAsDouble("core_y"), Area.BASE_INNER, BunkerConfig.CORE_CAP_VERTICAL.get());
        int roomXZ = clamp((int) get.applyAsDouble("room_xz"), Area.BASE_INNER, BunkerConfig.ROOM_CAP_HORIZONTAL.get());
        int roomY = clamp((int) get.applyAsDouble("room_y"), Area.BASE_INNER, BunkerConfig.ROOM_CAP_VERTICAL.get());
        return new Stats(
                Math.max(0, (int) get.applyAsDouble("generation")),
                Math.max(0, (int) get.applyAsDouble("generators")),
                Math.max(0, (int) get.applyAsDouble("batteries")),
                Math.max(1, (int) get.applyAsDouble("inlets")),
                coreXZ, coreY, roomXZ, roomY,
                Math.max(0, (int) get.applyAsDouble("max_rooms")),
                Math.max(0, get.applyAsDouble("dose_decay")),
                List.copyOf(mob));
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(Math.max(lo, hi), v));
    }

    /** Чего не хватает для следующего ранга узла (null — требования выполнены). */
    @Nullable
    public static Component missingRequirement(Node node, Map<String, Integer> ranks) {
        int rank = ranks.getOrDefault(node.id(), 0);
        if (rank >= node.maxRank()) return null;
        for (Map.Entry<String, Integer> r : node.levels().get(rank).requires().entrySet()) {
            if (ranks.getOrDefault(r.getKey(), 0) < r.getValue()) {
                Node other = node(r.getKey());
                Component name = other == null ? Component.literal(r.getKey()) : other.title();
                return Component.translatable("gui.bunker.tree.requires", name, r.getValue());
            }
        }
        return null;
    }

    /** Строка эффекта для подсказки: «Выработка ядра: 37 FE/t». */
    public static Component describeEffect(String key, double value) {
        String shown = value == Math.rint(value) ? Integer.toString((int) value) : String.format(java.util.Locale.ROOT, "%.2f", value);
        return Component.translatableWithFallback("bunker.tree.effect." + key, key + ": %s", shown);
    }

    // ================================================================ загрузка

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> data, ResourceManager manager, ProfilerFiller profiler) {
        Map<String, ResourceLocation> chosen = new LinkedHashMap<>();
        for (ResourceLocation id : data.keySet()) {
            ResourceLocation prev = chosen.get(id.getPath());
            // файл не из bunker перекрывает встроенный
            if (prev == null || prev.getNamespace().equals(BunkerMod.MODID)) chosen.put(id.getPath(), id);
        }
        Map<String, Node> out = new LinkedHashMap<>();
        for (Map.Entry<String, ResourceLocation> e : chosen.entrySet()) {
            try {
                Node n = parse(e.getKey(), data.get(e.getValue()).getAsJsonObject());
                if (!n.levels().isEmpty()) out.put(n.id(), n);
            } catch (RuntimeException ex) {
                BunkerMod.LOGGER.error("Ошибка в узле древа {}: {}", e.getValue(), ex.toString());
            }
        }
        nodes = Map.copyOf(out);
        version++;
        BunkerMod.LOGGER.info("Древо улучшений бункера: {} узлов", nodes.size());
    }

    private static Node parse(String id, JsonObject o) {
        Item icon = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(GsonHelper.getAsString(o, "icon", "minecraft:iron_ingot")))
                .orElse(Items.IRON_INGOT);
        Effects base = parseEffects(GsonHelper.getAsJsonObject(o, "base", new JsonObject()));
        List<Level> levels = new ArrayList<>();
        for (JsonElement el : GsonHelper.getAsJsonArray(o, "levels", new JsonArray())) {
            JsonObject lo = el.getAsJsonObject();
            List<Cost> cost = new ArrayList<>();
            for (JsonElement c : GsonHelper.getAsJsonArray(lo, "cost", new JsonArray())) cost.add(parseCost(c.getAsJsonObject()));
            Map<String, Integer> requires = new LinkedHashMap<>();
            JsonObject req = GsonHelper.getAsJsonObject(lo, "requires", new JsonObject());
            for (String k : req.keySet()) requires.put(k, req.get(k).getAsInt());
            levels.add(new Level(List.copyOf(cost), java.util.Collections.unmodifiableMap(requires),
                    parseEffects(GsonHelper.getAsJsonObject(lo, "effects", new JsonObject()))));
        }
        List<String> stations = new ArrayList<>();
        for (JsonElement el : GsonHelper.getAsJsonArray(o, "stations", new JsonArray())) stations.add(el.getAsString());
        return new Node(id, icon, GsonHelper.getAsInt(o, "x", 0), GsonHelper.getAsInt(o, "y", 0),
                GsonHelper.getAsInt(o, "order", 100), base, List.copyOf(levels), GsonHelper.getAsString(o, "tab", TAB_BUNKER),
                List.copyOf(stations));
    }

    private static Cost parseCost(JsonObject co) {
        int count = GsonHelper.getAsInt(co, "count", 1);
        if (co.has("item")) {
            ResourceLocation id = ResourceLocation.parse(GsonHelper.getAsString(co, "item"));
            Item item = BuiltInRegistries.ITEM.getOptional(id).orElseThrow(() -> new IllegalArgumentException("неизвестный предмет " + id));
            return new Cost(Optional.of(item), Optional.empty(), count);
        }
        ResourceLocation id = ResourceLocation.parse(GsonHelper.getAsString(co, "tag"));
        return new Cost(Optional.empty(), Optional.of(TagKey.create(Registries.ITEM, id)), count);
    }

    private static Effects parseEffects(JsonObject o) {
        Map<String, Double> numbers = new LinkedHashMap<>();
        List<EffectDef> mob = new ArrayList<>();
        for (String k : o.keySet()) {
            if (k.equals("mob_effects")) {
                for (JsonElement e : o.getAsJsonArray(k)) {
                    JsonObject eo = e.getAsJsonObject();
                    ResourceLocation id = ResourceLocation.parse(GsonHelper.getAsString(eo, "id"));
                    BuiltInRegistries.MOB_EFFECT.getHolder(id).ifPresentOrElse(
                            h -> mob.add(new EffectDef(h, GsonHelper.getAsInt(eo, "amplifier", 0))),
                            () -> BunkerMod.LOGGER.warn("bunker_tree: неизвестный эффект {}", id));
                }
            } else {
                if (!DEFAULTS.containsKey(k)) BunkerMod.LOGGER.warn("bunker_tree: неизвестный эффект «{}»", k);
                numbers.put(k, o.get(k).getAsDouble());
            }
        }
        return new Effects(java.util.Collections.unmodifiableMap(numbers), List.copyOf(mob));
    }
}
