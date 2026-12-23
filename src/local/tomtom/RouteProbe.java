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
    private long visibilityRevision, settingsRevision, choicesRevision;
    private boolean shown;
    private final long clockStart = System.nanoTime();
    private static final int MAX_ROUTES = 4;
    private static final class RouteState {
        boolean loading, refreshing;
        Object beforeRefresh;
        int refreshReads;
        long nextRefresh;
        RouteDrawing drawing;
        Map<String,Object> content = Collections.emptyMap();
    }
    private final Map<String,RouteState> routes = new java.util.LinkedHashMap<>();
    private Map<String,String> titles = Collections.emptyMap();
    private Map<String,String> sensors = Collections.emptyMap();
    private Set<String> selectedSensors = Collections.emptySet();
    private boolean usesDefault;
    private Map<String,Object> lastPublished;
    private long lastPublishNanos;
    private static final long PUBLISH_INTERVAL = TimeUnit.MILLISECONDS.toNanos(110);
    private ScheduledFuture<?> pendingPublish;
    private int minutes = 2;
    private ScheduledExecutorService timer;
    private ScheduledFuture<?> polling, markerUpdate;
    private final Set<String> watched = new LinkedHashSet<>();
    private final Map<String,Map<?,?>> entities = new HashMap<>();
    private String choiceKey, choiceRun;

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
        if (choiceKey == null && sensors.isEmpty()) discover(null);
    }

    @Override public synchronized void configure(Map<String, Object> settings) {
        String next = readEntry(settings);
        int refresh = interval(settings);
        if (next.equals(entry) && refresh == minutes) return;
        entry = next;
        minutes = refresh;
        schedule();
        reconcileRoutes();
    }

    @Override public synchronized void execute(String command, Map<String, Object> arguments) {
        if ("probe".equals(command)) runProbe();
        if ("refresh".equals(command)) {
            List<?> args = list(arguments.get("args"));
            if (args.size() == 1 && args.get(0) instanceof String) refresh((String)args.get(0));
        }
    }

    @Override public synchronized void onEvent(String event, Map<String, Object> payload) {
        if (host == null) return;
        if (event.equals("ks.dashboard.cards")) { visibilityRevision++; visibility(payload); }
        else if (event.equals("ks.cards.settings")) readCards();
        else if (event.startsWith("ks.ha.entity.")) {
            String id = event.substring("ks.ha.entity.".length());
            if (!watched.contains(id)) return;
            if ("available".equals(payload.get("status"))) entities.put(id, new HashMap<>(payload));
            else entities.remove(id);
            queueMarkers();
        } else if (event.equals("settings.choices") && "entry".equals(payload.get("key"))) {
            discover(payload.get("run") instanceof String ? (String) payload.get("run") : null);
        } else if (event.equals("ks.ha.subscription." + choiceKey) && "event".equals(payload.get("type"))) {
            Map<?,?> render = map(payload.get("event"));
            Map<String,String> choices = RouteChoices.parse(render.get("result"));
            if (render.containsKey("error")) finishChoices("error", "Home Assistant could not discover TomTom routes.");
            else {
                titles = choices;
                sensors = RouteChoices.sensors(render.get("result"));
                reconcileRoutes();
                host.setSettingChoices("entry", choices.keySet().toArray(new String[0]), choices.values().toArray(new String[0]));
                finishChoices("success", choices.size() + " TomTom routes found.");
            }
        } else if (event.equals("settings.cancel") && choiceRun != null && choiceRun.equals(payload.get("run"))) {
            finishChoices(null, "");
        }
    }

    @Override public synchronized void stop() {
        visibilityRevision++; settingsRevision++;
        shown = false; host = null;
        if (timer != null) timer.shutdownNow();
        polling = null; markerUpdate = null; choiceKey = null; choiceRun = null;
        pendingPublish = null;
        routes.clear(); sensors = Collections.emptyMap(); selectedSensors = Collections.emptySet();
        watched.clear(); entities.clear(); usesDefault = false; lastPublished = null;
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
        if (run != null) host.setupResult(run, "running", "Discovering TomTom routes…");
        Map<String,Object> message = new HashMap<>();
        message.put("type", "render_template");
        message.put("template", RouteChoices.TEMPLATE);
        message.put("report_errors", true);
        host.haSubscribe(key, message, (ok, data, error) -> {
            synchronized (this) {
                if (host != null && key.equals(choiceKey) && !ok) finishChoices("error", "Could not load route choices.");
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
                Set<String> routeSensors = new LinkedHashSet<>();
                boolean defaultSelected = false;
                for (Object card : list(map(map(data).get("cards")).get("route"))) {
                    Object sensor = map(card).get("route_sensor");
                    if (sensor instanceof String && !((String)sensor).isEmpty()) routeSensors.add((String)sensor);
                    else defaultSelected = true;
                    for (Object row : list(map(card).get("entities"))) {
                        Object id = map(row).get("entity");
                        if (id instanceof String && ((String)id).matches("(person|device_tracker|zone)\\.[a-z0-9_]{1,230}") && ((String)id).length() <= 64 && selected.size() < 15) selected.add((String)id);
                    }
                }
                for (String id : new LinkedHashSet<>(selected)) if (id.startsWith("person.")) { selected.add("zone.home"); break; }
                Set<String> old = new LinkedHashSet<>(watched);
                watched.clear(); watched.addAll(selected);
                for (String id : old) if (!watched.contains(id)) {
                    entities.remove(id); host.unsubscribe("ha.entity." + id);
                }
                for (String id : watched) if (!old.contains(id)) host.subscribe("ha.entity." + id);
                boolean newSensor = !selectedSensors.containsAll(routeSensors);
                selectedSensors = routeSensors; usesDefault = defaultSelected;
                reconcileRoutes();
                if (newSensor && choiceKey == null && !sensors.keySet().containsAll(routeSensors)) discover(null);
            }
        });
    }

    private void queueMarkers() {
        if (markerUpdate == null && !routes.isEmpty()) markerUpdate = timer.schedule(() -> {
            synchronized (this) {
                markerUpdate = null;
                if (host != null) publishCurrent();
            }
        }, 300, TimeUnit.MILLISECONDS);
    }

    private void reconcileRoutes() {
        Set<String> wanted = new LinkedHashSet<>();
        if (usesDefault && !entry.isEmpty()) wanted.add(entry);
        for (String sensor : selectedSensors) {
            String id = sensors.get(sensor);
            if (id != null && wanted.size() < MAX_ROUTES) wanted.add(id);
        }
        routes.keySet().retainAll(wanted);
        for (String id : wanted) if (!routes.containsKey(id)) {
            RouteState state = new RouteState();
            routes.put(id, state);
            requestRoute(id, state); // One fetch for newly configured cards, also in the editor.
        }
        publishCurrent();
    }

    private void runProbe() {
        if (host == null) return;
        for (Map.Entry<String,RouteState> route : new java.util.ArrayList<>(routes.entrySet())) requestRoute(route.getKey(), route.getValue());
    }

    private void refresh(String id) {
        RouteState state = routes.get(id);
        long now = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - clockStart);
        if (host == null || state == null || state.loading || state.refreshing || now < state.nextRefresh) return;
        state.nextRefresh = now + 30_000;
        state.beforeRefresh = state.content.get("updated");
        state.refreshReads = 0;
        state.refreshing = true;
        publishCurrent();
        Map<String,Object> message = new HashMap<>();
        message.put("type", "call_service");
        message.put("domain", "tomtom");
        message.put("service", "refresh");
        message.put("service_data", Collections.singletonMap("config_entry_id", id));
        host.haCall(message, (ok, data, error) -> {
            synchronized (this) {
                if (host == null || routes.get(id) != state) return;
                if (ok) readAfterRefresh(id, state);
                else {
                    state.refreshing = false;
                    state.content = new HashMap<>(state.content);
                    state.content.put("notice", "refresh_failed");
                }
                publishCurrent();
            }
        });
    }

    private void requestRoute(String id, RouteState state) {
        if (state.loading || state.refreshing) return;
        readRoute(id, state);
    }

    private void readAfterRefresh(String id, RouteState state) {
        state.refreshReads++;
        readRoute(id, state);
    }

    private void readRoute(String id, RouteState state) {
        state.loading = true;
        Map<String, Object> message = new HashMap<>();
        message.put("type", "tomtom/route");
        message.put("config_entry_id", id);
        host.haCall(message, (ok, data, error) -> finish(id, state, ok, data, error));
    }

    private synchronized void finish(String id, RouteState state, boolean ok, Object data, String error) {
        if (host == null || routes.get(id) != state) return;
        state.loading = false;
        if (state.refreshing) {
            Object updated = map(map(data).get("live")).get("at");
            boolean newGeometry = ok && RouteDrawing.points(map(data).get("points")).size() >= 2;
            boolean fresh = newGeometry && (updated == null || !updated.equals(state.beforeRefresh));
            if (!fresh && state.refreshReads < 5) {
                int delay = 1 << (state.refreshReads - 1);
                timer.schedule(() -> {
                    synchronized (this) {
                        if (host != null && routes.get(id) == state && state.refreshing) readAfterRefresh(id, state);
                    }
                }, delay, TimeUnit.SECONDS);
                return;
            }
            state.refreshing = false;
            if (!fresh) {
                state.content.put("notice", "not_updated");
                publishCurrent();
                return;
            }
        }
        Map<String,Object> content = new HashMap<>(state.content);
        if (!ok) {
            content.put("notice", state.drawing == null ? "load_failed" : "stale");
        } else {
            Map<?, ?> route = map(data);
            List<double[]> points = RouteDrawing.points(route.get("points"));
            if (points.size() < 2) {
                state.drawing = null;
                content.clear();
                content.put("notice", "no_geometry");
            } else {
                state.drawing = new RouteDrawing(points);
                content.clear();
                content.put("ops", state.drawing.make(points, list(map(route.get("live")).get("sections"))));
                content.put("tiles", state.drawing.tiles());
                Map<?,?> live = map(route.get("live"));
                Object duration = route.get("duration");
                putMinutes(content, "travel", duration);
                if (content.containsKey("travel")) content.put("travel_seconds", ((Number)duration).longValue());
                putMinutes(content, "delay", live.get("delay"));
                Object at = live.get("at");
                if (at instanceof String && ((String)at).matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}.*") && ((String)at).length() <= 64) content.put("updated", at);
            }
        }
        state.content = content;
        publishCurrent();
    }

    private static void putMinutes(Map<String,Object> content, String key, Object value) {
        if (!(value instanceof Number)) return;
        double seconds = ((Number)value).doubleValue();
        if (Double.isFinite(seconds) && seconds >= 0) content.put(key, Math.round(seconds / 60));
    }

    private static String readEntry(Map<String,Object> settings) {
        Object entry = settings.get("entry");
        return entry instanceof String ? ((String) entry).trim() : "";
    }

    private static List<?> list(Object o) { return o instanceof List ? (List<?>) o : Collections.emptyList(); }
    private static Map<?, ?> map(Object o) { return o instanceof Map ? (Map<?, ?>) o : Collections.emptyMap(); }

    private void publishCurrent() {
        if (host == null || pendingPublish != null) return;
        long remaining = PUBLISH_INTERVAL - (System.nanoTime() - lastPublishNanos);
        if (lastPublished != null && remaining > 0) {
            pendingPublish = timer.schedule(() -> {
                synchronized (this) {
                    pendingPublish = null;
                    publishCurrent();
                }
            }, remaining, TimeUnit.NANOSECONDS);
            return;
        }
        Map<String,Object> drawings = new HashMap<>();
        for (Map.Entry<String,RouteState> route : routes.entrySet()) {
            RouteState state = route.getValue();
            Map<String,Object> markers = new HashMap<>();
            if (state.drawing != null) for (Map.Entry<String,Map<?,?>> e : entities.entrySet()) {
                Map<?,?> snapshot = e.getValue();
                Map<?,?> attrs = map(snapshot.get("attributes"));
                Object lat = attrs.get("latitude"), lon = attrs.get("longitude"), rawName = attrs.get("friendly_name");
                boolean person = e.getKey().startsWith("person.");
                boolean atHome = person && "home".equals(snapshot.get("state")) && (!(lat instanceof Number) || !(lon instanceof Number));
                if (atHome) {
                    Map<?,?> home = map(map(entities.get("zone.home")).get("attributes"));
                    lat = home.get("latitude"); lon = home.get("longitude");
                }
                if (!(lat instanceof Number) || !(lon instanceof Number)) continue;
                String name = rawName instanceof String ? (String)rawName : e.getKey();
                Map<String,Object> marker = state.drawing.marker(((Number)lat).doubleValue(), ((Number)lon).doubleValue(), name.substring(0, Math.min(40, name.length())));
                if (marker != null) {
                    marker.put("person", person);
                    if (atHome) marker.put("at_home", true);
                    markers.put(e.getKey(), marker);
                }
            }
            Map<String,Object> layer = new HashMap<>(state.content);
            layer.put("markers", markers);
            layer.put("title", titles.getOrDefault(route.getKey(), "TomTom Route Card"));
            layer.put("refreshing", state.refreshing || state.loading);
            drawings.put(route.getKey(), layer);
        }
        Map<String,Object> data = new HashMap<>();
        data.put("default_id", entry);
        Map<String,String> selected = new HashMap<>();
        for (String sensor : selectedSensors) {
            String id = sensors.get(sensor);
            if (id == null || selected.size() >= 32) continue;
            selected.put(sensor, id);
            if (!routes.containsKey(id)) drawings.put(id, Collections.singletonMap("notice", "route_limit"));
        }
        data.put("selections", selected);
        data.put("routes", drawings);
        if (!data.equals(lastPublished)) {
            host.publishCardData("probe", data);
            lastPublished = data;
            lastPublishNanos = System.nanoTime();
        }
    }
}