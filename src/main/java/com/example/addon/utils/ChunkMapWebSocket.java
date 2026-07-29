package com.example.addon.utils;

import com.example.addon.modules.ChunkMapperModule;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.minecraft.client.MinecraftClient;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;
import java.util.Map;

public class ChunkMapWebSocket extends WebSocketClient {
    private static final Gson GSON = new Gson();

    private final ChunkMapperModule module;

    public ChunkMapWebSocket(URI uri, ChunkMapperModule module) {
        super(uri);
        this.module = module;
    }

    @Override
    public void onOpen(ServerHandshake handshake) {
        MinecraftClient.getInstance().execute(module::onWsOpen);
    }

    @Override
    public void onMessage(String raw) {
        try {
            Map<String, Object> msg = GSON.fromJson(raw, new TypeToken<Map<String, Object>>() {}.getType());
            MinecraftClient.getInstance().execute(() -> module.onWsMessage(msg));
        } catch (Exception e) {
            System.err.println("[ChunkMap] Could not parse message: " + e.getMessage());
        }
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {
        MinecraftClient.getInstance().execute(() -> module.onWsClosed(code, reason, remote));

        if (remote) {
            Thread reconnectThread = new Thread(() -> {
                try {
                    Thread.sleep(5000L);
                    reconnect();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } catch (Exception ignored) {
                }
            }, "chunkmap-reconnect");
            reconnectThread.setDaemon(true);
            reconnectThread.start();
        }
    }

    @Override
    public void onError(Exception ex) {
        MinecraftClient.getInstance().execute(() -> module.onWsError(ex));
    }

    public void sendJson(Object payload) {
        if (isOpen()) send(GSON.toJson(payload));
    }
}
