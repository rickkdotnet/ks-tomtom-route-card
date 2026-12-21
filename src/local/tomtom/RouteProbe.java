// SPDX-License-Identifier: Apache-2.0
package local.tomtom;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.PluginHost;

public final class RouteProbe implements KioskPlugin {
    private PluginHost host;
    private String entry = "";
    private long request;

    @Override public synchronized void start(PluginHost h, Map<String, Object> settings) {
        host = h;
        entry = readEntry(settings);
        runProbe();
    }

    @Override public synchronized void configure(Map<String, Object> settings) {
        String next = readEntry(settings);
        if (next.equals(entry) && request != 0) return;
        entry = next;
        runProbe();
    }

    @Override public synchronized void execute(String command, Map<String, Object> arguments) {
        if ("probe".equals(command)) runProbe();
    }

    @Override public void onEvent(String event, Map<String, Object> payload) {}
    @Override public synchronized void stop() { request++; host = null; }

    private void runProbe() {
        if (host == null) return;
        long ticket = ++request;
        if (entry.isEmpty()) { publish("Stel het TomTom config entry ID in.", ""); return; }
        publish("Route ophalen via Home Assistant…", "");
        Map<String, Object> message = new HashMap<>();
        message.put("type", "tomtom/route");
        message.put("config_entry_id", entry);
        host.haCall(message, (ok, data, error) -> finish(ticket, ok, data, error));
    }

    private synchronized void finish(long ticket, boolean ok, Object data, String error) {
        if (host == null || request != ticket) return;
        if (!ok) {
            String code = error == null ? "onbekend" : error.split(":", 2)[0];
            publish("HA-aanvraag mislukt: " + (code.matches("[a-zA-Z0-9_]{1,60}") ? code : "onbekend"), "");
            return;
        }
        Map<?, ?> route = map(data);
        List<double[]> points = RouteDrawing.points(route.get("points"));
        if (points.size() < 2) { publish("HA antwoordt, maar geen bruikbare route.", "Controleer of dit een TomTom-route is."); return; }
        Map<?, ?> live = map(route.get("live"));
        Object raw = live.get("sections");
        List<?> sections = raw instanceof List ? (List<?>) raw : Collections.emptyList();
        RouteDrawing drawing = new RouteDrawing(points);
        List<Map<String,Object>> ops = drawing.make(points, sections);
        int shown = ops.size() - 1;
        String summary = shown == 0 ? "Geen verkeerssegmenten om te tekenen" : shown + (shown == 1 ? " verkeerssegment" : " verkeerssegmenten");
        Object delay = live.get("delay");
        String detail = "Vertraging onbekend";
        if (delay instanceof Number && ((Number) delay).longValue() >= 0) {
            long seconds = ((Number) delay).longValue();
            detail = String.format(java.util.Locale.ROOT, "Vertraging +%d:%02d", seconds / 60, seconds % 60);
        }
        publish(summary, detail, ops, drawing.tiles());
    }

    private static String readEntry(Map<String,Object> settings) {
        Object entry = settings.get("entry");
        return entry instanceof String ? ((String) entry).trim() : "";
    }

    private static Map<?, ?> map(Object o) { return o instanceof Map ? (Map<?, ?>) o : Collections.emptyMap(); }

    private void publish(String summary, String detail) {
        publish(summary, detail, Collections.emptyList(), Collections.emptyList());
    }

    private void publish(String summary, String detail, List<Map<String,Object>> ops, List<String> tiles) {
        Map<String, Object> data = new HashMap<>();
        data.put("summary", summary);
        data.put("detail", detail);
        data.put("ops", ops);
        data.put("tiles", tiles);
        host.publishCardData("probe", data);
    }
}