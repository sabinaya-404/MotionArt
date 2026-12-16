package com.starboii.motionart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reduces ARGB pixels to a GIF palette with median-cut quantization:
 * colours actually present in the image survive, instead of being forced
 * onto a uniform RGB cube (which posterizes photos into noise).
 */
final class GifQuantizer {

    private GifQuantizer() {
    }

    private static final class Box {
        final List<int[]> colors; // {r, g, b, count}
        int rMin, rMax, gMin, gMax, bMin, bMax;

        Box(List<int[]> colors) {
            this.colors = colors;
            rMin = gMin = bMin = 255;
            for (int[] c : colors) {
                rMin = Math.min(rMin, c[0]);
                gMin = Math.min(gMin, c[1]);
                bMin = Math.min(bMin, c[2]);
                rMax = Math.max(rMax, c[0]);
                gMax = Math.max(gMax, c[1]);
                bMax = Math.max(bMax, c[2]);
            }
        }

        int widestChannel() {
            int r = rMax - rMin, g = gMax - gMin, b = bMax - bMin;
            if (r >= g && r >= b) return 0;
            return g >= b ? 1 : 2;
        }

        int range() {
            int r = rMax - rMin, g = gMax - gMin, b = bMax - bMin;
            return Math.max(r, Math.max(g, b));
        }

        int population() {
            int total = 0;
            for (int[] c : colors) total += c[3];
            return total;
        }

        int averageColor() {
            long r = 0, g = 0, b = 0, n = 0;
            for (int[] c : colors) {
                long count = c[3];
                r += (long) c[0] * count;
                g += (long) c[1] * count;
                b += (long) c[2] * count;
                n += count;
            }
            if (n == 0) return 0;
            return (int) ((r / n) << 16 | (g / n) << 8 | (b / n));
        }
    }

    /** Builds a palette of at most {@code maxColors} entries from ARGB pixels. */
    static int[] quantize(int[] argb, int maxColors) {
        Map<Integer, Integer> histogram = new HashMap<>();
        for (int c : argb) {
            histogram.merge(c & 0xFFFFFF, 1, Integer::sum);
        }
        List<int[]> colors = new ArrayList<>(histogram.size());
        for (Map.Entry<Integer, Integer> e : histogram.entrySet()) {
            int c = e.getKey();
            colors.add(new int[]{(c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, e.getValue()});
        }
        if (colors.size() <= maxColors) {
            int[] palette = new int[colors.size()];
            for (int i = 0; i < colors.size(); i++) {
                int[] c = colors.get(i);
                palette[i] = (c[0] << 16) | (c[1] << 8) | c[2];
            }
            return palette;
        }

        List<Box> boxes = new ArrayList<>();
        boxes.add(new Box(colors));
        while (boxes.size() < maxColors) {
            Box target = null;
            for (Box box : boxes) {
                if (box.colors.size() < 2) continue;
                if (target == null || box.range() * box.population()
                        > target.range() * target.population()) {
                    target = box;
                }
            }
            if (target == null) break;
            int channel = target.widestChannel();
            List<int[]> sorted = new ArrayList<>(target.colors);
            sorted.sort((a, b) -> Integer.compare(a[channel], b[channel]));
            int total = target.population();
            int running = 0;
            int split = 1;
            for (int i = 0; i < sorted.size() - 1; i++) {
                running += sorted.get(i)[3];
                if (running >= total / 2) {
                    split = i + 1;
                    break;
                }
            }
            boxes.remove(target);
            boxes.add(new Box(sorted.subList(0, split)));
            boxes.add(new Box(sorted.subList(split, sorted.size())));
        }

        int[] palette = new int[boxes.size()];
        for (int i = 0; i < boxes.size(); i++) palette[i] = boxes.get(i).averageColor();
        return palette;
    }

    /** Maps ARGB pixels to the index of the nearest palette entry. */
    static byte[] index(int[] argb, int[] palette) {
        byte[] out = new byte[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i];
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            int best = 0;
            int bestDist = Integer.MAX_VALUE;
            for (int p = 0; p < palette.length; p++) {
                int pr = (palette[p] >> 16) & 0xFF;
                int pg = (palette[p] >> 8) & 0xFF;
                int pb = palette[p] & 0xFF;
                int dr = r - pr, dg = g - pg, db = b - pb;
                int dist = dr * dr + dg * dg + db * db;
                if (dist < bestDist) {
                    bestDist = dist;
                    best = p;
                    if (dist == 0) break;
                }
            }
            out[i] = (byte) best;
        }
        return out;
    }
}
