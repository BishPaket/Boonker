package com.shardsofvoid.bunker.compat.jei;

import java.util.List;

import com.shardsofvoid.bunker.BunkerMod;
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
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** JEI: станция очистки металла — металлолом, куча металлолома, сломанный металл, патроны TACZ. */
public class RecyclerCategory implements IRecipeCategory<RecyclerCategory.Recipe> {
    public static final RecipeType<Recipe> TYPE = RecipeType.create(BunkerMod.MODID, "metal_recycler", Recipe.class);

    /** Выход: предмет и подпись под слотом («3%», «1–5»). */
    public record Output(ItemStack stack, Component note) {}

    /** Рецепт для показа: варианты сырья (листаются), выходы и время, тиков. */
    public record Recipe(List<ItemStack> inputs, List<Output> outputs, int ticks, Component hint) {}

    private static final int WIDTH = 150;
    private static final int HEIGHT = 50;

    private final IDrawable icon;
    private final IDrawableStatic slot;
    private final IDrawableStatic arrow;

    public RecyclerCategory(IGuiHelper gui) {
        this.icon = gui.createDrawableItemStack(new ItemStack(ModMachines.METAL_RECYCLER_ITEM.get()));
        this.slot = gui.getSlotDrawable();
        this.arrow = gui.getRecipeArrow();
    }

    @Override
    public RecipeType<Recipe> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("block.bunker.metal_recycler");
    }

    @Override
    public int getWidth() {
        return WIDTH;
    }

    @Override
    public int getHeight() {
        return HEIGHT;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Recipe recipe, IFocusGroup focuses) {
        builder.addSlot(RecipeIngredientRole.INPUT, 9, 9)
                .setBackground(slot, -1, -1)
                .addIngredients(VanillaTypes.ITEM_STACK, recipe.inputs());
        for (int i = 0; i < recipe.outputs().size(); i++) {
            Output out = recipe.outputs().get(i);
            builder.addSlot(RecipeIngredientRole.OUTPUT, 69 + i * 26, 9)
                    .setBackground(slot, -1, -1)
                    .addItemStack(out.stack())
                    .addRichTooltipCallback((view, tooltip) -> tooltip.add(out.note().copy().withStyle(ChatFormatting.GOLD)));
        }
    }

    @Override
    public void draw(Recipe recipe, IRecipeSlotsView slots, GuiGraphics g, double mouseX, double mouseY) {
        arrow.draw(g, 34, 9);
        Font font = Minecraft.getInstance().font;
        for (int i = 0; i < recipe.outputs().size(); i++) {
            Component note = recipe.outputs().get(i).note();
            int cx = 69 + i * 26 + 8;
            g.drawString(font, note, cx - font.width(note) / 2, 29, 0xFF606060, false);
        }
        Component time = Component.translatable("jei.bunker.seconds", fmt(recipe.ticks() / 20.0));
        g.drawString(font, time, 9 + 8 - font.width(time) / 2, 29, 0xFF606060, false);
        if (recipe.hint() != null) g.drawString(font, recipe.hint(), 0, HEIGHT - 9, 0xFF808080, false);
    }

    static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.format(java.util.Locale.ROOT, "%.1f", v);
    }
}
