import java.lang.reflect.Proxy;
import java.util.*;
import me.jxl.kiosk.plugins.PluginHost;
import local.tomtom.RouteProbe;

public class MapCardsTest {
    static final String OUT = "01M8MJGYF2QAW85S69KQWQ65QE", BACK = "01M8MJJQ94JEZ4FXG7P83PEAJF";
    static final String S_OUT = "sensor.outbound_travel_time", S_BACK = "sensor.return_travel_time";
    static final Map<String,PluginHost.CommandCallback> pending = new HashMap<>();
    static final Set<String> subscriptions = new HashSet<>();
    static List<Map<String,Object>> cards = List.of(Map.of("route_sensor", S_OUT), Map.of("route_sensor", S_BACK, "entities", List.of(Map.of("entity", "person.demo", "color", "#FF3300", "shape", "dot"), Map.of("entity", "person.home"), Map.of("entity", "person.away"))));
    static volatile int calls;
    static int refreshes;
    static final java.util.concurrent.CountDownLatch retried = new java.util.concurrent.CountDownLatch(1);
    static PluginHost.CommandCallback serviceReply;
    static String choiceKey;
    static volatile Map<?,?> published;
    static long lastPublish;
    static void await(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= deadline) throw new AssertionError("Card state was not published");
            Thread.sleep(5);
        }
    }
    static boolean has(String id, String key, Object value) {
        Map<?,?> layer = route(id);
        return layer != null && Objects.equals(layer.get(key), value);
    }
    static List<String> choices;
    static Map<?,?> map(Object value) { return (Map<?,?>)value; }
    static Map<?,?> route(String id) { return map(map(published.get("routes")).get(id)); }
    static Map<String,Object> fixture(double lat, double lon) {
        List<?> points = List.of(List.of(lat, lon), List.of(lat+0.1, lon+0.1));
        return Map.of("points", points, "duration", 2460, "live", Map.of("delay", 220, "at", "2026-12-21T08:03:00+01:00", "sections", List.of(Map.of("points", points, "magnitude", 3))));
    }
    public static void main(String[] args) throws Exception {
        PluginHost host = (PluginHost)Proxy.newProxyInstance(PluginHost.class.getClassLoader(), new Class[]{PluginHost.class}, (p,m,a) -> {
            switch (m.getName()) {
                case "subscribe": subscriptions.add((String)a[0]); break;
                case "unsubscribe": subscriptions.remove((String)a[0]); break;
                case "haSubscribe": choiceKey = (String)a[0]; break;
                case "haUnsubscribe": assert a[0].equals(choiceKey); break;
                case "setSettingChoices": choices = Arrays.asList((String[])a[2]); break;
                case "publishCardData":
                    long now = System.nanoTime();
                    assert lastPublish == 0 || now - lastPublish >= java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(100);
                    lastPublish = now;
                    published = map(a[1]); break;
                case "haCall":
                    if ("call_service".equals(map(a[0]).get("type"))) {
                        assert a[0].equals(Map.of("type", "call_service", "domain", "tomtom", "service", "refresh", "service_data", Map.of("config_entry_id", BACK)));
                        serviceReply = (PluginHost.CommandCallback)a[1]; refreshes++; break;
                    }
                    assert map(a[0]).get("type").equals("tomtom/route");
                    String id = (String)map(a[0]).get("config_entry_id");
                    pending.put(id, (PluginHost.CommandCallback)a[1]); if (++calls == 6) retried.countDown(); break;
                case "executeCommand":
                    Object data;
                    if (a[0].equals("getCardSettings")) data = Map.of("cards", Map.of("route", cards));
                    else if (a[0].equals("getCardState")) data = Map.of("shown", 0);
                    else throw new AssertionError(a[0]);
                    ((PluginHost.CommandCallback)a[2]).onResult(true, data, null); break;
                default: throw new AssertionError(m);
            }
            return null;
        });
        RouteProbe probe = new RouteProbe();
        probe.start(host, Map.of("entry", OUT));
        assert calls == 0;
        assert subscriptions.contains("ha.entity.person.demo");
        assert subscriptions.contains("ha.entity.zone.home");
        String result = "TOMTOM_ROUTES\n" + OUT + "\tOffice\t" + S_OUT + "\n" + BACK + "\tHome\t" + S_BACK;
        probe.onEvent("ks.ha.subscription." + choiceKey, Map.of("type", "event", "event", Map.of("result", result)));
        assert choices.equals(List.of("Office", "Home"));
        await(() -> map(published.get("selections")).size() == 2);
        assert map(published.get("selections")).equals(Map.of(S_OUT, OUT, S_BACK, BACK));
        assert calls == 2; // Warm both configured routes even before the cards are shown.
        probe.onEvent("ks.ha.entity.person.demo", Map.of("status", "available", "attributes", Map.of("latitude", 51.0, "longitude", 4.0, "friendly_name", "Demo")));
        probe.onEvent("ks.ha.entity.person.home", Map.of("status", "available", "state", "home", "attributes", Map.of("friendly_name", "Thuispersoon")));
        probe.onEvent("ks.ha.entity.person.away", Map.of("status", "available", "state", "not_home", "attributes", Map.of()));
        probe.onEvent("ks.ha.entity.zone.home", Map.of("status", "available", "attributes", Map.of("latitude", 51.05, "longitude", 4.05)));
        pending.get(BACK).onResult(true, fixture(51, 4), null);
        pending.get(OUT).onResult(true, fixture(52, 5), null);
        await(() -> has(OUT, "refreshing", false) && has(BACK, "refreshing", false));
        assert !route(BACK).get("tiles").equals(route(OUT).get("tiles"));
        assert map(route(OUT).get("markers")).isEmpty();
        Map<?,?> marker = map(map(route(BACK).get("markers")).get("person.demo"));
        List<?> ops = (List<?>)route(BACK).get("ops");
        List<?> xy = (List<?>)map(ops.get(0)).get("points");
        assert marker.get("name").equals("Demo");
        assert marker.get("person").equals(true);
        assert map(map(route(BACK).get("markers")).get("person.home")).get("name").equals("Thuispersoon");
        assert map(map(route(BACK).get("markers")).get("person.home")).get("at_home").equals(true);
        assert !map(route(BACK).get("markers")).containsKey("person.away");
        assert Math.round((double)marker.get("x")) == (int)xy.get(0);
        assert Math.round((double)marker.get("y")) == (int)xy.get(1);
        assert map(ops.get(1)).get("stroke").equals("#F87171");
        assert !route(BACK).containsKey("detail");
        List<?> tiles = (List<?>)route(BACK).get("tiles");
        String[] parts = tiles.get(0).toString().split("/");
        int zoom = Integer.parseInt(parts[4]), left = Integer.parseInt(parts[5]);
        int top = Integer.parseInt(parts[6].replace(".png", ""));
        int n = 1 << zoom;
        assert xy.get(0).equals((int)Math.round(((4 + 180) / 360.0 * n - left) * 90));
        double lat = Math.toRadians(51);
        double mercator = (1 - Math.log((1 + Math.sin(lat)) / (1 - Math.sin(lat))) / (2 * Math.PI)) / 2;
        assert xy.get(1).equals((int)Math.round((mercator * n - top) * 90));
        assert tiles.size() == 6;
        probe.onEvent("ks.dashboard.cards", Map.of("shown", 1));
        assert calls == 4;
        probe.execute("probe", Map.of());
        assert calls == 4; // No duplicate reads in flight.
        pending.get(BACK).onResult(false, null, "timeout");
        await(() -> has(BACK, "notice", "stale"));
        assert route(BACK).get("tiles").equals(tiles);
        assert route(BACK).get("notice").equals("stale");
        assert route(BACK).get("title").equals("Home");
        assert route(BACK).get("travel").equals(41L);
        assert route(BACK).get("travel_seconds").equals(2460L);
        assert route(BACK).get("delay").equals(4L);
        assert route(BACK).get("updated").equals("2026-12-21T08:03:00+01:00");
        probe.execute("refresh", Map.of("args", List.of("wrong")));
        probe.execute("refresh", Map.of("args", List.of(BACK)));
        probe.execute("refresh", Map.of("args", List.of(BACK)));
        await(() -> has(BACK, "refreshing", true));
        assert refreshes == 1 && route(BACK).get("refreshing").equals(true);
        serviceReply.onResult(true, null, null);
        assert calls == 5;
        pending.get(BACK).onResult(true, fixture(51, 4), null); // Service replied before new route data was published.
        assert route(BACK).get("refreshing").equals(true);
        assert retried.await(5, java.util.concurrent.TimeUnit.SECONDS);
        Map<String,Object> refreshed = new HashMap<>(fixture(51, 4));
        refreshed.put("points", List.of(List.of(51.0, 4.0), List.of(51.1, 4.2)));
        refreshed.put("live", Map.of("delay", 180, "at", "2026-12-21T08:05:00+01:00"));
        pending.get(BACK).onResult(true, refreshed, null);
        await(() -> has(BACK, "updated", "2026-12-21T08:05:00+01:00"));
        assert !route(BACK).get("ops").equals(ops);
        assert route(BACK).get("updated").equals("2026-12-21T08:05:00+01:00");
        assert !route(BACK).containsKey("notice");
        assert route(BACK).get("refreshing").equals(false);
        List<?> refreshedTiles = (List<?>)route(BACK).get("tiles");
        cards = List.of(Map.of("route_sensor", S_BACK));
        probe.onEvent("ks.cards.settings", Map.of());
        await(() -> route(OUT) == null);
        assert !subscriptions.contains("ha.entity.person.demo");
        pending.get(OUT).onResult(true, fixture(52, 5), null);
        assert route(OUT) == null;
        probe.stop();
        pending.get(BACK).onResult(true, fixture(52, 5), null);
        assert route(BACK).get("tiles").equals(refreshedTiles);
        List<Map<String,Object>> more = new ArrayList<>();
        more.add(Map.of("route_sensor", S_BACK));
        StringBuilder allRoutes = new StringBuilder(result);
        for (int i = 0; i < 4; i++) {
            String id = String.format("01M8MJGYF2QAW85S69KQWQ65Q%d", i);
            String sensor = "sensor.extra" + i + "_travel_time";
            more.add(Map.of("route_sensor", sensor));
            allRoutes.append("\n").append(id).append("\tExtra ").append(i).append("\t").append(sensor);
        }
        cards = more;
        lastPublish = 0;
        probe.start(host, Map.of());
        probe.onEvent("ks.ha.subscription." + choiceKey, Map.of("type", "event", "event", Map.of("result", allRoutes.toString())));
        String fifth = "01M8MJGYF2QAW85S69KQWQ65Q3";
        await(() -> has(fifth, "notice", "route_limit"));
        assert !pending.containsKey(fifth);
        pending.get(BACK).onResult(false, null, "initial read failed");
        probe.execute("refresh", Map.of("args", List.of(BACK)));
        serviceReply.onResult(false, null, "rejected");
        await(() -> has(BACK, "notice", "refresh_failed") && has(BACK, "refreshing", false));
        probe.stop();
        System.out.println("PASS: refresh rejection, fifth-route notice, throttling and trailing publication; per-card routes, editor warmup, shared GPS/tile projection, visible refresh, delayed refresh with changed geometry, stale map, removed route and stop");
    }
}