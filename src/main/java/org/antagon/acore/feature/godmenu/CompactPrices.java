package org.antagon.acore.feature.godmenu;

import java.math.BigDecimal;
import java.util.*;

/** Fast path for the documented single-line YAML subset. Null requests full YAML parsing. */
final class CompactPrices {
    static Map<String, Rule> parse(String text) {
        var rules = new LinkedHashMap<String, Rule>(text.length() / 64);
        var numbers = new HashMap<String, BigDecimal>();
        String lastBody = null;
        Rule last = null;
        int number = 0;
        for (int pos = 0; pos < text.length();) {
            number++;
            int start = pos;
            int limit = text.indexOf('\n', pos);
            if (limit < 0) limit = text.length();
            pos = limit + 1;
            if (limit > start && text.charAt(limit - 1) == '\r') limit--;
            if (start == limit || text.charAt(start) == '#') continue;
            if (text.charAt(start) <= ' ') {
                String line = text.substring(start, limit).stripLeading();
                if (line.isEmpty() || line.startsWith("#")) continue;
                return null;
            }
            int split = text.indexOf(": {", start, limit);
            if (split <= start) return null;
            int end = text.indexOf('}', split + 3, limit);
            if (end < 0) return null;
            if (end + 1 < limit) {
                String suffix = text.substring(end + 1, limit);
                if (!suffix.startsWith(" ") || !(suffix.isBlank() || suffix.stripLeading().startsWith("#"))) return null;
            }
            String id = text.substring(start, split);
            if ((id.startsWith("'#") && id.endsWith("'")) || (id.startsWith("\"#") && id.endsWith("\""))) {
                id = id.substring(1, id.length() - 1);
            } else if (!id.startsWith("minecraft:") && !id.startsWith("mythic:") && !id.startsWith("nexo:")) {
                return null;
            }
            for (int i = 0; i < id.length(); i++) {
                char c = id.charAt(i);
                if (c <= ' ' || c > '~' || "'\"\\{}[],&!".indexOf(c) >= 0) return null;
            }
            if (id.startsWith("minecraft:") || id.startsWith("#")) id = id.toLowerCase(Locale.ROOT);
            int body = split + 3;
            if (lastBody == null || lastBody.length() != end - body || !text.startsWith(lastBody, body)) {
                lastBody = text.substring(body, end);
                last = fields(id, lastBody, numbers);
                if (last == null) return null;
            }
            if (rules.put(id, last) != null)
                throw new IllegalArgumentException("Duplicate item " + id + " on line " + number);
        }
        return rules;
    }

    private static Rule fields(String id, String body, Map<String, BigDecimal> numbers) {
        Rule rule = new Rule();
        for (int pos = 0; pos < body.length();) {
            int colon = body.indexOf(": ", pos);
            if (colon < 0) return null;
            String name = body.substring(pos, colon).trim();
            if (name.isEmpty() || name.charAt(0) < 'a' || name.charAt(0) > 'z') return null;
            int end = body.indexOf(',', colon + 2);
            if (end < 0) end = body.length();
            String token = body.substring(colon + 2, end).trim();
            BigDecimal value = numbers.get(token);
            if (value == null) {
                for (int i = 0; i < token.length(); i++) {
                    char c = token.charAt(i);
                    if ((c < '0' || c > '9') && c != '-' && c != '.') return null;
                }
                try { value = new BigDecimal(token); }
                catch (NumberFormatException ignored) { return null; }
                if (numbers.size() < 512) numbers.put(token, value);
            }
            rule.add(id, name, value);
            pos = end + 1;
        }
        return rule.finish(id);
    }
}
