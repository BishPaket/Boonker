package com.shardsofvoid.bunker.item;

import java.util.List;

import com.shardsofvoid.bunker.config.BunkerConfig;
import com.shardsofvoid.bunker.radiation.RadiationSystem;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/** Бутылка загрязнённой воды: выпил — + доля максимальной дозы радиации и отравление. */
public class DirtyWaterBottleItem extends Item {
    public DirtyWaterBottleItem(Properties properties) {
        super(properties);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (!level.isClientSide) {
            if (entity instanceof ServerPlayer player) {
                double add = BunkerConfig.DIRTY_DRINK_RADIATION.get() * RadiationSystem.maxDose();
                if (add > 0) RadiationSystem.setDose(player, RadiationSystem.getDose(player) + add);
                player.awardStat(Stats.ITEM_USED.get(this));
            }
            int seconds = BunkerConfig.DIRTY_POISON_SECONDS.get();
            if (seconds > 0) {
                entity.addEffect(new MobEffectInstance(MobEffects.POISON, seconds * 20, BunkerConfig.DIRTY_POISON_LEVEL.get() - 1));
            }
        }
        if (entity instanceof Player player && player.getAbilities().instabuild) return stack;
        ItemStack bottle = new ItemStack(Items.GLASS_BOTTLE);
        if (entity instanceof Player player) return ItemUtils.createFilledResult(stack, player, bottle, false);
        stack.shrink(1);
        return stack.isEmpty() ? bottle : stack;
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 32;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.DRINK;
    }

    @Override
    public SoundEvent getDrinkingSound() {
        return SoundEvents.GENERIC_DRINK;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return ItemUtils.startUsingInstantly(level, player, hand);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.bunker.dirty_water_bottle.tooltip").withStyle(ChatFormatting.DARK_GREEN));
        tooltip.add(Component.translatable("item.bunker.dirty_water_bottle.tooltip2").withStyle(ChatFormatting.GRAY));
    }
}
