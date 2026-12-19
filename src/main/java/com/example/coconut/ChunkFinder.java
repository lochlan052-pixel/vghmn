package com.example.coconut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Chunk Finder.
 *
 * MODE 1, "Base Evidence Score": adds up evidence for player activity in each chunk and gives it a 0-100 EVIDENCE SCORE.
 * This is NOT a probability. Nothing here is calibrated against real data, so a score of 80 does not mean "80% chance of a
 * base". It is a ranking: higher means more of the things players build and fewer natural explanations.
 *
 * Evidence (each can be switched off, each has a weight and a cap so one thing cannot dominate):
 *   Shulker boxes 6 each (cap 24), Beacons 15 each (cap 30), Ender chests 4 each (cap 12) - these basically never generate
 *   naturally. Containers 2 each (cap 20), Automation (hoppers, droppers, dispensers, observers, pistons, repeaters,
 *   comparators, furnaces) 1.5 each (cap 15) - these also appear in villages, mineshafts and other structures, so they are
 *   weaker. Built blocks (concrete, stained glass; ignored under 10) 0.08 each (cap 12), lighting 0.2 (cap 5),
 *   farmland and crops 0.15 (cap 6), obsidian 0.25 (cap 6) are weak hints. The sum is multiplied by Detection Sensitivity.
 *
 * Limits: it only reads chunks your client has loaded. Unloaded chunks are never scanned or guessed. Villages, strongholds,
 * mineshafts and trial chambers can raise a score. A server that hides or fakes blocks can hide a base entirely. Every
 * number shown comes straight from blocks in the loaded data; the score itself is the heuristic.
 *
 * MODE 2, "Single Block Count": simply counts one kind of block per chunk (confirmed counts, no scoring).
 */
public class ChunkFinder extends Feature {
    private static final String[] TARGETS = {"Spawners", "Beacons", "Obsidian", "Diamond Ore", "Ancient Debris",
            "Emerald Ore", "Gold Ore", "Block ESP List"};
    private static final String[] EVIDENCE = {"Containers", "Shulker Boxes", "Ender Chests", "Beacons", "Automation",
            "Built Blocks", "Lighting", "Farms", "Obsidian", "Beds", "Signs", "Workstations", "Banners", "TNT"};
    private static final double[] WEIGHT = {2, 6, 4, 15, 1.5, 0.08, 0.2, 0.15, 0.25, 0.8, 0.5, 0.7, 0.4, 0.3};
    private static final double[] CAP = {20, 24, 12, 30, 15, 12, 5, 6, 6, 6, 5, 7, 4, 2};
    private static final int[] DEF_FROM = {0, 21, 41, 61, 81, 91, 96, 100};
    private static final int[][] DEF_COL = {{0, 120, 40}, {120, 230, 90}, {255, 225, 60}, {255, 150, 40}, {255, 50, 50},
            {255, 60, 200}, {255, 255, 255}, {255, 255, 255}};
    private static final int NOTABLE = 5; // evidence kinds below this index get sample boxes and set the Y range

    private static final Map<Block, Integer> CLASS = new IdentityHashMap<>();

    private static void buildClasses() {
        if (!CLASS.isEmpty()) return;
        for (Block b : BuiltInRegistries.BLOCK) {
            String p = BuiltInRegistries.BLOCK.getKey(b).getPath();
            int k = -1;
            if (p.equals("chest") || p.equals("trapped_chest") || p.equals("barrel")) k = 0;
            else if (p.endsWith("shulker_box")) k = 1;
            else if (p.equals("ender_chest")) k = 2;
            else if (p.equals("beacon")) k = 3;
            else if (p.equals("hopper") || p.equals("dropper") || p.equals("dispenser") || p.equals("observer")
                    || p.equals("piston") || p.equals("sticky_piston") || p.equals("repeater") || p.equals("comparator")
                    || p.equals("furnace") || p.equals("blast_furnace") || p.equals("smoker")) k = 4;
            else if (p.endsWith("_concrete") || p.equals("glass") || p.endsWith("_stained_glass")) k = 5;
            else if (p.equals("torch") || p.equals("wall_torch") || p.equals("soul_torch") || p.equals("soul_wall_torch")
                    || p.equals("lantern") || p.equals("soul_lantern") || p.equals("glowstone") || p.equals("sea_lantern")
                    || p.equals("shroomlight")) k = 6;
            else if (p.equals("farmland") || p.equals("wheat") || p.equals("carrots") || p.equals("potatoes") || p.equals("beetroots")) k = 7;
            else if (p.equals("obsidian") || p.equals("crying_obsidian")) k = 8;
            else if (p.endsWith("_bed")) k = 9;
            else if (p.endsWith("_sign")) k = 10;
            else if (p.equals("enchanting_table") || p.endsWith("anvil") || p.equals("brewing_stand") || p.equals("crafting_table")
                    || p.equals("smithing_table") || p.equals("cartography_table") || p.equals("fletching_table") || p.equals("loom")
                    || p.equals("grindstone") || p.equals("stonecutter") || p.equals("lectern")) k = 11;
            else if (p.endsWith("_banner")) k = 12;
            else if (p.equals("tnt")) k = 13;
            else if (p.equals("rail") || p.equals("powered_rail") || p.equals("detector_rail") || p.equals("activator_rail")) k = 100;
            else if (p.equals("cobweb")) k = 101;
            if (k >= 0) CLASS.put(b, k);
        }
    }

    private final Setting mode = mode("Mode", 0, "Base Evidence Score", "Single Block Count");
    private final Setting target = mode("Single Block Target", 0, TARGETS);
    private final Setting chunks = num("Chunks", 8, 2, 16, 1);
    private final Setting maxRender = num("Max Render Distance", 256, 32, 512, 16);
    private final Setting minShow = num("Min Score To Show", 8, 1, 100, 1);
    private final Setting sensitivity = num("Detection Sensitivity", 1.0, 0.5, 2.0, 0.1);
    private final Setting minCount = num("Min Count Per Chunk", 3, 1, 200, 1);
    private final Setting perTick = num("Chunks Per Tick", 3, 1, 8, 1);
    private final Setting rescan = num("Rescan Interval (s)", 30, 5, 300, 5);
    private final Setting minY = num("Min Y", -64, -64, 320, 4);
    private final Setting maxY = num("Max Y", 320, -64, 320, 4);
    private final Setting[] ind = new Setting[EVIDENCE.length];
    private final Setting outline = bool("Chunk Outline", true);
    private final Setting thick = num("Outline Thickness", 2.0, 1.0, 5.0, 0.5);
    private final Setting fill = bool("Fill Chunk", true);
    private final Setting fillA = num("Fill Opacity", 0.3, 0.02, 0.8, 0.02);
    private final Setting style = mode("Highlight Style", 0, "Flat Square On Ground", "Tall Box (Evidence Range)", "Tall Box (Around Player)", "Tall Box (Down To Bedrock)");
    private final Setting beam = bool("Beam", false);
    private final Setting boxes = bool("Highlight Found Blocks", true);
    private final Setting labels = bool("Show Labels", true);
    private final Setting labelSize = num("Label Size", 1.0, 0.6, 2.0, 0.1);
    private final Setting labelCol = mode("Label Colour", 0, "Band Colour", "White", "Custom");
    private final Setting lr = num("Label R", 255, 0, 255, 5);
    private final Setting lg = num("Label G", 255, 0, 255, 5);
    private final Setting lb = num("Label B", 255, 0, 255, 5);
    private final Setting damping = bool("Ignore Natural Structures", true);
    private final Setting minKinds = num("Min Evidence Kinds", 2, 1, 5, 1);
    private final Setting strongOnly = bool("Strong Evidence Only", false);
    private final Setting memory = bool("Remember Unloaded Chunks", true);
    private final Setting memRange = num("Memory Range (chunks)", 40, 8, 100, 4);
    private final Setting cluster = num("Cluster Boost", 0.15, 0.0, 0.5, 0.05);
    private final Setting tracer = bool("Tracer To Best Chunk", false);
    private final Setting sortBy = mode("Sort Flagged By", 0, "Distance", "Score");
    private final Setting map = bool("Chunk Map", true);
    private final Setting mapRadius = num("Map Radius (chunks)", 12, 4, 24, 1);
    private final Setting mapCell = num("Map Cell Size", 4, 2, 8, 1);
    private final Setting mapX = num("Map X", 6, 0, 1200, 2);
    private final Setting mapY = num("Map Y", 215, 0, 700, 2);
    private final Setting panel = bool("Status Panel", true);
    private final Setting panelX = num("Panel X", 6, 0, 1200, 2);
    private final Setting panelY = num("Panel Y", 60, 0, 700, 2);
    private final Setting alert = mode("Alert", 0, "Chat and Toast", "Toast Only", "Off");
    private final Setting alertMin = num("Alert Min Score", 12, 1, 100, 1);
    private final Setting banner = bool("On-Screen Banner", true);
    private final Setting bannerSecs = num("Banner Seconds", 6, 2, 15, 1);
    private final Setting autoWp = bool("Auto Waypoint", false);
    private final Setting bandCount = num("Band Count", 5, 2, 8, 1);
    private final Setting[] bandFrom = new Setting[8];
    private final Setting[][] bandCol = new Setting[8][3];

    private static final class Result {
        int cx, cz, count, score, lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        final int[] counts = new int[EVIDENCE.length];
        final List<BlockPos> sample = new ArrayList<>();
        int scannedTick;
        boolean loaded = true;
        double eff;
        String note = "";
        int[] ground; // 4x4 ground heights, overworld only
    }

    private final Map<Long, Result> results = new HashMap<>();
    private final Set<Long> alerted = new HashSet<>();
    private final List<Result> flagged = new ArrayList<>();

    /** Neighbouring flagged chunks grouped together: bases are usually bigger than one chunk. */
    private static final class Cluster {
        int chunks;
        double score;
        double sumX, sumZ;
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        String evidence = "";
    }

    private final List<Cluster> clusters = new ArrayList<>();
    private Set<Block> custom = new HashSet<>();
    private int lastSig = Integer.MIN_VALUE;
    private int tick;
    private int loadedInRange;
    private int scannedInRange;
    private int wpCount;
    private Object lastDim;
    private String bannerText = "";
    private String bannerSub = "";
    private long bannerUntil;
    private int bannerColor = 0xFF5CE1E6;
    private static ChunkFinder instance;

    public ChunkFinder() {
        super("ChunkFinder", Category.WORLD,
                "Scores chunks by evidence of player activity (a ranking, not a probability), remembers chunks you have seen, and draws a chunk map. Only scans chunks your client has loaded.");
        instance = this;
        for (int i = 0; i < EVIDENCE.length; i++) ind[i] = bool("Indicator: " + EVIDENCE[i], true);
        for (int i = 0; i < 8; i++) {
            bandFrom[i] = num("Band " + (i + 1) + " From", DEF_FROM[i], 0, 100, 1);
            bandCol[i][0] = num("Band " + (i + 1) + " R", DEF_COL[i][0], 0, 255, 5);
            bandCol[i][1] = num("Band " + (i + 1) + " G", DEF_COL[i][1], 0, 255, 5);
            bandCol[i][2] = num("Band " + (i + 1) + " B", DEF_COL[i][2], 0, 255, 5);
            if (i >= 5) {
                bandFrom[i].advanced = true;
                for (Setting s : bandCol[i]) s.advanced = true;
            }
        }
        groupOf("Scanning", "Mode", "Single Block Target", "Chunks", "Chunks Per Tick", "Rescan Interval (s)", "Min Y", "Max Y");
        groupOf("Scoring", "Min Score To Show", "Detection Sensitivity", "Min Count Per Chunk", "Cluster Boost", "Sort Flagged By");
        groupOf("Base Filter", "Ignore Natural Structures", "Min Evidence Kinds", "Strong Evidence Only");
        groupOf("Memory", "Remember Unloaded Chunks", "Memory Range (chunks)");
        for (Setting s : ind) s.group = "Evidence";
        groupOf("Bands", "Band Count");
        for (int i = 0; i < 8; i++) {
            bandFrom[i].group = "Bands";
            for (Setting s : bandCol[i]) s.group = "Bands";
        }
        groupOf("World Display", "Max Render Distance", "Chunk Outline", "Outline Thickness", "Fill Chunk", "Fill Opacity", "Highlight Style", "Beam",
                "Highlight Found Blocks", "Tracer To Best Chunk");
        groupOf("Labels", "Show Labels", "Label Size", "Label Colour", "Label R", "Label G", "Label B");
        groupOf("Chunk Map", "Chunk Map", "Map Radius (chunks)", "Map Cell Size", "Map X", "Map Y");
        groupOf("Panel And Alerts", "Status Panel", "Panel X", "Panel Y", "Alert", "Alert Min Score", "On-Screen Banner", "Banner Seconds", "Auto Waypoint");
    }

    /** Colour of the band this score falls into: the active band with the highest "From" that is not above the score. */
    private float[] bandColor(int score) {
        int best = -1;
        int bestFrom = -1;
        for (int i = 0; i < bandCount.asInt(); i++) {
            int from = bandFrom[i].asInt();
            if (from <= score && from > bestFrom) {
                bestFrom = from;
                best = i;
            }
        }
        if (best < 0) best = 0;
        return new float[]{bandCol[best][0].asInt() / 255f, bandCol[best][1].asInt() / 255f, bandCol[best][2].asInt() / 255f};
    }

    private Predicate<BlockState> singlePredicate() {
        return switch (target.asInt()) {
            case 0 -> st -> st.is(Blocks.SPAWNER);
            case 1 -> st -> st.is(Blocks.BEACON);
            case 2 -> st -> st.is(Blocks.OBSIDIAN);
            case 3 -> st -> st.is(Blocks.DIAMOND_ORE) || st.is(Blocks.DEEPSLATE_DIAMOND_ORE);
            case 4 -> st -> st.is(Blocks.ANCIENT_DEBRIS);
            case 5 -> st -> st.is(Blocks.EMERALD_ORE) || st.is(Blocks.DEEPSLATE_EMERALD_ORE);
            case 6 -> st -> st.is(Blocks.GOLD_ORE) || st.is(Blocks.DEEPSLATE_GOLD_ORE) || st.is(Blocks.NETHER_GOLD_ORE);
            default -> st -> custom.contains(st.getBlock());
        };
    }

    private void resetAll() {
        results.clear();
        alerted.clear();
        flagged.clear();
    }

    @Override
    public void onDisable() {
        resetAll();
        loadedInRange = 0;
        scannedInRange = 0;
    }

    private void rebuildCustom() {
        custom = new HashSet<>();
        Set<String> ids = new HashSet<>(CoconutClient.CONFIG.blockEsp);
        for (Block b : BuiltInRegistries.BLOCK) {
            if (ids.contains(BuiltInRegistries.BLOCK.getKey(b).toString())) custom.add(b);
        }
    }

    private Result scan(LevelChunk chunk, int cx, int cz, int lo, int hi) {
        Result r = new Result();
        r.cx = cx;
        r.cz = cz;
        r.scannedTick = tick;
        r.ground = new int[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                r.ground[i * 4 + j] = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 2 + i * 4, 2 + j * 4);
            }
        }
        if (mode.asInt() == 1) {
            Scan.chunk(chunk, cx, cz, lo, hi, singlePredicate(), (pos, st) -> note(r, pos, true));
            r.count = Arrays.sum(r.counts);
            int need = Math.max(1, minCount.asInt());
            r.score = Math.min(100, r.count * 100 / (need * 4));
            return r;
        }
        boolean[] on = new boolean[EVIDENCE.length];
        for (int i = 0; i < on.length; i++) on[i] = ind[i].on();
        int[] natural = new int[2];
        Scan.chunk(chunk, cx, cz, lo, hi, st -> CLASS.containsKey(st.getBlock()), (pos, st) -> {
            int k = CLASS.get(st.getBlock());
            if (k >= 100) {
                natural[k - 100]++;
                return;
            }
            if (!on[k]) return;
            if (k == 0 && st.getBlock() instanceof ChestBlock && st.hasProperty(ChestBlock.TYPE)
                    && st.getValue(ChestBlock.TYPE) == ChestType.RIGHT) return; // count a double chest once
            r.counts[k]++;
            r.count++;
            if (k < NOTABLE) note(r, pos, false);
        });
        boolean strong = r.counts[1] > 0 || r.counts[2] > 0 || r.counts[3] > 0 || r.counts[0] >= 12;
        double[] f = new double[EVIDENCE.length];
        java.util.Arrays.fill(f, 1.0);
        if (damping.on() && !strong) {
            boolean mineshaft = natural[0] >= 4 || natural[1] >= 3;
            boolean village = (r.counts[9] >= 2 && r.counts[11] >= 1) || r.counts[9] >= 3 || (r.counts[11] >= 2 && r.counts[7] >= 3);
            if (mineshaft) {
                for (int k : new int[]{0, 4, 6, 10}) f[k] = 0.2;
                r.note = "looks like a mineshaft";
            }
            if (village) {
                for (int k : new int[]{0, 4, 6, 7, 9, 10, 11, 12}) f[k] = Math.min(f[k], 0.25);
                r.note = r.note.isEmpty() ? "looks like a village" : r.note + " / village";
            }
        }
        if (strongOnly.on()) {
            for (int k = 0; k < f.length; k++) if (k != 1 && k != 2 && k != 3) f[k] = 0;
        }
        int kinds = 0;
        double sum = 0;
        for (int k = 0; k < EVIDENCE.length; k++) {
            int n = r.counts[k];
            if (k == 5 && n < 10) n = 0;
            double v = Math.min(CAP[k], WEIGHT[k] * n * f[k]);
            if (v > 0.01) kinds++;
            sum += v;
        }
        r.score = (int) Math.round(Math.max(0, Math.min(100, sum * sensitivity.value)));
        if (!strong && kinds < minKinds.asInt()) r.score = 0;
        // Only weak hints (light, farmland, building blocks, obsidian) and no storage, machines, beds or workstations:
        // that is more likely a cave with torches or a mob farm than a base, so cap it.
        if (!strong && r.counts[0] + r.counts[4] + r.counts[9] + r.counts[11] == 0) r.score = Math.min(r.score, 20);
        return r;
    }

    private static void note(Result r, BlockPos pos, boolean single) {
        if (single) {
            r.counts[0]++;
        }
        r.lo = Math.min(r.lo, pos.getY());
        r.hi = Math.max(r.hi, pos.getY());
        if (r.sample.size() < 64) r.sample.add(pos);
    }

    private static final class Arrays {
        static int sum(int[] a) {
            int s = 0;
            for (int v : a) s += v;
            return s;
        }
    }

    private boolean isFlagged(Result r) {
        return mode.asInt() == 1 ? r.count >= minCount.asInt() : r.eff >= minShow.asInt();
    }

    @Override
    public void onTick(Minecraft c) {
        LocalPlayer p = c.player;
        tick++;
        buildClasses();
        int indSig = 0;
        for (int i = 0; i < ind.length; i++) if (ind[i].on()) indSig |= 1 << i;
        int sig = Objects.hash(mode.asInt(), target.asInt(), minY.asInt(), maxY.asInt(), indSig, (int) (sensitivity.value * 10),
                mode.asInt() == 1 && target.asInt() == 7 ? CoconutClient.CONFIG.blockEsp.hashCode() : 0,
                mode.asInt() == 1 ? minCount.asInt() : 0, damping.on(), minKinds.asInt(), strongOnly.on());
        if (sig != lastSig) {
            lastSig = sig;
            resetAll();
            if (mode.asInt() == 1 && target.asInt() == 7) rebuildCustom();
        }

        if (lastDim != c.level.dimension()) {
            lastDim = c.level.dimension();
            resetAll();
        }
        int pcx = p.blockPosition().getX() >> 4;
        int pcz = p.blockPosition().getZ() >> 4;
        int r = chunks.asInt();
        int keep = memory.on() ? Math.max(r, memRange.asInt()) : r;
        results.keySet().removeIf(k -> Math.abs((int) (k >> 32) - pcx) > keep || Math.abs((int) (long) k - pcz) > keep);
        if (results.size() > 5000) {
            List<Long> far = new ArrayList<>(results.keySet());
            far.sort(Comparator.comparingLong(k -> -(((long) (int) (k >> 32) - pcx) * ((long) (int) (k >> 32) - pcx) + ((long) (int) (long) k - pcz) * ((long) (int) (long) k - pcz))));
            for (int i = 0; i < far.size() - 4000; i++) results.remove(far.get(i));
        }
        alerted.removeIf(k -> !results.containsKey(k));

        int rescanTicks = rescan.asInt() * 20;
        List<long[]> due = new ArrayList<>();
        int loaded = 0;
        int scanned = 0;
        for (int cx = pcx - r; cx <= pcx + r; cx++) {
            for (int cz = pcz - r; cz <= pcz + r; cz++) {
                long key = ((long) cx << 32) | (cz & 0xFFFFFFFFL);
                if (c.level.getChunkSource().getChunkNow(cx, cz) == null) {
                    Result gone = results.get(key);
                    if (gone != null) {
                        if (memory.on()) gone.loaded = false; // remembered, shown dimmer
                        else results.remove(key);
                    }
                    continue;
                }
                loaded++;
                Result old = results.get(key);
                if (old == null || !old.loaded || tick - old.scannedTick >= rescanTicks) {
                    due.add(new long[]{(long) (cx - pcx) * (cx - pcx) + (long) (cz - pcz) * (cz - pcz), cx, cz, key});
                }
                if (old != null) scanned++;
            }
        }
        loadedInRange = loaded;
        due.sort(Comparator.comparingLong(a -> a[0]));
        int budget = perTick.asInt();
        int lo = minY.asInt();
        int hi = maxY.asInt();
        for (long[] d : due) {
            if (budget-- <= 0) break;
            LevelChunk chunk = c.level.getChunkSource().getChunkNow((int) d[1], (int) d[2]);
            if (chunk == null) continue;
            if (!results.containsKey(d[3])) scanned++;
            results.put(d[3], scan(chunk, (int) d[1], (int) d[2], lo, hi));
        }
        scannedInRange = scanned;
        if (memory.on() && tick % 20 == 0) {
            for (Map.Entry<Long, Result> en : results.entrySet()) {
                Result rr = en.getValue();
                if (rr.loaded && c.level.getChunkSource().getChunkNow(rr.cx, rr.cz) == null) rr.loaded = false;
            }
        }

        if (tick % 5 != 0) return;
        for (Result res : results.values()) {
            double best = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    Result nb = results.get(((long) (res.cx + dx) << 32) | ((res.cz + dz) & 0xFFFFFFFFL));
                    if (nb != null && nb.score > best) best = nb.score;
                }
            }
            res.eff = mode.asInt() == 1 ? res.score : Math.min(100, res.score + cluster.value * best);
        }
        double maxD = maxRender.value;
        flagged.clear();
        for (Map.Entry<Long, Result> en : results.entrySet()) {
            Result res = en.getValue();
            if (!isFlagged(res)) continue;
            if (Math.hypot(res.cx * 16 + 8 - p.getX(), res.cz * 16 + 8 - p.getZ()) > maxD) continue;
            flagged.add(res);
            if (alerted.add(en.getKey()) && (mode.asInt() == 1 || res.score >= alertMin.asInt())) announce(c, res);
        }
        buildClusters();
        if (sortBy.asInt() == 1) flagged.sort(Comparator.comparingDouble((Result res) -> -res.eff));
        else flagged.sort(Comparator.comparingDouble(res -> p.distanceToSqr(res.cx * 16 + 8, p.getY(), res.cz * 16 + 8)));
        while (flagged.size() > 60) flagged.remove(flagged.size() - 1);
    }

    private void buildClusters() {
        clusters.clear();
        Set<Result> seen = new HashSet<>();
        Map<Long, Result> fl = new HashMap<>();
        for (Result r : flagged) fl.put(((long) r.cx << 32) | (r.cz & 0xFFFFFFFFL), r);
        for (Result start : flagged) {
            if (!seen.add(start)) continue;
            Cluster cl = new Cluster();
            List<Result> stack = new ArrayList<>();
            stack.add(start);
            double max = 0;
            double sum = 0;
            int[] ev = new int[EVIDENCE.length];
            while (!stack.isEmpty()) {
                Result r = stack.remove(stack.size() - 1);
                cl.chunks++;
                cl.sumX += r.cx * 16 + 8;
                cl.sumZ += r.cz * 16 + 8;
                if (r.lo != Integer.MAX_VALUE) {
                    cl.lo = Math.min(cl.lo, r.lo);
                    cl.hi = Math.max(cl.hi, r.hi);
                }
                max = Math.max(max, r.eff);
                sum += r.eff;
                for (int k = 0; k < ev.length; k++) ev[k] += r.counts[k];
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        Result nb = fl.get(((long) (r.cx + dx) << 32) | ((r.cz + dz) & 0xFFFFFFFFL));
                        if (nb != null && seen.add(nb)) stack.add(nb);
                    }
                }
            }
            cl.score = Math.min(100, max + 0.25 * (sum - max));
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < ev.length; k++) {
                if (ev[k] > 0) {
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(ev[k]).append(' ').append(EVIDENCE[k].toLowerCase());
                }
            }
            cl.evidence = sb.toString();
            clusters.add(cl);
        }
        clusters.sort(Comparator.comparingDouble((Cluster cl) -> -cl.score));
        while (clusters.size() > 10) clusters.remove(clusters.size() - 1);
    }

    private void drawMap(GuiGraphics g, Minecraft c) {
        LocalPlayer p = c.player;
        int R = mapRadius.asInt();
        int cell = mapCell.asInt();
        int size = (2 * R + 1) * cell;
        int x0 = mapX.asInt();
        int y0 = mapY.asInt();
        g.fill(x0 - 2, y0 - 2, x0 + size + 2, y0 + size + 12, 0xB0080A18);
        int pcx = p.blockPosition().getX() >> 4;
        int pcz = p.blockPosition().getZ() >> 4;
        for (int dz = -R; dz <= R; dz++) {
            for (int dx = -R; dx <= R; dx++) {
                Result res = results.get(((long) (pcx + dx) << 32) | ((pcz + dz) & 0xFFFFFFFFL));
                int col;
                if (res == null) col = 0x30202438;
                else if (isFlagged(res)) {
                    float[] b = bandColor((int) Math.round(res.eff));
                    int a = res.loaded ? 0xEE : 0x88;
                    col = (a << 24) | ((int) (b[0] * 255) << 16) | ((int) (b[1] * 255) << 8) | (int) (b[2] * 255);
                } else col = res.loaded ? 0x80284058 : 0x50203040;
                int px = x0 + (dx + R) * cell;
                int py = y0 + (dz + R) * cell;
                g.fill(px, py, px + cell - (cell > 3 ? 1 : 0), py + cell - (cell > 3 ? 1 : 0), col);
            }
        }
        int mx = x0 + R * cell;
        int my = y0 + R * cell;
        g.fill(mx - 1, my - 1, mx + cell + 1, my + cell + 1, 0xFFFFFFFF);
        g.fill(mx, my, mx + cell, my + cell, 0xFF000000);
        g.drawString(c.font, "N", x0 + size / 2 - 2, y0 + size + 2, 0xFF8088AD, false);
        g.drawString(c.font, "Chunk map (dim = remembered)", x0 + 10, y0 + size + 2, 0xFF6F7599, false);
    }

    /** Text lines for the .chunks command: the best remembered chunks. */
    static List<String> summary(int n) {
        List<String> out = new ArrayList<>();
        if (instance == null || instance.results.isEmpty()) {
            out.add("ChunkFinder has no results yet. Turn it on and move around.");
            return out;
        }
        if (!instance.clusters.isEmpty() && instance.mode.asInt() == 0) {
            out.add("Base candidates (groups of nearby flagged chunks, best first):");
            int i = 0;
            for (Cluster cl : instance.clusters) {
                if (i++ >= n) break;
                out.add(i + ". around " + (int) (cl.sumX / cl.chunks) + ", " + (int) (cl.sumZ / cl.chunks) + "  score " + (int) Math.round(cl.score)
                        + "  " + cl.chunks + " chunk(s)  " + cl.evidence);
            }
        }
        List<Result> all = new ArrayList<>();
        for (Result r : instance.results.values()) if (instance.isFlagged(r)) all.add(r);
        all.sort(Comparator.comparingDouble((Result r) -> -r.eff));
        out.add(all.size() + " flagged chunk(s). Best " + Math.min(n, all.size()) + ":");
        for (int i = 0; i < Math.min(n, all.size()); i++) {
            Result r = all.get(i);
            out.add((i + 1) + ". " + (r.cx * 16 + 8) + ", " + (r.cz * 16 + 8) + "  score " + (int) Math.round(r.eff) + (r.loaded ? "" : " (remembered)") + "  " + instance.evidenceText(r));
        }
        return out;
    }

    private String evidenceText(Result res) {
        if (mode.asInt() == 1) return res.count + " " + TARGETS[target.asInt()].toLowerCase();
        String tail = res.note.isEmpty() ? "" : " [" + res.note + ", score reduced]";
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < EVIDENCE.length; k++) {
            if (res.counts[k] > 0) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(res.counts[k]).append(' ').append(EVIDENCE[k].toLowerCase());
            }
        }
        return sb + tail;
    }

    private void announce(Minecraft c, Result res) {
        int x = res.cx * 16 + 8;
        int z = res.cz * 16 + 8;
        String head = mode.asInt() == 1 ? "" : "evidence score " + res.score + " (a ranking, not a probability): ";
        String what = head + evidenceText(res) + " in chunk " + res.cx + ", " + res.cz + " (around " + x + ", " + z + ")";
        if (banner.on() && alert.asInt() != 2) {
            bannerText = mode.asInt() == 1 ? "CHUNK FOUND: " + evidenceText(res) : "POSSIBLE BASE FOUND  (score " + res.score + ")";
            int d = (int) Math.sqrt(c.player.distanceToSqr(x, c.player.getY(), z));
            bannerSub = "around " + x + ", " + z + "  |  " + d + " blocks away  |  " + evidenceText(res);
            bannerUntil = System.currentTimeMillis() + (long) (bannerSecs.value * 1000);
            float[] bc = bandColor(res.score);
            bannerColor = 0xFF000000 | ((int) (bc[0] * 255) << 16) | ((int) (bc[1] * 255) << 8) | (int) (bc[2] * 255);
        }
        if (alert.asInt() == 0 && c.player != null) c.player.displayClientMessage(Component.literal("[Coconut] ChunkFinder: " + what), false);
        if (alert.asInt() != 2) Notifications.push("ChunkFinder", what, 0xFF5CE1E6);
        if (autoWp.on()) {
            int y = res.lo == Integer.MAX_VALUE ? (int) c.player.getY() : res.lo;
            CoconutClient.CONFIG.waypoints.add(new ModConfig.Waypoint("Chunk " + (++wpCount), c.level.dimension().toString(), x, y, z));
        }
    }

    @Override
    public void onRender(Minecraft c) {
        LocalPlayer p = c.player;
        if (tracer.on() && !flagged.isEmpty()) {
            Result best = flagged.get(0);
            for (Result r2 : flagged) if (r2.eff > best.eff) best = r2;
            float[] tc = bandColor((int) Math.round(best.eff));
            double ty = best.lo == Integer.MAX_VALUE ? p.getY() : (best.lo + best.hi) / 2.0;
            Draw.line(p.getEyePosition().add(p.getLookAngle().scale(0.6)), new Vec3(best.cx * 16 + 8, ty, best.cz * 16 + 8), tc[0], tc[1], tc[2], 0.8f, 1.5f);
        }
        int n = 0;
        for (Result res : flagged) {
            float[] col = bandColor((int) Math.round(res.eff));
            double x0 = res.cx * 16.0;
            double z0 = res.cz * 16.0;
            float dim = res.loaded ? 1f : 0.45f;
            if (style.asInt() == 0) {
                if (n++ >= 30) continue;
                boolean surface = c.level.dimension().toString().contains("overworld");
                double flatY = Math.floor(p.getY()) + 0.03;
                for (int i = 0; i < 4; i++) {
                    for (int j = 0; j < 4; j++) {
                        double gy = surface && res.ground != null ? res.ground[i * 4 + j] + 0.03 : flatY;
                        if (fill.on()) Draw.box(x0 + i * 4, gy, z0 + j * 4, x0 + i * 4 + 4, gy + 0.06, z0 + j * 4 + 4, col[0], col[1], col[2], (float) fillA.value * dim);
                        if (outline.on()) {
                            double w = thick.value;
                            if (i == 0) Draw.line(new Vec3(x0, gy + 0.08, z0 + j * 4), new Vec3(x0, gy + 0.08, z0 + j * 4 + 4), col[0], col[1], col[2], 0.95f * dim, (float) w);
                            if (i == 3) Draw.line(new Vec3(x0 + 16, gy + 0.08, z0 + j * 4), new Vec3(x0 + 16, gy + 0.08, z0 + j * 4 + 4), col[0], col[1], col[2], 0.95f * dim, (float) w);
                            if (j == 0) Draw.line(new Vec3(x0 + i * 4, gy + 0.08, z0), new Vec3(x0 + i * 4 + 4, gy + 0.08, z0), col[0], col[1], col[2], 0.95f * dim, (float) w);
                            if (j == 3) Draw.line(new Vec3(x0 + i * 4, gy + 0.08, z0 + 16), new Vec3(x0 + i * 4 + 4, gy + 0.08, z0 + 16), col[0], col[1], col[2], 0.95f * dim, (float) w);
                        }
                    }
                }
                if (beam.on()) Draw.line(new Vec3(x0 + 8, flatY, z0 + 8), new Vec3(x0 + 8, flatY + 80, z0 + 8), col[0], col[1], col[2], 0.8f * dim, (float) thick.value);
                if (boxes.on() && res.loaded) {
                    for (BlockPos pos : res.sample) {
                        AABB bb = new AABB(pos).inflate(0.002);
                        Draw.box(bb, col, 0.2f);
                        Draw.outline(bb, col, 0.9f);
                    }
                }
                continue;
            }
            double y0;
            double y1;
            if (style.asInt() == 3) {
                y0 = c.level.dimension().toString().contains("overworld") ? -64 : 0;
                y1 = res.lo == Integer.MAX_VALUE ? p.getY() + 40 : res.hi + 2.0;
            } else if (style.asInt() == 2 || res.lo == Integer.MAX_VALUE) {
                y0 = p.getY() - 24;
                y1 = p.getY() + 40;
            } else {
                y0 = res.lo - 1.0;
                y1 = res.hi + 2.0;
            }
            if (fill.on()) Draw.box(x0, y0, z0, x0 + 16, y1, z0 + 16, col[0], col[1], col[2], (float) fillA.value * dim);
            if (outline.on()) Draw.outline(x0, y0, z0, x0 + 16, y1, z0 + 16, col[0], col[1], col[2], 0.95f * dim, (float) thick.value);
            if (beam.on()) Draw.line(new Vec3(x0 + 8, y0, z0 + 8), new Vec3(x0 + 8, y1 + 60, z0 + 8), col[0], col[1], col[2], 0.8f * dim, (float) thick.value);
            if (boxes.on() && res.loaded) {
                for (BlockPos pos : res.sample) {
                    AABB bb = new AABB(pos).inflate(0.002);
                    Draw.box(bb, col, 0.2f);
                    Draw.outline(bb, col, 0.9f);
                }
            }
        }
    }

    @Override
    public void onHud(GuiGraphics g, Minecraft c) {
        if (c.player == null) return;
        if (labels.on()) {
            int n = 0;
            for (Result res : flagged) {
                if (n++ >= 14) break;
                int color;
                if (labelCol.asInt() == 0) {
                    float[] b = bandColor((int) Math.round(res.eff));
                    color = 0xFF000000 | ((int) (b[0] * 255) << 16) | ((int) (b[1] * 255) << 8) | (int) (b[2] * 255);
                } else if (labelCol.asInt() == 2) {
                    color = 0xFF000000 | (lr.asInt() << 16) | (lg.asInt() << 8) | lb.asInt();
                } else {
                    color = 0xFFFFFFFF;
                }
                double y = res.lo == Integer.MAX_VALUE ? c.player.getY() : (res.lo + res.hi) / 2.0;
                String text = mode.asInt() == 1 ? res.count + " blocks" : "Score " + (int) Math.round(res.eff);
                if (!res.loaded) text += " (remembered)";
                Proj.label(g, c, new Vec3(res.cx * 16 + 8, y + 1, res.cz * 16 + 8), text, color, (float) labelSize.value);
            }
        }
        if (labels.on() && mode.asInt() == 0) {
            int n = 0;
            for (Cluster cl : clusters) {
                if (cl.chunks < 2 || n++ >= 4) continue;
                double cy = cl.lo == Integer.MAX_VALUE ? c.player.getY() : (cl.lo + cl.hi) / 2.0;
                float[] b = bandColor((int) Math.round(cl.score));
                int color = 0xFF000000 | ((int) (b[0] * 255) << 16) | ((int) (b[1] * 255) << 8) | (int) (b[2] * 255);
                Proj.label(g, c, new Vec3(cl.sumX / cl.chunks, cy + 6, cl.sumZ / cl.chunks), "BASE CANDIDATE " + (int) Math.round(cl.score) + " (" + cl.chunks + " chunks)", color, (float) labelSize.value * 1.2f);
            }
        }
        long left = bannerUntil - System.currentTimeMillis();
        if (left > 0) {
            int sw = c.getWindow().getGuiScaledWidth();
            float fade = Math.min(1f, Math.min(left / 400f, (bannerSecs.value * 1000 - left) / 200f + 0.2f));
            int al = Math.max(0, Math.min(255, (int) (fade * 255)));
            int w = Math.max(c.font.width(bannerText) * 2, c.font.width(bannerSub)) + 24;
            int x0 = sw / 2 - w / 2;
            int y0 = 28;
            g.fill(x0, y0, x0 + w, y0 + 40, (al * 0xB0 / 255) << 24 | 0x080A18);
            g.fill(x0, y0, x0 + 3, y0 + 40, (al << 24) | (bannerColor & 0xFFFFFF));
            g.pose().pushMatrix();
            g.pose().translate(sw / 2f, y0 + 5);
            g.pose().scale(2f, 2f);
            g.drawString(c.font, bannerText, -c.font.width(bannerText) / 2, 0, (al << 24) | (bannerColor & 0xFFFFFF));
            g.pose().popMatrix();
            g.drawString(c.font, bannerSub, sw / 2 - c.font.width(bannerSub) / 2, y0 + 27, (al << 24) | 0xE4E6F5);
        }
        if (map.on()) drawMap(g, c);
        if (!panel.on()) return;
        int x = panelX.asInt();
        int y = panelY.asInt();
        List<String> lines = new ArrayList<>();
        lines.add("ChunkFinder: " + (mode.asInt() == 1 ? "count " + TARGETS[target.asInt()] : "evidence score"));
        lines.add("Scanned " + scannedInRange + " of " + loadedInRange + " loaded chunks");
        if (mode.asInt() == 0 && !clusters.isEmpty()) {
            lines.add("Base candidates (groups of nearby chunks):");
            for (int i = 0; i < Math.min(3, clusters.size()); i++) {
                Cluster cl = clusters.get(i);
                double ccx = cl.sumX / cl.chunks;
                double ccz = cl.sumZ / cl.chunks;
                int dist = (int) Math.sqrt(c.player.distanceToSqr(ccx, c.player.getY(), ccz));
                lines.add("  " + (int) Math.round(cl.score) + " | " + cl.chunks + " chunk" + (cl.chunks == 1 ? "" : "s") + " | " + (int) ccx + ", " + (int) ccz + " (" + dist + "m)");
            }
        }
        lines.add(flagged.isEmpty() ? "Nothing flagged yet" : flagged.size() + " chunk(s) flagged:");
        for (int i = 0; i < Math.min(4, flagged.size()); i++) {
            Result r = flagged.get(i);
            int dist = (int) Math.sqrt(c.player.distanceToSqr(r.cx * 16 + 8, c.player.getY(), r.cz * 16 + 8));
            String sc = mode.asInt() == 1 ? r.count + "x" : "score " + (int) Math.round(r.eff);
            lines.add("  " + sc + " at " + (r.cx * 16 + 8) + ", " + (r.cz * 16 + 8) + " (" + dist + "m)");
            if (i == 0 && mode.asInt() == 0) lines.add("    " + evidenceText(r));
        }
        lines.add(mode.asInt() == 1 ? "Counts are confirmed blocks in loaded chunks" : "Score = evidence ranking, NOT a probability");
        lines.add("Unloaded chunks are never scanned");
        int w = 0;
        for (String s : lines) w = Math.max(w, c.font.width(s));
        g.fill(x - 4, y - 4, x + w + 6, y + lines.size() * 11 + 2, 0xB0080A18);
        for (int i = 0; i < lines.size(); i++) {
            int col = i == 0 ? 0xFF5CE1E6 : (i >= lines.size() - 2 ? 0xFF7C84B0 : 0xFFE4E6F5);
            g.drawString(c.font, lines.get(i), x, y + i * 11, col);
        }
    }
}
