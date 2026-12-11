package com.shardsofvoid.bunker.loot;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;

/**
 * Переработка лута всех генерируемых сундуков (таблицы с путём chests/... любого мода).
 * 1) Из готового лута убирается еда (кроме keep), а также всё из remove — то, что дальше выдаётся по своим шансам
 *    (металлолом, бункерный металл, патроны, оружие, лечение, слитки и самоцветы, незерит).
 * 2) Затем бросается таблица add_table (по умолчанию bunker:inject/chest_rework) и её предметы добавляются в сундук.
 * Списки — строки: "modid:item", "#namespace:tag" или "modid:*" (весь мод). Предметы модов, которых нет, пропускаются.
 * Всё меняется датапаком: data/bunker/loot_modifiers/chest_rework.json и data/bunker/loot_table/inject/chest_rework.json.
 */
public final class ChestReworkModifier extends LootModifier {
    public static final MapCodec<ChestReworkModifier> CODEC = RecordCodecBuilder.mapCodec(inst -> codecStart(inst).and(inst.group(
            Codec.STRING.listOf().optionalFieldOf("path_prefixes", List.of("chests/")).forGetter(m -> m.pathPrefixes),
            Codec.STRING.listOf().optionalFieldOf("exclude_tables", List.of()).forGetter(m -> m.excludeTables),
            Codec.BOOL.optionalFieldOf("remove_food", true).forGetter(m -> m.removeFood),
            Codec.STRING.listOf().optionalFieldOf("keep", List.of()).forGetter(m -> m.keepRaw),
            Codec.STRING.listOf().optionalFieldOf("remove", List.of()).forGetter(m -> m.removeRaw),
            ResourceLocation.CODEC.optionalFieldOf("add_table").forGetter(m -> m.addTable)
    )).apply(inst, ChestReworkModifier::new));

    private final List<String> pathPrefixes;
    private final List<String> excludeTables;
    private final boolean removeFood;
    private final List<String> keepRaw;
    private final List<String> removeRaw;
    private final Optional<ResourceLocation> addTable;
    private final Matcher keep;
    private final Matcher remove;

    public ChestReworkModifier(LootItemCondition[] conditions, List<String> pathPrefixes, List<String> excludeTables,
                               boolean removeFood, List<String> keep, List<String> remove, Optional<ResourceLocation> addTable) {
        super(conditions);
        this.pathPrefixes = pathPrefixes;
        this.excludeTables = excludeTables;
        this.removeFood = removeFood;
        this.keepRaw = keep;
        this.removeRaw = remove;
        this.addTable = addTable;
        this.keep = new Matcher(keep);
        this.remove = new Matcher(remove);
    }

    @Override
    protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
        ResourceLocation id = context.getQueriedLootTableId();
        if (id == null || !applies(id)) return loot;
        loot.removeIf(this::strip);
        addTable.ifPresent(tableId -> {
            ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE, tableId);
            context.getResolver().get(Registries.LOOT_TABLE, key)
                    .ifPresent(holder -> holder.value().getRandomItemsRaw(context, loot::add));
        });
        return loot;
    }

    private boolean applies(ResourceLocation id) {
        String full = id.toString();
        for (String ex : excludeTables) if (ex.equals(full)) return false;
        for (String p : pathPrefixes) if (id.getPath().startsWith(p)) return true;
        return false;
    }

    /** true — предмет убрать из исходного лута. */
    private boolean strip(ItemStack stack) {
        if (stack.isEmpty()) return true;
        if (keep.test(stack)) return false;
        if (remove.test(stack)) return true;
        return removeFood && stack.has(DataComponents.FOOD);
    }

    @Override
    public MapCodec<? extends IGlobalLootModifier> codec() {
        return CODEC;
    }

    /** Список "modid:item", "#ns:tag", "modid:*". */
    private static final class Matcher {
        private final List<ResourceLocation> items = new ArrayList<>();
        private final List<TagKey<Item>> tags = new ArrayList<>();
        private final List<String> namespaces = new ArrayList<>();

        Matcher(List<String> raw) {
            for (String s : raw) {
                String t = s.trim();
                if (t.isEmpty()) continue;
                if (t.startsWith("#")) {
                    ResourceLocation rl = ResourceLocation.tryParse(t.substring(1));
                    if (rl != null) tags.add(TagKey.create(Registries.ITEM, rl));
                } else if (t.endsWith(":*")) {
                    namespaces.add(t.substring(0, t.length() - 2));
                } else {
                    ResourceLocation rl = ResourceLocation.tryParse(t);
                    if (rl != null) items.add(rl);
                }
            }
        }

        boolean test(ItemStack stack) {
            Holder<Item> holder = stack.getItemHolder();
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (items.contains(key)) return true;
            if (namespaces.contains(key.getNamespace())) return true;
            for (TagKey<Item> tag : tags) if (holder.is(tag)) return true;
            return false;
        }
    }
}
