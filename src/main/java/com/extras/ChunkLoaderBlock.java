package com.extras;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;

/** Right-click to switch the chunk it sits in on or off. */
public class ChunkLoaderBlock extends Block {
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    public ChunkLoaderBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(POWERED, false));
    }

    public static void register() {
        ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, Extras.id("chunk_loader"));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, Extras.id("chunk_loader"));
        Block block = new ChunkLoaderBlock(BlockBehaviour.Properties.of()
                .strength(3.0f, 6.0f)
                .lightLevel(state -> state.getValue(POWERED) ? 10 : 0)
                .setId(blockKey));
        Registry.register(BuiltInRegistries.BLOCK, blockKey, block);
        Registry.register(BuiltInRegistries.ITEM, itemKey,
                new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWERED);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel server) {
            boolean on = !state.getValue(POWERED);
            server.setBlockAndUpdate(pos, state.setValue(POWERED, on));
            server.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, on);
            if (player instanceof ServerPlayer sp) {
                sp.sendOverlayMessage(Component.literal("Chunk loader " + (on ? "ON" : "OFF")));
            }
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        if (state.getValue(POWERED) && !level.getBlockState(pos).is(this)) {
            level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false);
        }
    }
}
