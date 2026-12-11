package com.shardsofvoid.bunker.mixin;

import java.util.Optional;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;

/**
 * Наземные jigsaw-структуры (Big Lost City, деревни и т.п.) не ставятся на воду и в воду:
 * если в любой из 9 точек вокруг старта (шаг 16 блоков) над дном стоит жидкость — старт отменяется.
 * Жидкость видна как разница высот WORLD_SURFACE_WG и OCEAN_FLOOR_WG.
 */
@Mixin(JigsawStructure.class)
public abstract class JigsawStructureMixin {
    @Shadow @Final private Optional<Heightmap.Types> projectStartToHeightmap;

    @Inject(method = "findGenerationPoint", at = @At("RETURN"), cancellable = true)
    private void bunker$noWater(Structure.GenerationContext ctx, CallbackInfoReturnable<Optional<Structure.GenerationStub>> cir) {
        Optional<Structure.GenerationStub> stub = cir.getReturnValue();
        if (stub == null || stub.isEmpty() || projectStartToHeightmap.isEmpty()) return;
        BlockPos p = stub.get().position();
        for (int dx = -16; dx <= 16; dx += 16) {
            for (int dz = -16; dz <= 16; dz += 16) {
                int x = p.getX() + dx, z = p.getZ() + dz;
                int surface = ctx.chunkGenerator().getFirstFreeHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, ctx.heightAccessor(), ctx.randomState());
                int floor = ctx.chunkGenerator().getFirstFreeHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, ctx.heightAccessor(), ctx.randomState());
                if (surface > floor) {
                    cir.setReturnValue(Optional.empty());
                    return;
                }
            }
        }
    }
}
