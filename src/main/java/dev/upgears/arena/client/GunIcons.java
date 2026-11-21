package dev.upgears.arena.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.joml.Matrix4f;

import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gun silhouettes for the arena UI, drawn straight into a {@link GuiGraphics} batch.
 *
 * <p>TaCZ exposes the resource location of a gun's HUD texture, but its image is much larger than the
 * small box the loadout card reserves for it (for example {@code 256x64} into {@code 120x24}). The
 * texture therefore has to be fitted: the image size comes from the PNG header, the quad is scaled by
 * the smaller of the two ratios so the aspect ratio survives, and it is centred inside the box so it
 * cannot spill over the card's text.</p>
 *
 * <p>Everything here is cached, because the loadout menu redraws every frame: the texture per gun id
 * (negative results included), the image size per texture (a failed read is remembered as "unknown"
 * instead of being retried), and the render type per texture.</p>
 */
public final class GunIcons {
    /** TaCZ writes this instead of a real texture when a display entry has none. */
    private static final ResourceLocation MISSING_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("minecraft", "missingno");

    private static final Map<String, Optional<ResourceLocation>> TEXTURES = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ImageSize> SIZES = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, RenderType> RENDER_TYPES = new ConcurrentHashMap<>();

    private GunIcons() {
    }

    /** TaCZ HUD texture for a gun id, else its slot texture, else {@code null}. Cached. */
    public static ResourceLocation textureFor(String gunId) {
        if (gunId == null || gunId.isBlank()) return null;
        return TEXTURES.computeIfAbsent(gunId, GunIcons::resolveTexture).orElse(null);
    }

    /**
     * Draws the texture fitted and centred inside the box, aspect preserved.
     * No-op when the texture is {@code null}, the box is empty, or the image size is unknown.
     */
    public static void draw(GuiGraphics graphics, ResourceLocation texture,
                            int x, int y, int boxWidth, int boxHeight) {
        if (graphics == null || texture == null || boxWidth <= 0 || boxHeight <= 0) return;
        ImageSize image = sizeOf(texture);
        // A texture that is missing or not a readable PNG reports "unknown"; skip instead of drawing garbage.
        if (!image.isKnown()) return;
        float scale = Math.min((float) boxWidth / image.width(), (float) boxHeight / image.height());
        int width = Math.min(boxWidth, Math.max(1, Math.round(image.width() * scale)));
        int height = Math.min(boxHeight, Math.max(1, Math.round(image.height() * scale)));
        int left = x + Math.round((boxWidth - width) * 0.5F);
        int top = y + Math.round((boxHeight - height) * 0.5F);
        drawQuad(graphics, texture, left, top, width, height);
        // Different render types are batched separately, so without an explicit flush the silhouette can
        // land on top of the card text no matter which was submitted first.
        graphics.flush();
    }

    /** Clears the texture/meta/render-type caches (resource reload, world leave). */
    public static void clearCaches() {
        TEXTURES.clear();
        SIZES.clear();
        RENDER_TYPES.clear();
    }

    private static Optional<ResourceLocation> resolveTexture(String gunId) {
        try {
            ResourceLocation id = ResourceLocation.tryParse(gunId);
            if (id == null) return Optional.empty();
            GunDisplayInstance display = TimelessAPI.getClientGunIndex(id)
                    .map(ClientGunIndex::getDefaultDisplay)
                    .orElse(null);
            if (display == null) return Optional.empty();
            ResourceLocation hud = display.getHUDTexture();
            if (isUsable(hud)) return Optional.of(hud);
            ResourceLocation slot = display.getSlotTexture();
            if (isUsable(slot)) return Optional.of(slot);
        } catch (RuntimeException ignored) {
            // TaCZ data may be absent or half-loaded; a card without an icon is fine.
        }
        return Optional.empty();
    }

    private static boolean isUsable(ResourceLocation texture) {
        return texture != null && !MISSING_TEXTURE.equals(texture);
    }

    private static ImageSize sizeOf(ResourceLocation texture) {
        return SIZES.computeIfAbsent(texture, GunIcons::readSize);
    }

    /**
     * Reads the PNG header through the client resource manager, because {@code AbstractTexture} in 1.21.1
     * keeps no image dimensions. Any failure is cached as "unknown" so it is not retried every frame.
     */
    private static ImageSize readSize(ResourceLocation texture) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) return ImageSize.UNKNOWN;
        try {
            Optional<Resource> resource = minecraft.getResourceManager().getResource(texture);
            if (resource.isEmpty()) return ImageSize.UNKNOWN;
            try (InputStream stream = resource.get().open(); NativeImage image = NativeImage.read(stream)) {
                int width = image.getWidth();
                int height = image.getHeight();
                return width > 0 && height > 0 ? new ImageSize(width, height) : ImageSize.UNKNOWN;
            }
        } catch (Exception ignored) {
            // Missing file, unsupported format or a pack being reloaded: remember "unknown" and move on.
            return ImageSize.UNKNOWN;
        }
    }

    private static void drawQuad(GuiGraphics graphics, ResourceLocation texture,
                                 int x, int y, int width, int height) {
        Matrix4f matrix = graphics.pose().last().pose();
        VertexConsumer consumer = graphics.bufferSource().getBuffer(renderType(texture));
        consumer.addVertex(matrix, x, y + height, 0.0F).setUv(0.0F, 1.0F).setColor(255, 255, 255, 255);
        consumer.addVertex(matrix, x + width, y + height, 0.0F).setUv(1.0F, 1.0F).setColor(255, 255, 255, 255);
        consumer.addVertex(matrix, x + width, y, 0.0F).setUv(1.0F, 0.0F).setColor(255, 255, 255, 255);
        consumer.addVertex(matrix, x, y, 0.0F).setUv(0.0F, 0.0F).setColor(255, 255, 255, 255);
    }

    /** Textured, blended, no depth test and no culling, which is what GUI overlays need. */
    private static RenderType renderType(ResourceLocation texture) {
        return RENDER_TYPES.computeIfAbsent(texture, location -> RenderType.create(
                "upgearsarena_loadout_icon",
                DefaultVertexFormat.POSITION_TEX_COLOR,
                VertexFormat.Mode.QUADS,
                1536,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(
                                GameRenderer::getPositionTexColorShader))
                        .setTextureState(new RenderStateShard.TextureStateShard(location, false, false))
                        .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(RenderStateShard.NO_DEPTH_TEST)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                        .setCullState(RenderStateShard.NO_CULL)
                        .createCompositeState(false)));
    }

    /** Image dimensions in pixels; {@link #UNKNOWN} marks a texture whose size could not be read. */
    private record ImageSize(int width, int height) {
        private static final ImageSize UNKNOWN = new ImageSize(0, 0);

        private boolean isKnown() {
            return width > 0 && height > 0;
        }
    }
}
