package ru.hfd.ioptimize;

import java.io.File;
import java.util.Arrays;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.client.renderer.culling.Frustrum;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@Mod(modid = HfdIOptimize.MODID, name = HfdIOptimize.NAME, version = HfdIOptimize.VERSION,
     acceptedMinecraftVersions = "[1.7.10]")
@SideOnly(Side.CLIENT)
public class HfdIOptimize {
    public static final String MODID = "hfdioptimize";
    public static final String NAME = "hfd iOptimize";
    public static final String VERSION = "0.4.0";

    private static boolean overlayEnabled = true;
    private static boolean particleLimiterEnabled = true;
    private static int particleLimit = 250;
    private static int particleCountRefreshTicks = 5;
    private static boolean frustumCullingEnabled = true;
    private static boolean distanceCullingEnabled = false;
    private static int entityRenderDistance = 64;
    private static boolean adaptiveEntityDistance = true;
    private static int minEntityRenderDistance = 32;
    private static int targetFps = 45;
    private static int adaptiveUpdateTicks = 20;
    private static int currentAdaptiveDistance = 64;
    private static long lastAdaptiveUpdateTick = Long.MIN_VALUE;
    private static boolean adaptiveGraphScale = true;
    private static int graphHistory = 600;
    private static boolean showPercentileStats = true;
    private static boolean showFrameBudgetLines = true;

    private static Configuration config;
    private static final int HISTORY = 600;
    private final long[] frameTimes = new long[HISTORY];
    private int frameIndex;
    private int framesStored;
    private long lastFrameNanos;
    private long lastStatsUpdateNanos;
    private double cachedOnePercentLow;
    private double cachedPointOnePercentLow;
    private double cachedAverage;
    private double cachedMin;
    private double cachedMax;

    private long lastParticleScanTick = Long.MIN_VALUE;
    private int cachedParticleCount;
    private final Frustrum frustum = new Frustrum();
    private double lastCameraX = Double.NaN, lastCameraY = Double.NaN, lastCameraZ = Double.NaN;
    private int cachedEntityRenderDistance = -1;
    private double cachedEntityRenderDistanceSq;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        config = new Configuration(new File(event.getModConfigurationDirectory(), "hfd-ioptimize.cfg"));
        loadConfig();
        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance().bus().register(this);
    }

    private static void loadConfig() {
        try {
            config.load();
            overlayEnabled = config.get("general", "showFrameTimeOverlay", true, "Show the advanced frametime HUD.").getBoolean(true);
            particleLimiterEnabled = config.get("optimization", "limitParticles", true, "Limit newly spawned client particles.").getBoolean(true);
            particleLimit = config.get("optimization", "maxParticles", 250, "Maximum loaded client particles.", 0, 5000).getInt(250);
            particleCountRefreshTicks = config.get("optimization", "particleCountRefreshTicks", 5, "Particle counter refresh interval.", 1, 20).getInt(5);
            frustumCullingEnabled = config.get("optimization", "frustumEntityCulling", true, "Skip living entities outside the camera frustum.").getBoolean(true);
            distanceCullingEnabled = config.get("optimization", "distanceEntityCulling", false, "Optional extra living entity distance culling; may hide distant mobs.").getBoolean(false);
            entityRenderDistance = config.get("optimization", "entityRenderDistance", 64, "Maximum living-entity render distance.", 8, 256).getInt(64);
            adaptiveEntityDistance = config.get("optimization", "adaptiveEntityDistance", true, "Automatically reduce entity render distance when FPS drops.").getBoolean(true);
            minEntityRenderDistance = config.get("optimization", "minEntityRenderDistance", 32, "Minimum adaptive entity render distance.", 16, 128).getInt(32);
            targetFps = config.get("optimization", "adaptiveTargetFps", 45, "FPS target used by adaptive entity culling.", 20, 120).getInt(45);
            adaptiveUpdateTicks = config.get("optimization", "adaptiveUpdateTicks", 20, "How often adaptive entity distance is adjusted.", 5, 100).getInt(20);
            currentAdaptiveDistance = entityRenderDistance;
            adaptiveGraphScale = config.get("overlay", "adaptiveGraphScale", true, "Automatically scale the frametime graph.").getBoolean(true);
            graphHistory = config.get("overlay", "historyFrames", 600, "Number of frame samples kept in the graph.", 120, HISTORY).getInt(600);
            showPercentileStats = config.get("overlay", "showPercentileStats", true, "Show 1% low and 0.1% low FPS statistics.").getBoolean(true);
            showFrameBudgetLines = config.get("overlay", "showFrameBudgetLines", true, "Show 60 FPS and 30 FPS frametime guides.").getBoolean(true);
        } finally { if (config.hasChanged()) config.save(); }
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (!particleLimiterEnabled || event.world == null || !event.world.isRemote || !(event.entity instanceof EntityFX)) return;
        long tick = event.world.getTotalWorldTime();
        if (lastParticleScanTick == Long.MIN_VALUE || tick - lastParticleScanTick >= particleCountRefreshTicks) {
            lastParticleScanTick = tick;
            cachedParticleCount = 0;
            for (Object object : event.world.getLoadedEntityList()) if (object instanceof EntityFX) cachedParticleCount++;
        }
        if (cachedParticleCount >= particleLimit) event.setCanceled(true); else cachedParticleCount++;
    }

    @SubscribeEvent
    public void onRenderLiving(RenderLivingEvent.Pre event) {
        if (event.entity == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        Entity camera = mc.renderViewEntity;
        EntityLivingBase target = event.entity;
        if (camera == null || target == camera) return;

        // Adjust the radius at most once per configured interval, never per rendered entity.
        if (adaptiveEntityDistance && mc.theWorld != null) {
            long tick = mc.theWorld.getTotalWorldTime();
            if (lastAdaptiveUpdateTick == Long.MIN_VALUE || tick - lastAdaptiveUpdateTick >= adaptiveUpdateTicks) {
                lastAdaptiveUpdateTick = tick;
                int fps = Minecraft.getDebugFPS();
                int lower = Math.min(minEntityRenderDistance, entityRenderDistance);
                // Hysteresis prevents rapid radius oscillation around the target FPS.
                if (fps > 0 && fps < targetFps - 5) {
                    currentAdaptiveDistance = Math.max(lower, currentAdaptiveDistance - 8);
                } else if (fps >= targetFps + 10) {
                    currentAdaptiveDistance = Math.min(entityRenderDistance, currentAdaptiveDistance + 4);
                }
            }
        } else {
            currentAdaptiveDistance = entityRenderDistance;
        }

        if (distanceCullingEnabled || adaptiveEntityDistance) {
            int effectiveDistance = adaptiveEntityDistance ? currentAdaptiveDistance : entityRenderDistance;
            if (cachedEntityRenderDistance != effectiveDistance) {
                cachedEntityRenderDistance = effectiveDistance;
                cachedEntityRenderDistanceSq = (double) effectiveDistance * effectiveDistance;
            }
            if (camera.getDistanceSqToEntity(target) > cachedEntityRenderDistanceSq) {
                event.setCanceled(true);
                return;
            }
        }
        if (frustumCullingEnabled) {
            if (camera.posX != lastCameraX || camera.posY != lastCameraY || camera.posZ != lastCameraZ) {
                frustum.setPosition(camera.posX, camera.posY, camera.posZ);
                lastCameraX = camera.posX; lastCameraY = camera.posY; lastCameraZ = camera.posZ;
            }
            AxisAlignedBB box = target.boundingBox;
            if (box != null && !frustum.isBoundingBoxInFrustum(box)) event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (!overlayEnabled || event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) { lastFrameNanos = 0L; return; }
        long now = System.nanoTime();
        if (lastFrameNanos != 0L) {
            long delta = now - lastFrameNanos;
            if (delta > 0L && delta < 2000000000L) {
                frameTimes[frameIndex] = delta;
                frameIndex = (frameIndex + 1) % HISTORY;
                if (framesStored < HISTORY) framesStored++;
            }
        }
        lastFrameNanos = now;
        if (now - lastStatsUpdateNanos > 250000000L) { updateStats(); lastStatsUpdateNanos = now; }
        drawAdvancedHud(mc);
    }

    private void updateStats() {
        if (framesStored == 0) return;
        long[] sorted = new long[framesStored];
        long total = 0L, min = Long.MAX_VALUE, max = 0L;
        for (int i = 0; i < framesStored; i++) {
            long value = frameTimes[(frameIndex - framesStored + i + HISTORY) % HISTORY];
            sorted[i] = value; total += value;
            if (value < min) min = value;
            if (value > max) max = value;
        }
        Arrays.sort(sorted);
        cachedAverage = total / (double) framesStored / 1000000.0D;
        cachedMin = min / 1000000.0D;
        cachedMax = max / 1000000.0D;
        int slowestOne = Math.max(1, (int) Math.ceil(framesStored * 0.01D));
        int slowestPointOne = Math.max(1, (int) Math.ceil(framesStored * 0.001D));
        double oneLowMs = sorted[framesStored - slowestOne] / 1000000.0D;
        double pointOneLowMs = sorted[framesStored - slowestPointOne] / 1000000.0D;
        cachedOnePercentLow = oneLowMs > 0 ? 1000.0D / oneLowMs : 0;
        cachedPointOnePercentLow = pointOneLowMs > 0 ? 1000.0D / pointOneLowMs : 0;
    }

    private void drawAdvancedHud(Minecraft mc) {
        final int x = 6, y = 6, width = 244, graphTop = 57, graphHeight = 78;
        double current = getLatestFrameMs();
        double fps = current > 0 ? 1000.0D / current : 0;
        double scale = 50.0D;
        if (adaptiveGraphScale && framesStored > 0) {
            double peak = Math.max(50.0D, cachedMax);
            scale = Math.min(250.0D, Math.ceil(peak / 25.0D) * 25.0D);
        }
        int historyWidth = Math.min(220, graphHistory);
        int boxHeight = 145;
        Gui.drawRect(x, y, x + width, y + boxHeight, 0xD9000000);
        Gui.drawRect(x, y, x + width, y + 1, 0xFF36B7FF);
        mc.fontRenderer.drawStringWithShadow("hfd iOptimize 0.4.0  |  " + (int)Math.round(fps) + " FPS", x + 7, y + 5, 0xFFFFFFFF);
        mc.fontRenderer.drawStringWithShadow(String.format("Frame %.2f ms   Avg %.2f ms", current, cachedAverage), x + 7, y + 17, 0xFFE5E5E5);
        if (showPercentileStats) {
            mc.fontRenderer.drawStringWithShadow(String.format("1%% low %.0f   0.1%% low %.0f FPS", cachedOnePercentLow, cachedPointOnePercentLow), x + 7, y + 29, 0xFFB9DFFF);
            mc.fontRenderer.drawStringWithShadow(String.format("Min %.2f ms   Max %.2f ms", cachedMin, cachedMax), x + 7, y + 41, 0xFFAAAAAA);
        } else mc.fontRenderer.drawStringWithShadow(String.format("Min %.2f ms   Max %.2f ms", cachedMin, cachedMax), x + 7, y + 29, 0xFFAAAAAA);

        int gx = x + 7, gy = graphTop;
        Gui.drawRect(gx, gy, gx + historyWidth, gy + graphHeight, 0xAA101820);
        if (showFrameBudgetLines) {
            drawGuide(gx, gy, historyWidth, graphHeight, scale, 16.667D, 0x8855DD88);
            drawGuide(gx, gy, historyWidth, graphHeight, scale, 33.333D, 0x88FFCC55);
        }
        int samples = Math.min(framesStored, historyWidth);
        for (int i = 0; i < samples; i++) {
            int source = (frameIndex - samples + i + HISTORY) % HISTORY;
            double ms = frameTimes[source] / 1000000.0D;
            int h = (int)Math.max(1, Math.min(graphHeight - 1, ms / scale * graphHeight));
            int color = ms > 100.0D ? 0xFFFF3030 : (ms > 33.333D ? 0xFFFFB347 : (ms > 16.667D ? 0xFF4FC3F7 : 0xFF62D98B));
            int bx = gx + i * historyWidth / samples;
            int ex = gx + Math.max(i * historyWidth / samples + 1, (i + 1) * historyWidth / samples);
            Gui.drawRect(bx, gy + graphHeight - h, ex, gy + graphHeight, color);
            if (ms > 50.0D) Gui.drawRect(bx, gy, ex, gy + 2, 0xFFFF3333);
        }
        mc.fontRenderer.drawStringWithShadow("0 ms", gx, gy + graphHeight + 2, 0xFFAAAAAA);
        mc.fontRenderer.drawStringWithShadow(String.format("Scale %.0f ms", scale), gx + historyWidth - 57, gy + graphHeight + 2, 0xFFAAAAAA);
        mc.fontRenderer.drawStringWithShadow("History: " + framesStored + " frames", x + 7, y + 133, 0xFF999999);
    }

    private void drawGuide(int x, int y, int width, int height, double scale, double ms, int color) {
        int lineY = y + height - (int)(ms / scale * height);
        if (lineY > y && lineY < y + height) Gui.drawRect(x, lineY, x + width, lineY + 1, color);
    }

    private double getLatestFrameMs() {
        if (framesStored == 0) return 0.0D;
        return frameTimes[(frameIndex - 1 + HISTORY) % HISTORY] / 1000000.0D;
    }
}
