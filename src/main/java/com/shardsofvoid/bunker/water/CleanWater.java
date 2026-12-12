package com.shardsofvoid.bunker.water;

import java.util.HashMap;
import java.util.Map;

import com.shardsofvoid.bunker.BunkerMod;
import com.shardsofvoid.bunker.config.BunkerConfig;
import com.shardsofvoid.bunker.registry.ModAttachments;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Обычная (чистая) вода ради баланса:
 * <ul>
 *   <li>не создаёт бесконечных источников — геймрул waterSourceConversion выключается при старте сервера.
 *       Загрязнённая вода — своя жидкость с canConvertToSource=true, геймрул её не касается;</li>
 *   <li>из одного источника бутылкой можно набрать water.bottleUsesPerSource раз (по умолчанию 4), потом он исчезает.</li>
 * </ul>
 */
public final class CleanWater {
    private CleanWater() {}

    public static void onServerStarted(ServerStartedEvent event) {
        if (!BunkerConfig.WATER_NO_INFINITE.get()) return;
        GameRules.BooleanValue rule = event.getServer().getGameRules().getRule(GameRules.RULE_WATER_SOURCE_CONVERSION);
        if (rule.get()) {
            rule.set(false, event.getServer());
            BunkerMod.LOGGER.info("Вода: геймрул waterSourceConversion выключен (water.noInfiniteSources)");
        }
    }

    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) return;
        ItemStack stack = event.getItemStack();
        if (!stack.is(Items.GLASS_BOTTLE)) return;
        int uses = BunkerConfig.WATER_BOTTLE_USES.get();
        if (uses <= 0) return;
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1F).scale(player.blockInteractionRange()));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = hit.getBlockPos();
        FluidState fluid = level.getFluidState(pos);
        if (fluid.getType() != Fluids.WATER || !fluid.isSource() || !level.mayInteract(player, pos)) return;

        // наполняем сами (как ванильная бутылка), чтобы сразу же убрать иссякший источник
        LevelChunk chunk = level.getChunkAt(pos);
        Map<String, Integer> counts = new HashMap<>(chunk.getData(ModAttachments.WATER_BOTTLE_USES));
        String key = Long.toString(pos.asLong());
        int used = counts.getOrDefault(key, 0) + 1;
        if (used >= uses) {
            counts.remove(key);
            BlockState state = level.getBlockState(pos);
            if (state.is(Blocks.WATER)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            else if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
                level.setBlock(pos, state.setValue(BlockStateProperties.WATERLOGGED, false), Block.UPDATE_ALL);
            }
        } else {
            counts.put(key, used);
        }
        chunk.setData(ModAttachments.WATER_BOTTLE_USES, Map.copyOf(counts));
        chunk.setUnsaved(true);

        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.BOTTLE_FILL, SoundSource.NEUTRAL, 1.0F, 1.0F);
        level.gameEvent(player, GameEvent.FLUID_PICKUP, pos);
        player.awardStat(Stats.ITEM_USED.get(Items.GLASS_BOTTLE));
        player.setItemInHand(event.getHand(), ItemUtils.createFilledResult(stack, player,
                PotionContents.createItemStack(Items.POTION, Potions.WATER)));
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }
}
