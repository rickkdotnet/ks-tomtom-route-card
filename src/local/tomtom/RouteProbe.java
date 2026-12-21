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
        configure(settings);
    }

    @Override public synchronized void configure(Map<String, Object> settings) {
        String next = String.valueOf(settings.getOrDefault("entry", "")).trim();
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
        int points = countPoints(route.get("points"));
        if (points < 2) { publish("HA antwoordt, maar geen bruikbare route.", "Controleer of dit een TomTom-route is."); return; }
        if (!(route.get("live") instanceof Map)) { publish(points + " routepunten · geen live-data", "Kies een live-route of wacht op de eerste peiling."); return; }
        Map<?, ?> live = map(route.get("live"));
        int usable = 0;
        for (Object section : list(live.get("sections"))) {
            if (countPoints(map(section).get("points")) >= 2) usable++;
        }
        Object delay = live.get("delay");
        String detail = delay instanceof Number ? "Vertraging: " + ((Number) delay).longValue() + " s" : "Vertraging onbekend";
        if (usable == 0) detail += " · herhaal bij file";
        publish(points + " routepunten · " + usable + " verkeerssegmenten met geometrie", detail);
    }

    private static Map<?, ?> map(Object o) { return o instanceof Map ? (Map<?, ?>) o : Collections.emptyMap(); }
    private static List<?> list(Object o) { return o instanceof List ? (List<?>) o : Collections.emptyList(); }
    private static int countPoints(Object o) {
        int count = 0;
        for (Object point : list(o)) {
            List<?> p = list(point);
            if (p.size() == 2 && p.get(0) instanceof Number && p.get(1) instanceof Number) count++;
        }
        return count;
    }

    private void publish(String summary, String detail) {
        Map<String, Object> data = new HashMap<>();
        data.put("summary", summary);
        data.put("detail", detail);
        host.publishCardData("probe", data);
    }
}
