package com.example.coconut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Remembers where you last died, draws a beam there and shows the distance and direction on screen. */
public class DeathPoint extends Feature {
    private final Setting chat = bool("Chat Message", true);
    private final Setting beam = bool("World Beam", true);
    private final Setting hud = bool("Distance On Screen", true);
    private final Setting hx = num("HUD X", 4, 0, 1200, 2);
    private final Setting hy = num("HUD Y", 120, 0, 700, 2);
    private final Setting clearNear = bool("Clear When Close", true);
    private final Setting clearDist = num("Clear Distance", 3, 1, 10, 1);

    private Vec3 lastAlive;
    private boolean recorded;

    public DeathPoint() {
        super("DeathPoint", Category.UTILITY, "Saves where you died as a waypoint called Death, draws a beam there and shows distance and direction. Walk back to it, or use .death for the coordinates.");
        groupOf("Alerts", "Chat Message");
        groupOf("Display", "World Beam", "Distance On Screen", "HUD X", "HUD Y");
        groupOf("Cleanup", "Clear When Close", "Clear Distance");
    }

    @Override
    public boolean defaultEnabled() {
        return true;
    }

    private static ModConfig.Waypoint find() {
        for (ModConfig.Waypoint w : CoconutClient.CONFIG.waypoints) if (w.name.equals("Death")) return w;
        return null;
    }

    static String describe() {
        ModConfig.Waypoint w = find();
        return w == null ? "No death point saved." : "Last death: " + w.x + ", " + w.y + ", " + w.z + " (" + w.dimension + ")";
    }

    @Override
    public void onTick(Minecraft c) {
        LocalPlayer p = c.player;
        if (p == null || c.level == null) return;
        boolean dead = c.screen instanceof DeathScreen || p.isDeadOrDying();
        if (!dead) {
            lastAlive = p.position();
            recorded = false;
            ModConfig.Waypoint w = find();
            if (clearNear.on() && w != null && w.dimension.equals(c.level.dimension().toString())
                    && p.distanceToSqr(w.x + 0.5, w.y, w.z + 0.5) < clearDist.value * clearDist.value) {
                CoconutClient.CONFIG.waypoints.remove(w);
                CoconutClient.CONFIG.save();
            }
            return;
        }
        if (recorded || lastAlive == null) return;
        recorded = true;
        CoconutClient.CONFIG.waypoints.removeIf(w -> w.name.equals("Death"));
        CoconutClient.CONFIG.waypoints.add(new ModConfig.Waypoint("Death", c.level.dimension().toString(),
                (int) Math.floor(lastAlive.x), (int) Math.floor(lastAlive.y), (int) Math.floor(lastAlive.z)));
        CoconutClient.CONFIG.save();
        if (chat.on()) p.displayClientMessage(Component.literal("You died at " + (int) lastAlive.x + ", " + (int) lastAlive.y + ", " + (int) lastAlive.z), false);
    }

    @Override
    public void onRender(Minecraft c) {
        if (!beam.on() || c.level == null) return;
        ModConfig.Waypoint w = find();
        if (w == null || !w.dimension.equals(c.level.dimension().toString())) return;
        Draw.box(w.x + 0.3, w.y, w.z + 0.3, w.x + 0.7, w.y + 320, w.z + 0.7, 1.0f, 0.25f, 0.3f, 0.35f);
        Draw.outline(w.x, w.y, w.z, w.x + 1, w.y + 1, w.z + 1, 1.0f, 0.25f, 0.3f, 1.0f);
    }

    @Override
    public void onHud(GuiGraphics g, Minecraft c) {
        if (!hud.on() || c.level == null) return;
        ModConfig.Waypoint w = find();
        if (w == null || !w.dimension.equals(c.level.dimension().toString())) return;
        LocalPlayer p = c.player;
        double dx = w.x + 0.5 - p.getX();
        double dz = w.z + 0.5 - p.getZ();
        int dist = (int) Math.sqrt(dx * dx + dz * dz + Math.pow(w.y - p.getY(), 2));
        float rel = Mth.wrapDegrees((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0) - p.getYRot());
        String dir = Math.abs(rel) < 22.5f ? "ahead" : Math.abs(rel) > 157.5f ? "behind" : rel > 0 ? (Math.abs(rel) < 67.5f ? "ahead-right" : Math.abs(rel) < 112.5f ? "right" : "behind-right")
                : (Math.abs(rel) < 67.5f ? "ahead-left" : Math.abs(rel) < 112.5f ? "left" : "behind-left");
        String t = "Death: " + dist + "m " + dir + "  (" + w.x + ", " + w.y + ", " + w.z + ")";
        int px = hx.asInt();
        int py = hy.asInt();
        g.fill(px - 2, py - 2, px + c.font.width(t) + 3, py + 11, 0x90080A18);
        g.drawString(c.font, t, px, py, 0xFFFF6B7A, true);
    }
}
