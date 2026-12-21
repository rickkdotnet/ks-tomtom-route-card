// SPDX-License-Identifier: Apache-2.0
package local.tomtom;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.PluginHost;

public final class RouteProbe implements KioskPlugin {
    private PluginHost host;
    private String entry = "";
    private long request, visibilityRevision, settingsRevision, choicesRevision;
    private boolean shown, inFlight;
    private int minutes = 2;
    private ScheduledExecutorService timer;
    private ScheduledFuture<?> polling, markerUpdate;
    private final Set<String> watched = new LinkedHashSet<>();
    private final Map<String,Map<?,?>> entities = new HashMap<>();
    private RouteDrawing drawing;
    private String choiceKey, choiceRun;
    private Map<String,Object> current;

    @Override public synchronized void start(PluginHost h, Map<String, Object> settings) {
        host = h;
        timer = Executors.newSingleThreadScheduledExecutor();
        entry = readEntry(settings);
        minutes = interval(settings);
        host.subscribe("dashboard.cards");
        host.subscribe("cards.settings");
        readCards();
        long revision = visibilityRevision;
        host.executeCommand("getCardState", Collections.emptyMap(), (ok, data, error) -> {
            synchronized (this) {
                if (host != null && ok && revision == visibilityRevision) visibility(map(data));
            }
        });
        discover(null);
    }

    @Override public synchronized void configure(Map<String, Object> settings) {
        String next = readEntry(settings);
        int refresh = interval(settings);
        if (next.equals(entry) && refresh == minutes) return;
        if (!next.equals(entry)) {
            entry = next;
            drawing = null;
            request++;
            inFlight = false;
            publish(entry.isEmpty() ? "Kies een route in Plugin Manager." : "Route ophalen…", "");
        }
        minutes = refresh;
        schedule();
        if (shown) runProbe();
    }

    @Override public synchronized void execute(String command, Map<String, Object> arguments) {
        if ("probe".equals(command)) runProbe();
    }

    @Override public synchronized void onEvent(String event, Map<String, Object> payload) {
        if (host == null) return;
        if (event.equals("ks.dashboard.cards")) { visibilityRevision++; visibility(payload); }
        else if (event.equals("ks.cards.settings")) readCards();
        else if (event.startsWith("ks.ha.entity.")) {
            String id = event.substring("ks.ha.entity.".length());
            if (!watched.contains(id)) return;
            if ("available".equals(payload.get("status"))) entities.put(id, map(payload.get("attributes")));
            else entities.remove(id);
            queueMarkers();
        } else if (event.equals("settings.choices") && "entry".equals(payload.get("key"))) {
            discover(payload.get("run") instanceof String ? (String) payload.get("run") : null);
        } else if (event.equals("ks.ha.subscription." + choiceKey) && "event".equals(payload.get("type"))) {
            Map<?,?> render = map(payload.get("event"));
            Map<String,String> choices = RouteChoices.parse(render.get("result"));
            if (render.containsKey("error")) finishChoices("error", "Home Assistant kon de TomTom-routes niet opzoeken.");
            else {
                host.setSettingChoices("entry", choices.keySet().toArray(new String[0]), choices.values().toArray(new String[0]));
                finishChoices("success", choices.size() + " TomTom-routes gevonden.");
            }
        } else if (event.equals("settings.cancel") && choiceRun != null && choiceRun.equals(payload.get("run"))) {
            finishChoices(null, "");
        }
    }

    @Override public synchronized void stop() {
        request++; visibilityRevision++; settingsRevision++;
        shown = false; inFlight = false; host = null;
        if (timer != null) timer.shutdownNow();
        polling = null; markerUpdate = null; choiceKey = null; choiceRun = null;
        current = null; drawing = null; watched.clear(); entities.clear();
    }

    private void visibility(Map<?,?> status) {
        Object cards = map(status.get("cards")).get("route");
        Object count = (cards instanceof Map ? map(cards) : status).get("shown");
        boolean next = count instanceof Number && ((Number) count).intValue() > 0;
        if (shown == next) return;
        shown = next;
        schedule();
        if (shown) runProbe();
    }

    private void schedule() {
        if (polling != null) polling.cancel(false);
        polling = null;
        if (shown && timer != null) polling = timer.scheduleWithFixedDelay(() -> {
            synchronized (this) { if (shown) runProbe(); }
        }, minutes, minutes, TimeUnit.MINUTES);
    }

    private static int interval(Map<String,Object> settings) {
        Object n = settings.get("refreshMinutes");
        return n instanceof Number ? Math.max(1, Math.min(15, ((Number)n).intValue())) : 2;
    }

    private void discover(String run) {
        if (choiceKey != null) finishChoices(null, "");
        choiceKey = "routes." + (++choicesRevision);
        choiceRun = run;
        String key = choiceKey;
        if (run != null) host.setupResult(run, "running", "TomTom-routes ophalen…");
        Map<String,Object> message = new HashMap<>();
        message.put("type", "render_template");
        message.put("template", RouteChoices.TEMPLATE);
        message.put("report_errors", true);
        host.haSubscribe(key, message, (ok, data, error) -> {
            synchronized (this) {
                if (host != null && key.equals(choiceKey) && !ok) finishChoices("error", "Routekeuze ophalen mislukt.");
            }
        });
    }

    private void finishChoices(String state, String message) {
        String key = choiceKey, run = choiceRun;
        choiceKey = null; choiceRun = null;
        if (key != null) host.haUnsubscribe(key);
        if (run != null && state != null) host.setupResult(run, state, message);
    }

    private void readCards() {
        long revision = ++settingsRevision;
        host.executeCommand("getCardSettings", Collections.emptyMap(), (ok, data, error) -> {
            synchronized (this) {
                if (host == null || !ok || revision != settingsRevision) return;
                Set<String> selected = new LinkedHashSet<>();
                for (Object card : list(map(map(data).get("cards")).get("route"))) {
                    for (Object row : list(map(card).get("entities"))) {
                        Object id = map(row).get("entity");
                        if (id instanceof String && ((String)id).matches("(person|device_tracker|zone)\\.[a-z0-9_]{1,230}") && ((String)id).length() <= 64 && selected.size() < 16) selected.add((String)id);
                    }
                }
                Set<String> old = new LinkedHashSet<>(watched);
                watched.clear(); watched.addAll(selected);
                for (String id : old) if (!watched.contains(id)) {
                    entities.remove(id); host.unsubscribe("ha.entity." + id);
                }
                for (String id : watched) if (!old.contains(id)) host.subscribe("ha.entity." + id);
                queueMarkers();
            }
        });
    }

    private void queueMarkers() {
        if (markerUpdate == null && current != null) markerUpdate = timer.schedule(() -> {
            synchronized (this) {
                markerUpdate = null;
                if (host != null && current != null) publishCurrent();
            }
        }, 300, TimeUnit.MILLISECONDS);
    }

    private void runProbe() {
        if (host == null || inFlight) return;
        if (entry.isEmpty()) { publish("Kies een route in Plugin Manager.", ""); return; }
        long ticket = ++request;
        inFlight = true;
        if (drawing == null) publish("Route ophalen via Home Assistant…", "");
        Map<String, Object> message = new HashMap<>();
        message.put("type", "tomtom/route");
        message.put("config_entry_id", entry);
        host.haCall(message, (ok, data, error) -> finish(ticket, ok, data, error));
    }

    private synchronized void finish(long ticket, boolean ok, Object data, String error) {
        if (host == null || request != ticket) return;
        inFlight = false;
        if (!ok) {
            String code = error == null ? "onbekend" : error.split(":", 2)[0];
            String message = "Verversen mislukt: " + (code.matches("[a-zA-Z0-9_]{1,60}") ? code : "onbekend");
            if (drawing == null) publish(message, "");
            else { current.put("summary", message + " · laatste route"); publishCurrent(); }
            return;
        }
        Map<?, ?> route = map(data);
        List<double[]> points = RouteDrawing.points(route.get("points"));
        if (points.size() < 2) { drawing = null; publish("HA antwoordt, maar geen bruikbare route.", "Controleer of dit een TomTom-route is."); return; }
        Map<?, ?> live = map(route.get("live"));
        Object raw = live.get("sections");
        List<?> sections = raw instanceof List ? (List<?>) raw : Collections.emptyList();
        drawing = new RouteDrawing(points);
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

    private static List<?> list(Object o) { return o instanceof List ? (List<?>) o : Collections.emptyList(); }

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
        current = data;
        publishCurrent();
    }

    private void publishCurrent() {
        Map<String,Object> markers = new HashMap<>();
        if (drawing != null) for (Map.Entry<String,Map<?,?>> e : entities.entrySet()) {
            Map<?,?> attrs = e.getValue();
            Object lat = attrs.get("latitude"), lon = attrs.get("longitude"), rawName = attrs.get("friendly_name");
            if (!(lat instanceof Number) || !(lon instanceof Number)) continue;
            String name = rawName instanceof String ? (String)rawName : e.getKey();
            Map<String,Object> marker = drawing.marker(((Number)lat).doubleValue(), ((Number)lon).doubleValue(), name.substring(0, Math.min(40, name.length())));
            if (marker != null) markers.put(e.getKey(), marker);
        }
        Map<String,Object> data = new HashMap<>(current);
        data.put("markers", markers);
        host.publishCardData("probe", data);
    }
}