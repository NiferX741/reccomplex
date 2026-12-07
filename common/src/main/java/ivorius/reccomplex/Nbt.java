package ivorius.reccomplex;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.GZIPOutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Big-endian NBT reader. Compounds are maps, lists are lists, numbers are boxed. */
public final class Nbt {
    private Nbt() {}

    public static Map<String, Object> readGzip(byte[] gzip) throws IOException {
        InputStream in = new GZIPInputStream(new ByteArrayInputStream(gzip));
        try {
            return read(in);
        } finally {
            in.close();
        }
    }

    public static Map<String, Object> read(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        int type = in.readUnsignedByte();
        if (type == 0) {
            return new LinkedHashMap<String, Object>();
        }
        readString(in);
        Object value = readPayload(in, type);
        if (value instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) value;
            return map;
        }
        Map<String, Object> wrap = new LinkedHashMap<String, Object>();
        wrap.put("value", value);
        return wrap;
    }

    private static Object readPayload(DataInputStream in, int type) throws IOException {
        switch (type) {
            case 1: return Byte.valueOf(in.readByte());
            case 2: return Short.valueOf(in.readShort());
            case 3: return Integer.valueOf(in.readInt());
            case 4: return Long.valueOf(in.readLong());
            case 5: return Float.valueOf(in.readFloat());
            case 6: return Double.valueOf(in.readDouble());
            case 7: {
                int n = in.readInt();
                byte[] data = new byte[n];
                in.readFully(data);
                return data;
            }
            case 8: return readString(in);
            case 9: {
                int elem = in.readUnsignedByte();
                int n = in.readInt();
                List<Object> list = new ArrayList<Object>(Math.max(0, n));
                for (int i = 0; i < n; i++) {
                    list.add(elem == 0 ? null : readPayload(in, elem));
                }
                return list;
            }
            case 10: {
                Map<String, Object> map = new LinkedHashMap<String, Object>();
                while (true) {
                    int t = in.readUnsignedByte();
                    if (t == 0) break;
                    String name = readString(in);
                    map.put(name, readPayload(in, t));
                }
                return map;
            }
            case 11: {
                int n = in.readInt();
                int[] data = new int[n];
                for (int i = 0; i < n; i++) data[i] = in.readInt();
                return data;
            }
            case 12: {
                int n = in.readInt();
                long[] data = new long[n];
                for (int i = 0; i < n; i++) data[i] = in.readLong();
                return data;
            }
            default: throw new IOException("Unknown NBT type " + type);
        }
    }

    private static String readString(DataInputStream in) throws IOException {
        int n = in.readUnsignedShort();
        byte[] data = new byte[n];
        in.readFully(data);
        return new String(data, "UTF-8");
    }

    public static Map<String, Object> compound(Object value) {
        if (value instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) value;
            return map;
        }
        return null;
    }

    public static List<Object> list(Object value) {
        if (value instanceof List) {
            @SuppressWarnings("unchecked")
            List<Object> list = (List<Object>) value;
            return list;
        }
        return null;
    }

    public static String str(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v instanceof String ? (String) v : null;
    }

    public static int integer(Map<String, Object> map, String key, int fallback) {
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).intValue();
        return fallback;
    }

    public static byte[] bytes(Map<String, Object> map, String key) {
        Object v = map.get(key);
        return v instanceof byte[] ? (byte[]) v : null;
    }

    public static byte[] writeGzip(String name, Map<String, Object> compound) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(raw);
        out.writeByte(10);
        writeString(out, name == null ? "" : name);
        writeCompound(out, compound);
        out.flush();
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        GZIPOutputStream gzip = new GZIPOutputStream(gz);
        gzip.write(raw.toByteArray());
        gzip.close();
        return gz.toByteArray();
    }

    private static void writeCompound(DataOutputStream out, Map<String, Object> map) throws IOException {
        Iterator keys = map.keySet().iterator();
        while (keys.hasNext()) {
            String key = String.valueOf(keys.next());
            Object value = map.get(key);
            if (value == null) continue;
            out.writeByte(typeOf(value));
            writeString(out, key);
            writePayload(out, value);
        }
        out.writeByte(0);
    }

    @SuppressWarnings("unchecked")
    private static void writePayload(DataOutputStream out, Object value) throws IOException {
        if (value instanceof Byte) out.writeByte(((Byte) value).byteValue());
        else if (value instanceof Short) out.writeShort(((Short) value).shortValue());
        else if (value instanceof Integer) out.writeInt(((Integer) value).intValue());
        else if (value instanceof Long) out.writeLong(((Long) value).longValue());
        else if (value instanceof Float) out.writeFloat(((Float) value).floatValue());
        else if (value instanceof Double) out.writeDouble(((Double) value).doubleValue());
        else if (value instanceof byte[]) {
            byte[] data = (byte[]) value;
            out.writeInt(data.length);
            out.write(data);
        } else if (value instanceof String) {
            writeString(out, (String) value);
        } else if (value instanceof int[]) {
            int[] data = (int[]) value;
            out.writeInt(data.length);
            for (int i = 0; i < data.length; i++) out.writeInt(data[i]);
        } else if (value instanceof long[]) {
            long[] data = (long[]) value;
            out.writeInt(data.length);
            for (int i = 0; i < data.length; i++) out.writeLong(data[i]);
        } else if (value instanceof List) {
            List list = (List) value;
            int elem = list.isEmpty() ? 10 : typeOf(list.get(0));
            out.writeByte(elem);
            out.writeInt(list.size());
            for (int i = 0; i < list.size(); i++) writePayload(out, list.get(i));
        } else if (value instanceof Map) {
            writeCompound(out, (Map<String, Object>) value);
        } else {
            throw new IOException("Unsupported NBT value " + value.getClass().getName());
        }
    }

    private static int typeOf(Object value) throws IOException {
        if (value instanceof Byte) return 1;
        if (value instanceof Short) return 2;
        if (value instanceof Integer) return 3;
        if (value instanceof Long) return 4;
        if (value instanceof Float) return 5;
        if (value instanceof Double) return 6;
        if (value instanceof byte[]) return 7;
        if (value instanceof String) return 8;
        if (value instanceof List) return 9;
        if (value instanceof Map) return 10;
        if (value instanceof int[]) return 11;
        if (value instanceof long[]) return 12;
        throw new IOException("Unsupported NBT value " + value.getClass().getName());
    }

    private static void writeString(DataOutputStream out, String text) throws IOException {
        byte[] data = text.getBytes("UTF-8");
        if (data.length > 65535) throw new IOException("NBT string is too long");
        out.writeShort(data.length);
        out.write(data);
    }
}
