package com.shardsofvoid.bunker.block;

import com.mojang.serialization.MapCodec;
import com.shardsofvoid.bunker.energy.MachineKind;

import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Электрическая плита: энергоблок с LIT — Farmer's Delight считает плиту источником жара, только когда она включена. */
public class ElectricStoveBlock extends MachineBlock {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public ElectricStoveBlock(Properties properties) {
        super(MachineKind.ELECTRIC_STOVE, properties);
        registerDefaultState(defaultBlockState().setValue(LIT, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return simpleCodec(ElectricStoveBlock::new);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LIT);
    }

    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        BlockState s = super.getStateForPlacement(context);
        return s == null ? null : s.setValue(LIT, false);
    }
}
