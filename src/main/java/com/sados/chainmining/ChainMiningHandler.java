package com.sados.chainmining;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;

public final class ChainMiningHandler {
    private static final float EXTRA_EXHAUSTION_PER_BLOCK = 0.025F;
    private static final Map<UUID, Boolean> ACTIVE_PLAYERS = new ConcurrentHashMap<>();
    private static final ThreadLocal<Boolean> IS_CHAIN_MINING = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<BlockPos> DROP_ORIGIN = new ThreadLocal<>();

    public static void setPlayerActive(UUID playerId, boolean active) {
        if (active) {
            ACTIVE_PLAYERS.put(playerId, true);
        } else {
            ACTIVE_PLAYERS.remove(playerId);
        }
    }

    private static int getRemainingDurability(ItemStack stack) {
        return stack.getMaxDamage() - stack.getDamageValue();
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        ACTIVE_PLAYERS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        BlockPos origin = DROP_ORIGIN.get();
        if (origin == null) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof ItemEntity || entity instanceof ExperienceOrb) {
            entity.setPos(origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5);
        }
    }

    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }

        Level level = event.getLevel();
        BlockPos origin = event.getPos();
        BlockState originState = level.getBlockState(origin);
        if (!CropHarvestHelper.isCrop(originState)) {
            return;
        }

        if (!(level instanceof ServerLevel serverLevel) || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        boolean chainActive = ACTIVE_PLAYERS.getOrDefault(player.getUUID(), false);
        if (!chainActive && !CropHarvestHelper.isMatureCrop(originState)) {
            return;
        }

        ItemStack tool = player.getMainHandItem();
        int harvestedCount = 0;

        if (chainActive) {
            Block targetBlock = originState.getBlock();
            List<BlockPos> targets = ChainFinder.findChainBlocks(serverLevel, origin, targetBlock, ChainFinder.MAX_CHAIN_BLOCKS);
            for (BlockPos pos : targets) {
                BlockState state = serverLevel.getBlockState(pos);
                if (state.getBlock() == targetBlock && CropHarvestHelper.harvestAndReplant(serverLevel, pos, origin, state, player, tool)) {
                    harvestedCount++;
                    if (harvestedCount > 1 && !player.isCreative()) {
                        player.causeFoodExhaustion(EXTRA_EXHAUSTION_PER_BLOCK);
                    }
                }
            }
        } else {
            if (CropHarvestHelper.harvestAndReplant(serverLevel, origin, origin, originState, player, tool)) {
                harvestedCount = 1;
            }
        }

        if (harvestedCount > 0) {
            serverLevel.playSound(null, origin, SoundEvents.CROP_BREAK, SoundSource.BLOCKS, 1.0F, 1.0F);
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BreakBlockEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        if (IS_CHAIN_MINING.get()) {
            return;
        }
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        if (!ACTIVE_PLAYERS.getOrDefault(player.getUUID(), false)) {
            return;
        }

        if (!player.isCreative()) {
            ItemStack tool = player.getMainHandItem();
            if (!tool.isEmpty() && tool.isDamageableItem() && getRemainingDurability(tool) <= 1) {
                event.setCanceled(true);
                event.setNotifyClient(true);
                return;
            }
        }

        BlockPos origin = event.getPos();
        BlockState originState = event.getState();
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (originState.getDestroySpeed(level, origin) < 0) {
            return;
        }

        Block targetBlock = originState.getBlock();
        List<BlockPos> targets = ChainFinder.findChainBlocks(level, origin, targetBlock, ChainFinder.MAX_CHAIN_BLOCKS);
        if (targets.size() <= 1) {
            return;
        }

        IS_CHAIN_MINING.set(true);
        DROP_ORIGIN.set(origin.immutable());
        try {
            for (int i = 1; i < targets.size(); i++) {
                if (!player.isCreative()) {
                    ItemStack tool = player.getMainHandItem();
                    // Reserve 1 durability for the origin block (broken by vanilla after this event) + 1 durability to keep.
                    if (!tool.isEmpty() && tool.isDamageableItem() && getRemainingDurability(tool) <= 2) {
                        break;
                    }
                }

                BlockPos nextPos = targets.get(i);
                BlockState nextState = level.getBlockState(nextPos);
                if (nextState.getBlock() != targetBlock || nextState.getDestroySpeed(level, nextPos) < 0) {
                    continue;
                }

                if (player.gameMode.destroyBlock(nextPos) && !player.isCreative()) {
                    player.causeFoodExhaustion(EXTRA_EXHAUSTION_PER_BLOCK);
                }
            }
        } finally {
            IS_CHAIN_MINING.set(false);
            DROP_ORIGIN.remove();
        }
    }
}
