package com.shardsofvoid.bunker.compat.jei;

import java.util.List;

import com.shardsofvoid.bunker.BunkerMod;
import com.shardsofvoid.bunker.energy.WaterPurifierBlockEntity;
import com.shardsofvoid.bunker.registry.ModMachines;

import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;

/** JEI: станция водоочистки — 1000 mB воды + картридж → 4 бутылки чистой воды (по 250 mB). */
public class PurifierCategory implements IRecipeCategory<PurifierCategory.Recipe> {
    public static final RecipeType<Recipe> TYPE = RecipeType.create(BunkerMod.MODID, "water_purifier", Recipe.class);

    public record Recipe(List<ItemStack> cartridges, ItemStack bottles, int ticks) {}

    private final IDrawable icon;
    private final IDrawableStatic slot;
    private final IDrawableStatic arrow;

    public PurifierCategory(IGuiHelper gui) {
        this.icon = gui.createDrawableItemStack(new ItemStack(ModMachines.WATER_PURIFIER_ITEM.get()));
        this.slot = gui.getSlotDrawable();
        this.arrow = gui.getRecipeArrow();
    }

    @Override
    public RecipeType<Recipe> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("block.bunker.water_purifier");
    }

    @Override
    public int getWidth() {
        return 130;
    }

    @Override
    public int getHeight() {
        return 40;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Recipe recipe, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.INPUT, 9, 9)
                .setBackground(slot, -1, -1)
                .addFluidStack(Fluids.WATER, WaterPurifierBlockEntity.BATCH);
        builder.addSlot(RecipeIngredientRole.CATALYST, 31, 9)
                .setBackground(slot, -1, -1)
                .addIngredients(VanillaTypes.ITEM_STACK, recipe.cartridges());
        builder.addSlot(RecipeIngredientRole.OUTPUT, 95, 9)
                .setBackground(slot, -1, -1)
                .addItemStack(recipe.bottles());
    }

    @Override
    public void draw(Recipe recipe, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        arrow.draw(g, 58, 9);
        Font font = Minecraft.getInstance().font;
        Component time = Component.translatable("jei.bunker.seconds", RecyclerCategory.fmt(recipe.ticks() / 20.0));
        g.drawString(font, time, 58 + 12 - font.width(time) / 2, 29, 0xFF606060, false);
    }
}
