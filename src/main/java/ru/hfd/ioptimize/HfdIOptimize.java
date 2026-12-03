package ru.hfd.ioptimize;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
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
import org.lwjgl.input.Mouse;

@Mod(modid = HfdIOptimize.MODID, name = HfdIOptimize.NAME, version = HfdIOptimize.VERSION,
     acceptedMinecraftVersions = "[1.7.10]")
@SideOnly(Side.CLIENT)
public class HfdIOptimize {
    public static final String MODID = "hfdioptimize";
    public static final String NAME = "hfd iOptimize";
    public static final String VERSION = "0.2.2";

    static boolean overlayEnabled = true;
    static boolean particleLimiterEnabled = true;
    static int particleLimit = 250;
    static int particleCountRefreshTicks = 5;
    static boolean frustumCullingEnabled = true;
    static boolean distanceCullingEnabled = false;
    static int entityRenderDistance = 64;

    private static Configuration config;
    private final long[] frameTimes = new long[120];
    private int frameIndex;
    private int framesStored;
    private long lastFrameNanos;

    private long lastParticleScanTick = Long.MIN_VALUE;
    private int cachedParticleCount;
    private int particleTicksSinceScan;

    private final Frustrum frustum = new Frustrum();
    private double lastCameraX = Double.NaN;
    private double lastCameraY = Double.NaN;
    private double lastCameraZ = Double.NaN;
    private int cachedEntityRenderDistance = -1;
    private double cachedEntityRenderDistanceSq;

    private boolean mouse4WasDown;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        config = new Configuration(new File(event.getModConfigurationDirectory(), "hfd-ioptimize.cfg"));
        loadConfig();
        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance().bus().register(this);
    }

    static void loadConfig() {
        if (config == null) return;
        try {
            config.load();
            overlayEnabled = config.get("general", "showFrameTimeOverlay", true,
                    "Show the FPS and frame-time graph.").getBoolean(true);

            particleLimiterEnabled = config.get("optimization", "limitParticles", true,
                    "Reject newly spawned client particles after the configured cap.").getBoolean(true);
            particleLimit = config.get("optimization", "maxParticles", 250,
                    "Maximum number of loaded client particles.", 0, 5000).getInt(250);
            particleCountRefreshTicks = config.get("optimization", "particleCountRefreshTicks", 5,
                    "How often the particle counter rescans the loaded entity list. Lower is more precise; higher reduces scan work.",
                    1, 20).getInt(5);

            frustumCullingEnabled = config.get("optimization", "frustumEntityCulling", true,
                    "Skip rendering living entities outside the camera frustum.").getBoolean(true);
            distanceCullingEnabled = config.get("optimization", "distanceEntityCulling", false,
                    "Also skip living entities beyond entityRenderDistance.").getBoolean(false);
            entityRenderDistance = config.get("optimization", "entityRenderDistance", 64,
                    "Maximum living-entity render distance when distance culling is enabled.", 8, 256).getInt(64);
        } finally {
            if (config.hasChanged()) config.save();
        }
    }

    static void saveConfig() {
        if (config == null) return;
        config.get("general", "showFrameTimeOverlay", true).set(overlayEnabled);
        config.get("optimization", "limitParticles", true).set(particleLimiterEnabled);
        config.get("optimization", "maxParticles", 250).set(particleLimit);
        config.get("optimization", "particleCountRefreshTicks", 5).set(particleCountRefreshTicks);
        config.get("optimization", "frustumEntityCulling", true).set(frustumCullingEnabled);
        config.get("optimization", "distanceEntityCulling", false).set(distanceCullingEnabled);
        config.get("optimization", "entityRenderDistance", 64).set(entityRenderDistance);
        config.save();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        boolean down = Mouse.isButtonDown(3);
        if (down && !mouse4WasDown && mc.thePlayer != null && mc.currentScreen == null) {
            mc.displayGuiScreen(new OptimizeGui());
        }
        mouse4WasDown = down;
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (!particleLimiterEnabled || event.world == null || !event.world.isRemote
                || !(event.entity instanceof EntityFX)) return;

        long tick = event.world.getTotalWorldTime();
        if (tick != lastParticleScanTick
                && (lastParticleScanTick == Long.MIN_VALUE
                    || tick - lastParticleScanTick >= particleCountRefreshTicks)) {
            lastParticleScanTick = tick;
            cachedParticleCount = 0;
            for (Object object : event.world.getLoadedEntityList()) {
                if (object instanceof EntityFX) cachedParticleCount++;
            }
        }

        if (cachedParticleCount >= particleLimit) {
            event.setCanceled(true);
        } else {
            cachedParticleCount++;
        }
    }

    @SubscribeEvent
    public void onRenderLiving(RenderLivingEvent.Pre event) {
        if (event.entity == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        EntityLivingBase target = event.entity;
        Entity camera = mc.renderViewEntity;
        if (camera == null || target == camera) return;

        if (distanceCullingEnabled) {
            if (cachedEntityRenderDistance != entityRenderDistance) {
                cachedEntityRenderDistance = entityRenderDistance;
                cachedEntityRenderDistanceSq = (double) entityRenderDistance * (double) entityRenderDistance;
            }
            if (camera.getDistanceSqToEntity(target) > cachedEntityRenderDistanceSq) {
                event.setCanceled(true);
                return;
            }
        }

        if (frustumCullingEnabled) {
            double x = camera.posX;
            double y = camera.posY;
            double z = camera.posZ;
            if (x != lastCameraX || y != lastCameraY || z != lastCameraZ) {
                frustum.setPosition(x, y, z);
                lastCameraX = x;
                lastCameraY = y;
                lastCameraZ = z;
            }

            AxisAlignedBB bounds = target.boundingBox;
            if (bounds != null && !frustum.isBoundingBoxInFrustum(bounds)) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (!overlayEnabled || event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) return;

        long now = System.nanoTime();
        if (lastFrameNanos != 0L) {
            long delta = now - lastFrameNanos;
            if (delta > 0L && delta < 1000000000L) {
                frameTimes[frameIndex] = delta;
                frameIndex = (frameIndex + 1) % frameTimes.length;
                if (framesStored < frameTimes.length) framesStored++;
            }
        }
        lastFrameNanos = now;

        int x = 6, y = 6, graphWidth = 120, graphHeight = 32;
        Gui.drawRect(x, y, x + graphWidth + 12, y + 59, 0x99000000);
        double averageMs = getAverageFrameMs();
        double currentMs = getLatestFrameMs();
        int fps = currentMs > 0.0D ? (int) Math.round(1000.0D / currentMs) : 0;
        mc.fontRenderer.drawStringWithShadow("hfd iOptimize  |  " + fps + " FPS", x + 5, y + 4, 0xFFFFFF);
        mc.fontRenderer.drawStringWithShadow(String.format("Frame: %.2f ms  Avg: %.2f ms", currentMs, averageMs),
                x + 5, y + 15, 0xDDDDDD);

        int graphX = x + 5, graphY = y + 29;
        Gui.drawRect(graphX, graphY, graphX + graphWidth, graphY + graphHeight, 0x55333333);
        Gui.drawRect(graphX, graphY + 15, graphX + graphWidth, graphY + 16, 0x66FFFFFF);
        for (int i = 0; i < framesStored; i++) {
            int index = (frameIndex - framesStored + i + frameTimes.length) % frameTimes.length;
            double ms = frameTimes[index] / 1000000.0D;
            int barHeight = (int) Math.min(graphHeight, Math.max(1.0D, ms / 50.0D * graphHeight));
            Gui.drawRect(graphX + i, graphY + graphHeight - barHeight, graphX + i + 1,
                    graphY + graphHeight, ms > 33.3D ? 0xFFFF5555 : 0xFF55DD77);
        }
    }

    private double getLatestFrameMs() {
        if (framesStored == 0) return 0.0D;
        return frameTimes[(frameIndex - 1 + frameTimes.length) % frameTimes.length] / 1000000.0D;
    }

    private double getAverageFrameMs() {
        if (framesStored == 0) return 0.0D;
        long total = 0L;
        for (int i = 0; i < framesStored; i++) {
            int index = (frameIndex - framesStored + i + frameTimes.length) % frameTimes.length;
            total += frameTimes[index];
        }
        return total / (double) framesStored / 1000000.0D;
    }

    @SideOnly(Side.CLIENT)
    private static class OptimizeGui extends GuiScreen {
        private static final int BTN_OVERLAY = 1;
        private static final int BTN_PARTICLES = 2;
        private static final int BTN_PARTICLE_MINUS = 3;
        private static final int BTN_PARTICLE_PLUS = 4;
        private static final int BTN_SCAN_MINUS = 5;
        private static final int BTN_SCAN_PLUS = 6;
        private static final int BTN_FRUSTUM = 7;
        private static final int BTN_DISTANCE = 8;
        private static final int BTN_DISTANCE_MINUS = 9;
        private static final int BTN_DISTANCE_PLUS = 10;
        private static final int BTN_DONE = 11;

        @Override
        public void initGui() {
            buttonList.clear();
            int cx = width / 2, y = Math.max(12, height / 4 - 12);
            buttonList.add(new GuiButton(BTN_OVERLAY, cx - 110, y, 220, 20,
                    "Frame-time HUD: " + onOff(overlayEnabled)));
            buttonList.add(new GuiButton(BTN_PARTICLES, cx - 110, y + 23, 220, 20,
                    "Particle limiter: " + onOff(particleLimiterEnabled)));
            buttonList.add(new GuiButton(BTN_PARTICLE_MINUS, cx - 110, y + 46, 50, 20, "Cap -"));
            buttonList.add(new GuiButton(BTN_PARTICLE_PLUS, cx + 60, y + 46, 50, 20,
                    "Cap + " + particleLimit));
            buttonList.add(new GuiButton(BTN_SCAN_MINUS, cx - 110, y + 69, 50, 20, "Scan -"));
            buttonList.add(new GuiButton(BTN_SCAN_PLUS, cx + 60, y + 69, 50, 20,
                    "Scan + " + particleCountRefreshTicks + "t"));
            buttonList.add(new GuiButton(BTN_FRUSTUM, cx - 110, y + 92, 220, 20,
                    "Frustum culling: " + onOff(frustumCullingEnabled)));
            buttonList.add(new GuiButton(BTN_DISTANCE, cx - 110, y + 115, 220, 20,
                    "Distance culling: " + onOff(distanceCullingEnabled)));
            buttonList.add(new GuiButton(BTN_DISTANCE_MINUS, cx - 110, y + 138, 50, 20, "Range -"));
            buttonList.add(new GuiButton(BTN_DISTANCE_PLUS, cx + 60, y + 138, 50, 20,
                    "Range + " + entityRenderDistance));
            buttonList.add(new GuiButton(BTN_DONE, cx - 110, y + 169, 220, 20, "Save and close"));
        }

        private String onOff(boolean value) { return value ? "ON" : "OFF"; }

        @Override
        protected void actionPerformed(GuiButton button) {
            switch (button.id) {
                case BTN_OVERLAY: overlayEnabled = !overlayEnabled; break;
                case BTN_PARTICLES: particleLimiterEnabled = !particleLimiterEnabled; break;
                case BTN_PARTICLE_MINUS: particleLimit = Math.max(0, particleLimit - 50); break;
                case BTN_PARTICLE_PLUS: particleLimit = Math.min(5000, particleLimit + 50); break;
                case BTN_SCAN_MINUS: particleCountRefreshTicks = Math.max(1, particleCountRefreshTicks - 1); break;
                case BTN_SCAN_PLUS: particleCountRefreshTicks = Math.min(20, particleCountRefreshTicks + 1); break;
                case BTN_FRUSTUM: frustumCullingEnabled = !frustumCullingEnabled; break;
                case BTN_DISTANCE: distanceCullingEnabled = !distanceCullingEnabled; break;
                case BTN_DISTANCE_MINUS: entityRenderDistance = Math.max(8, entityRenderDistance - 8); break;
                case BTN_DISTANCE_PLUS: entityRenderDistance = Math.min(256, entityRenderDistance + 8); break;
                case BTN_DONE: saveConfig(); mc.displayGuiScreen(null); return;
            }
            saveConfig();
            initGui();
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            drawDefaultBackground();
            drawCenteredString(fontRendererObj, "hfd iOptimize " + VERSION,
                    width / 2, Math.max(2, height / 4 - 34), 0xFFFFFF);
            drawCenteredString(fontRendererObj, "Mouse4 opens this menu",
                    width / 2, height - 14, 0xAAAAAA);
            super.drawScreen(mouseX, mouseY, partialTicks);
        }

        @Override
        public boolean doesGuiPauseGame() { return false; }

        @Override
        public void onGuiClosed() { saveConfig(); }
    }
}
