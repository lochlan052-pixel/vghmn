package com.example.coconut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** HoleESP and PearlPrediction. */
public final class ExtraVisuals {
    private ExtraVisuals() {
    }

    public static class HoleESP extends Feature {
        private final Setting range = num("Range", 8, 3, 16, 1);
        private final Setting fill = num("Fill", 0.3, 0.0, 0.8, 0.05);
        private final Setting outline = num("Outline Opacity", 0.9, 0.1, 1.0, 0.05);
        private final Setting bedrockOnly = bool("Bedrock Only", false);
        private final Setting minY = num("Hide Above My Height", 1, 0, 8, 1);

        private record Hole(BlockPos pos, boolean bedrock) {
        }

        private final List<Hole> holes = new ArrayList<>();

        public HoleESP() {
            super("HoleESP", Category.RENDER, "Marks safe holes (a block of air with bedrock or obsidian on all four sides and below). Green is all bedrock, yellow is mixed with obsidian.");
            groupOf("Search", "Range", "Bedrock Only", "Hide Above My Height");
            groupOf("Look", "Fill", "Outline Opacity");
        }

        @Override
        public void onDisable() {
            holes.clear();
        }

        private static boolean solidSafe(BlockState s) {
            return s.is(Blocks.BEDROCK) || s.is(Blocks.OBSIDIAN) || s.is(Blocks.CRYING_OBSIDIAN) || s.is(Blocks.NETHERITE_BLOCK);
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (c.level == null || p.tickCount % 10 != 0) return;
            holes.clear();
            BlockPos me = p.blockPosition();
            int r = range.asInt();
            for (int dx = -r; dx <= r; dx++) for (int dy = -4; dy <= minY.asInt() + 2; dy++) for (int dz = -r; dz <= r; dz++) {
                BlockPos pos = me.offset(dx, dy, dz);
                if (!c.level.getBlockState(pos).isAir() || !c.level.getBlockState(pos.above()).isAir()) continue;
                BlockState below = c.level.getBlockState(pos.below());
                if (!solidSafe(below)) continue;
                boolean all = below.is(Blocks.BEDROCK);
                boolean ok = true;
                for (Direction d : new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
                    BlockState s = c.level.getBlockState(pos.relative(d));
                    if (!solidSafe(s)) {
                        ok = false;
                        break;
                    }
                    if (!s.is(Blocks.BEDROCK)) all = false;
                }
                if (!ok || (bedrockOnly.on() && !all)) continue;
                holes.add(new Hole(pos, all));
                if (holes.size() >= 120) return;
            }
        }

        @Override
        public void onRender(Minecraft c) {
            for (Hole h : holes) {
                float[] col = h.bedrock() ? new float[]{0.2f, 1f, 0.45f} : new float[]{1f, 0.85f, 0.2f};
                AABB bb = new AABB(h.pos().getX(), h.pos().getY(), h.pos().getZ(), h.pos().getX() + 1, h.pos().getY() + 0.06, h.pos().getZ() + 1);
                if (fill.value > 0) Draw.box(bb, col, (float) fill.value);
                Draw.outline(bb, col, (float) outline.value, 1.5f);
            }
        }
    }

    public static class PearlPrediction extends Feature {
        private final Setting range = num("Range", 64, 16, 128, 8);
        private final Setting landing = bool("Landing Marker", true);
        private final Setting mine = bool("Show My Pearls", true);

        public PearlPrediction() {
            super("PearlPrediction", Category.RENDER, "Draws the path of thrown ender pearls and marks where they will land.");
        }

        @Override
        public void onTick(Minecraft c) {
        }

        @Override
        public void onRender(Minecraft c) {
            LocalPlayer p = c.player;
            if (c.level == null || p == null) return;
            for (Entity e : c.level.getEntitiesOfClass(Entity.class, p.getBoundingBox().inflate(range.value))) {
                if (e.getType() != EntityType.ENDER_PEARL) continue;
                Vec3 pos = e.position();
                Vec3 vel = e.getDeltaMovement();
                Vec3 prev = pos;
                boolean hit = false;
                for (int i = 0; i < 120; i++) {
                    pos = pos.add(vel);
                    vel = vel.scale(0.99).add(0, -0.03, 0);
                    BlockPos bp = BlockPos.containing(pos);
                    if (!c.level.getBlockState(bp).getCollisionShape(c.level, bp).isEmpty()) {
                        hit = true;
                        break;
                    }
                    if (pos.y < -80) break;
                    Draw.line(prev, pos, 0.7f, 0.4f, 1f, 0.9f);
                    prev = pos;
                }
                if (hit && landing.on()) {
                    AABB bb = new AABB(pos.x - 0.3, pos.y - 0.3, pos.z - 0.3, pos.x + 0.3, pos.y + 0.3, pos.z + 0.3);
                    Draw.box(bb, new float[]{0.7f, 0.4f, 1f}, 0.35f);
                    Draw.outline(bb, new float[]{0.7f, 0.4f, 1f}, 1f, 2f);
                }
            }
        }
    }
}
