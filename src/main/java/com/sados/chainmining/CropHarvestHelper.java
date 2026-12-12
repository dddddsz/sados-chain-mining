package com.sados.chainmining;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

public final class CropHarvestHelper {
    private CropHarvestHelper() {}

    public static boolean isCrop(BlockState state) {
        Block block = state.getBlock();
        return block instanceof CropBlock || block instanceof NetherWartBlock || block instanceof CocoaBlock;
    }

    public static boolean isMatureCrop(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof CropBlock crop) {
            return crop.isMaxAge(state);
        }
        if (block instanceof NetherWartBlock) {
            return state.getValue(NetherWartBlock.AGE) >= NetherWartBlock.MAX_AGE;
        }
        if (block instanceof CocoaBlock) {
            return state.getValue(CocoaBlock.AGE) >= CocoaBlock.MAX_AGE;
        }
        return false;
    }

    private static @Nullable BlockState getReplantState(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof CropBlock crop) {
            return crop.getStateForAge(0);
        }
        if (block instanceof NetherWartBlock) {
            return state.setValue(NetherWartBlock.AGE, 0);
        }
        if (block instanceof CocoaBlock) {
            return state.setValue(CocoaBlock.AGE, 0);
        }
        return null;
    }

    private static Item getSeedItem(ServerLevel level, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        if (block instanceof NetherWartBlock) {
            return Items.NETHER_WART;
        }
        if (block instanceof CocoaBlock) {
            return Items.COCOA_BEANS;
        }
        return state.getCloneItemStack(level, pos, false).getItem();
    }

    public static boolean harvestAndReplant(
            ServerLevel level,
            BlockPos pos,
            BlockPos dropOrigin,
            BlockState state,
            ServerPlayer player,
            ItemStack tool
    ) {
        if (!isMatureCrop(state)) {
            return false;
        }
        BlockState replantState = getReplantState(state);
        if (replantState == null) {
            return false;
        }

        List<ItemStack> drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos), player, tool);
        Item seedItem = getSeedItem(level, pos, state);

        boolean consumedSeed = player.isCreative();
        if (!consumedSeed && seedItem != Items.AIR) {
            for (ItemStack drop : drops) {
                if (!drop.isEmpty() && drop.is(seedItem)) {
                    drop.shrink(1);
                    consumedSeed = true;
                    break;
                }
            }
        }
        if (!consumedSeed && seedItem != Items.AIR) {
            for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                ItemStack invStack = player.getInventory().getItem(i);
                if (!invStack.isEmpty() && invStack.is(seedItem)) {
                    invStack.shrink(1);
                    consumedSeed = true;
                    break;
                }
            }
        }

        if (consumedSeed) {
            level.setBlock(pos, replantState, Block.UPDATE_ALL);
        } else {
            level.removeBlock(pos, false);
        }

        for (ItemStack drop : drops) {
            if (!drop.isEmpty()) {
                Block.popResource(level, dropOrigin, drop);
            }
        }
        return true;
    }
}
