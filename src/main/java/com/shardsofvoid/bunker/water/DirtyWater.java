package com.shardsofvoid.bunker.water;

import java.util.List;

import com.shardsofvoid.bunker.BunkerMod;
import com.shardsofvoid.bunker.config.BunkerConfig;
import com.shardsofvoid.bunker.registry.ModAttachments;
import com.shardsofvoid.bunker.registry.ModFluids;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;

/**
 * Загрязнённая вода мира Wastelands:
 * <ul>
 *   <li>при загрузке чанка в «грязном» измерении вся ванильная вода один раз заменяется на загрязнённую
 *       (отметка в attachment чанка, поэтому разлитая позже очищенная вода остаётся чистой);</li>
 *   <li>пустая бутылка набирает из неё «Бутылку загрязнённой воды» (ведро — само, через жидкость);</li>
 *   <li>растения рядом с ней не растут и подсыхают. Пашню и тростник она не увлажняет (FluidType.canHydrate=false).</li>
 * </ul>
 */
public final class DirtyWater {
    /** Версия прохода замены. Поднять, если правила замены поменяются и старые чанки нужно пройти заново. */
    public static final int PASS_VERSION = 2;

    private DirtyWater() {}

    public static boolean isDirtyDimension(Level level) {
        if (!BunkerConfig.SPEC.isLoaded()) return false;
        List<? extends String> dims = BunkerConfig.DIRTY_DIMENSIONS.get();
        return dims.contains(level.dimension().location().toString());
    }

    public static boolean isDirty(FluidState state) {
        return ModFluids.isDirty(state.getType());
    }

    // ---------------------------------------------------------------- замена воды в чанках

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        if (!BunkerConfig.SPEC.isLoaded() || !BunkerConfig.DIRTY_CONVERT.get() || !isDirtyDimension(level)) return;
        if (chunk.getData(ModAttachments.DIRTY_WATER_PASS) >= PASS_VERSION) return;
        if (!level.getServer().isSameThread()) {
            // на всякий случай: менять блоки только в главном потоке
            level.getServer().execute(() -> {
                if (chunk.getData(ModAttachments.DIRTY_WATER_PASS) < PASS_VERSION) convert(level, chunk);
            });
            return;
        }
        convert(level, chunk);
    }

    /** Заменить воду в чанке. Свет и карты высот не меняются: вода и жижа одинаково гасят свет и «твёрдые» для карт высот. */
    static int convert(ServerLevel level, LevelChunk chunk) {
        boolean plants = BunkerConfig.DIRTY_REMOVE_WATER_PLANTS.get();
        LevelChunkSection[] sections = chunk.getSections();
        int changed = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        try {
            for (int i = 0; i < sections.length; i++) {
                LevelChunkSection section = sections[i];
                if (section == null || section.hasOnlyAir()) continue;
                if (!section.maybeHas(s -> replacement(s, plants) != null)) continue;
                int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            BlockState state = section.getBlockState(x, y, z);
                            BlockState repl = replacement(state, plants);
                            if (repl == null) continue;
                            section.setBlockState(x, y, z, repl, false);
                            changed++;
                            // если чанк уже отправлен игрокам — разошлём изменения; иначе вызов ничего не делает
                            level.getChunkSource().blockChanged(pos.set(baseX + x, baseY + y, baseZ + z));
                        }
                    }
                }
            }
        } catch (RuntimeException e) {
            BunkerMod.LOGGER.warn("Загрязнённая вода: не удалось обработать чанк {}", chunk.getPos(), e);
        }
        chunk.setData(ModAttachments.DIRTY_WATER_PASS, PASS_VERSION);
        chunk.setUnsaved(true);
        return changed;
    }

    /**
     * Чем заменить блок, или null — не трогать. Жижа не умеет «заливать» блоки, поэтому залитые водой блоки
     * (лишайник, ступени, плиты) иначе остались бы источниками чистой воды: заменяемые растения становятся жижей,
     * остальное просто осушается (waterlogged=false).
     */
    private static BlockState replacement(BlockState state, boolean plants) {
        Block block = state.getBlock();
        if (block == Blocks.WATER) {
            return ModFluids.BLOCK.get().defaultBlockState().setValue(LiquidBlock.LEVEL, state.getValue(LiquidBlock.LEVEL));
        }
        if (plants && (block == Blocks.SEAGRASS || block == Blocks.TALL_SEAGRASS || block == Blocks.KELP
                || block == Blocks.KELP_PLANT || block == Blocks.BUBBLE_COLUMN)) {
            return ModFluids.BLOCK.get().defaultBlockState();
        }
        if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
            if (plants && state.canBeReplaced()) return ModFluids.BLOCK.get().defaultBlockState();
            return state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        return null;
    }

    // ---------------------------------------------------------------- бутылка

    /** Пустая бутылка по загрязнённой воде даёт «Бутылку загрязнённой воды», а не ванильную воду (жижа в теге minecraft:water). */
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        ItemStack stack = event.getItemStack();
        if (!stack.is(Items.GLASS_BOTTLE)) return;
        Player player = event.getEntity();
        Level level = event.getLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getViewVector(1F).scale(player.blockInteractionRange()));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = hit.getBlockPos();
        if (!level.mayInteract(player, pos) || !isDirty(level.getFluidState(pos))) return;

        level.playSound(player, player.getX(), player.getY(), player.getZ(), SoundEvents.BOTTLE_FILL, SoundSource.NEUTRAL, 1.0F, 1.0F);
        level.gameEvent(player, GameEvent.FLUID_PICKUP, pos);
        player.awardStat(Stats.ITEM_USED.get(Items.GLASS_BOTTLE));
        player.setItemInHand(event.getHand(), ItemUtils.createFilledResult(stack, player, new ItemStack(ModFluids.BOTTLE.get())));
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
    }

    // ---------------------------------------------------------------- растения

    /** Растения рядом с загрязнённой водой не растут и иногда подсыхают (стадия роста −1). */
    public static void onCropGrow(CropGrowEvent.Pre event) {
        LevelAccessor level = event.getLevel();
        if (level.isClientSide() || !BunkerConfig.SPEC.isLoaded()) return;
        int r = BunkerConfig.DIRTY_CROP_RADIUS.get();
        if (r <= 0) return;
        BlockPos pos = event.getPos();
        if (!nearDirty(level, pos, r)) return;
        event.setResult(CropGrowEvent.Pre.Result.DO_NOT_GROW);
        if (level.getRandom().nextDouble() < BunkerConfig.DIRTY_CROP_WITHER_CHANCE.get()) {
            BlockState state = level.getBlockState(pos);
            for (Property<?> p : state.getProperties()) {
                if (p instanceof IntegerProperty age && "age".equals(p.getName())) {
                    int v = state.getValue(age);
                    int min = age.getPossibleValues().stream().mapToInt(Integer::intValue).min().orElse(0);
                    if (v > min) level.setBlock(pos, state.setValue(age, v - 1), Block.UPDATE_CLIENTS);
                    break;
                }
            }
        }
    }

    /** Как у пашни: по горизонтали ±r, по высоте от «уровня пашни» (−1) и на блок выше/ниже. */
    public static boolean nearDirty(LevelAccessor level, BlockPos pos, int r) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dy = -2; dy <= 1; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    m.set(pos.getX() + dx, pos.getY() + dy, pos.getZ() + dz);
                    if (isDirty(level.getFluidState(m))) return true;
                }
            }
        }
        return false;
    }
}
