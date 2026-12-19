package com.example.coconut;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Reads build files from .minecraft/coconut/schematics. Supported: Sponge .schem (v2 and v3) and vanilla structure .nbt.
 * Block states (stair direction, slab half and so on) are not kept: only the block type is placed.
 */
final class Schematics {
    private Schematics() {
    }

    record Blk(int x, int y, int z, String id) {
    }

    record Schematic(int w, int h, int l, List<Blk> blocks) {
    }

    private static Map<String, Block> byId;

    static Path dir() {
        Path p = FabricLoader.getInstance().getGameDir().resolve("coconut").resolve("schematics");
        try {
            Files.createDirectories(p);
        } catch (IOException ignored) {
        }
        return p;
    }

    static List<String> list() {
        List<String> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir())) {
            s.forEach(f -> {
                String n = f.getFileName().toString();
                String low = n.toLowerCase();
                if (low.endsWith(".schem") || low.endsWith(".nbt")) out.add(n);
            });
        } catch (IOException ignored) {
        }
        java.util.Collections.sort(out);
        return out;
    }

    static Block block(String id) {
        if (byId == null) {
            byId = new HashMap<>();
            for (Block b : BuiltInRegistries.BLOCK) byId.put(BuiltInRegistries.BLOCK.getKey(b).toString(), b);
        }
        return byId.get(id);
    }

    private static int num(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private static String clean(String name) {
        int i = name.indexOf('[');
        String s = i >= 0 ? name.substring(0, i) : name;
        return s.contains(":") ? s : "minecraft:" + s;
    }

    private static boolean air(String id) {
        return id.equals("minecraft:air") || id.equals("minecraft:cave_air") || id.equals("minecraft:void_air") || id.equals("minecraft:structure_void");
    }

    @SuppressWarnings("unchecked")
    static Schematic load(String fileName) throws IOException {
        Path f = dir().resolve(fileName).normalize();
        if (!f.startsWith(dir())) throw new IOException("Bad file name");
        Map<String, Object> root;
        try (InputStream in = Files.newInputStream(f)) {
            root = Nbt.readRoot(in);
        }
        List<Blk> out = new ArrayList<>();
        if (root.containsKey("blocks") && root.containsKey("palette")) {
            // vanilla structure file
            List<Object> size = (List<Object>) root.get("size");
            List<Object> pal = (List<Object>) root.get("palette");
            List<Object> blocks = (List<Object>) root.get("blocks");
            String[] names = new String[pal.size()];
            for (int i = 0; i < names.length; i++) names[i] = clean(String.valueOf(((Map<String, Object>) pal.get(i)).get("Name")));
            for (Object o : blocks) {
                Map<String, Object> b = (Map<String, Object>) o;
                List<Object> pos = (List<Object>) b.get("pos");
                String id = names[num(b.get("state"))];
                if (!air(id)) out.add(new Blk(num(pos.get(0)), num(pos.get(1)), num(pos.get(2)), id));
            }
            return new Schematic(num(size.get(0)), num(size.get(1)), num(size.get(2)), out);
        }
        Map<String, Object> s = root.containsKey("Schematic") ? (Map<String, Object>) root.get("Schematic") : root;
        int w = num(s.get("Width"));
        int h = num(s.get("Height"));
        int l = num(s.get("Length"));
        Map<String, Object> palette;
        byte[] data;
        if (s.containsKey("Blocks")) {
            Map<String, Object> bl = (Map<String, Object>) s.get("Blocks");
            palette = (Map<String, Object>) bl.get("Palette");
            data = (byte[]) bl.get("Data");
        } else {
            palette = (Map<String, Object>) s.get("Palette");
            data = (byte[]) s.get("BlockData");
        }
        if (palette == null || data == null || w <= 0 || h <= 0 || l <= 0) throw new IOException("Unsupported schematic format (need Sponge .schem or structure .nbt)");
        Map<Integer, String> names = new HashMap<>();
        for (Map.Entry<String, Object> e : palette.entrySet()) names.put(num(e.getValue()), clean(e.getKey()));
        int idx = 0;
        int pos = 0;
        while (pos < data.length) {
            int value = 0;
            int shift = 0;
            while (true) {
                int b = data[pos++] & 0xFF;
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
            }
            String id = names.get(value);
            if (id != null && !air(id)) {
                int x = idx % w;
                int z = (idx / w) % l;
                int y = idx / (w * l);
                out.add(new Blk(x, y, z, id));
            }
            idx++;
        }
        return new Schematic(w, h, l, out);
    }
}
