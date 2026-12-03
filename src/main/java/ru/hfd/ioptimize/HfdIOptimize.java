package ru.hfd.ioptimize;

import java.io.File;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@Mod(modid = HfdIOptimize.MODID, name = HfdIOptimize.NAME, version = HfdIOptimize.VERSION,
     acceptedMinecraftVersions = "[1.7.10]", clientSideOnly = true)
@SideOnly(Side.CLIENT)
public class HfdIOptimize {
    public static final String MODID = "hfdioptimize";
    public static final String NAME = "hfd iOptimize";
    public static final String VERSION = "0.1.0";

    private static boolean overlayEnabled = true;
    private static boolean particleLimiterEnabled = true;
    private static int particleLimit = 250;
    private static boolean entityCullingEnabled = false;
    private static int entityRenderDistance = 64;

    private final long[] frameTimes = new long[120];
    private int frameIndex = 0;
    private int framesStored = 0;
    private long lastFrameNanos = 0L;
    private long cachedWorldTick = Long.MIN_VALUE;
    private int cachedParticleCount = 0;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Configuration config = new Configuration(new File(event.getModConfigurationDirectory(), "hfd-ioptimize.cfg"));
        try {
            config.load();
            overlayEnabled = config.get("general", "showFrameTimeOverlay", true,
                    "Show the FPS and frame-time graph (F3 is not required). ").getBoolean(true);
            particleLimiterEnabled = config.get("optimization", "limitParticles", true,
                    "Reject newly spawned client particles after the configured cap.").getBoolean(true);
            particleLimit = config.get("optimization", "maxParticles", 250,
                    "Maximum number of loaded client particles.", 0, 5000).getInt(250);
            entityCullingEnabled = config.get("optimization", "cullDistantLivingEntities", false,
                    "Skip rendering living entities farther than entityRenderDistance. Can hide mobs.").getBoolean(false);
            entityRenderDistance = config.get("optimization", "entityRenderDistance", 64,
                    "Maximum render distance in blocks when entity culling is enabled.", 8, 256).getInt(64);
        } finally {
            if (config.hasChanged()) config.save();
        }
        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance().bus().register(this);
    }

    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (!particleLimiterEnabled || event.world == null || !event.world.isRemote || !(event.entity instanceof EntityFX)) {
            return;
        }
        long tick = event.world.getTotalWorldTime();
        if (tick != cachedWorldTick) {
            cachedWorldTick = tick;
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
        if (!entityCullingEnabled || event.entity == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        Entity player = mc.thePlayer;
        EntityLivingBase target = event.entity;
        if (player == null || target == player) return;
        double maxDistanceSq = (double) entityRenderDistance * (double) entityRenderDistance;
        if (player.getDistanceSqToEntity(target) > maxDistanceSq) {
            event.setCanceled(true);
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

        int x = 6;
        int y = 6;
        int graphWidth = 120;
        int graphHeight = 32;
        int boxWidth = graphWidth + 12;
        int boxHeight = 59;
        Gui.drawRect(x, y, x + boxWidth, y + boxHeight, 0x99000000);

        double averageMs = getAverageFrameMs();
        double currentMs = getLatestFrameMs();
        String line = "hfd iOptimize  |  " + mc.getDebugFPS() + " FPS";
        mc.fontRenderer.drawStringWithShadow(line, x + 5, y + 4, 0xFFFFFF);
        mc.fontRenderer.drawStringWithShadow(String.format("Frame: %.2f ms  Avg: %.2f ms", currentMs, averageMs),
                x + 5, y + 15, 0xDDDDDD);

        int graphX = x + 5;
        int graphY = y + 29;
        Gui.drawRect(graphX, graphY, graphX + graphWidth, graphY + graphHeight, 0x55333333);
        Gui.drawRect(graphX, graphY + 15, graphX + graphWidth, graphY + 16, 0x66FFFFFF);
        for (int i = 0; i < framesStored; i++) {
            int index = (frameIndex - framesStored + i + frameTimes.length) % frameTimes.length;
            double ms = frameTimes[index] / 1000000.0D;
            int barHeight = (int) Math.min(graphHeight, Math.max(1.0D, ms / 50.0D * graphHeight));
            int bx = graphX + i;
            Gui.drawRect(bx, graphY + graphHeight - barHeight, bx + 1, graphY + graphHeight, ms > 33.3D ? 0xFFFF5555 : 0xFF55DD77);
        }
    }

    private double getLatestFrameMs() {
        if (framesStored == 0) return 0.0D;
        int index = (frameIndex - 1 + frameTimes.length) % frameTimes.length;
        return frameTimes[index] / 1000000.0D;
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
}
