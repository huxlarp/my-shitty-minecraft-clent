package com.example.addon.render;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class GifTotemRenderer {
    private static final MinecraftClient MC = MinecraftClient.getInstance();
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final int MAX_FRAMES = 512;

    private static String loadedFile = "";
    private static boolean loadedRemoveBackground;
    private static int loadedTolerance;
    private static long loadedModified;
    private static int textureVersion;
    private static List<Frame> frames = List.of();

    private GifTotemRenderer() {
    }

    public static Path gifFolder() {
        return MC.runDirectory.toPath().resolve("hux-totem-gifs");
    }

    public static void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, String fileName, boolean removeBackground, int tolerance, double speed) {
        load(fileName, removeBackground, tolerance);
        if (frames.isEmpty()) return;

        Frame frame = frame(speed);
        Matrix4f matrix = matrices.peek().getPositionMatrix();
        VertexConsumer consumer = vertexConsumers.getBuffer(RenderLayer.getEntityCutoutNoCull(frame.texture));

        float halfW = 0.5f;
        float halfH = Math.max(0.05f, frame.height / (float) Math.max(1, frame.width)) * 0.5f;
        int usedLight = light <= 0 ? FULL_BRIGHT : light;

        consumer.vertex(matrix, -halfW, -halfH, 0).color(255, 255, 255, 255).texture(0, 1).overlay(OverlayTexture.DEFAULT_UV).light(usedLight).normal(0, 0, 1);
        consumer.vertex(matrix, halfW, -halfH, 0).color(255, 255, 255, 255).texture(1, 1).overlay(OverlayTexture.DEFAULT_UV).light(usedLight).normal(0, 0, 1);
        consumer.vertex(matrix, halfW, halfH, 0).color(255, 255, 255, 255).texture(1, 0).overlay(OverlayTexture.DEFAULT_UV).light(usedLight).normal(0, 0, 1);
        consumer.vertex(matrix, -halfW, halfH, 0).color(255, 255, 255, 255).texture(0, 0).overlay(OverlayTexture.DEFAULT_UV).light(usedLight).normal(0, 0, 1);

        consumer.vertex(matrix, -halfW, halfH, 0).color(255, 255, 255, 255).texture(0, 0).overlay(OverlayTexture.DEFAULT_UV).light(usedLight).normal(0, 0, -1);
        consumer.vertex(matrix, halfW, halfH, 0).color(255, 255, 255, 255).texture(1, 0).overlay(OverlayTexture.DEFAULT_UV).light(usedLight).normal(0, 0, -1);
        consumer.vertex(matrix, halfW, -halfH, 0).color(255, 255, 255, 255).texture(1, 1).overlay(OverlayTexture.DEFAULT_UV).light(usedLight).normal(0, 0, -1);
        consumer.vertex(matrix, -halfW, -halfH, 0).color(255, 255, 255, 255).texture(0, 1).overlay(OverlayTexture.DEFAULT_UV).light(usedLight).normal(0, 0, -1);
    }

    private static void load(String fileName, boolean removeBackground, int tolerance) {
        String clean = cleanFileName(fileName);
        Path path = gifFolder().resolve(clean).normalize();

        try {
            Files.createDirectories(gifFolder());
            if (!path.startsWith(gifFolder()) || !Files.isRegularFile(path)) {
                frames = List.of();
                return;
            }

            long modified = Files.getLastModifiedTime(path).toMillis();
            int clampedTolerance = Math.max(0, Math.min(255, tolerance));
            if (clean.equals(loadedFile) && removeBackground == loadedRemoveBackground && clampedTolerance == loadedTolerance && modified == loadedModified && !frames.isEmpty()) {
                return;
            }

            List<LoadedFrame> loadedFrames = readGif(path, removeBackground, clampedTolerance);
            List<Frame> newFrames = new ArrayList<>();
            textureVersion++;

            for (int i = 0; i < loadedFrames.size(); i++) {
                LoadedFrame loaded = loadedFrames.get(i);
                int frameIndex = i;
                Identifier id = Identifier.of("hux-builder-mapper-addon", "gif_totem/" + textureVersion + "/" + i);
                NativeImageBackedTexture texture = new NativeImageBackedTexture(() -> "hux-gif-totem/" + clean + "/" + frameIndex, loaded.image);
                MC.getTextureManager().registerTexture(id, texture);
                texture.upload();
                newFrames.add(new Frame(id, loaded.image.getWidth(), loaded.image.getHeight(), loaded.delayMs));
            }

            loadedFile = clean;
            loadedRemoveBackground = removeBackground;
            loadedTolerance = clampedTolerance;
            loadedModified = modified;
            frames = newFrames;
        } catch (Throwable ignored) {
            frames = List.of();
        }
    }

    private static String cleanFileName(String fileName) {
        String clean = fileName == null ? "" : fileName.trim().replace('\\', '/');
        int slash = clean.lastIndexOf('/');
        if (slash >= 0) clean = clean.substring(slash + 1);
        if (clean.isBlank()) clean = "totem.gif";
        if (!clean.toLowerCase().endsWith(".gif")) clean += ".gif";
        return clean;
    }

    private static List<LoadedFrame> readGif(Path path, boolean removeBackground, int tolerance) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
        if (!readers.hasNext()) return List.of();

        ImageReader reader = readers.next();
        List<LoadedFrame> output = new ArrayList<>();
        try (ImageInputStream input = ImageIO.createImageInputStream(path.toFile())) {
            reader.setInput(input, false);
            int count = Math.min(reader.getNumImages(true), MAX_FRAMES);
            for (int i = 0; i < count; i++) {
                BufferedImage image = toArgb(reader.read(i));
                if (removeBackground) {
                    BufferedImage original = copy(image);
                    removeBackground(image, tolerance);
                    if (!hasVisiblePixels(image)) image = original;
                }
                output.add(new LoadedFrame(toNativeImage(image), readDelayMs(reader.getImageMetadata(i))));
            }
        } finally {
            reader.dispose();
        }

        return output;
    }

    private static BufferedImage toArgb(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_ARGB) return image;

        BufferedImage converted = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = converted.createGraphics();
        graphics.drawImage(image, 0, 0, null);
        graphics.dispose();
        return converted;
    }

    private static BufferedImage copy(BufferedImage image) {
        BufferedImage copy = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = copy.createGraphics();
        graphics.drawImage(image, 0, 0, null);
        graphics.dispose();
        return copy;
    }

    private static void removeBackground(BufferedImage image, int tolerance) {
        int bg = image.getRGB(0, 0);
        int br = (bg >> 16) & 255;
        int bgc = (bg >> 8) & 255;
        int bb = bg & 255;
        int toleranceSq = tolerance * tolerance * 3;

        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                int a = (argb >>> 24) & 255;
                if (a == 0) continue;

                int dr = ((argb >> 16) & 255) - br;
                int dg = ((argb >> 8) & 255) - bgc;
                int db = (argb & 255) - bb;
                if (dr * dr + dg * dg + db * db <= toleranceSq) {
                    image.setRGB(x, y, argb & 0x00FFFFFF);
                }
            }
        }
    }

    private static boolean hasVisiblePixels(BufferedImage image) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (((image.getRGB(x, y) >>> 24) & 255) > 8) return true;
            }
        }

        return false;
    }

    private static NativeImage toNativeImage(BufferedImage image) {
        NativeImage nativeImage = new NativeImage(NativeImage.Format.RGBA, image.getWidth(), image.getHeight(), false);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                nativeImage.setColorArgb(x, y, image.getRGB(x, y));
            }
        }
        return nativeImage;
    }

    private static int readDelayMs(IIOMetadata metadata) {
        try {
            Node root = metadata.getAsTree("javax_imageio_gif_image_1.0");
            NodeList controls = root.getChildNodes();
            for (int i = 0; i < controls.getLength(); i++) {
                Node node = controls.item(i);
                if (!"GraphicControlExtension".equals(node.getNodeName())) continue;

                Node delay = node.getAttributes().getNamedItem("delayTime");
                if (delay == null) continue;
                return Math.max(20, Integer.parseInt(delay.getNodeValue()) * 10);
            }
        } catch (Throwable ignored) {
        }

        return 50;
    }

    private static Frame frame(double speed) {
        if (frames.size() == 1) return frames.get(0);

        int total = 0;
        for (Frame frame : frames) total += frame.delayMs;
        if (total <= 0) return frames.get(0);

        double safeSpeed = Math.max(0.05, speed);
        int cursor = (int) ((System.currentTimeMillis() * safeSpeed) % total);
        for (Frame frame : frames) {
            cursor -= frame.delayMs;
            if (cursor < 0) return frame;
        }

        return frames.get(frames.size() - 1);
    }

    private record LoadedFrame(NativeImage image, int delayMs) {
    }

    private record Frame(Identifier texture, int width, int height, int delayMs) {
    }
}
