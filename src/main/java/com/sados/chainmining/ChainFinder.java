package com.sados.chainmining;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class ChainFinder {
    public static final int MAX_CHAIN_BLOCKS = 64;

    private ChainFinder() {}

    /**
     * Computes the maximum number of blocks that can be mined in one chain while keeping
     * at least 1 durability on any damageable main-hand tool.
     */
    public static int getMaxAllowedBlocks(Player player) {
        if (player.isCreative()) {
            return MAX_CHAIN_BLOCKS;
        }
        ItemStack tool = player.getMainHandItem();
        if (tool.isEmpty() || !tool.isDamageableItem()) {
            return MAX_CHAIN_BLOCKS;
        }
        int remaining = tool.getMaxDamage() - tool.getDamageValue();
        if (remaining <= 1) {
            return 0;
        }
        return Math.min(MAX_CHAIN_BLOCKS, remaining - 1);
    }

    /**
     * Finds up to {@code maxBlocks} connected blocks (26-connectivity) matching {@code targetBlock},
     * starting from {@code origin} (which is always index 0 if breakable).
     */
    public static List<BlockPos> findChainBlocks(BlockGetter level, BlockPos origin, Block targetBlock, int maxBlocks) {
        List<BlockPos> result = new ArrayList<>();
        if (maxBlocks <= 0) {
            return result;
        }

        BlockState originState = level.getBlockState(origin);
        if (originState.isAir() || originState.getBlock() != targetBlock || originState.getDestroySpeed(level, origin) < 0) {
            return result;
        }

        Set<BlockPos> visited = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();

        BlockPos immutableOrigin = origin.immutable();
        visited.add(immutableOrigin);
        queue.add(immutableOrigin);
        result.add(immutableOrigin);

        while (!queue.isEmpty() && result.size() < maxBlocks) {
            BlockPos current = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        BlockPos neighbor = current.offset(dx, dy, dz);
                        if (visited.contains(neighbor)) {
                            continue;
                        }
                        visited.add(neighbor);

                        BlockState neighborState = level.getBlockState(neighbor);
                        if (!neighborState.isAir()
                                && neighborState.getBlock() == targetBlock
                                && neighborState.getDestroySpeed(level, neighbor) >= 0) {
                            result.add(neighbor);
                            if (result.size() >= maxBlocks) {
                                return result;
                            }
                            queue.add(neighbor);
                        }
                    }
                }
            }
        }
        return result;
    }
}
