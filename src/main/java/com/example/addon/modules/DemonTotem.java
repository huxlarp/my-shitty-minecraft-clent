package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import com.example.addon.render.DemonTotemMesh;
import com.example.addon.render.GifTotemRenderer;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemDisplayContext;
import net.minecraft.util.math.RotationAxis;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;

public class DemonTotem extends Module {
    private static final int FULL_BRIGHT = 0xF000F0;
    private static DemonTotem INSTANCE;

    private final SettingGroup sgTransform = settings.createGroup("Transform");
    private final SettingGroup sgAnimation = settings.createGroup("Animation");
    private final SettingGroup sgGif = settings.createGroup("GIF");
    private final SettingGroup sgContexts = settings.createGroup("Contexts");

    private final Setting<Double> translateX = sgTransform.add(new DoubleSetting.Builder()
        .name("x")
        .description("Moves the totem left and right.")
        .defaultValue(0.0)
        .sliderRange(-3.0, 3.0)
        .build()
    );

    private final Setting<Double> translateY = sgTransform.add(new DoubleSetting.Builder()
        .name("y")
        .description("Moves the totem up and down.")
        .defaultValue(0.0)
        .sliderRange(-3.0, 3.0)
        .build()
    );

    private final Setting<Double> translateZ = sgTransform.add(new DoubleSetting.Builder()
        .name("z")
        .description("Moves the totem forward and backward.")
        .defaultValue(0.0)
        .sliderRange(-3.0, 3.0)
        .build()
    );

    private final Setting<Double> rotateX = sgTransform.add(new DoubleSetting.Builder()
        .name("rotate-x")
        .description("Extra X rotation in degrees.")
        .defaultValue(0.0)
        .sliderRange(-180.0, 180.0)
        .build()
    );

    private final Setting<Double> rotateY = sgTransform.add(new DoubleSetting.Builder()
        .name("rotate-y")
        .description("Extra Y rotation in degrees.")
        .defaultValue(0.0)
        .sliderRange(-180.0, 180.0)
        .build()
    );

    private final Setting<Double> rotateZ = sgTransform.add(new DoubleSetting.Builder()
        .name("rotate-z")
        .description("Extra Z rotation in degrees.")
        .defaultValue(0.0)
        .sliderRange(-180.0, 180.0)
        .build()
    );

    private final Setting<Double> scale = sgTransform.add(new DoubleSetting.Builder()
        .name("scale")
        .description("Totem model size.")
        .defaultValue(1.0)
        .min(0.05)
        .sliderRange(0.05, 4.0)
        .build()
    );

    private final Setting<AnimationMode> animation = sgAnimation.add(new EnumSetting.Builder<AnimationMode>()
        .name("animation")
        .description("Procedural animation applied to the totem.")
        .defaultValue(AnimationMode.None)
        .build()
    );

    private final Setting<Double> animationSpeed = sgAnimation.add(new DoubleSetting.Builder()
        .name("animation-speed")
        .description("How fast the animation moves.")
        .defaultValue(1.0)
        .min(0.0)
        .sliderRange(0.0, 8.0)
        .build()
    );

    private final Setting<Double> animationAmount = sgAnimation.add(new DoubleSetting.Builder()
        .name("animation-amount")
        .description("How strong the animation is.")
        .defaultValue(1.0)
        .min(0.0)
        .sliderRange(0.0, 5.0)
        .build()
    );

    private final Setting<Boolean> firstPerson = sgContexts.add(new BoolSetting.Builder()
        .name("first-person")
        .description("Apply to first-person hands.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> thirdPerson = sgContexts.add(new BoolSetting.Builder()
        .name("third-person")
        .description("Apply to third-person hands.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> gui = sgContexts.add(new BoolSetting.Builder()
        .name("gui")
        .description("Apply to inventory and GUI renders.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> ground = sgContexts.add(new BoolSetting.Builder()
        .name("ground")
        .description("Apply to dropped item renders.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> activationPop = sgContexts.add(new BoolSetting.Builder()
        .name("activation-pop")
        .description("Apply to the big totem activation animation.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> directTriangles = sgContexts.add(new BoolSetting.Builder()
        .name("direct-triangles")
        .description("Renders the GLB mesh triangles directly instead of the vanilla item model.")
        .defaultValue(true)
        .build()
    );

    private final Setting<Boolean> gifMode = sgGif.add(new BoolSetting.Builder()
        .name("gif-mode")
        .description("Renders an animated GIF as the totem.")
        .defaultValue(false)
        .build()
    );

    private final Setting<String> gifFile = sgGif.add(new StringSetting.Builder()
        .name("gif-file")
        .description("GIF file inside the hux-totem-gifs folder.")
        .defaultValue("totem.gif")
        .visible(gifMode::get)
        .build()
    );

    private final Setting<Boolean> removeBackground = sgGif.add(new BoolSetting.Builder()
        .name("remove-background")
        .description("Makes pixels close to the top-left GIF pixel transparent.")
        .defaultValue(false)
        .visible(gifMode::get)
        .build()
    );

    private final Setting<Integer> backgroundTolerance = sgGif.add(new IntSetting.Builder()
        .name("background-tolerance")
        .description("How aggressively top-left background color is removed.")
        .defaultValue(18)
        .min(0)
        .max(255)
        .sliderMin(0)
        .sliderMax(80)
        .visible(() -> gifMode.get() && removeBackground.get())
        .build()
    );

    private final Setting<Double> gifSpeed = sgGif.add(new DoubleSetting.Builder()
        .name("gif-speed")
        .description("Animation speed multiplier for the GIF.")
        .defaultValue(1.0)
        .min(0.05)
        .sliderRange(0.05, 5.0)
        .visible(gifMode::get)
        .build()
    );

    private final Setting<Boolean> forceGifRender = sgGif.add(new BoolSetting.Builder()
        .name("force-gif-render")
        .description("Forces GIF rendering in every totem item context.")
        .defaultValue(true)
        .visible(gifMode::get)
        .build()
    );

    private final Setting<Boolean> exportResourcePack = sgGif.add(new BoolSetting.Builder()
        .name("export-resource-pack")
        .description("Creates a Hux GIF Totem resource pack from the selected GIF.")
        .defaultValue(true)
        .visible(gifMode::get)
        .build()
    );

    public DemonTotem() {
        super(AddonTemplate.MISC, "demon-totem", "Custom rotation, scale, position, and animation controls for Totem of Undying.");
        INSTANCE = this;
    }

    @Override
    public void onActivate() {
        if (gifMode.get()) {
            info("GIF totem enabled: %s in %s", gifFile.get(), GifTotemRenderer.gifFolder());
            if (exportResourcePack.get()) exportGifResourcePack();
        }
    }

    public static boolean shouldTransform(ItemDisplayContext context) {
        DemonTotem module = INSTANCE;
        return module != null && module.isActive() && module.appliesTo(context);
    }

    public static boolean shouldRenderDirect(ItemDisplayContext context) {
        DemonTotem module = INSTANCE;
        return module != null && module.isActive()
            && ((module.gifMode.get() && module.forceGifRender.get()) || ((module.gifMode.get() || module.directTriangles.get()) && module.appliesTo(context)));
    }

    public static boolean shouldTransformActivationPop() {
        DemonTotem module = INSTANCE;
        return module != null && module.isActive() && module.activationPop.get();
    }

    public static boolean shouldRenderDirectActivationPop() {
        DemonTotem module = INSTANCE;
        return module != null && module.isActive() && (module.gifMode.get() || module.directTriangles.get()) && module.activationPop.get();
    }

    public static void apply(MatrixStack matrices, ItemDisplayContext context) {
        DemonTotem module = INSTANCE;
        if (module == null || !module.isActive() || !module.appliesTo(context)) return;
        module.applyTransforms(matrices);
    }

    public static void applyActivationPop(MatrixStack matrices) {
        DemonTotem module = INSTANCE;
        if (module == null || !module.isActive() || !module.activationPop.get()) return;
        module.applyTransforms(matrices, true);
    }

    public static void renderDirectItem(MatrixStack matrices, net.minecraft.client.render.VertexConsumerProvider vertexConsumers, int light, ItemDisplayContext context) {
        DemonTotem module = INSTANCE;
        if (module == null || !module.isActive()) return;
        if (!module.gifMode.get() && !module.appliesTo(context)) return;

        matrices.push();
        module.applyBaseItemTransform(matrices, context);
        module.applyTransforms(matrices, false);
        if (module.gifMode.get()) {
            GifTotemRenderer.render(matrices, vertexConsumers, light, module.gifFile.get(), module.removeBackground.get(), module.backgroundTolerance.get(), module.gifSpeed.get());
        } else if (module.directTriangles.get()) {
            DemonTotemMesh.render(matrices, vertexConsumers, light, 1.0f);
        }
        matrices.pop();
    }

    public static void renderDirectActivationPop(MatrixStack matrices, net.minecraft.client.render.VertexConsumerProvider vertexConsumers, int width, int height) {
        DemonTotem module = INSTANCE;
        if (module == null || !module.isActive() || !module.activationPop.get()) return;

        matrices.push();
        matrices.translate(width / 2.0, height / 2.0, 200.0);
        matrices.scale(90.0f, -90.0f, 90.0f);
        module.applyTransforms(matrices, false);
        if (module.gifMode.get()) {
            GifTotemRenderer.render(matrices, vertexConsumers, FULL_BRIGHT, module.gifFile.get(), module.removeBackground.get(), module.backgroundTolerance.get(), module.gifSpeed.get());
        } else if (module.directTriangles.get()) {
            DemonTotemMesh.render(matrices, vertexConsumers, FULL_BRIGHT, 1.0f);
        }
        matrices.pop();
    }

    private boolean appliesTo(ItemDisplayContext context) {
        if (context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND) return firstPerson.get();
        if (context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND || context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) return thirdPerson.get();
        if (context == ItemDisplayContext.GUI || context == ItemDisplayContext.FIXED) return gui.get();
        if (context == ItemDisplayContext.GROUND) return ground.get();
        return true;
    }

    private void applyBaseItemTransform(MatrixStack matrices, ItemDisplayContext context) {
        if (context == ItemDisplayContext.GUI || context == ItemDisplayContext.FIXED) {
            matrices.translate(0.5, 0.5, 0.0);
            matrices.scale(0.8f, -0.8f, 0.8f);
            return;
        }

        if (context == ItemDisplayContext.GROUND) {
            matrices.translate(0.5, 0.45, 0.5);
            matrices.scale(0.55f, 0.55f, 0.55f);
            return;
        }

        if (context == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || context == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND) {
            matrices.translate(0.0, 0.0, 0.0);
            matrices.scale(0.65f, 0.65f, 0.65f);
            return;
        }

        matrices.scale(0.75f, 0.75f, 0.75f);
    }

    private void applyTransforms(MatrixStack matrices) {
        applyTransforms(matrices, false);
    }

    private void applyTransforms(MatrixStack matrices, boolean activationPopRender) {
        double time = System.currentTimeMillis() / 1000.0 * animationSpeed.get();
        double amount = animationAmount.get();

        double tx = translateX.get();
        double ty = translateY.get();
        double tz = translateZ.get();
        double rx = rotateX.get();
        double ry = rotateY.get();
        double rz = rotateZ.get();
        double s = Math.max(0.05, scale.get());

        switch (animation.get()) {
            case Spin -> ry += time * 120.0 * amount;
            case Bob -> ty += Math.sin(time * Math.PI * 2.0) * 0.12 * amount;
            case Pulse -> s *= 1.0 + Math.sin(time * Math.PI * 2.0) * 0.08 * amount;
            case Wobble -> {
                rx += Math.sin(time * Math.PI * 2.0) * 12.0 * amount;
                rz += Math.cos(time * Math.PI * 2.0) * 12.0 * amount;
            }
            case Sway -> {
                tx += Math.sin(time * Math.PI * 2.0) * 0.12 * amount;
                rz += Math.sin(time * Math.PI * 2.0) * 10.0 * amount;
            }
            case None -> {
            }
        }

        if (activationPopRender) {
            matrices.translate(tx * 40.0, ty * 40.0, tz);
        } else {
            matrices.translate(tx, ty, tz);
        }
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees((float) rx));
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) ry));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) rz));
        matrices.scale((float) s, (float) s, (float) s);
    }

    private void exportGifResourcePack() {
        try {
            Path gif = GifTotemRenderer.gifFolder().resolve(cleanGifFile(gifFile.get())).normalize();
            if (!gif.startsWith(GifTotemRenderer.gifFolder()) || !Files.isRegularFile(gif)) {
                warning("GIF file not found: %s", gif);
                return;
            }

            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) {
                warning("Java could not find a GIF reader.");
                return;
            }

            ImageReader reader = readers.next();
            BufferedImage strip;
            int frameCount;
            try (ImageInputStream input = ImageIO.createImageInputStream(gif.toFile())) {
                reader.setInput(input, false);
                frameCount = Math.min(reader.getNumImages(true), 256);
                if (frameCount <= 0) {
                    warning("GIF has no frames: %s", gif);
                    return;
                }

                BufferedImage first = toArgb(reader.read(0));
                strip = new BufferedImage(first.getWidth(), first.getHeight() * frameCount, BufferedImage.TYPE_INT_ARGB);
                Graphics2D graphics = strip.createGraphics();
                graphics.drawImage(first, 0, 0, null);
                for (int i = 1; i < frameCount; i++) {
                    graphics.drawImage(toArgb(reader.read(i)), 0, i * first.getHeight(), null);
                }
                graphics.dispose();
            } finally {
                reader.dispose();
            }

            Path pack = mc.runDirectory.toPath().resolve("resourcepacks").resolve("Hux GIF Totem");
            Path textureDir = pack.resolve("assets").resolve("minecraft").resolve("textures").resolve("item");
            Files.createDirectories(textureDir);
            Files.writeString(pack.resolve("pack.mcmeta"), """
                {
                  "pack": {
                    "pack_format": 64,
                    "description": "Hux GIF Totem generated by the Meteor addon"
                  }
                }
                """, StandardCharsets.UTF_8);
            ImageIO.write(strip, "png", textureDir.resolve("totem_of_undying.png").toFile());
            Files.writeString(textureDir.resolve("totem_of_undying.png.mcmeta"), """
                {
                  "animation": {
                    "frametime": 2,
                    "interpolate": false
                  }
                }
                """, StandardCharsets.UTF_8);
            info("Exported resource pack: %s. Enable 'Hux GIF Totem' in Resource Packs if direct GIF render still shows vanilla.", pack);
        } catch (Throwable t) {
            warning("Could not export GIF resource pack: %s", t.getMessage());
        }
    }

    private static String cleanGifFile(String fileName) {
        String clean = fileName == null ? "" : fileName.trim().replace('\\', '/');
        int slash = clean.lastIndexOf('/');
        if (slash >= 0) clean = clean.substring(slash + 1);
        if (clean.isBlank()) clean = "totem.gif";
        if (!clean.toLowerCase().endsWith(".gif")) clean += ".gif";
        return clean;
    }

    private static BufferedImage toArgb(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_ARGB) return image;

        BufferedImage converted = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = converted.createGraphics();
        graphics.drawImage(image, 0, 0, null);
        graphics.dispose();
        return converted;
    }

    public enum AnimationMode {
        None,
        Spin,
        Bob,
        Pulse,
        Wobble,
        Sway
    }
}
