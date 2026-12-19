package com.example.coconut;

import java.util.ArrayList;
import java.util.List;

/** Shapes the builder bot can make. Coordinates: x to the right, y up, z forward. */
final class Shapes {
    private Shapes() {
    }

    static final String[] NAMES = {"Platform", "Wall", "Box (hollow)", "Box (filled)", "Pyramid", "Tower", "Circle", "Sphere", "Dome", "Stairs", "Schematic"};
    static final int SCHEMATIC = 10;

    static List<int[]> make(int shape, int w, int l, int h) {
        List<int[]> out = new ArrayList<>();
        switch (shape) {
            case 0 -> {
                for (int x = 0; x < w; x++) for (int z = 0; z < l; z++) out.add(new int[]{x, 0, z});
            }
            case 1 -> {
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out.add(new int[]{x, y, 0});
            }
            case 2 -> {
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int z = 0; z < l; z++) {
                    boolean edge = x == 0 || z == 0 || x == w - 1 || z == l - 1;
                    if (edge || y == 0 || y == h - 1) out.add(new int[]{x, y, z});
                }
            }
            case 3 -> {
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int z = 0; z < l; z++) out.add(new int[]{x, y, z});
            }
            case 4 -> {
                for (int y = 0; y < h; y++) {
                    if (w - 2 * y <= 0 || l - 2 * y <= 0) break;
                    for (int x = y; x < w - y; x++) for (int z = y; z < l - y; z++) out.add(new int[]{x, y, z});
                }
            }
            case 5 -> {
                int s = Math.max(3, Math.min(w, l));
                for (int y = 0; y < h; y++) for (int x = 0; x < s; x++) for (int z = 0; z < s; z++) {
                    if (x == 0 || z == 0 || x == s - 1 || z == s - 1) out.add(new int[]{x, y, z});
                }
            }
            case 6 -> {
                double r = Math.max(1, w) / 2.0;
                for (int x = 0; x < w; x++) for (int z = 0; z < w; z++) {
                    double dx = x - (w - 1) / 2.0;
                    double dz = z - (w - 1) / 2.0;
                    if (dx * dx + dz * dz <= r * r) out.add(new int[]{x, 0, z});
                }
            }
            case 7, 8 -> {
                double r = Math.max(2, w) / 2.0;
                int d = (int) Math.ceil(r * 2);
                for (int y = 0; y < d; y++) for (int x = 0; x < d; x++) for (int z = 0; z < d; z++) {
                    if (shape == 8 && y < d / 2) continue;
                    double dx = x - (d - 1) / 2.0;
                    double dy = y - (d - 1) / 2.0;
                    double dz = z - (d - 1) / 2.0;
                    double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (dist <= r && dist > r - 1.2) out.add(new int[]{x, y, z});
                }
            }
            case 9 -> {
                for (int i = 0; i < h; i++) for (int x = 0; x < w; x++) out.add(new int[]{x, i, i});
            }
            default -> {
            }
        }
        return out;
    }

    static int byName(String s) {
        String t = s.toLowerCase();
        if (t.equals("box") || t.equals("hollow")) return 2;
        if (t.equals("filled") || t.equals("solid")) return 3;
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].toLowerCase().startsWith(t)) return i;
        return -1;
    }
}
