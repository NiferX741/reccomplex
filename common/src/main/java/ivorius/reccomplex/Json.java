package ivorius.reccomplex;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tiny JSON reader so the shared code does not depend on a Gson version. */
public final class Json {
    private final String text;
    private int i;

    private Json(String text) {
        this.text = text;
    }

    public static Object parse(String text) {
        Json parser = new Json(text);
        Object value = parser.read();
        return value;
    }

    public static Map<String, Object> object(Object value) {
        if (value instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) value;
            return map;
        }
        return null;
    }

    public static List<Object> array(Object value) {
        if (value instanceof List) {
            @SuppressWarnings("unchecked")
            List<Object> list = (List<Object>) value;
            return list;
        }
        return null;
    }

    public static String str(Map<String, Object> map, String key) {
        Object v = map == null ? null : map.get(key);
        return v instanceof String ? (String) v : null;
    }

    public static boolean bool(Map<String, Object> map, String key, boolean fallback) {
        Object v = map == null ? null : map.get(key);
        return v instanceof Boolean ? ((Boolean) v).booleanValue() : fallback;
    }

    public static double num(Map<String, Object> map, String key, double fallback) {
        Object v = map == null ? null : map.get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : fallback;
    }

    public static boolean has(Map<String, Object> map, String key) {
        return map != null && map.containsKey(key);
    }

    private Object read() {
        skip();
        if (i >= text.length()) return null;
        char c = text.charAt(i);
        if (c == '{') return readObject();
        if (c == '[') return readArray();
        if (c == '"') return readString();
        if (c == 't' || c == 'f') return readBool();
        if (c == 'n') { i += 4; return null; }
        return readNumber();
    }

    private Map<String, Object> readObject() {
        i++;
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        skip();
        if (peek('}')) { i++; return map; }
        while (i < text.length()) {
            skip();
            String key = readString();
            skip();
            if (peek(':')) i++;
            Object value = read();
            map.put(key, value);
            skip();
            if (peek('}')) { i++; break; }
            if (peek(',')) i++;
        }
        return map;
    }

    private List<Object> readArray() {
        i++;
        List<Object> list = new ArrayList<Object>();
        skip();
        if (peek(']')) { i++; return list; }
        while (i < text.length()) {
            list.add(read());
            skip();
            if (peek(']')) { i++; break; }
            if (peek(',')) i++;
        }
        return list;
    }

    private String readString() {
        if (!peek('"')) return "";
        i++;
        StringBuilder sb = new StringBuilder();
        while (i < text.length()) {
            char c = text.charAt(i++);
            if (c == '"') break;
            if (c == '\\' && i < text.length()) {
                char n = text.charAt(i++);
                if (n == 'n') sb.append('\n');
                else if (n == 't') sb.append('\t');
                else if (n == 'u' && i + 4 <= text.length()) {
                    int cp = Integer.parseInt(text.substring(i, i + 4), 16);
                    sb.append((char) cp);
                    i += 4;
                } else sb.append(n);
            } else sb.append(c);
        }
        return sb.toString();
    }

    private Boolean readBool() {
        if (text.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
        i += 5;
        return Boolean.FALSE;
    }

    private Number readNumber() {
        int start = i;
        if (peek('-')) i++;
        while (i < text.length()) {
            char c = text.charAt(i);
            if ((c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') i++;
            else break;
        }
        String raw = text.substring(start, i);
        if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
            return Double.valueOf(raw);
        }
        try {
            return Integer.valueOf(raw);
        } catch (NumberFormatException ex) {
            return Long.valueOf(raw);
        }
    }

    private void skip() {
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') i++;
            else break;
        }
    }

    private boolean peek(char c) {
        return i < text.length() && text.charAt(i) == c;
    }
}
