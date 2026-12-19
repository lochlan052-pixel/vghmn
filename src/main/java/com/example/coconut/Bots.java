package com.example.coconut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Bots: a builder, a crystal PvP bot and an SMP sword PvP bot. */
public final class Bots {
    private Bots() {
    }

    // ================================================================ builder

    public static class BuilderBot extends Feature {
        private final Setting build = mode("Build", 3, Shapes.NAMES);
        private final Setting width = num("Width", 9, 1, 64, 1);
        private final Setting length = num("Length", 9, 1, 64, 1);
        private final Setting height = num("Height", 5, 1, 64, 1);
        private final Setting file = mode("Schematic File", 0, files());
        private final Setting source = mode("Block Source", 1, "Held Block", "Any Block In Inventory");
        private final Setting substitute = bool("Use Any Block If Missing", true);
        private final Setting perTick = num("Blocks Per Tick", 2, 1, 4, 1);
        private final Setting reach = num("Reach", 4.2, 2.0, 5.0, 0.1);
        private final Setting walk = bool("Auto Walk", true);
        private final Setting preview = bool("Show Preview", true);
        private final Setting previewMax = num("Preview Blocks", 200, 20, 600, 20);
        private final Setting stopDone = bool("Turn Off When Done", true);

        private record Tgt(BlockPos pos, Block block) {
        }

        private List<Tgt> queue;
        private int total;
        private int placed;
        private int skipped;
        private String status = "";
        private int stuck;
        private Vec3 lastPos;
        private int noProgress;
        private Item anyItem;
        private boolean walking;

        public BuilderBot() {
            super("BuilderBot", Category.BOTS, "Builds shapes or schematic files for you. Walks to each spot, takes blocks from your inventory and places them. Put .schem or .nbt files in .minecraft/coconut/schematics.");
            groupOf("What To Build", "Build", "Width", "Length", "Height", "Schematic File");
            groupOf("Materials", "Block Source", "Use Any Block If Missing");
            groupOf("Behaviour", "Blocks Per Tick", "Reach", "Auto Walk", "Turn Off When Done");
            groupOf("Preview", "Show Preview", "Preview Blocks");
        }

        private static String[] files() {
            List<String> l = Schematics.list();
            if (l.isEmpty()) l.add("(no files yet)");
            return l.toArray(new String[0]);
        }

        @Override
        public void onDisable() {
            queue = null;
            walking = false;
            status = "";
            BotUtil.releaseKeys(Minecraft.getInstance());
        }

        private BlockPos world(BlockPos anchor, Direction f, Direction r, int x, int y, int z) {
            return anchor.relative(r, x).above(y).relative(f, z);
        }

        private void init(Minecraft c, LocalPlayer p) {
            queue = new ArrayList<>();
            placed = 0;
            skipped = 0;
            stuck = 0;
            noProgress = 0;
            anyItem = null;
            Direction f = p.getDirection();
            Direction r = f.getClockWise();
            int shape = build.asInt();
            BlockPos start = p.blockPosition().relative(f, 2);
            List<Tgt> list = new ArrayList<>();
            if (shape == Shapes.SCHEMATIC) {
                List<String> names = Schematics.list();
                if (names.isEmpty()) {
                    status = "No schematic files. Put .schem or .nbt files in .minecraft/coconut/schematics";
                    setEnabled(false);
                    return;
                }
                String name = names.get(Math.min(file.asInt(), names.size() - 1));
                try {
                    Schematics.Schematic s = Schematics.load(name);
                    for (Schematics.Blk b : s.blocks()) {
                        Block bl = Schematics.block(b.id());
                        list.add(new Tgt(world(start, f, r, b.x(), b.y(), b.z()), bl));
                    }
                } catch (Exception e) {
                    status = "Could not read " + name + ": " + e.getMessage();
                    Commands.say(status);
                    setEnabled(false);
                    return;
                }
            } else {
                int w = width.asInt();
                BlockPos anchor = start.relative(r.getOpposite(), w / 2);
                for (int[] o : Shapes.make(shape, w, length.asInt(), height.asInt())) {
                    list.add(new Tgt(world(anchor, f, r, o[0], o[1], o[2]), null));
                }
            }
            final Vec3 pp = p.position();
            list.sort(Comparator.<Tgt>comparingInt(t -> t.pos().getY())
                    .thenComparingDouble(t -> t.pos().distToCenterSqr(pp.x, pp.y, pp.z)));
            queue = list;
            total = list.size();
            status = "Building " + total + " blocks";
            Commands.say(status);
        }

        private Item itemFor(LocalPlayer p, Tgt t) {
            if (t.block() != null) {
                Item it = t.block().asItem();
                if (it != Items.AIR && BotUtil.count(p, it) > 0) return it;
                if (it == Items.AIR) return null;
                if (!substitute.on()) return it;
            }
            if (source.asInt() == 0 && p.getMainHandItem().getItem() instanceof BlockItem bi) return bi;
            if (anyItem == null || BotUtil.count(p, anyItem) == 0) {
                BlockItem bi = BotUtil.anyBuildItem(p);
                anyItem = bi;
            }
            return anyItem;
        }

        @Override
        public void onPreTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (p == null || queue == null || !walking) return;
            if (c.screen != null || queue.isEmpty()) {
                BotUtil.releaseKeys(c);
                return;
            }
            Tgt t = queue.get(0);
            Vec3 at = Vec3.atCenterOf(t.pos());
            double d = p.getEyePosition().distanceTo(at);
            double want = Math.min(reach.value, p.blockInteractionRange() - 0.3);
            if (d > want - 0.4) BotUtil.walkToward(c, p, at, false, 30f);
            else BotUtil.releaseKeys(c);
        }

        @Override
        public void onTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (p == null || c.level == null || c.gameMode == null) return;
            if (queue == null) {
                init(c, p);
                if (queue == null) return;
            }
            if (c.screen != null) return;
            if (queue.isEmpty()) {
                status = "Done. Placed " + placed + ", skipped " + skipped;
                Commands.say(status);
                BotUtil.releaseKeys(c);
                if (stopDone.on()) setEnabled(false);
                else queue = null;
                return;
            }
            double want = Math.min(reach.value, p.blockInteractionRange() - 0.3);
            int budget = perTick.asInt();
            int scanned = 0;
            boolean anyInReach = false;
            boolean missingMaterial = false;
            for (int i = 0; i < queue.size() && scanned < 80 && budget > 0; scanned++) {
                Tgt t = queue.get(i);
                if (!c.level.getBlockState(t.pos()).canBeReplaced()) {
                    queue.remove(i);
                    continue;
                }
                Vec3 at = Vec3.atCenterOf(t.pos());
                if (p.getEyePosition().distanceTo(at) > want) {
                    i++;
                    continue;
                }
                anyInReach = true;
                if (BotUtil.supportFace(c, t.pos()) == null) {
                    i++;
                    continue;
                }
                if (p.getBoundingBox().intersects(new AABB(t.pos()))) {
                    i++;
                    continue;
                }
                Item item = itemFor(p, t);
                if (item == null) {
                    queue.remove(i);
                    skipped++;
                    continue;
                }
                if (BotUtil.count(p, item) == 0) {
                    missingMaterial = true;
                    i++;
                    continue;
                }
                if (BotUtil.place(c, p, t.pos(), item)) {
                    queue.remove(i);
                    placed++;
                    budget--;
                } else {
                    i++;
                    break;
                }
            }
            if (missingMaterial && budget == perTick.asInt()) {
                status = "Out of blocks. Put more in your inventory.";
            } else {
                status = "Building: " + placed + "/" + total + " (" + queue.size() + " left)";
            }
            walking = walk.on() && !queue.isEmpty();

            // stuck detection while walking: drop the next block if we cannot get to it
            if (walking && !anyInReach) {
                Vec3 now = p.position();
                if (lastPos != null && now.distanceToSqr(lastPos) < 0.0025) stuck++;
                else stuck = 0;
                lastPos = now;
                if (stuck > 50 && !queue.isEmpty()) {
                    queue.remove(0);
                    skipped++;
                    stuck = 0;
                }
            } else {
                stuck = 0;
            }
            if (!walk.on() && !anyInReach && !queue.isEmpty()) {
                noProgress++;
                if (noProgress > 100) {
                    status = "Nothing in reach. Walk closer or turn on Auto Walk.";
                    noProgress = 0;
                }
            }
        }

        @Override
        public void onRender(Minecraft c) {
            if (queue == null || !preview.on()) return;
            float[] col = {0.35f, 0.9f, 1f};
            int n = 0;
            for (Tgt t : queue) {
                if (n++ >= previewMax.asInt()) break;
                Draw.outline(new AABB(t.pos()).deflate(0.04), col, 0.55f, 1.2f);
            }
        }

        @Override
        public void onHud(GuiGraphics g, Minecraft c) {
            if (queue == null || status.isEmpty()) return;
            int w = c.font.width(status) + 12;
            g.fill(6, 40, 6 + w, 56, 0xA0080A18);
            g.drawString(c.font, status, 12, 44, 0xFF7FE3FF, true);
        }

        /** Used by the .build command. Returns a message for chat. */
        static String command(String[] a) {
            Feature f = Features.get("builderbot");
            if (!(f instanceof BuilderBot b)) return "Builder is not available.";
            if (a.length < 2) return "Usage: .build <platform|wall|box|filled|pyramid|tower|circle|sphere|dome|stairs> [width] [length] [height]   .build schem <file>   .build list   .build stop";
            String w = a[1].toLowerCase();
            if (w.equals("stop")) {
                b.setEnabled(false);
                return "Builder stopped.";
            }
            if (w.equals("list")) {
                List<String> l = Schematics.list();
                return l.isEmpty() ? "No schematics yet. Put .schem or .nbt files in .minecraft/coconut/schematics" : "Schematics: " + String.join(", ", l);
            }
            if (w.equals("schem")) {
                if (a.length < 3) return "Usage: .build schem <file name>";
                List<String> l = Schematics.list();
                int idx = -1;
                for (int i = 0; i < l.size(); i++) if (l.get(i).toLowerCase().startsWith(a[2].toLowerCase())) idx = i;
                if (idx < 0) return "No schematic starting with " + a[2] + ". Use .build list";
                b.build.set(Shapes.SCHEMATIC);
                b.file.set(idx);
            } else {
                int shape = Shapes.byName(w);
                if (shape < 0 || shape == Shapes.SCHEMATIC) return "Unknown shape " + w;
                b.build.set(shape);
                try {
                    if (a.length > 2) b.width.set(Integer.parseInt(a[2]));
                    if (a.length > 3) b.length.set(Integer.parseInt(a[3]));
                    if (a.length > 4) b.height.set(Integer.parseInt(a[4]));
                } catch (NumberFormatException e) {
                    return "Sizes must be whole numbers.";
                }
            }
            b.queue = null;
            if (!b.isEnabled()) b.setEnabled(true);
            return "Builder started.";
        }
    }

    // ================================================================ fight bots

    /** Shared fight bot logic: picks a target, steers with the movement keys and switches helper modules on. */
    abstract static class FightBot extends Feature {
        protected final Setting range = num("Search Range", 40, 10, 100, 5);
        protected final Setting turn = num("Aim Speed (deg/tick)", 45, 10, 180, 5);
        protected final Setting retreatHp = num("Retreat Below Health", 8, 2, 18, 1);
        protected final Setting strafe = bool("Strafe", true);

        protected LivingEntity target;
        protected String state = "Idle";
        protected final Random rng = new Random();
        protected int strafeDir = 1;
        protected int strafeLeft;
        private final Map<Feature, Boolean> before = new HashMap<>();
        private boolean started;

        FightBot(String name, String desc) {
            super(name, Category.BOTS, desc);
        }

        protected abstract String[] helperIds();

        protected abstract void configure();

        private void start() {
            before.clear();
            for (String id : helperIds()) {
                Feature f = Features.get(id);
                if (f == null) continue;
                before.put(f, f.isEnabled());
                if (!f.isEnabled()) f.setEnabled(true);
            }
            configure();
            started = true;
        }

        @Override
        public void onDisable() {
            if (started) {
                for (Map.Entry<Feature, Boolean> e : before.entrySet()) if (!e.getValue() && e.getKey().isEnabled()) e.getKey().setEnabled(false);
            }
            started = false;
            target = null;
            state = "Idle";
            BotUtil.releaseKeys(Minecraft.getInstance());
        }

        protected LivingEntity pickTarget(Minecraft c, LocalPlayer p) {
            Targets.Filter f = new Targets.Filter();
            f.range = range.value;
            f.players = true;
            f.mobs = false;
            f.walls = true;
            f.npcs = false;
            f.sort = 0;
            return Targets.pick(c, f);
        }

        protected void doStrafe(Minecraft c) {
            c.options.keyLeft.setDown(false);
            c.options.keyRight.setDown(false);
            if (!strafe.on()) return;
            if (--strafeLeft <= 0) {
                strafeDir = rng.nextBoolean() ? 1 : -1;
                strafeLeft = 10 + rng.nextInt(22);
            }
            if (strafeDir > 0) c.options.keyRight.setDown(true);
            else c.options.keyLeft.setDown(true);
        }

        protected double hp(LocalPlayer p) {
            return p.getHealth() + p.getAbsorptionAmount();
        }

        protected abstract void steer(Minecraft c, LocalPlayer p, LivingEntity t, double dist);

        @Override
        public void onPreTick(Minecraft c) {
            LocalPlayer p = c.player;
            if (p == null || c.level == null) return;
            if (!started) start();
            if (c.screen != null) {
                BotUtil.releaseKeys(c);
                return;
            }
            target = pickTarget(c, p);
            if (target == null) {
                state = "No target";
                BotUtil.releaseKeys(c);
                return;
            }
            steer(c, p, target, p.distanceTo(target));
        }

        @Override
        public void onTick(Minecraft c) {
        }

        @Override
        public void onHud(GuiGraphics g, Minecraft c) {
            LocalPlayer p = c.player;
            if (p == null) return;
            String t = name + ": " + state + (target != null ? " | " + target.getName().getString() + " " + String.format("%.1f", target.getHealth() / 2f) + "\u2665" : "");
            g.fill(6, 40, 12 + c.font.width(t) + 6, 56, 0xA0080A18);
            g.drawString(c.font, t, 12, 44, 0xFFFF9FB0, true);
        }
    }

    /** SMP sword / axe fighter using the usual top player habits: sprint hits, crit jumps, W-tap, strafe, heal and pearl out. */
    public static class SmpBot extends FightBot {
        private final Setting keep = num("Fight Distance", 2.8, 1.8, 3.6, 0.1);
        private final Setting critJumps = bool("Crit Jumps", true);
        private final Setting heal = bool("Heal With Gaps And Pots", true);
        private final Setting pearl = bool("Pearl Out When Very Low", true);
        private final Setting shield = bool("Use Shield", false);
        private int strafeFlip;

        public SmpBot() {
            super("SMPPvPBot", "Fights nearby players with sword or axe like a good SMP player: sprint hits, crit jumps, W-tap, strafing, healing and pearl escapes. Turn it off with the same switch.");
            groupOf("Movement", "Search Range", "Aim Speed (deg/tick)", "Strafe", "Fight Distance", "Crit Jumps");
            groupOf("Survival", "Retreat Below Health", "Heal With Gaps And Pots", "Pearl Out When Very Low", "Use Shield");
        }

        @Override
        protected String[] helperIds() {
            java.util.List<String> l = new ArrayList<>(List.of("killaura", "autototem", "autoweapon", "wtap", "autorefill"));
            if (heal.on()) {
                l.add("autogap");
                l.add("autopot");
            }
            if (pearl.on()) l.add("escapepearl");
            if (shield.on()) l.add("autoshield");
            return l.toArray(new String[0]);
        }

        @Override
        protected void configure() {
            Feature ka = Features.get("killaura");
            if (ka != null) {
                ka.s("Range").set(3.3);
                ka.s("Rotate").set(0);
                ka.s("Criticals").set(critJumps.on() ? 1 : 0);
                ka.s("Crit Wait (ticks)").set(9);
                ka.s("Shield Break (axe)").set(1);
                ka.s("Pause While Eating").set(0);
            }
            Feature ap = Features.get("autopot");
            if (ap != null) ap.s("Heal Below (health)").set(retreatHp.value);
            Feature ag = Features.get("autogap");
            if (ag != null) ag.s("Eat Below (health)").set(retreatHp.value + 2);
            Feature ep = Features.get("escapepearl");
            if (ep != null) ep.s("Escape Below (health)").set(Math.min(retreatHp.value - 2, 6));
        }

        @Override
        protected void steer(Minecraft c, LocalPlayer p, LivingEntity t, double d) {
            Vec3 aim = Targets.aimPoint(p, t, 0);
            double hp = hp(p);
            c.options.keyDown.setDown(false);
            if (hp <= retreatHp.value && d < 12) {
                state = "Retreat";
                Vec3 away = p.position().add(p.position().subtract(t.position()));
                BotUtil.walkToward(c, p, away, true, (float) turn.value);
                c.options.keyLeft.setDown(false);
                c.options.keyRight.setDown(false);
                return;
            }
            Targets.turn(p, aim, (float) turn.value, true);
            c.options.keySprint.setDown(true);
            c.options.keyJump.setDown(false);
            if (d > 3.3) {
                state = "Approach";
                c.options.keyUp.setDown(true);
                c.options.keyJump.setDown(p.horizontalCollision && p.onGround());
                c.options.keyLeft.setDown(false);
                c.options.keyRight.setDown(false);
                return;
            }
            state = "Fight";
            c.options.keyUp.setDown(d > keep.value);
            if (d < keep.value - 0.7) c.options.keyDown.setDown(true);
            doStrafe(c);
            if (critJumps.on() && p.onGround() && d <= 3.4 && p.getAttackStrengthScale(0f) > 0.85f) c.options.keyJump.setDown(true);
        }
    }

    /** Crystal PvP bot: keeps range, moves unpredictably, keeps totems up and lets CrystalAura do the damage. */
    public static class CrystalBot extends FightBot {
        private final Setting dist = num("Preferred Distance", 5.0, 3.0, 8.0, 0.5);
        private final Setting jumpy = bool("Jump Around", true);
        private final Setting finisher = bool("Sword Finisher When Close", true);
        private final Setting obsidian = bool("Place Obsidian Bases", false);
        private final Setting surround = bool("Surround Myself", false);
        private int baseCd;
        private int jumpCd;

        public CrystalBot() {
            super("CrystalPvPBot", "Crystal fighter: keeps its distance, strafes and jumps, keeps totems up, eats gaps, pearls out when low, and lets CrystalAura place and break crystals. Needs crystals, obsidian and totems in your inventory.");
            groupOf("Movement", "Search Range", "Aim Speed (deg/tick)", "Strafe", "Preferred Distance", "Jump Around");
            groupOf("Combat", "Sword Finisher When Close", "Place Obsidian Bases", "Surround Myself");
            groupOf("Survival", "Retreat Below Health");
        }

        @Override
        protected String[] helperIds() {
            java.util.List<String> l = new ArrayList<>(List.of("crystalaura", "autototem", "autorefill", "autogap", "escapepearl"));
            if (finisher.on()) {
                l.add("killaura");
                l.add("autoweapon");
            }
            if (surround.on()) l.add("surround");
            return l.toArray(new String[0]);
        }

        @Override
        protected void configure() {
            Feature ca = Features.get("crystalaura");
            if (ca != null) {
                ca.s("Place Range").set(4.5);
                ca.s("Break Range").set(3.0);
                ca.s("Min Target Damage").set(4);
                ca.s("Max Self Damage").set(6);
                ca.s("Anti Suicide").set(1);
            }
            Feature ka = Features.get("killaura");
            if (ka != null) {
                ka.s("Range").set(3.0);
                ka.s("Rotate").set(0);
            }
            Feature ag = Features.get("autogap");
            if (ag != null) ag.s("Eat Below (health)").set(retreatHp.value + 2);
            Feature ep = Features.get("escapepearl");
            if (ep != null) ep.s("Escape Below (health)").set(Math.min(retreatHp.value - 2, 6));
        }

        @Override
        protected void steer(Minecraft c, LocalPlayer p, LivingEntity t, double d) {
            Vec3 aim = t.getBoundingBox().getCenter();
            c.options.keyDown.setDown(false);
            c.options.keyJump.setDown(false);
            if (hp(p) <= retreatHp.value && d < 14) {
                state = "Retreat";
                Vec3 away = p.position().add(p.position().subtract(t.position()));
                BotUtil.walkToward(c, p, away, true, (float) turn.value);
                c.options.keyLeft.setDown(false);
                c.options.keyRight.setDown(false);
                return;
            }
            Targets.turn(p, aim, (float) turn.value, true);
            c.options.keySprint.setDown(true);
            if (d > dist.value + 2.0) {
                state = "Approach";
                c.options.keyUp.setDown(true);
                c.options.keyJump.setDown(p.horizontalCollision && p.onGround());
                c.options.keyLeft.setDown(false);
                c.options.keyRight.setDown(false);
                return;
            }
            state = d < 3.2 && finisher.on() ? "Finish" : "Crystal";
            boolean close = d < 3.2 && finisher.on();
            c.options.keyUp.setDown(close ? d > 2.6 : d > dist.value);
            if (!close && d < dist.value - 1.5) c.options.keyDown.setDown(true);
            doStrafe(c);
            if (jumpCd > 0) jumpCd--;
            if (jumpy.on() && p.onGround() && jumpCd <= 0 && rng.nextInt(100) < 12) {
                c.options.keyJump.setDown(true);
                jumpCd = 18;
            }
            if (obsidian.on() && --baseCd <= 0) {
                baseCd = 6;
                if (BotUtil.count(p, Items.OBSIDIAN) > 0 && d < 7) {
                    BlockPos base = t.blockPosition().below();
                    for (Direction dir : new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
                        BlockPos q = base.relative(dir);
                        if (c.level.getBlockState(q).canBeReplaced() && p.getEyePosition().distanceTo(Vec3.atCenterOf(q)) < p.blockInteractionRange() - 0.3) {
                            if (BotUtil.place(c, p, q, Items.OBSIDIAN)) break;
                        }
                    }
                }
            }
        }
    }
}
