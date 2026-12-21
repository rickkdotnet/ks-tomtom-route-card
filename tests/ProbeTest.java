import java.lang.reflect.Proxy;
import java.util.*;
import me.jxl.kiosk.plugins.PluginHost;
import local.tomtom.RouteProbe;

public class ProbeTest {
    static PluginHost.CommandCallback reply;
    static Map<?, ?> output;
    static int calls;
    public static void main(String[] args) {
        PluginHost host = (PluginHost) Proxy.newProxyInstance(PluginHost.class.getClassLoader(), new Class[]{PluginHost.class}, (p,m,a) -> {
            if (m.getName().equals("haCall")) {
                assert a[0].equals(Map.of("type", "tomtom/route", "config_entry_id", "demo"));
                calls++;
                reply = (PluginHost.CommandCallback)a[1];
            } else if (m.getName().equals("publishCardData")) output = (Map<?, ?>)a[1];
            else throw new AssertionError(m);
            return null;
        });
        RouteProbe probe = new RouteProbe();
        probe.start(host, Map.of());
        assert calls == 0;
        probe.configure(Map.of("entry", "demo"));
        assert calls == 1;
        List<?> points = List.of(List.of(51.0, 4.0), List.of(51.1, 4.1));
        reply.onResult(true, Map.of("points", points, "live", Map.of("delay", 220, "sections", List.of(Map.of("points", points), Map.of("points", points, "magnitude", 3)))), null);
        assert output.get("detail").equals("Vertraging +3:40");
        List<?> ops = (List<?>) output.get("ops");
        assert ops.size() == 3;
        Map<?,?> base = (Map<?,?>) ops.get(0), orange = (Map<?,?>) ops.get(1), red = (Map<?,?>) ops.get(2);
        assert base.get("stroke").equals("#60A5FA");
        assert orange.get("stroke").equals("#FB923C");
        assert red.get("stroke").equals("#F87171");
        assert base.get("points").equals(orange.get("points")) && base.get("points").equals(red.get("points"));
        List<?> tiles = (List<?>) output.get("tiles");
        assert tiles.size() == 6;
        String[] parts = tiles.get(0).toString().split("/");
        assert tiles.get(0).toString().startsWith("/api/map_tiles/raster/");
        int zoom = Integer.parseInt(parts[4]), left = Integer.parseInt(parts[5]);
        int top = Integer.parseInt(parts[6].replace(".png", ""));
        int n = 1 << zoom;
        List<?> xy = (List<?>) base.get("points");
        assert xy.get(0).equals((int)Math.round(((4 + 180) / 360.0 * n - left) * 90));
        double lat = Math.toRadians(51);
        double mercator = (1 - Math.log((1 + Math.sin(lat)) / (1 - Math.sin(lat))) / (2 * Math.PI)) / 2;
        assert xy.get(1).equals((int)Math.round((mercator * n - top) * 90));
        assert (int)xy.get(1) > (int)xy.get(3);
        for (int i = 0; i < 6; i++) {
            assert tiles.get(i).equals("/api/map_tiles/raster/" + zoom + "/" + ((left + i%3)%n) + "/" + (top + i/3) + ".png");
        }
        probe.execute("probe", Map.of());
        reply.onResult(true, Map.of("points", points, "live", Map.of("sections", List.of())), null);
        assert ((List<?>) output.get("ops")).size() == 1;
        probe.execute("probe", Map.of());
        reply.onResult(false, null, "too_large: 32 KB");
        assert output.get("summary").toString().endsWith("too_large");
        probe.stop();
        reply.onResult(true, Map.of(), null);
        assert output.get("summary").toString().endsWith("too_large");
        System.out.println("PASS: no settings, live route, six HA tiles, Mercator alignment, empty sections, oversized response, late callback");
    }
}