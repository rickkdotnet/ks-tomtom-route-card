// SPDX-License-Identifier: Apache-2.0
package local.tomtom;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class RouteDrawing {
    private static final String BLUE = "#60A5FA", ORANGE = "#FB923C", RED = "#F87171";
    private final double lon0, midX, midY, lonScale, scale;

    private RouteDrawing(List<double[]> route) {
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        lon0 = route.get(0)[1];
        for (double[] p : route) {
            minLat = Math.min(minLat, p[0]); maxLat = Math.max(maxLat, p[0]);
            double x = lonDelta(p[1]);
            minLon = Math.min(minLon, x); maxLon = Math.max(maxLon, x);
        }
        midY = (minLat + maxLat) / 2;
        midX = (minLon + maxLon) / 2;
        lonScale = Math.cos(Math.toRadians(midY));
        scale = Math.min(288 / Math.max(1e-8, (maxLon - minLon) * lonScale),
                         128 / Math.max(1e-8, maxLat - minLat));
    }

    private double lonDelta(double lon) { return (lon - lon0 + 540) % 360 - 180; }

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

    static List<Map<String,Object>> make(List<double[]> route, List<?> sections) {
        if (route.size() < 2) return Collections.emptyList();
        RouteDrawing view = new RouteDrawing(route);
        List<Map<String,Object>> ops = new ArrayList<>();
        ops.add(view.poly(route, BLUE, 5, 600));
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
            (major ? severe : ops).add(view.poly(piece, major ? RED : ORANGE, 4, limit));
        }
        ops.addAll(severe);
        return ops;
    }

    private Map<String,Object> poly(List<double[]> line, String stroke, int width, int limit) {
        int size = Math.min(limit, line.size());
        List<Integer> xy = new ArrayList<>(size * 2);
        for (int i = 0; i < size; i++) {
            double[] p = line.get(i * (line.size() - 1) / (size - 1));
            xy.add((int)Math.round(160 + (lonDelta(p[1]) - midX) * lonScale * scale));
            xy.add((int)Math.round(80 - (p[0] - midY) * scale));
        }
        Map<String,Object> op = new HashMap<>();
        op.put("type", "poly"); op.put("points", xy); op.put("stroke", stroke);
        op.put("width", width); op.put("cap", "round");
        return op;
    }
}
