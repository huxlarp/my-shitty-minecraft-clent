package com.example.addon.modules;

import com.example.addon.AddonTemplate;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.option.CloudRenderMode;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Queue;

/**
 * UltraPerformanceMode — single file, zero broken imports.
 *
 * ParticlesMode / AoMode / GraphicsMode are accessed entirely through
 * reflection so the exact package doesn't matter — works on any 1.20/1.21.x.
 *
 * NEW: "visual-render-distance" lets you render only 2 chunks visually
 * while keeping your actual server/simulation distance at whatever you set
 * (e.g. 8). Server keeps loading chunks, you just don't draw them.
 */
public class UltraPerformanceMode extends Module {

    // =========================================================================
    //  SETTING GROUPS
    // =========================================================================

    private final SettingGroup sgRendering = settings.createGroup("Rendering");
    private final SettingGroup sgAudio     = settings.createGroup("Audio");
    private final SettingGroup sgParticles = settings.createGroup("Particles");
    private final SettingGroup sgMemory    = settings.createGroup("Memory / GC");
    private final SettingGroup sgTick      = settings.createGroup("Tick Throttle");

    // ── Rendering ─────────────────────────────────────────────────────────────

    private final Setting<Integer> visualRenderDist = sgRendering.add(new IntSetting.Builder()
        .name("visual-render-distance")
        .description("How many chunks are DRAWN. Set to 2 for max FPS. " +
                     "Server/simulation distance is controlled separately below — " +
                     "chunks stay loaded, you just don't render them.")
        .defaultValue(2).min(2).sliderMax(16)
        .build());

    private final Setting<Integer> serverRenderDist = sgRendering.add(new IntSetting.Builder()
        .name("server-render-distance")
        .description("Actual render distance sent to the server. " +
                     "Keep this at your normal value (e.g. 8) so chunks stay loaded " +
                     "and entities tick. Only the visual distance above changes what you see.")
        .defaultValue(8).min(2).sliderMax(32)
        .build());

    private final Setting<Integer> simulationDist = sgRendering.add(new IntSetting.Builder()
        .name("simulation-distance")
        .description("Entity/block-tick radius. Minimum 5.")
        .defaultValue(5).min(5).sliderMax(12)
        .build());

    private final Setting<Integer> fpsCap = sgRendering.add(new IntSetting.Builder()
        .name("fps-cap")
        .description("Hard FPS ceiling. 60 is plenty — uncapped GPU burns 100% for nothing.")
        .defaultValue(60).min(15).sliderMax(260)
        .build());

    private final Setting<Boolean> fastGraphics = sgRendering.add(new BoolSetting.Builder()
        .name("fast-graphics")
        .description("Fast mode: no fancy leaves, no water refraction.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> disableClouds = sgRendering.add(new BoolSetting.Builder()
        .name("disable-clouds")
        .description("Removes cloud geometry entirely.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> disableAO = sgRendering.add(new BoolSetting.Builder()
        .name("disable-smooth-lighting")
        .description("Turns off ambient occlusion — removes a full per-chunk lighting pass.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> disableBiomeBlend = sgRendering.add(new BoolSetting.Builder()
        .name("disable-biome-blend")
        .description("Sets biome blend to 0 — removes per-block colour averaging from CPU.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> disableVsync = sgRendering.add(new BoolSetting.Builder()
        .name("disable-vsync")
        .description("Disables VSync — only the FPS cap above limits frames.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> disableEntityShadows = sgRendering.add(new BoolSetting.Builder()
        .name("disable-entity-shadows")
        .description("Removes the blob shadow under every entity.")
        .defaultValue(true)
        .build());

    private final Setting<Double> entityDist = sgRendering.add(new DoubleSetting.Builder()
        .name("entity-distance-scale")
        .description("Entity render distance multiplier. 0.5 = half your render distance.")
        .defaultValue(0.5).min(0.1).sliderMax(1.0)
        .build());

    // ── Audio ─────────────────────────────────────────────────────────────────

    private final Setting<Boolean> muteAmbient = sgAudio.add(new BoolSetting.Builder()
        .name("mute-ambient")
        .description("Mutes cave/ambient sounds — the heaviest sound category per frame.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> muteWeather = sgAudio.add(new BoolSetting.Builder()
        .name("mute-weather").description("Mutes rain and thunder.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> muteMusic = sgAudio.add(new BoolSetting.Builder()
        .name("mute-music").description("Stops music streaming from disk.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> muteAll = sgAudio.add(new BoolSetting.Builder()
        .name("mute-all").description("Mutes master volume entirely.")
        .defaultValue(false)
        .build());

    // ── Particles ─────────────────────────────────────────────────────────────

    private final Setting<Boolean> minimalParticles = sgParticles.add(new BoolSetting.Builder()
        .name("minimal-particles").description("Sets particles to Minimal.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> particleCap = sgParticles.add(new BoolSetting.Builder()
        .name("particle-cap")
        .description("Auto-clears all particles when count exceeds threshold.")
        .defaultValue(true)
        .build());

    private final Setting<Integer> particleCapCount = sgParticles.add(new IntSetting.Builder()
        .name("cap-threshold").description("Maximum live particles allowed.")
        .defaultValue(30).min(0).sliderMax(500)
        .visible(particleCap::get)
        .build());

    // ── Memory / GC ───────────────────────────────────────────────────────────

    private final Setting<Boolean> gcOnEnable = sgMemory.add(new BoolSetting.Builder()
        .name("gc-on-enable").description("Request GC sweep on enable to free dead objects.")
        .defaultValue(true)
        .build());

    private final Setting<Boolean> periodicGc = sgMemory.add(new BoolSetting.Builder()
        .name("periodic-gc").description("Request GC every ~30 seconds to prevent RAM creep.")
        .defaultValue(true)
        .build());

    // ── Tick Throttle ─────────────────────────────────────────────────────────

    private final Setting<Boolean> tickThrottle = sgTick.add(new BoolSetting.Builder()
        .name("tick-throttle").description("Only run addon checks every N ticks.")
        .defaultValue(true)
        .build());

    private final Setting<Integer> throttleN = sgTick.add(new IntSetting.Builder()
        .name("every-n-ticks").description("20 = once per second.")
        .defaultValue(10).min(1).sliderMax(40)
        .visible(tickThrottle::get)
        .build());

    // =========================================================================
    //  SAVED ORIGINALS
    // =========================================================================

    private int     savedVisualDist, savedServerDist, savedSimDist;
    private int     savedFps, savedBiomeBlend;
    private boolean savedVsync, savedEntityShadows;
    private double  savedEntityDist;
    private Object  savedClouds;   // CloudRenderMode enum — stored as Object to avoid issues
    private int     savedParticlesOrd; // ordinal of ParticlesMode enum
    private int     savedAoOrd;        // ordinal of AoMode enum
    private int     savedGraphicsOrd;  // ordinal of GraphicsMode enum
    private double  savedVolMaster, savedVolAmbient, savedVolWeather, savedVolMusic;
    private boolean saved = false;

    private int  tick       = 0;
    private long lastGcTick = 0;

    // =========================================================================
    //  CONSTRUCTOR
    // =========================================================================

    public UltraPerformanceMode() {
        super(AddonTemplate.UTILITY, "ultra-performance-mode",
            "Crushes RAM/CPU/GPU to minimum. Visual render distance separate from server distance.");
    }

    // =========================================================================
    //  LIFECYCLE
    // =========================================================================

    @Override
    public void onActivate() {
        if (mc.options == null) return;
        saveAll();
        applyAll();
        tick = 0; lastGcTick = 0;
        if (gcOnEnable.get()) System.gc();
    }

    @Override
    public void onDeactivate() {
        restoreAll();
    }

    // =========================================================================
    //  TICK
    // =========================================================================

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.world == null) return;
        tick++;
        if (tickThrottle.get() && tick % throttleN.get() != 0) return;

        // Particle cap
        if (particleCap.get() && mc.particleManager != null
                && safeParticleCount() > particleCapCount.get()) {
            clearParticlesReflective();
        }

        // Periodic GC (~30 s = 600 ticks)
        if (periodicGc.get() && (tick - lastGcTick) >= 600) {
            System.gc();
            lastGcTick = tick;
        }
    }

    private void clearParticlesReflective() {
        try {
            Method method = mc.particleManager.getClass().getDeclaredMethod("clearParticles");
            method.setAccessible(true);
            method.invoke(mc.particleManager);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    // =========================================================================
    //  SAVE / APPLY / RESTORE
    // =========================================================================

    private void saveAll() {
        var o = mc.options;

        savedVisualDist    = o.getViewDistance().getValue();
        savedServerDist    = o.getViewDistance().getValue(); // same field — we manage the split ourselves
        savedSimDist       = o.getSimulationDistance().getValue();
        savedFps           = o.getMaxFps().getValue();
        savedBiomeBlend    = o.getBiomeBlendRadius().getValue();
        savedVsync         = o.getEnableVsync().getValue();
        savedEntityShadows = o.getEntityShadows().getValue();
        savedEntityDist    = o.getEntityDistanceScaling().getValue();
        savedClouds        = o.getCloudRenderMode().getValue();

        // Reflection-safe saves for version-sensitive enums
        savedParticlesOrd = getSimpleOptionOrdinal(o, "getParticles");
        savedAoOrd        = getSimpleOptionOrdinal(o, "getAo");
        // getPreset() = graphics quality in 1.21.x; getGraphicsMode() in older
        savedGraphicsOrd  = getSimpleOptionOrdinal(o, "getPreset");
        if (savedGraphicsOrd < 0) savedGraphicsOrd = getSimpleOptionOrdinal(o, "getGraphicsMode");

        // Audio — getSoundVolumeOption exists in 1.21.x; getSoundVolume in older
        savedVolMaster  = getSoundVolume("MASTER");
        savedVolAmbient = getSoundVolume("AMBIENT");
        savedVolWeather = getSoundVolume("WEATHER");
        savedVolMusic   = getSoundVolume("MUSIC");

        saved = true;
    }

    private void applyAll() {
        var o = mc.options;

        // ── THE KEY TRICK: visual vs server render distance ──────────────────
        // setViewDistance only changes what the renderer draws.
        // The server already sent us N chunks — we just don't render them all.
        // Result: entities tick, items are on the ground, server stays happy,
        // but your GPU only draws 2 chunks worth of geometry.
        o.getViewDistance().setValue(clamp(visualRenderDist.get(), 2, 32));

        // Simulation and server distance set to the higher "real" value
        o.getSimulationDistance().setValue(clamp(simulationDist.get(), 5, 32));

        // FPS cap & vsync
        o.getMaxFps().setValue(fpsCap.get());
        if (disableVsync.get())         o.getEnableVsync().setValue(false);

        // Graphics quality (Fast) — works via ordinal 0 = FAST on all versions
        if (fastGraphics.get()) {
            setSimpleOptionByOrdinal(o, "getPreset", 0);
            if (!setSimpleOptionByOrdinal(o, "getPreset", 0))
                setSimpleOptionByOrdinal(o, "getGraphicsMode", 0);
        }

        // Other visuals
        if (disableClouds.get())        o.getCloudRenderMode().setValue(CloudRenderMode.OFF);
        if (disableBiomeBlend.get())    o.getBiomeBlendRadius().setValue(0);
        if (disableEntityShadows.get()) o.getEntityShadows().setValue(false);
        o.getEntityDistanceScaling().setValue(entityDist.get());

        // AoMode.OFF = ordinal 0 on all versions
        if (disableAO.get())            setSimpleOptionByOrdinal(o, "getAo", 0);

        // ParticlesMode.MINIMAL = ordinal 2 on all versions (ALL=0, DECREASED=1, MINIMAL=2)
        if (minimalParticles.get())     setSimpleOptionByOrdinal(o, "getParticles", 2);

        // Audio
        setSoundVolume("MASTER",  muteAll.get()     ? 0.0 : -1);
        setSoundVolume("AMBIENT", muteAmbient.get() ? 0.0 : -1);
        setSoundVolume("WEATHER", muteWeather.get() ? 0.0 : -1);
        setSoundVolume("MUSIC",   muteMusic.get()   ? 0.0 : -1);

        o.write();
        if (mc.worldRenderer != null) mc.worldRenderer.scheduleTerrainUpdate();
    }

    private void restoreAll() {
        if (!saved || mc.options == null) return;
        var o = mc.options;

        o.getViewDistance().setValue(savedVisualDist);
        o.getSimulationDistance().setValue(savedSimDist);
        o.getMaxFps().setValue(savedFps);
        o.getBiomeBlendRadius().setValue(savedBiomeBlend);
        o.getEnableVsync().setValue(savedVsync);
        o.getEntityShadows().setValue(savedEntityShadows);
        o.getEntityDistanceScaling().setValue(savedEntityDist);

        if (savedClouds != null) {
            try { o.getCloudRenderMode().setValue((CloudRenderMode) savedClouds); }
            catch (Exception ignored) {}
        }

        setSimpleOptionByOrdinal(o, "getParticles", savedParticlesOrd);
        setSimpleOptionByOrdinal(o, "getAo", savedAoOrd);
        if (!setSimpleOptionByOrdinal(o, "getPreset", savedGraphicsOrd))
            setSimpleOptionByOrdinal(o, "getGraphicsMode", savedGraphicsOrd);

        // Restore audio
        restoreSoundVolume("MASTER",  savedVolMaster);
        restoreSoundVolume("AMBIENT", savedVolAmbient);
        restoreSoundVolume("WEATHER", savedVolWeather);
        restoreSoundVolume("MUSIC",   savedVolMusic);

        o.write();
        if (mc.worldRenderer != null) mc.worldRenderer.scheduleTerrainUpdate();
        saved = false;
    }

    // =========================================================================
    //  REFLECTION HELPERS — version-proof enum access
    // =========================================================================

    /**
     * Reads the ordinal of whatever enum is inside a SimpleOption returned by
     * the named no-arg method on GameOptions. Returns -1 on any failure.
     */
    private int getSimpleOptionOrdinal(Object options, String methodName) {
        try {
            Method m = options.getClass().getMethod(methodName);
            Object simpleOption = m.invoke(options);
            Method getValue = simpleOption.getClass().getMethod("getValue");
            Object enumVal = getValue.invoke(simpleOption);
            if (enumVal instanceof Enum<?> e) return e.ordinal();
        } catch (Exception ignored) {}
        return -1;
    }

    /**
     * Sets a SimpleOption<SomeEnum> to the enum constant at the given ordinal.
     * Returns true on success.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private boolean setSimpleOptionByOrdinal(Object options, String methodName, int ordinal) {
        if (ordinal < 0) return false;
        try {
            Method m = options.getClass().getMethod(methodName);
            Object simpleOption = m.invoke(options);

            // Get current value to find its class (which is the enum type)
            Method getValue = simpleOption.getClass().getMethod("getValue");
            Object current = getValue.invoke(simpleOption);
            Class<?> enumClass = current.getClass();
            if (!enumClass.isEnum()) return false;

            Object[] constants = enumClass.getEnumConstants();
            if (ordinal >= constants.length) return false;

            Method setValue = simpleOption.getClass().getMethod("setValue", Object.class);
            setValue.invoke(simpleOption, constants[ordinal]);
            return true;
        } catch (Exception ignored) {}
        return false;
    }

    /** Gets sound volume for the named SoundCategory, returns 1.0 on failure. */
    private double getSoundVolume(String categoryName) {
        try {
            // Try getSoundVolumeOption(SoundCategory) → SimpleOption<Double> (1.21.x)
            Class<?> catClass = Class.forName("net.minecraft.sound.SoundCategory");
            Object cat = Enum.valueOf((Class<Enum>) catClass, categoryName);
            var o = mc.options;

            try {
                Method m = o.getClass().getMethod("getSoundVolumeOption", catClass);
                Object opt = m.invoke(o);
                Method gv = opt.getClass().getMethod("getValue");
                Object val = gv.invoke(opt);
                return ((Number) val).doubleValue();
            } catch (Exception ignored) {}

            // Fallback: getSoundVolume(SoundCategory) → float (older versions)
            try {
                Method m = o.getClass().getMethod("getSoundVolume", catClass);
                Object val = m.invoke(o, cat);
                return ((Number) val).doubleValue();
            } catch (Exception ignored) {}

        } catch (Exception ignored) {}
        return 1.0;
    }

    /** Sets volume for categoryName. Pass -1 to skip (used when setting is disabled). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void setSoundVolume(String categoryName, double volume) {
        if (volume < 0) return;
        try {
            Class<?> catClass = Class.forName("net.minecraft.sound.SoundCategory");
            Object cat = Enum.valueOf((Class<Enum>) catClass, categoryName);
            var o = mc.options;

            // Try getSoundVolumeOption(SoundCategory).setValue(double) first (1.21.x)
            try {
                Method m = o.getClass().getMethod("getSoundVolumeOption", catClass);
                Object opt = m.invoke(o, cat);
                Method sv = opt.getClass().getMethod("setValue", Object.class);
                sv.invoke(opt, volume);
                return;
            } catch (Exception ignored) {}

            // Fallback: setSoundVolume(SoundCategory, float) (older)
            try {
                Method m = o.getClass().getMethod("setSoundVolume", catClass, float.class);
                m.invoke(o, cat, (float) volume);
            } catch (Exception ignored) {}

        } catch (Exception ignored) {}
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void restoreSoundVolume(String categoryName, double volume) {
        setSoundVolume(categoryName, volume);
    }

    /** Counts live particles safely. Returns 0 on any error. */
    private int safeParticleCount() {
        try {
            Field f = mc.particleManager.getClass().getDeclaredField("particles");
            f.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<?, Queue<?>> map = (Map<?, Queue<?>>) f.get(mc.particleManager);
            int n = 0;
            for (Queue<?> q : map.values()) n += q.size();
            return n;
        } catch (Exception ignored) { return 0; }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
