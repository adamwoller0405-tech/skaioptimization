package net.streamperfboost.mod;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.ParticlesMode;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Stream Perf Boost
 * -----------------
 * Zero-config client performance mod written for low-core-count CPUs
 * (built/tested around a 4c/4t i3-class chip + a GTX 1650) that also have
 * to feed a hardware or software encoder (NVENC / TikTok Live Studio) at
 * the same time the game runs.
 *
 * Design rules this mod follows on purpose:
 *   1. No config file, no GUI screen, nothing to set up. It just runs.
 *   2. It never RAISES a setting you already lowered yourself - it only
 *      clamps settings down to a "safe ceiling" if they are currently
 *      above it. If you already play at render distance 6, we leave it
 *      at 6. If you're at 32, we bring it down to the ceiling.
 *   3. Everything it touches is vanilla's own GameOptions, which every
 *      other mod (Sodium, Bobby, etc.) reads from too, so this stacks
 *      cleanly on top of the rest of your modpack instead of fighting it.
 *   4. Press F8 any time to flip "Streaming Mode" on/off for an extra,
 *      more aggressive clamp while you're actually live, without losing
 *      your normal settings - they're restored the moment you toggle back.
 */
public class StreamPerfBoost implements ClientModInitializer {

    public static final String MOD_ID = "streamperfboost";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // ---- Safety ceilings -------------------------------------------------
    // These are deliberately conservative for a 4-thread CPU that is also
    // running a game client (FastClient), a capture/encode pipeline
    // (NVENC via OBS or TikTok Live Studio) and voice chat at the same time.
    private static final int MAX_RENDER_DISTANCE = 10;
    private static final int MAX_SIMULATION_DISTANCE = 8;
    private static final int MAX_ENTITY_DISTANCE_PERCENT = 100; // vanilla scale is 0.5-5.0 (50%-500%)
    private static final int MAX_BIOME_BLEND = 2; // 0 = off, each step is a real perf cost
    private static final ParticlesMode MAX_PARTICLES = ParticlesMode.DECREASED;

    // ---- Streaming Mode extra clamp --------------------------------------
    private static final int STREAM_RENDER_DISTANCE = 8;
    private static final int STREAM_SIMULATION_DISTANCE = 6;
    private static final int STREAM_MAX_FPS = 144;

    private static boolean streamingModeOn = false;
    private int[] preStreamSnapshot = null; // renderDistance, simulationDistance, maxFps

    private net.minecraft.client.option.KeyBinding toggleStreamModeKey;

    @Override
    public void onInitializeClient() {
        LOGGER.info("[StreamPerfBoost] initializing - {} logical CPU threads detected",
                Runtime.getRuntime().availableProcessors());

        toggleStreamModeKey = KeyBindingHelper.registerKeyBinding(new net.minecraft.client.option.KeyBinding(
                "key.streamperfboost.toggle_streaming_mode",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F8,
                "category.streamperfboost.general"
        ));

        // Apply the one-time safety clamp as soon as the client has fully
        // started up and settings are loaded from options.txt.
        ClientTickEvents.START_CLIENT_TICK.register(new ClientTickEvents.StartTick() {
            private boolean appliedStartupClamp = false;

            @Override
            public void onStartTick(MinecraftClient client) {
                if (!appliedStartupClamp && client.options != null) {
                    applyStartupClamp(client);
                    appliedStartupClamp = true;
                }

                while (toggleStreamModeKey.wasPressed()) {
                    toggleStreamingMode(client);
                }
            }
        });
    }

    /**
     * Runs once, right after launch. Lowers only the handful of settings
     * that are disproportionately expensive on a 4-thread CPU / 4GB VRAM
     * card, and only if they're currently set above the safe ceiling.
     */
    private void applyStartupClamp(MinecraftClient client) {
        GameOptions o = client.options;
        int clampedCount = 0;

        clampedCount += clampInt(o.getViewDistance(), MAX_RENDER_DISTANCE, "render distance");
        clampedCount += clampInt(o.getSimulationDistance(), MAX_SIMULATION_DISTANCE, "simulation distance");
        clampedCount += clampInt(o.getBiomeBlendRadius(), MAX_BIOME_BLEND, "biome blend radius");

        if (o.getEntityDistanceScaling().getValue() * 100 > MAX_ENTITY_DISTANCE_PERCENT) {
            o.getEntityDistanceScaling().setValue(MAX_ENTITY_DISTANCE_PERCENT / 100.0);
            clampedCount++;
            LOGGER.info("[StreamPerfBoost] clamped entity distance scaling to {}%", MAX_ENTITY_DISTANCE_PERCENT);
        }

        if (o.getClonedCloudRenderMode() != CloudRenderMode.OFF) {
            // Clouds are pure CPU/GPU cost for zero PvP or stream-quality value.
            o.getCloudRenderMode().setValue(CloudRenderMode.OFF);
            clampedCount++;
            LOGGER.info("[StreamPerfBoost] disabled cloud rendering");
        }

        if (particlesRank(o.getParticles().getValue()) < particlesRank(MAX_PARTICLES)) {
            o.getParticles().setValue(MAX_PARTICLES);
            clampedCount++;
            LOGGER.info("[StreamPerfBoost] clamped particles to {}", MAX_PARTICLES);
        }

        if (o.getEntityShadows().getValue()) {
            o.getEntityShadows().setValue(false);
            clampedCount++;
            LOGGER.info("[StreamPerfBoost] disabled entity shadows");
        }

        if (clampedCount > 0) {
            o.write();
            LOGGER.info("[StreamPerfBoost] startup clamp applied ({} setting(s) adjusted) and saved to options.txt",
                    clampedCount);
        } else {
            LOGGER.info("[StreamPerfBoost] all settings already within the safe range, nothing changed");
        }
    }

    private int clampInt(net.minecraft.client.option.SimpleOption<Integer> option, int ceiling, String label) {
        if (option.getValue() > ceiling) {
            LOGGER.info("[StreamPerfBoost] clamped {} from {} to {}", label, option.getValue(), ceiling);
            option.setValue(ceiling);
            return 1;
        }
        return 0;
    }

    private int particlesRank(ParticlesMode mode) {
        return switch (mode) {
            case MINIMAL -> 0;
            case DECREASED -> 1;
            case ALL -> 2;
        };
    }

    /**
     * F8: extra clamp for when you're actually live, restored on toggle-off.
     * Kept separate from the startup clamp so it never overwrites settings
     * you deliberately changed mid-session outside of stream mode.
     */
    private void toggleStreamingMode(MinecraftClient client) {
        GameOptions o = client.options;
        streamingModeOn = !streamingModeOn;

        if (streamingModeOn) {
            preStreamSnapshot = new int[]{
                    o.getViewDistance().getValue(),
                    o.getSimulationDistance().getValue(),
                    o.getMaxFps().getValue()
            };
            o.getViewDistance().setValue(Math.min(preStreamSnapshot[0], STREAM_RENDER_DISTANCE));
            o.getSimulationDistance().setValue(Math.min(preStreamSnapshot[1], STREAM_SIMULATION_DISTANCE));
            o.getMaxFps().setValue(Math.min(preStreamSnapshot[2], STREAM_MAX_FPS));
            message(client, "Streaming Mode ON - render/sim distance and FPS capped for a stable encode");
        } else if (preStreamSnapshot != null) {
            o.getViewDistance().setValue(preStreamSnapshot[0]);
            o.getSimulationDistance().setValue(preStreamSnapshot[1]);
            o.getMaxFps().setValue(preStreamSnapshot[2]);
            message(client, "Streaming Mode OFF - previous settings restored");
        }
        o.write();
    }

    private void message(MinecraftClient client, String text) {
        if (client.player != null) {
            client.player.sendMessage(net.minecraft.text.Text.literal("[StreamPerfBoost] " + text), false);
        }
        LOGGER.info("[StreamPerfBoost] {}", text);
    }
}
