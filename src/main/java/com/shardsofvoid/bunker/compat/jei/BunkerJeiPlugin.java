package com.shardsofvoid.bunker.compat.jei;

import java.util.ArrayList;
import java.util.List;

import com.shardsofvoid.bunker.BunkerMod;
import com.shardsofvoid.bunker.block.MachineBlock;
import com.shardsofvoid.bunker.compat.TaczBridge;
import com.shardsofvoid.bunker.config.BunkerConfig;
import com.shardsofvoid.bunker.item.RadSuitUpgradeRecipe;
import com.shardsofvoid.bunker.registry.ModComponents;
import com.shardsofvoid.bunker.registry.ModItems;
import com.shardsofvoid.bunker.registry.ModMachines;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.builder.IIngredientAcceptor;
import mezz.jei.api.recipe.category.extensions.vanilla.smithing.ISmithingCategoryExtension;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.IVanillaCategoryExtensionRegistration;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Интеграция с JEI (необязательная: без JEI класс не загружается).
 * Обычные крафты мода JEI показывает сам; здесь — станции и улучшение костюма на кузнечном столе.
 */
@JeiPlugin
public class BunkerJeiPlugin implements IModPlugin {
    private static final ResourceLocation UID = BunkerMod.id("jei");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    /** Значение серверного конфига; до подключения к миру — значение по умолчанию. */
    private static <T> T cfg(ModConfigSpec.ConfigValue<T> v) {
        try {
            return v.get();
        } catch (RuntimeException e) {
            return v.getDefault();
        }
    }

    private static Item item(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id.trim());
        if (rl == null) return Items.AIR;
        return BuiltInRegistries.ITEM.getOptional(rl).orElse(Items.AIR);
    }

    private static String pct(double chance) {
        return RecyclerCategory.fmt(Math.round(chance * 1000) / 10.0) + "%";
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration reg) {
        var gui = reg.getJeiHelpers().getGuiHelper();
        reg.addRecipeCategories(new RecyclerCategory(gui), new PurifierCategory(gui));
    }

    @Override
    public void registerVanillaCategoryExtensions(IVanillaCategoryExtensionRegistration reg) {
        reg.getSmithingCategory().addExtension(RadSuitUpgradeRecipe.class, new SuitUpgradeExtension());
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration reg) {
        reg.addRecipeCatalyst(ModMachines.METAL_RECYCLER_ITEM.get(), RecyclerCategory.TYPE);
        reg.addRecipeCatalyst(ModMachines.WATER_PURIFIER_ITEM.get(), PurifierCategory.TYPE);
    }

    @Override
    public void registerRecipes(IRecipeRegistration reg) {
        reg.addRecipes(RecyclerCategory.TYPE, recyclerRecipes());

        ItemStack bottles = cleanBottle();
        bottles.setCount(Math.max(1, com.shardsofvoid.bunker.energy.WaterPurifierBlockEntity.BATCH / 250));
        reg.addRecipes(PurifierCategory.TYPE, List.of(new PurifierCategory.Recipe(
                List.of(new ItemStack(ModMachines.WATER_FILTER_CARTRIDGE.get())), bottles, cfg(BunkerConfig.WATER_PURIFY_SECONDS) * 20)));

        // станции без «рецептов» — описание на вкладке информации
        reg.addItemStackInfo(new ItemStack(ModMachines.AIR_FILTER_UNIT_ITEM.get()), Component.translatable("jei.bunker.info.air_filter_unit"));
        reg.addItemStackInfo(new ItemStack(ModMachines.AIR_FILTER_CARTRIDGE.get()), Component.translatable("jei.bunker.info.air_filter_cartridge"));
        reg.addItemStackInfo(new ItemStack(ModMachines.WATER_FILTER_CARTRIDGE.get()), Component.translatable("jei.bunker.info.water_filter_cartridge"));
        reg.addItemStackInfo(new ItemStack(ModMachines.SUIT_STATION_ITEM.get()), Component.translatable("jei.bunker.info.suit_station"));
        reg.addItemStackInfo(new ItemStack(ModItems.RADSUIT_UPGRADE_TEMPLATE.get()), Component.translatable("jei.bunker.info.radsuit_upgrade"));
        reg.addItemStackInfo(new ItemStack(ModItems.BROKEN_BUNKER_METAL.get()), Component.translatable("jei.bunker.info.broken_bunker_metal"));
    }

    private static ItemStack cleanBottle() {
        try {
            return MachineBlock.cleanBottle();
        } catch (RuntimeException e) {
            return new ItemStack(Items.POTION);
        }
    }

    private static List<RecyclerCategory.Recipe> recyclerRecipes() {
        List<RecyclerCategory.Recipe> out = new ArrayList<>();
        double chance = cfg(BunkerConfig.RECYCLER_CHANCE);
        int lo = cfg(BunkerConfig.RECYCLER_FAIL_MIN);
        int hi = Math.max(lo, cfg(BunkerConfig.RECYCLER_FAIL_MAX));
        int seconds = cfg(BunkerConfig.RECYCLER_SECONDS);

        Item scrap = item(cfg(BunkerConfig.RECYCLER_INPUT));
        if (scrap != Items.AIR) {
            out.add(new RecyclerCategory.Recipe(List.of(new ItemStack(scrap)), List.of(
                    new RecyclerCategory.Output(new ItemStack(Items.NETHERITE_SCRAP), Component.literal(pct(chance))),
                    new RecyclerCategory.Output(new ItemStack(Items.IRON_NUGGET, hi), Component.literal(lo + "–" + hi))),
                    seconds * 20, Component.translatable("jei.bunker.recycler.scrap")));
        }
        Item pile = item(cfg(BunkerConfig.RECYCLER_PILE_INPUT));
        int units = cfg(BunkerConfig.RECYCLER_PILE_UNITS);
        if (pile != Items.AIR) {
            out.add(new RecyclerCategory.Recipe(List.of(new ItemStack(pile)), List.of(
                    new RecyclerCategory.Output(new ItemStack(Items.NETHERITE_SCRAP), Component.literal(pct(chance) + "×" + units)),
                    new RecyclerCategory.Output(new ItemStack(Items.IRON_NUGGET, Math.min(64, hi * units)), Component.literal(lo + "–" + hi + "×" + units))),
                    seconds * 20 * units, Component.translatable("jei.bunker.recycler.pile", units)));
        }
        out.add(new RecyclerCategory.Recipe(List.of(new ItemStack(ModItems.BROKEN_BUNKER_METAL.get())), List.of(
                new RecyclerCategory.Output(new ItemStack(ModItems.BUNKER_METAL.get()), Component.literal("100%"))),
                cfg(BunkerConfig.RECYCLER_BROKEN_SECONDS) * 20, null));

        // патроны TACZ: все калибры ганпаков; нет TACZ — рецепт не показываем
        List<ItemStack> ammo = new ArrayList<>(TaczBridge.allAmmo());
        if (ammo.isEmpty()) {
            for (String id : cfg(BunkerConfig.RECYCLER_AMMO_INPUTS)) {
                Item it = item(id);
                if (it != Items.AIR) ammo.add(new ItemStack(it));
            }
        }
        if (!ammo.isEmpty()) {
            int nuggets = cfg(BunkerConfig.RECYCLER_AMMO_NUGGETS);
            List<RecyclerCategory.Output> outs = new ArrayList<>();
            if (nuggets > 0) outs.add(new RecyclerCategory.Output(new ItemStack(Items.IRON_NUGGET, nuggets), Component.literal("100%")));
            outs.add(new RecyclerCategory.Output(new ItemStack(Items.GUNPOWDER), Component.literal(pct(cfg(BunkerConfig.RECYCLER_AMMO_GUNPOWDER_CHANCE)))));
            out.add(new RecyclerCategory.Recipe(ammo, outs, cfg(BunkerConfig.RECYCLER_AMMO_TICKS),
                    Component.translatable("jei.bunker.recycler.ammo", cfg(BunkerConfig.RECYCLER_AMMO_BATCH))));
        }
        return out;
    }

    /** Улучшение костюма на кузнечном столе: база — части нужного уровня, результат — они же уровнем выше. */
    private static final class SuitUpgradeExtension implements ISmithingCategoryExtension<RadSuitUpgradeRecipe> {
        private static List<ItemStack> withLevel(RadSuitUpgradeRecipe r, int level) {
            List<ItemStack> list = new ArrayList<>();
            for (ItemStack s : r.base().getItems()) {
                ItemStack c = s.copyWithCount(1);
                c.set(ModComponents.RADSUIT_LEVEL.get(), level);
                list.add(c);
            }
            return list;
        }

        @Override
        public <T extends IIngredientAcceptor<T>> void setTemplate(RadSuitUpgradeRecipe r, T acc) {
            acc.addIngredients(r.template());
        }

        @Override
        public <T extends IIngredientAcceptor<T>> void setBase(RadSuitUpgradeRecipe r, T acc) {
            acc.addItemStacks(withLevel(r, r.fromLevel()));
        }

        @Override
        public <T extends IIngredientAcceptor<T>> void setAddition(RadSuitUpgradeRecipe r, T acc) {
            List<ItemStack> list = new ArrayList<>();
            for (ItemStack s : r.addition().getItems()) list.add(s.copyWithCount(r.additionCount()));
            acc.addItemStacks(list);
        }

        @Override
        public <T extends IIngredientAcceptor<T>> void setOutput(RadSuitUpgradeRecipe r, T acc) {
            acc.addItemStacks(withLevel(r, r.toLevel()));
        }
    }
}
