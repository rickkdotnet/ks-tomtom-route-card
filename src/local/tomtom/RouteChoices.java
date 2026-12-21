// SPDX-License-Identifier: Apache-2.0
package local.tomtom;

import java.util.LinkedHashMap;
import java.util.Map;

final class RouteChoices {
    static final String TEMPLATE = "TOMTOM_ROUTES\n{% for e in integration_entities('tomtom') | sort if e.endswith('_travel_time') %}"
            + "{% set id = config_entry_id(e) %}{% if id %}{{ id }}\t{{ config_entry_attr(id, 'title') | replace('\\n', ' ') | replace('\\t', ' ') }}\n{% endif %}{% endfor %}";

    static Map<String,String> parse(Object result) {
        Map<String,String> choices = new LinkedHashMap<>();
        if (!(result instanceof String) || !((String) result).startsWith("TOMTOM_ROUTES")) return choices;
        for (String line : ((String) result).split("\n")) {
            String[] parts = line.split("\t", 2);
            if (parts.length != 2 || !parts[0].matches("[0-9A-HJKMNP-TV-Z]{26}")) continue;
            String title = parts[1].trim();
            choices.put(parts[0], title.isEmpty() ? parts[0] : title.substring(0, Math.min(80, title.length())));
            if (choices.size() == 200) break;
        }
        return choices;
    }
}
