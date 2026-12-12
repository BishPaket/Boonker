package com.shardsofvoid.bunker.energy;

import com.shardsofvoid.bunker.block.ElectricStoveBlock;
import com.shardsofvoid.bunker.registry.ModMachines;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Электрическая плита: источник жара для кастрюли и сковороды Farmer's Delight (тег farmersdelight:heat_sources).
 * Греет (lit=true), только пока работает от сети бункера; огня и дыма нет, воздух бункера не тратит.
 */
public class ElectricStoveBlockEntity extends BunkerMachineBlockEntity {
    public ElectricStoveBlockEntity(BlockPos pos, BlockState state) {
        super(ModMachines.ELECTRIC_STOVE_BE.get(), pos, state, MachineKind.ELECTRIC_STOVE);
    }

    @Override
    protected void onStatusChanged() {
        super.onStatusChanged();
        Level level = getLevel();
        if (level == null || level.isClientSide) return;
        BlockState state = level.getBlockState(worldPosition);
        if (!state.hasProperty(ElectricStoveBlock.LIT)) return;
        boolean lit = status == MachineStatus.WORKING;
        if (state.getValue(ElectricStoveBlock.LIT) != lit) level.setBlock(worldPosition, state.setValue(ElectricStoveBlock.LIT, lit), 3);
    }
}
