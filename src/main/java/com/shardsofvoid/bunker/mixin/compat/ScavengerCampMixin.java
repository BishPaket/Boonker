package com.shardsofvoid.bunker.mixin.compat;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** Палатки (лагерь мародёров) Wastelands не ставятся на воду: жидкость у поверхности в 3×3 точках — отмена. */
@Pseudo
@Mixin(targets = "org.takesome.necrosteam.world.feature.ScavengerCampFeature", remap = false)
public abstract class ScavengerCampMixin {
    @Inject(method = "place(Lnet/minecraft/world/level/levelgen/feature/FeaturePlaceContext;)Z", at = @At("HEAD"),
            cancellable = true, remap = false, require = 0)
    private void bunker$noWater(FeaturePlaceContext<NoneFeatureConfiguration> ctx, CallbackInfoReturnable<Boolean> cir) {
        WorldGenLevel level = ctx.level();
        BlockPos o = ctx.origin();
        for (int dx = -8; dx <= 8; dx += 8) {
            for (int dz = -8; dz <= 8; dz += 8) {
                BlockPos top = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE_WG, o.offset(dx, 0, dz));
                if (!level.getFluidState(top).isEmpty() || !level.getFluidState(top.below()).isEmpty()) {
                    cir.setReturnValue(false);
                    return;
                }
            }
        }
    }
}
