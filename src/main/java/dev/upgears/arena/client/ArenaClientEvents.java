package dev.upgears.arena.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.upgears.arena.block.SpawnMarkerBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderStateShard;

import java.util.List;
import java.util.OptionalDouble;

public final class ArenaClientEvents {
    /** Same state as vanilla LINES, but depth test is disabled and depth writes are off so markers shine through blocks. */
    private static final RenderType MARKER_LINES = RenderType.create(
            "upgearsarena_marker_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            1536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_LINES_SHADER)
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.empty()))
                    .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(RenderStateShard.ITEM_ENTITY_TARGET)
                    .setDepthTestState(RenderStateShard.NO_DEPTH_TEST)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));
    private static boolean showingMarkers;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        ArenaClient.onClientTick();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            showingMarkers = false;
            if (minecraft.player == null) {
                ArenaClient.resetLoadoutState();
                ArenaClient.setMatchHudState(new dev.upgears.arena.network.ArenaPayloads.MatchHudState(false, 0, 0, 0));
                ArenaClient.setScoreboardState(new dev.upgears.arena.network.ArenaPayloads.ScoreboardState(false, false, List.of(), List.of()));
                ArenaClient.setMarkerPositions(new dev.upgears.arena.network.ArenaPayloads.MarkerPositions("", List.of(), List.of()));
                ArenaClient.clearKillFeed();
                dev.upgears.arena.client.ui.LoadoutHudLayer.invalidateIcons();
            }
            return;
        }
        // Holding either marker reveals both teams' server-tracked markers.
        showingMarkers = minecraft.player.getMainHandItem().is(SpawnMarkerBlocks.BLUE_SPAWN_ITEM.get())
                || minecraft.player.getOffhandItem().is(SpawnMarkerBlocks.BLUE_SPAWN_ITEM.get())
                || minecraft.player.getMainHandItem().is(SpawnMarkerBlocks.RED_SPAWN_ITEM.get())
                || minecraft.player.getOffhandItem().is(SpawnMarkerBlocks.RED_SPAWN_ITEM.get());
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        if (ArenaClient.getBlueMarkerPositions().isEmpty() && ArenaClient.getRedMarkerPositions().isEmpty()) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || !showingMarkers) return;
        if (!minecraft.level.dimension().location().toString().equals(ArenaClient.getMarkerDimension())) return;
        Vec3 camera = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        var line = buffers.getBuffer(MARKER_LINES);
        renderMarkers(poseStack, line, ArenaClient.getBlueMarkerPositions(), 0.25F, 0.12F, 1.0F);
        renderMarkers(poseStack, line, ArenaClient.getRedMarkerPositions(), 1.0F, 0.12F, 0.2F);
        poseStack.popPose();
        buffers.endBatch(MARKER_LINES);
    }

    private static void renderMarkers(PoseStack poseStack, com.mojang.blaze3d.vertex.VertexConsumer line,
                                      List<BlockPos> markers, float red, float green, float blueColor) {
        for (BlockPos pos : markers) {
            LevelRenderer.renderLineBox(poseStack, line, pos.getX() + 0.15, pos.getY() + 0.05, pos.getZ() + 0.15,
                    pos.getX() + 0.85, pos.getY() + 1.0, pos.getZ() + 0.85, red, green, blueColor, 0.95F);
        }
    }

    private ArenaClientEvents() {}
}
