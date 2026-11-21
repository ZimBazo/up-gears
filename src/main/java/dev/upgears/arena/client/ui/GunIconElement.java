package dev.upgears.arena.client.ui;

import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.math.Size;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gun silhouette for a loadout card.
 *
 * <p>LDLib2's {@code SpriteTexture} draws the full image and does not reliably fit it to the element box,
 * which made the silhouettes spill across the weapon name. This element instead draws one quad with the
 * texture's own UVs scaled to fit the box while keeping the aspect ratio, using the same per-vertex
 * pipeline the kill feed already uses for the same textures.</p>
 */
final class GunIconElement extends UIElement {
    private static final Map<ResourceLocation, RenderType> RENDER_TYPES = new ConcurrentHashMap<>();

    private final ResourceLocation texture;
    private final SpriteTexture probe;
    /** Image size is resolved once per card; asking the texture manager every frame is wasted work. */
    private int imageWidth;
    private int imageHeight;

    GunIconElement(ResourceLocation texture) {
        this.texture = texture;
        this.probe = texture == null ? null : SpriteTexture.of(texture);
    }

    @Override
    public void drawBackgroundTexture(GUIContext context) {
        if (texture == null || probe == null) return;
        float boxWidth = getSizeWidth();
        float boxHeight = getSizeHeight();
        if (boxWidth <= 1.0F || boxHeight <= 1.0F) return;
        // LDLib2 resolves the image size from the loaded texture; ask it once instead of guessing.
        if (imageWidth <= 0 || imageHeight <= 0) {
            Size image = probe.getImageSize();
            imageWidth = image == null ? 0 : image.getWidth();
            imageHeight = image == null ? 0 : image.getHeight();
        }
        int textureWidth = imageWidth;
        int textureHeight = imageHeight;
        // A texture that has not finished loading reports 0; skip this frame instead of drawing garbage.
        if (textureWidth <= 0 || textureHeight <= 0) return;
        float scale = Math.min(boxWidth / textureWidth, boxHeight / textureHeight);
        int width = Math.max(1, Math.round(textureWidth * scale));
        int height = Math.max(1, Math.round(textureHeight * scale));
        int x = Math.round(getPositionX() + (boxWidth - width) * 0.5F);
        int y = Math.round(getPositionY() + (boxHeight - height) * 0.5F);
        drawQuad(context, x, y, width, height);
    }

    private void drawQuad(GUIContext context, int x, int y, int width, int height) {
        org.joml.Matrix4f matrix = context.graphics.pose().last().pose();
        VertexConsumer consumer = context.graphics.bufferSource().getBuffer(renderType(texture));
        consumer.addVertex(matrix, x, y + height, 0.0F).setUv(0.0F, 1.0F).setColor(255, 255, 255, 255);
        consumer.addVertex(matrix, x + width, y + height, 0.0F).setUv(1.0F, 1.0F).setColor(255, 255, 255, 255);
        consumer.addVertex(matrix, x + width, y, 0.0F).setUv(1.0F, 0.0F).setColor(255, 255, 255, 255);
        consumer.addVertex(matrix, x, y, 0.0F).setUv(0.0F, 0.0F).setColor(255, 255, 255, 255);
        // Different render types are batched separately, so without an explicit flush the silhouette can
        // land on top of the card text no matter which was submitted first.
        context.graphics.flush();
    }

    /** Textured, blended, no depth test and no culling, which is what GUI overlays need. */
    private static RenderType renderType(ResourceLocation texture) {
        return RENDER_TYPES.computeIfAbsent(texture, location -> RenderType.create(
                "upgearsarena_loadout_icon",
                com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR,
                com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
                1536,
                RenderType.CompositeState.builder()
                        .setShaderState(new net.minecraft.client.renderer.RenderStateShard.ShaderStateShard(
                                net.minecraft.client.renderer.GameRenderer::getPositionTexColorShader))
                        .setTextureState(new net.minecraft.client.renderer.RenderStateShard.TextureStateShard(
                                location, false, false))
                        .setTransparencyState(net.minecraft.client.renderer.RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(net.minecraft.client.renderer.RenderStateShard.NO_DEPTH_TEST)
                        .setWriteMaskState(net.minecraft.client.renderer.RenderStateShard.COLOR_WRITE)
                        .setCullState(net.minecraft.client.renderer.RenderStateShard.NO_CULL)
                        .createCompositeState(false)));
    }

    /** Clears cached render types; called on resource reload with the icon cache. */
    static void invalidate() {
        RENDER_TYPES.clear();
    }
}
