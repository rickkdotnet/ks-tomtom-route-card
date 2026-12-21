// SPDX-License-Identifier: Apache-2.0
package local.tomtom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class RouteDrawing {
    private static final String BLUE = "#60A5FA", ORANGE = "#FB923C", RED = "#F87171";
    static final int TILE = 90, COLS = 3, ROWS = 2;
    final int zoom, left, top;
    private final double anchor;

    RouteDrawing(List<double[]> route) {
        anchor = (route.get(0)[1] + 180) / 360;
        double minX = Double.POSITIVE_INFINITY, minY = minX;
        double maxX = Double.NEGATIVE_INFINITY, maxY = maxX;
        for (double[] p : route) {
            double x = worldX(p[1]), y = worldY(p[0]);
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        int z = 17, x, y;
        while (true) {
            int n = 1 << z;
            x = (int)Math.round((minX + maxX) * n / 2 - COLS / 2.0);
            y = Math.max(0, Math.min(Math.max(0, n - ROWS), (int)Math.round((minY + maxY) * n / 2 - ROWS / 2.0)));
            double pad = 0.1;
            if (z == 1 || (minX*n >= x+pad && maxX*n <= x+COLS-pad
                    && minY*n >= y+pad && maxY*n <= y+ROWS-pad)) break;
            z--;
        }
        zoom = z; left = x; top = y;
    }

    private double worldX(double lon) {
        double x = (lon + 180) / 360;
        return x - Math.round(x - anchor);
    }

    private static double worldY(double lat) {
        double rad = Math.toRadians(Math.max(-85.05112878, Math.min(85.05112878, lat)));
        return Math.max(0, Math.min(1, (1 - Math.log(Math.tan(Math.PI / 4 + rad / 2)) / Math.PI) / 2));
    }

    List<String> tiles() {
        List<String> paths = new ArrayList<>();
        int n = 1 << zoom;
        for (int j = 0; j < ROWS; j++) for (int i = 0; i < COLS; i++) {
            paths.add("/api/map_tiles/raster/" + zoom + "/" + Math.floorMod(left + i, n) + "/" + (top + j) + ".png");
        }
        return paths;
    }

    static List<double[]> points(Object raw) {
        List<double[]> result = new ArrayList<>();
        if (!(raw instanceof List)) return result;
        for (Object item : (List<?>) raw) {
            if (!(item instanceof List)) continue;
            List<?> p = (List<?>) item;
            if (p.size() != 2 || !(p.get(0) instanceof Number) || !(p.get(1) instanceof Number)) continue;
            double lat = ((Number) p.get(0)).doubleValue(), lon = ((Number) p.get(1)).doubleValue();
            if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) result.add(new double[]{lat, lon});
        }
        return result;
    }

    List<Map<String,Object>> make(List<double[]> route, List<?> sections) {
        if (route.size() < 2) return Collections.emptyList();
        List<Map<String,Object>> ops = new ArrayList<>();
        ops.add(poly(route, BLUE, 5, 600));
        List<Map<String,Object>> severe = new ArrayList<>();
        int budget = 600;
        for (Object item : sections) {
            if (!(item instanceof Map) || budget < 2) continue;
            Map<?, ?> section = (Map<?, ?>) item;
            List<double[]> piece = points(section.get("points"));
            if (piece.size() < 2) continue;
            int limit = Math.min(piece.size(), Math.min(120, budget));
            budget -= limit;
            Object magnitude = section.get("magnitude");
            boolean major = magnitude instanceof Number && ((Number) magnitude).intValue() >= 3;
            (major ? severe : ops).add(poly(piece, major ? RED : ORANGE, 4, limit));
        }
        ops.addAll(severe);
        return ops;
    }

    Map<String,Object> marker(double lat, double lon, String name) {
        double x = (worldX(lon) * (1 << zoom) - left) * TILE;
        double y = (worldY(lat) * (1 << zoom) - top) * TILE;
        if (!Double.isFinite(x) || !Double.isFinite(y) || x < 0 || x >= COLS*TILE || y < 0 || y >= ROWS*TILE) return null;
        Map<String,Object> marker = new HashMap<>();
        marker.put("x", x); marker.put("y", y); marker.put("name", name);
        return marker;
    }

    private Map<String,Object> poly(List<double[]> line, String stroke, int width, int limit) {
        int size = Math.min(limit, line.size());
        List<Integer> xy = new ArrayList<>(size * 2);
        for (int i = 0; i < size; i++) {
            double[] p = line.get(i * (line.size() - 1) / (size - 1));
            xy.add((int)Math.round((worldX(p[1]) * (1 << zoom) - left) * TILE));
            xy.add((int)Math.round((worldY(p[0]) * (1 << zoom) - top) * TILE));
        }
        Map<String,Object> op = new HashMap<>();
        op.put("type", "poly"); op.put("points", xy); op.put("stroke", stroke);
        op.put("width", width); op.put("cap", "round");
        return op;
    }
}