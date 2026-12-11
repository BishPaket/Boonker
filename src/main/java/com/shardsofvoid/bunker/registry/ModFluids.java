package com.shardsofvoid.bunker.registry;

import com.shardsofvoid.bunker.BunkerMod;
import com.shardsofvoid.bunker.item.DirtyWaterBottleItem;

import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.pathfinder.PathType;
import net.neoforged.neoforge.common.SoundActions;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * «Загрязнённая вода» — природная вода мира Wastelands. Ведёт себя как вода (плавание, лодки, рыба:
 * обе жидкости в теге minecraft:water), но не увлажняет пашню и тростник, а ведро и бутылка набирают её же.
 * Очищается на станции водоочистки бункера.
 */
public final class ModFluids {
    public static final DeferredRegister<FluidType> TYPES = DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, BunkerMod.MODID);
    public static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, BunkerMod.MODID);
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(BunkerMod.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(BunkerMod.MODID);

    /** Цвет жижи (ARGB): мутная буро-зелёная. Используется для блока, ведра, бутылки и тумана. */
    public static final int COLOR = 0xFF6E7A2C;

    public static final DeferredHolder<FluidType, FluidType> TYPE = TYPES.register("dirty_water", () -> new FluidType(
            FluidType.Properties.create()
                    .descriptionId("block.bunker.dirty_water")
                    .fallDistanceModifier(0F)
                    .canExtinguish(true)
                    .canConvertToSource(true)
                    .supportsBoating(true)
                    .canSwim(true)
                    .canDrown(true)
                    .canHydrate(false)
                    .pathType(PathType.WATER)
                    .adjacentPathType(PathType.WATER_BORDER)
                    .motionScale(0.014D)
                    .sound(SoundActions.BUCKET_FILL, SoundEvents.BUCKET_FILL)
                    .sound(SoundActions.BUCKET_EMPTY, SoundEvents.BUCKET_EMPTY)
                    .sound(SoundActions.FLUID_VAPORIZE, SoundEvents.FIRE_EXTINGUISH)));

    public static final DeferredHolder<Fluid, BaseFlowingFluid.Source> SOURCE =
            FLUIDS.register("dirty_water", () -> new BaseFlowingFluid.Source(properties()));
    public static final DeferredHolder<Fluid, BaseFlowingFluid.Flowing> FLOWING =
            FLUIDS.register("flowing_dirty_water", () -> new BaseFlowingFluid.Flowing(properties()));

    public static final DeferredBlock<LiquidBlock> BLOCK = BLOCKS.register("dirty_water",
            () -> new LiquidBlock((FlowingFluid) SOURCE.get(), BlockBehaviour.Properties.ofFullCopy(Blocks.WATER)));

    public static final DeferredItem<BucketItem> BUCKET = ITEMS.registerItem("dirty_water_bucket",
            p -> new BucketItem(SOURCE.get(), p.craftRemainder(Items.BUCKET).stacksTo(1)));

    public static final DeferredItem<DirtyWaterBottleItem> BOTTLE = ITEMS.registerItem("dirty_water_bottle",
            p -> new DirtyWaterBottleItem(p.craftRemainder(Items.GLASS_BOTTLE).stacksTo(1)));

    private static BaseFlowingFluid.Properties properties() {
        // как у ванильной воды: растекается на 4 блока, тик 5
        return new BaseFlowingFluid.Properties(TYPE, SOURCE, FLOWING)
                .bucket(BUCKET).block(BLOCK)
                .slopeFindDistance(4).levelDecreasePerBlock(1).tickRate(5).explosionResistance(100F);
    }

    public static boolean isDirty(Fluid fluid) {
        return fluid == SOURCE.get() || fluid == FLOWING.get();
    }

    private ModFluids() {}
}
