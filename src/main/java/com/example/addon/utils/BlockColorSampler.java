package com.example.addon.utils;

import net.minecraft.block.BlockState;
import net.minecraft.block.MapColor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.Sprite;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class BlockColorSampler {
    private static final Map<String, int[]> FALLBACKS = new HashMap<>();
    private static final ConcurrentHashMap<String, int[]> COLOR_CACHE = new ConcurrentHashMap<>();

    static {
        FALLBACKS.put("air", new int[]{16, 18, 28});
        FALLBACKS.put("water", new int[]{56, 96, 186});
        FALLBACKS.put("lava", new int[]{216, 91, 19});
        FALLBACKS.put("grass", new int[]{101, 162, 63});
        FALLBACKS.put("dirt", new int[]{134, 96, 67});
        FALLBACKS.put("stone", new int[]{125, 125, 125});
        FALLBACKS.put("sand", new int[]{219, 207, 163});
        FALLBACKS.put("snow", new int[]{247, 252, 252});
        FALLBACKS.put("leaves", new int[]{67, 146, 57});
        FALLBACKS.put("log", new int[]{104, 82, 52});
        FALLBACKS.put("wood", new int[]{130, 95, 62});
        FALLBACKS.put("planks", new int[]{171, 130, 82});
        FALLBACKS.put("deepslate", new int[]{90, 92, 103});
        FALLBACKS.put("nether", new int[]{114, 44, 44});
        FALLBACKS.put("end", new int[]{219, 222, 158});
        FALLBACKS.put("concrete", new int[]{180, 180, 180});
        FALLBACKS.put("terracotta", new int[]{152, 94, 67});
        FALLBACKS.put("glass", new int[]{174, 212, 223});
        FALLBACKS.put("ice", new int[]{144, 182, 220});
        FALLBACKS.put("moss", new int[]{90, 119, 52});
        FALLBACKS.put("mud", new int[]{60, 52, 47});
        FALLBACKS.put("cherry", new int[]{240, 155, 190});
        FALLBACKS.put("mangrove", new int[]{52, 120, 38});
    }

    private BlockColorSampler() {
    }

    public static void cacheColor(String blockId, int r, int g, int b) {
        COLOR_CACHE.put(blockId, new int[]{r, g, b});
    }

    public static int[] sampleChunk(WorldChunk chunk, World world, ChunkMapWebSocket ws, String serverId, String accountId) {
        long r = 0;
        long g = 0;
        long b = 0;
        int samples = 0;

        int baseX = chunk.getPos().getStartX();
        int baseZ = chunk.getPos().getStartZ();
        int bottomY = world.getBottomY();

        for (int localX = 0; localX < 16; localX++) {
            for (int localZ = 0; localZ < 16; localZ++) {
                int worldX = baseX + localX;
                int worldZ = baseZ + localZ;
                int topY = world.getTopY(Heightmap.Type.WORLD_SURFACE, worldX, worldZ);
                int[] color = sampleTopColor(chunk, world, worldX, worldZ, topY, bottomY, ws, serverId, accountId);
                r += color[0];
                g += color[1];
                b += color[2];
                samples++;
            }
        }

        if (samples == 0) return new int[]{16, 18, 28};
        return new int[]{
            (int) (r / samples),
            (int) (g / samples),
            (int) (b / samples)
        };
    }

    private static int[] sampleTopColor(WorldChunk chunk, World world, int worldX, int worldZ, int topY, int bottomY, ChunkMapWebSocket ws, String serverId, String accountId) {
        for (int y = topY; y >= bottomY; y--) {
            BlockPos pos = new BlockPos(worldX, y, worldZ);
            BlockState state = chunk.getBlockState(pos);
            if (state.isAir()) continue;

            String blockId = Registries.BLOCK.getId(state.getBlock()).toString();
            return resolveColor(blockId, state, world, pos, ws, serverId, accountId);
        }

        return new int[]{16, 18, 28};
    }

    private static int[] resolveColor(String blockId, BlockState state, World world, BlockPos pos, ChunkMapWebSocket ws, String serverId, String accountId) {
        int[] cached = COLOR_CACHE.get(blockId);
        if (cached != null) return cached;

        int[] sampled = sampleFromSprite(state);
        if (sampled == null) sampled = sampleFromMapColor(state, pos);
        if (sampled == null) sampled = keywordFallback(blockId);

        COLOR_CACHE.put(blockId, sampled);
        broadcastNewColor(ws, blockId, sampled, serverId, accountId);
        return sampled;
    }

    private static void broadcastNewColor(ChunkMapWebSocket ws, String blockId, int[] sampled, String serverId, String accountId) {
        if (ws == null || !ws.isOpen()) return;

        Map<String, Object> payload = new HashMap<>();
        payload.put("type", "block_color");
        payload.put("block", blockId);
        payload.put("color", sampled);
        payload.put("serverId", serverId);
        payload.put("accountId", accountId);
        ws.sendJson(payload);
    }

    private static int[] sampleFromMapColor(BlockState state, BlockPos pos) {
        try {
            MapColor mapColor = state.getBlock().getDefaultMapColor();
            if (mapColor == null || mapColor == MapColor.CLEAR) return null;
            return fromPackedRgb(mapColor.color);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int[] sampleFromSprite(BlockState state) {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc == null || mc.getBlockRenderManager() == null) return null;

            Sprite sprite = mc.getBlockRenderManager().getModel(state).particleSprite();
            if (sprite == null) return null;

            Object contents = sprite.getContents();
            Field field = contents.getClass().getDeclaredField("mipmapLevelsImages");
            field.setAccessible(true);
            NativeImage[] images = (NativeImage[]) field.get(contents);
            if (images == null || images.length == 0 || images[0] == null) return null;

            return averageImage(images[0]);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int[] averageImage(NativeImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0) return null;

        int stepX = Math.max(1, width / 8);
        int stepY = Math.max(1, height / 8);
        long r = 0;
        long g = 0;
        long b = 0;
        int samples = 0;

        for (int x = 0; x < width; x += stepX) {
            for (int y = 0; y < height; y += stepY) {
                int abgr = image.getColorArgb(x, y);
                int alpha = (abgr >>> 24) & 0xFF;
                if (alpha < 40) continue;

                int red = (abgr >>> 16) & 0xFF;
                int green = (abgr >>> 8) & 0xFF;
                int blue = abgr & 0xFF;
                r += red;
                g += green;
                b += blue;
                samples++;
            }
        }

        if (samples == 0) return null;
        return new int[]{
            (int) (r / samples),
            (int) (g / samples),
            (int) (b / samples)
        };
    }

    private static int[] keywordFallback(String blockId) {
        String lower = blockId.toLowerCase();
        for (Map.Entry<String, int[]> entry : FALLBACKS.entrySet()) {
            if (lower.contains(entry.getKey())) return entry.getValue().clone();
        }

        int hash = blockId.hashCode();
        int red = 72 + ((hash >>> 16) & 0x7F);
        int green = 72 + ((hash >>> 8) & 0x7F);
        int blue = 72 + (hash & 0x7F);
        return new int[]{red, green, blue};
    }

    private static int[] fromPackedRgb(int rgb) {
        return new int[]{
            (rgb >>> 16) & 0xFF,
            (rgb >>> 8) & 0xFF,
            rgb & 0xFF
        };
    }
public static java.util.List<java.util.Map<String, Object>> sampleChunkBlocks(WorldChunk chunk, World world) {
    java.util.List<java.util.Map<String, Object>> out = new java.util.ArrayList<>();

    int baseX = chunk.getPos().getStartX();
    int baseZ = chunk.getPos().getStartZ();
    int bottomY = world.getBottomY();

    for (int localX = 0; localX < 16; localX++) {
        for (int localZ = 0; localZ < 16; localZ++) {

            int worldX = baseX + localX;
            int worldZ = baseZ + localZ;

            int topY = world.getTopY(net.minecraft.world.Heightmap.Type.WORLD_SURFACE, worldX, worldZ);

            for (int y = topY; y >= bottomY; y--) {
                BlockPos pos = new BlockPos(worldX, y, worldZ);
                BlockState state = chunk.getBlockState(pos);

                if (state.isAir()) continue;

                String blockId = Registries.BLOCK.getId(state.getBlock()).toString();
                int[] color = resolveColor(blockId, state, world, pos, null, "", "");

                java.util.Map<String, Object> entry = new java.util.HashMap<>();
                entry.put("x", localX);
                entry.put("y", y);
                entry.put("z", localZ);
                entry.put("color", color);

                out.add(entry);
                break;
            }
        }
    }

    return out;
}
}
