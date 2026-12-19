package com.example.coconut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Extra visual modules: Trails, JumpCircles, HitMarker, DamageVignette, Compass, HealthBars. */
public final class VisualPack {
    private VisualPack() {
    }

    private static int argb(float a, float[] c) {
        return ((int) (Mth.clamp(a, 0f, 1f) * 255) << 24) | ((int) (c[0] * 255) << 16) | ((int) (c[1] * 255) << 8) | (int) (c[2] * 255);
    }

    private static float[] hue(double t) {
        float h = (float) ((t % 1.0 + 1.0) % 1.0);
        int rgb = Mth.hsvToRgb(h, 0.75f, 1f);
        return new float[]{((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f};
    }

    public static class Trails extends Feature {
        private final Setting onlyMe = bool("Only Me", false);
        private final Setting length = num("Length (points)", 30, 8, 80, 2);
        private final Setting rainbow = bool("Rainbow", true);
        private final Setting cr = num("Colour R", 80, 0, 255, 5);
        private final Setting cg = num("Colour G", 200, 0, 255, 5);
        private final Setting cb = num("Colour B", 255, 0, 255, 5);
        private final Setting width = num("Width", 1.5, 1.0, 4.0, 0.5);
        private final Map<UUID, ArrayDeque<Vec3>> trails = new HashMap<>();

        public Trails() {
            super("Trails", Category.RENDER, "Leaves a glowing trail behind players as they move.");
            groupOf("Trail", "Only Me", "Length (points)", "Width");
            groupOf("Colour", "Rainbow", "Colour R", "Colour G", "Colour B");
        }

        @Override
        public void onDisable() {
            trails.clear();
        }

        @Override
        public void onTick(Minecraft c) {
            if (c.level == null) return;
            java.util.Set<UUID> seen = new java.util.HashSet<>();
            for (Player e : c.level.players()) {
                if (onlyMe.on() && e != c.player) continue;
                if (e.distanceTo(c.player) > 64) continue;
                seen.add(e.getUUID());
                ArrayDeque<Vec3> q = trails.computeIfAbsent(e.getUUID(), k -> new ArrayDeque<>());
                Vec3 now = e.position().add(0, 0.1, 0);
                if (q.isEmpty() || q.peekLast().distanceToSqr(now) > 0.04) q.addLast(now);
                else if (!q.isEmpty() && e.tickCount % 2 == 0) q.pollFirst();
                while (q.size() > length.asInt()) q.pollFirst();
            }
            trails.keySet().removeIf(k -> !seen.contains(k));
        }

        @Override
        public void onRender(Minecraft c) {
            float[] base = {(float) cr.value / 255f, (float) cg.value / 255f, (float) cb.value / 255f};
            for (ArrayDeque<Vec3> q : trails.values()) {
                Vec3 prev = null;
                int i = 0;
                int n = q.size();
                for (Vec3 v : q) {
                    if (prev != null) {
                        float k = i / (float) Math.max(1, n);
                        float[] col = rainbow.on() ? hue(System.currentTimeMillis() / 3000.0 + i * 0.02) : base;
                        Draw.line(prev, v, col[0], col[1], col[2], k * 0.9f, (float) width.value);
                    }
                    prev = v;
                    i++;
                }
            }
        }
    }

    public static class JumpCircles extends Feature {
        private final Setting maxRadius = num("Max Radius", 1.8, 0.8, 4.0, 0.1);
        private final Setting life = num("Lifetime (s)", 0.9, 0.3, 2.5, 0.1);
        private final Setting rainbow = bool("Rainbow", true);
        private final Setting thick = num("Thickness", 2.0, 1.0, 4.0, 0.5);

        private record Ring(Vec3 pos, long born) {
        }

        private final List<Ring> rings = new ArrayList<>();
        private boolean wasGround = true;

        public JumpCircles() {
            super("JumpCircles", Category.RENDER, "A ring spreads out from your feet every time you jump.");
        }

        @Override
        public void onDisable() {
            rings.clear();
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            boolean ground = p.onGround();
            if (wasGround && !ground && p.getDeltaMovement().y > 0.1) rings.add(new Ring(p.position().add(0, 0.05, 0), System.currentTimeMillis()));
            wasGround = ground;
            while (rings.size() > 12) rings.remove(0);
        }

        @Override
        public void onRender(Minecraft c) {
            long now = System.currentTimeMillis();
            long lifeMs = (long) (life.value * 1000);
            Iterator<Ring> it = rings.iterator();
            while (it.hasNext()) {
                Ring r = it.next();
                float k = (now - r.born()) / (float) lifeMs;
                if (k >= 1f) {
                    it.remove();
                    continue;
                }
                double rad = 0.3 + (maxRadius.value - 0.3) * (1 - (1 - k) * (1 - k));
                float[] col = rainbow.on() ? hue(now / 2000.0) : new float[]{0.4f, 0.8f, 1f};
                float a = 1f - k;
                Vec3 prev = null;
                for (int i = 0; i <= 28; i++) {
                    double ang = i * Math.PI * 2 / 28;
                    Vec3 v = r.pos().add(Math.cos(ang) * rad, 0, Math.sin(ang) * rad);
                    if (prev != null) Draw.line(prev, v, col[0], col[1], col[2], a, (float) thick.value);
                    prev = v;
                }
            }
        }
    }

    public static class HitMarker extends Feature {
        private final Setting size = num("Size", 5, 3, 12, 1);
        private final Setting time = num("Show Time (ms)", 300, 100, 1000, 50);
        private long shownAt;
        private LivingEntity watch;
        private int lastHurt;

        public HitMarker() {
            super("HitMarker", Category.RENDER, "Flashes an X on your crosshair when you hit something.");
        }

        @Override
        public void onTick(Minecraft c) {
            if (c.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity le) {
                if (le != watch) {
                    watch = le;
                    lastHurt = le.hurtTime;
                }
                if (le.hurtTime > lastHurt && c.options.keyAttack.isDown()) shownAt = System.currentTimeMillis();
                lastHurt = le.hurtTime;
            } else {
                watch = null;
            }
        }

        @Override
        public void onHud(GuiGraphics g, Minecraft c) {
            long age = System.currentTimeMillis() - shownAt;
            if (age > time.value) return;
            int a = (int) (255 * (1 - age / time.value));
            int col = (a << 24) | 0xFFFFFF;
            int cx = c.getWindow().getGuiScaledWidth() / 2;
            int cy = c.getWindow().getGuiScaledHeight() / 2;
            int s = size.asInt();
            for (int i = 3; i <= s; i++) {
                g.fill(cx + i, cy + i, cx + i + 1, cy + i + 1, col);
                g.fill(cx - i - 1, cy + i, cx - i, cy + i + 1, col);
                g.fill(cx + i, cy - i - 1, cx + i + 1, cy - i, col);
                g.fill(cx - i - 1, cy - i - 1, cx - i, cy - i, col);
            }
        }
    }

    public static class DamageVignette extends Feature {
        private final Setting flash = bool("Flash When Hit", true);
        private final Setting lowHp = bool("Pulse When Low", true);
        private final Setting below = num("Low Health (hearts)", 4, 1, 10, 1);
        private final Setting strength = num("Strength", 0.5, 0.1, 1.0, 0.05);
        private int lastHurt;
        private long hitAt;

        public DamageVignette() {
            super("DamageVignette", Category.RENDER, "Red screen edges when you take damage or are low on health.");
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (p.hurtTime > lastHurt) hitAt = System.currentTimeMillis();
            lastHurt = p.hurtTime;
        }

        @Override
        public void onHud(GuiGraphics g, Minecraft c) {
            LocalPlayer p = c.player;
            float a = 0f;
            long age = System.currentTimeMillis() - hitAt;
            if (flash.on() && age < 450) a = Math.max(a, 1f - age / 450f);
            if (lowHp.on() && p.getHealth() <= below.value * 2) a = Math.max(a, 0.35f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 220.0));
            if (a <= 0.01f) return;
            int w = c.getWindow().getGuiScaledWidth();
            int h = c.getWindow().getGuiScaledHeight();
            int layers = 10;
            int step = Math.max(2, Math.min(w, h) / 40);
            for (int i = 0; i < layers; i++) {
                int alpha = (int) (255 * a * strength.value * (1f - i / (float) layers) * 0.55f);
                int col = (Mth.clamp(alpha, 0, 255) << 24) | 0xFF1A1A;
                int d = i * step;
                g.fill(0, d, w, d + step, col);
                g.fill(0, h - d - step, w, h - d, col);
                g.fill(d, d + step, d + step, h - d - step, col);
                g.fill(w - d - step, d + step, w - d, h - d - step, col);
            }
        }
    }

    public static class Compass extends Feature {
        private final Setting y = num("Y", 4, 0, 400, 1);
        private final Setting span = num("Span (degrees)", 140, 60, 200, 10);

        public Compass() {
            super("Compass", Category.HUD, "A direction strip at the top of the screen with N, E, S, W and your heading.");
        }

        @Override
        public void onTick(Minecraft c) {
        }

        @Override
        public void onHud(GuiGraphics g, Minecraft c) {
            LocalPlayer p = c.player;
            int w = c.getWindow().getGuiScaledWidth();
            int cx = w / 2;
            float yaw = p.getYRot();
            String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
            float perDeg = 2.2f;
            double half = span.value / 2.0;
            g.fill(cx - (int) (half * perDeg), y.asInt(), cx + (int) (half * perDeg), y.asInt() + 14, 0x70080A18);
            for (int i = 0; i < 8; i++) {
                float dir = i * 45f;
                float rel = Mth.wrapDegrees(dir - yaw);
                if (Math.abs(rel) > half) continue;
                int tx = cx + (int) (rel * perDeg);
                boolean major = i % 2 == 0;
                String n = names[i];
                int col = n.equals("N") ? 0xFFFF4D6D : major ? 0xFFFFFFFF : 0xFF9AA1C6;
                g.drawString(c.font, n, tx - c.font.width(n) / 2, y.asInt() + 3, col, true);
            }
            g.fill(cx, y.asInt() + 14, cx + 1, y.asInt() + 18, 0xFFFFFFFF);
            String deg = String.valueOf(Math.floorMod((int) Math.round(yaw + 180), 360));
            g.drawString(c.font, deg, cx - c.font.width(deg) / 2, y.asInt() + 20, 0xFFC9CDE8, true);
        }
    }

    public static class HealthBars extends Feature {
        private final Setting range = num("Range", 40, 8, 100, 4);
        private final Setting width = num("Width", 36, 20, 80, 2);
        private final Setting text = bool("Show Number", true);
        private final Setting mobs = bool("Mobs", false);

        public HealthBars() {
            super("HealthBars", Category.RENDER, "A health bar above each player's head, green to red.");
        }

        @Override
        public void onTick(Minecraft c) {
        }

        @Override
        public void onHud(GuiGraphics g, Minecraft c) {
            LocalPlayer me = c.player;
            int shown = 0;
            for (LivingEntity e : c.level.getEntitiesOfClass(LivingEntity.class, me.getBoundingBox().inflate(range.value))) {
                if (e == me || !e.isAlive() || shown >= 24) continue;
                if (!(e instanceof Player) && !mobs.on()) continue;
                float[] s = Proj.toScreen(c, e.position().add(0, e.getBbHeight() + 0.45, 0));
                if (s == null) continue;
                shown++;
                float frac = Mth.clamp(e.getHealth() / Math.max(1f, e.getMaxHealth()), 0f, 1f);
                int w = (int) width.value;
                int x = (int) s[0] - w / 2;
                int y = (int) s[1];
                int col = Gfx.lerp(0xFFFF3B3B, 0xFF3DDC97, Math.min(1f, frac * 1.2f));
                g.fill(x - 1, y - 1, x + w + 1, y + 6, 0xB0000000);
                g.fill(x, y, x + Math.max(1, (int) (w * frac)), y + 5, col);
                float ab = e.getAbsorptionAmount();
                if (ab > 0) g.fill(x, y, x + Math.min(w, (int) (w * ab / Math.max(1f, e.getMaxHealth()))), y + 2, 0xFFFFD84D);
                if (text.on()) {
                    String t = String.format("%.1f", e.getHealth() / 2f);
                    g.drawString(c.font, t, (int) s[0] - c.font.width(t) / 2, y - 10, 0xFFFFFFFF, true);
                }
            }
        }
    }
}
