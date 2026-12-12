package com.sados.chainmining.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.sados.chainmining.ChainFinder;
import com.sados.chainmining.CropHarvestHelper;
import com.sados.chainmining.SadosChainMiningMod;
import com.sados.chainmining.network.ChainStatePayload;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.LineRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

@Mod(value = SadosChainMiningMod.MODID, dist = Dist.CLIENT)
public class SadosChainMiningClient {
    private static final int OUTLINE_COLOR = 0xFFFFFFFF;
    private static final LineRenderPipelineVariant NO_DEPTH_LINES_VARIANT = new LineRenderPipelineVariant(
            "sadoschainmining_no_depth",
            new ColorTargetState(BlendFunction.TRANSLUCENT),
            new DepthStencilState(CompareOp.ALWAYS_PASS, false),
            false
    );
    private static final RenderType LINES_NO_DEPTH = RenderType.create(
            "sadoschainmining_lines_no_depth",
            RenderSetup.nonOitBuilder(RenderPipelines.lines(new RenderPipelines.LinesParameters(NO_DEPTH_LINES_VARIANT, null)))
                    .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                    .createRenderSetup()
    );

    private static final KeyMapping.Category KEY_CATEGORY =
            new KeyMapping.Category(Identifier.fromNamespaceAndPath(SadosChainMiningMod.MODID, "main"));
    private static final KeyMapping CHAIN_KEY = new KeyMapping(
            "key.sadoschainmining.chain_mine",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_GRAVE,
            KEY_CATEGORY
    );

    private static boolean lastSentActive = false;
    private static BlockPos cachedOrigin = null;
    private static BlockState cachedState = null;
    private static long cachedTick = -1L;
    private static int cachedMaxBlocks = -1;
    private static List<BlockPos> cachedTargets = List.of();
    private static VoxelShape cachedOutlineShape = null;

    public SadosChainMiningClient(IEventBus modEventBus) {
        modEventBus.addListener(this::registerKeyMappings);
        modEventBus.addListener(this::registerGuiLayers);
        NeoForge.EVENT_BUS.register(this);
    }

    private void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.registerCategory(KEY_CATEGORY);
        event.register(CHAIN_KEY);
    }

    private void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(
                Identifier.fromNamespaceAndPath(SadosChainMiningMod.MODID, "chain_hud"),
                this::renderHud
        );
    }

    private void renderHud(GuiGraphicsExtractor guiGraphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (!CHAIN_KEY.isDown() || mc.gui.screen() != null) {
            return;
        }

        int count = computePreviewCount(mc);
        Component text = Component.translatable("hud.sadoschainmining.count", count);
        Font font = mc.font;
        int x = 8;
        int y = 8;
        int paddingX = 5;
        int paddingY = 3;
        int textWidth = font.width(text);

        guiGraphics.fill(x - paddingX, y - paddingY, x + textWidth + paddingX, y + font.lineHeight + paddingY, 0x90000000);
        guiGraphics.text(font, text, x, y, 0xFFFFFFFF, true);
    }

    @SubscribeEvent
    public void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            lastSentActive = false;
            clearCache();
            return;
        }

        boolean active = CHAIN_KEY.isDown() && mc.gui.screen() == null;
        if (active != lastSentActive) {
            lastSentActive = active;
            ClientPacketDistributor.sendToServer(new ChainStatePayload(active));
        }

        if (!active) {
            clearCache();
        }
    }

    @SubscribeEvent
    public void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        lastSentActive = false;
        clearCache();
    }

    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        if (!level.isClientSide() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }

        BlockPos origin = event.getPos();
        BlockState state = level.getBlockState(origin);
        if (!CropHarvestHelper.isCrop(state)) {
            return;
        }

        if (CropHarvestHelper.isMatureCrop(state)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (CHAIN_KEY.isDown() && mc.gui.screen() == null) {
            List<BlockPos> targets = ChainFinder.findChainBlocks(level, origin, state.getBlock(), ChainFinder.MAX_CHAIN_BLOCKS);
            for (BlockPos pos : targets) {
                if (CropHarvestHelper.isMatureCrop(level.getBlockState(pos))) {
                    event.setCanceled(true);
                    event.setCancellationResult(InteractionResult.SUCCESS);
                    return;
                }
            }
        }
    }

    @SubscribeEvent
    public void onExtractBlockOutline(ExtractBlockOutlineRenderStateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !CHAIN_KEY.isDown() || mc.gui.screen() != null) {
            return;
        }

        BlockPos origin = event.getBlockPos();
        BlockState state = event.getBlockState();
        ClientLevel level = event.getLevel();
        if (state.getDestroySpeed(level, origin) < 0) {
            return;
        }

        int maxBlocks = ChainFinder.getMaxAllowedBlocks(mc.player);
        List<BlockPos> targets = getOrComputeTargets(level, origin, state, maxBlocks);
        if (targets.isEmpty()) {
            return;
        }

        VoxelShape outlineShape = getOrBuildOutlineShape(level, origin, targets, event.getCollisionContext());
        if (outlineShape.isEmpty()) {
            return;
        }

        BlockPos anchor = origin.immutable();
        float lineWidth = Math.max(1.0F, mc.gameRenderer.gameRenderState().windowRenderState.appropriateLineWidth * 0.5F);

        event.addCustomRenderer((BlockOutlineRenderState renderState, SubmitNodeCollector submitNodeCollector, PoseStack poseStack, LevelRenderState levelRenderState) -> {
            Vec3 camPos = levelRenderState.cameraRenderState.pos;
            poseStack.pushPose();
            poseStack.translate(anchor.getX() - camPos.x(), anchor.getY() - camPos.y(), anchor.getZ() - camPos.z());
            submitNodeCollector.submitShapeOutline(poseStack, outlineShape, LINES_NO_DEPTH, OUTLINE_COLOR, lineWidth, true);
            poseStack.popPose();
            return true;
        });
    }

    private static VoxelShape getOrBuildOutlineShape(
            ClientLevel level,
            BlockPos origin,
            List<BlockPos> targets,
            CollisionContext context
    ) {
        if (cachedOutlineShape != null) {
            return cachedOutlineShape;
        }
        VoxelShape combined = Shapes.empty();
        for (BlockPos pos : targets) {
            VoxelShape shape = level.getBlockState(pos).getShape(level, pos, context);
            if (!shape.isEmpty()) {
                combined = Shapes.joinUnoptimized(
                        combined,
                        shape.move(pos.getX() - origin.getX(), pos.getY() - origin.getY(), pos.getZ() - origin.getZ()),
                        BooleanOp.OR
                );
            }
        }
        cachedOutlineShape = combined.optimize();
        return cachedOutlineShape;
    }

    private static int computePreviewCount(Minecraft mc) {
        if (mc.hitResult instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = blockHit.getBlockPos();
            ClientLevel level = mc.level;
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.getDestroySpeed(level, pos) < 0) {
                return 0;
            }
            int maxBlocks = ChainFinder.getMaxAllowedBlocks(mc.player);
            return getOrComputeTargets(level, pos, state, maxBlocks).size();
        }
        return 0;
    }

    private static List<BlockPos> getOrComputeTargets(ClientLevel level, BlockPos origin, BlockState state, int maxBlocks) {
        long tick = level.getGameTime();
        if (tick == cachedTick && maxBlocks == cachedMaxBlocks && origin.equals(cachedOrigin) && state.equals(cachedState)) {
            return cachedTargets;
        }
        List<BlockPos> targets = ChainFinder.findChainBlocks(level, origin, state.getBlock(), maxBlocks);
        cachedTick = tick;
        cachedMaxBlocks = maxBlocks;
        cachedOrigin = origin.immutable();
        cachedState = state;
        cachedTargets = targets;
        cachedOutlineShape = null;
        return targets;
    }

    private static void clearCache() {
        cachedOrigin = null;
        cachedState = null;
        cachedTick = -1L;
        cachedMaxBlocks = -1;
        cachedTargets = List.of();
        cachedOutlineShape = null;
    }
}
