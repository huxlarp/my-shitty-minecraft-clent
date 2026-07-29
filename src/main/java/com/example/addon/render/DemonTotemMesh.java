package com.example.addon.render;

import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

public final class DemonTotemMesh {
    private static final Identifier TEXTURE = Identifier.of("template", "textures/demon_totem_white.png");
    private static float[] data;
    private static int vertexCount;

    private DemonTotemMesh() {
    }

    public static void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, float alpha) {
        load();
        if (data == null || vertexCount <= 0) return;

        Matrix4f matrix = matrices.peek().getPositionMatrix();
        VertexConsumer consumer = vertexConsumers.getBuffer(RenderLayer.getEntityTranslucent(TEXTURE));

        for (int i = 0; i < vertexCount; i++) {
            int o = i * 10;
            consumer.vertex(matrix, data[o], data[o + 1], data[o + 2])
                .color(data[o + 6], data[o + 7], data[o + 8], data[o + 9] * alpha)
                .texture(0.5f, 0.5f)
                .overlay(OverlayTexture.DEFAULT_UV)
                .light(light)
                .normal(data[o + 3], data[o + 4], data[o + 5]);
        }
    }

    private static void load() {
        if (data != null) return;

        try (InputStream stream = DemonTotemMesh.class.getClassLoader().getResourceAsStream("assets/template/demon_totem_mesh.bin")) {
            if (stream == null) {
                data = new float[0];
                vertexCount = 0;
                return;
            }

            DataInputStream in = new DataInputStream(stream);
            int magic = Integer.reverseBytes(in.readInt());
            if (magic != 0x44544D31) {
                data = new float[0];
                vertexCount = 0;
                return;
            }

            int triangleCount = Integer.reverseBytes(in.readInt());
            vertexCount = Math.max(0, triangleCount * 3);
            data = new float[vertexCount * 10];
            for (int i = 0; i < data.length; i++) {
                data[i] = Float.intBitsToFloat(Integer.reverseBytes(in.readInt()));
            }
        } catch (IOException ignored) {
            data = new float[0];
            vertexCount = 0;
        }
    }
}
