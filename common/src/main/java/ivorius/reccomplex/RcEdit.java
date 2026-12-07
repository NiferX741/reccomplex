package ivorius.reccomplex;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Selection, clipboard, schematic import and export, and the structure editor.
 * The world calls stay on {@link RcWorld} so this class stays on Java 8.
 */
public final class RcEdit {
    private static final int MAX_VOLUME = 64 * 64 * 64;
    private static final Map<String, Session> SESSIONS = new LinkedHashMap<String, Session>();

    private RcEdit() {}

    public static Session session(String uuid) {
        Session session = SESSIONS.get(uuid);
        if (session == null) {
            session = new Session();
            SESSIONS.put(uuid, session);
        }
        return session;
    }

    public static int coord(String token, int base) {
        if (token == null) return base;
        token = token.trim();
        if (token.equals("~") || token.length() == 0) return base;
        if (token.startsWith("~")) {
            String rest = token.substring(1);
            if (rest.startsWith("+")) rest = rest.substring(1);
            if (rest.length() == 0) return base;
            return base + Integer.parseInt(rest);
        }
        return Integer.parseInt(token);
    }

    public static String select(String uuid, String mode, int x, int y, int z) {
        Session session = session(uuid);
        if ("clear".equals(mode)) {
            session.has1 = false;
            session.has2 = false;
            session.message = "Sélection effacée.";
            return session.message;
        }
        if ("get".equals(mode)) return describe(session);
        if ("point1".equals(mode) || "both".equals(mode)) {
            session.x1 = x;
            session.y1 = y;
            session.z1 = z;
            session.has1 = true;
        }
        if ("point2".equals(mode) || "both".equals(mode)) {
            session.x2 = x;
            session.y2 = y;
            session.z2 = z;
            session.has2 = true;
        }
        session.message = describe(session);
        return session.message;
    }

    public static String copy(RcWorld world, String uuid) {
        Session session = session(uuid);
        if (!session.has1 || !session.has2) return "Aucune sélection. /rc select point1 puis point2.";
        int minX = Math.min(session.x1, session.x2);
        int minY = Math.min(session.y1, session.y2);
        int minZ = Math.min(session.z1, session.z2);
        int maxX = Math.max(session.x1, session.x2);
        int maxY = Math.max(session.y1, session.y2);
        int maxZ = Math.max(session.z1, session.z2);
        int width = maxX - minX + 1;
        int height = maxY - minY + 1;
        int length = maxZ - minZ + 1;
        long volume = (long) width * height * length;
        if (volume <= 0 || volume > MAX_VOLUME) return "Sélection trop grande (" + width + "x" + height + "x" + length + ").";
        Capture capture = new Capture();
        capture.width = width;
        capture.height = height;
        capture.length = length;
        capture.states = new String[(int) volume];
        capture.tiles = new String[(int) volume];
        for (int z = 0; z < length; z++) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int index = ((z * height) + y) * width + x;
                    capture.states[index] = world.blockState(minX + x, minY + y, minZ + z);
                    String tile = world.tileData(minX + x, minY + y, minZ + z);
                    if (tile != null && tile.length() < 60000) capture.tiles[index] = tile;
                }
            }
        }
        session.clipboard = capture;
        session.message = "Copié " + width + "x" + height + "x" + length + ".";
        return session.message;
    }

    public static String paste(RcWorld world, String uuid, int x, int y, int z, int turns, boolean mirror) {
        Session session = session(uuid);
        if (session.clipboard == null) return "Presse-papiers vide. /rc copy d'abord.";
        place(world, session.clipboard, x, y, z, turns, mirror);
        session.message = "Collé en " + x + " " + y + " " + z + ".";
        return session.message;
    }

    public static String exportSchematic(File configDir, RcWorld world, String uuid, String name) {
        Session session = session(uuid);
        String safe = fileName(name);
        if (safe == null) return "Nom de schematic refusé.";
        String copied = copy(world, uuid);
        if (session.clipboard == null || copied == null || !copied.startsWith("Copié")) return copied;
        try {
            File dir = new File(new File(configDir, "structures"), "schematics");
            if (!dir.isDirectory() && !dir.mkdirs()) return "Dossier schematics introuvable.";
            File file = new File(dir, safe + ".schematic");
            byte[] bytes = Nbt.writeGzip("Schematic", schematic(session.clipboard));
            FileOutputStream out = new FileOutputStream(file);
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
            session.message = "Schematic écrit : structures/schematics/" + safe + ".schematic";
            return session.message;
        } catch (Exception ex) {
            return "Export impossible : " + ex.getMessage();
        }
    }

    public static String importSchematic(File configDir, RcWorld world, String name, int x, int y, int z) {
        String safe = fileName(name);
        if (safe == null) return "Nom de schematic refusé.";
        File dir = new File(new File(configDir, "structures"), "schematics");
        File file = new File(dir, safe + ".schematic");
        if (!file.isFile()) file = new File(dir, safe + ".schem");
        if (!file.isFile()) return "Schematic introuvable : " + safe;
        try {
            byte[] bytes = readFile(file);
            Map<String, Object> root = Nbt.readGzip(bytes);
            Capture capture = fromSchematic(root);
            if (capture == null) return "Format de schematic non reconnu.";
            place(world, capture, x, y, z, 0, false);
            return "Schematic posé : " + safe + " (" + capture.width + "x" + capture.height + "x" + capture.length + ").";
        } catch (Exception ex) {
            return "Import impossible : " + ex.getMessage();
        }
    }

    public static String save(File configDir, String uuid) {
        Session session = session(uuid);
        if (session.clipboard == null) return "Rien à enregistrer. Copiez une sélection.";
        String id = structureId(session.name);
        if (id == null) return "Identifiant refusé. Lettres, chiffres, _ et -.";
        try {
            File dir = new File(configDir, "structures");
            if (!dir.isDirectory() && !dir.mkdirs()) return "Dossier structures introuvable.";
            File file = new File(dir, id + ".rcst");
            FileOutputStream raw = new FileOutputStream(file);
            try {
                ZipOutputStream zip = new ZipOutputStream(raw);
                zip.putNextEntry(new ZipEntry("structure.json"));
                zip.write(structureJson(session).getBytes("UTF-8"));
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("worldData.nbt"));
                zip.write(Nbt.writeGzip("IvWorldData", worldData(session.clipboard)));
                zip.closeEntry();
                zip.close();
            } finally {
                raw.close();
            }
            RcEngine.INSTANCE.reload();
            session.message = "Structure enregistrée : " + id;
            return session.message;
        } catch (Exception ex) {
            return "Enregistrement impossible : " + ex.getMessage();
        }
    }

    public static String form(String uuid) {
        Session session = session(uuid);
        StringBuilder text = new StringBuilder();
        text.append("form\n");
        line(text, "msg", session.message);
        line(text, "name", session.name);
        line(text, "author", session.author);
        line(text, "rot", session.rotatable ? "1" : "0");
        line(text, "mir", session.mirrorable ? "1" : "0");
        line(text, "gen", session.generating ? "1" : "0");
        line(text, "cat", session.category);
        line(text, "weight", String.valueOf(session.weight));
        line(text, "ymode", session.yMode);
        line(text, "biome", session.biome);
        line(text, "dim", session.dimension);
        line(text, "tf", session.transformers);
        line(text, "info", describe(session));
        line(text, "clip", session.clipboard == null ? "vide" : session.clipboard.width + "x" + session.clipboard.height + "x" + session.clipboard.length);
        return text.toString();
    }

    public static String apply(RcWorld world, File configDir, String uuid, String text, int x, int y, int z) {
        Session session = session(uuid);
        String action = "form";
        String[] lines = text == null ? new String[0] : text.split("\n");
        int start = 0;
        if (lines.length > 0 && lines[0].indexOf('=') < 0) {
            action = lines[0];
            start = 1;
        }
        for (int i = start; i < lines.length; i++) {
            int eq = lines[i].indexOf('=');
            if (eq <= 0) continue;
            assign(session, lines[i].substring(0, eq), lines[i].substring(eq + 1));
        }
        if ("copy".equals(action)) session.message = copy(world, uuid);
        else if ("paste".equals(action)) session.message = paste(world, uuid, x, y, z, 0, false);
        else if ("save".equals(action)) session.message = save(configDir, uuid);
        else if ("export".equals(action)) session.message = exportSchematic(configDir, world, uuid, session.name);
        return form(uuid);
    }

    public static void name(String uuid, String id) {
        if (structureId(id) != null) session(uuid).name = id;
    }

    public static List<String> schematicNames(File configDir) {
        List<String> names = new ArrayList<String>();
        File dir = new File(new File(configDir, "structures"), "schematics");
        File[] files = dir.listFiles();
        if (files == null) return names;
        for (int i = 0; i < files.length; i++) {
            String filename = files[i].getName();
            if (filename.endsWith(".schematic")) names.add(filename.substring(0, filename.length() - 10));
            else if (filename.endsWith(".schem")) names.add(filename.substring(0, filename.length() - 6));
        }
        return names;
    }

    public static String idOf(String state) {
        if (state == null || state.length() == 0) return "minecraft:air";
        int bracket = state.indexOf('[');
        return bracket < 0 ? state : state.substring(0, bracket);
    }

    public static String propsOf(String state) {
        if (state == null) return "";
        int bracket = state.indexOf('[');
        if (bracket < 0 || !state.endsWith("]")) return "";
        return state.substring(bracket + 1, state.length() - 1);
    }

    public static String turn(String state, int turns, boolean mirror) {
        turns &= 3;
        if (state == null || (!mirror && turns == 0)) return state;
        String props = propsOf(state);
        if (props.length() == 0) return idOf(state);
        String[] parts = props.split(",");
        StringBuilder rebuilt = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0) continue;
            String key = parts[i].substring(0, eq);
            String value = turnValue(key, parts[i].substring(eq + 1), turns, mirror);
            if (rebuilt.length() > 0) rebuilt.append(',');
            rebuilt.append(key).append('=').append(value);
        }
        return idOf(state) + "[" + rebuilt + "]";
    }

    private static void place(RcWorld world, Capture capture, int x, int y, int z, int turns, boolean mirror) {
        turns &= 3;
        for (int lz = 0; lz < capture.length; lz++) {
            for (int ly = 0; ly < capture.height; ly++) {
                for (int lx = 0; lx < capture.width; lx++) {
                    int index = ((lz * capture.height) + ly) * capture.width + lx;
                    int[] rotated = rotate(lx, lz, capture.width, capture.length, turns, mirror);
                    int wx = x + rotated[0];
                    int wy = y + ly;
                    int wz = z + rotated[1];
                    String turned = turn(capture.states[index], turns, mirror);
                    world.setBlock(wx, wy, wz, idOf(turned), propsOf(turned));
                    if (capture.tiles[index] != null) world.putTile(wx, wy, wz, capture.tiles[index]);
                }
            }
        }
    }

    private static int[] rotate(int x, int z, int width, int length, int turns, boolean mirror) {
        if (mirror) x = width - 1 - x;
        int rx = x;
        int rz = z;
        if (turns == 1) { rx = z; rz = width - 1 - x; }
        else if (turns == 2) { rx = width - 1 - x; rz = length - 1 - z; }
        else if (turns == 3) { rx = length - 1 - z; rz = x; }
        return new int[]{rx, rz};
    }

    private static String turnValue(String key, String value, int turns, boolean mirror) {
        if ("facing".equals(key)) return turnFacing(value, turns, mirror);
        if ("axis".equals(key)) return (turns & 1) == 1 && ("x".equals(value) || "z".equals(value)) ? ("x".equals(value) ? "z" : "x") : value;
        if ("hinge".equals(key) && mirror) return "left".equals(value) ? "right" : "right".equals(value) ? "left" : value;
        if ("shape".equals(key) && mirror) return value.replace("left", "\u0000").replace("right", "left").replace("\u0000", "right");
        if ("rotation".equals(key)) {
            try {
                int rot = Integer.parseInt(value);
                if (mirror) rot = (16 - rot) & 15;
                return String.valueOf((rot - turns * 4) & 15);
            } catch (NumberFormatException ignored) {
                return value;
            }
        }
        return value;
    }

    private static String turnFacing(String face, int turns, boolean mirror) {
        int idx = "north".equals(face) ? 0 : "east".equals(face) ? 1 : "south".equals(face) ? 2 : "west".equals(face) ? 3 : -1;
        if (idx < 0) return face;
        if (mirror) {
            if (idx == 1) idx = 3;
            else if (idx == 3) idx = 1;
        }
        idx = (idx - turns) & 3;
        return idx == 0 ? "north" : idx == 1 ? "east" : idx == 2 ? "south" : "west";
    }

    private static Map<String, Object> schematic(Capture capture) {
        int volume = capture.states.length;
        Map<String, String> palette = new LinkedHashMap<String, String>();
        byte[] blocks = new byte[volume];
        byte[] data = new byte[volume];
        byte[] extra = new byte[(volume + 1) / 2];
        List<Object> states = new ArrayList<Object>(volume);
        for (int i = 0; i < volume; i++) states.add("minecraft:air");
        List<Object> tiles = new ArrayList<Object>();
        int next = 1;
        for (int i = 0; i < volume; i++) {
            int sx = i % capture.width;
            int rest = i / capture.width;
            int sy = rest % capture.height;
            int sz = rest / capture.height;
            int schematicIndex = sx + (sy * capture.length + sz) * capture.width;
            String state = capture.states[i] == null ? "minecraft:air" : capture.states[i];
            String id = idOf(state);
            String mapped = null;
            for (Map.Entry<String, String> entry : palette.entrySet()) {
                if (entry.getValue().equals(id)) mapped = entry.getKey();
            }
            if (mapped == null) {
                mapped = String.valueOf(next++);
                palette.put(mapped, id);
            }
            int blockId = Integer.parseInt(mapped);
            states.set(schematicIndex, state);
            if (schematicIndex < blocks.length) {
                blocks[schematicIndex] = (byte) (blockId & 255);
                int nybble = schematicIndex >> 1;
                int high = (blockId >> 8) & 15;
                extra[nybble] = (byte) (extra[nybble] | ((schematicIndex & 1) == 0 ? high : high << 4));
            }
            if (capture.tiles[i] != null) {
                Map<String, Object> tile = new LinkedHashMap<String, Object>();
                tile.put("x", Integer.valueOf(sx));
                tile.put("y", Integer.valueOf(sy));
                tile.put("z", Integer.valueOf(sz));
                tile.put("rc", capture.tiles[i]);
                tiles.add(tile);
            }
        }
        Map<String, Object> mapping = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, String> entry : palette.entrySet()) mapping.put(entry.getKey(), entry.getValue());
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("Materials", "Alpha");
        root.put("Width", Short.valueOf((short) capture.width));
        root.put("Height", Short.valueOf((short) capture.height));
        root.put("Length", Short.valueOf((short) capture.length));
        root.put("Blocks", blocks);
        root.put("Data", data);
        root.put("AddBlocks", extra);
        root.put("SchematicaMapping", mapping);
        root.put("RCStates", states);
        root.put("TileEntities", tiles);
        root.put("Entities", new ArrayList<Object>());
        return root;
    }

    private static Capture fromSchematic(Map<String, Object> root) {
        if (root == null) return null;
        if (root.get("Palette") instanceof Map && root.get("BlockData") instanceof byte[]) return fromSponge(root);
        int width = Nbt.integer(root, "Width", 0);
        int height = Nbt.integer(root, "Height", 0);
        int length = Nbt.integer(root, "Length", 0);
        byte[] blocks = Nbt.bytes(root, "Blocks");
        byte[] data = Nbt.bytes(root, "Data");
        byte[] extra = Nbt.bytes(root, "AddBlocks");
        if (width <= 0 || height <= 0 || length <= 0 || blocks == null) return null;
        int volume = width * height * length;
        if (volume > MAX_VOLUME || blocks.length < volume) return null;
        List<Object> modern = Nbt.list(root.get("RCStates"));
        Map<String, Object> mapping = Nbt.compound(root.get("SchematicaMapping"));
        Capture capture = new Capture();
        capture.width = width;
        capture.height = height;
        capture.length = length;
        capture.states = new String[volume];
        capture.tiles = new String[volume];
        for (int sy = 0; sy < height; sy++) {
            for (int sz = 0; sz < length; sz++) {
                for (int sx = 0; sx < width; sx++) {
                    int schematicIndex = sx + (sy * length + sz) * width;
                    int index = ((sz * height) + sy) * width + sx;
                    if (modern != null && schematicIndex < modern.size() && modern.get(schematicIndex) instanceof String) {
                        capture.states[index] = (String) modern.get(schematicIndex);
                        continue;
                    }
                    int blockId = blocks[schematicIndex] & 255;
                    if (extra != null && extra.length >= (blocks.length + 1) / 2) {
                        int high = (schematicIndex & 1) == 0 ? extra[schematicIndex >> 1] & 15 : (extra[schematicIndex >> 1] >> 4) & 15;
                        blockId |= high << 8;
                    }
                    int meta = data != null && schematicIndex < data.length ? data[schematicIndex] & 15 : 0;
                    String name = mappedName(mapping, blockId);
                    if (name == null) name = legacyName(blockId);
                    if (name == null) name = "minecraft:air";
                    LegacyBlocks.Out out = LegacyBlocks.convert(name, meta, 0, false);
                    capture.states[index] = out.props == null || out.props.length() == 0 ? out.id : out.id + "[" + out.props + "]";
                    if (out.kind == LegacyBlocks.AIR) capture.states[index] = "minecraft:air";
                }
            }
        }
        readTiles(capture, Nbt.list(root.get("TileEntities")));
        return capture;
    }

    @SuppressWarnings("unchecked")
    private static Capture fromSponge(Map<String, Object> root) {
        int width = Nbt.integer(root, "Width", 0);
        int height = Nbt.integer(root, "Height", 0);
        int length = Nbt.integer(root, "Length", 0);
        byte[] packed = Nbt.bytes(root, "BlockData");
        Map<String, Object> palette = Nbt.compound(root.get("Palette"));
        if (width <= 0 || height <= 0 || length <= 0 || packed == null || palette == null) return null;
        int volume = width * height * length;
        if (volume > MAX_VOLUME) return null;
        String[] byId = new String[4096];
        for (Map.Entry<String, Object> entry : palette.entrySet()) {
            if (!(entry.getValue() instanceof Number)) continue;
            int id = ((Number) entry.getValue()).intValue();
            if (id >= 0 && id < byId.length) byId[id] = entry.getKey();
        }
        Capture capture = new Capture();
        capture.width = width;
        capture.height = height;
        capture.length = length;
        capture.states = new String[volume];
        capture.tiles = new String[volume];
        int cursor = 0;
        for (int i = 0; i < volume; i++) {
            int value = 0;
            int shift = 0;
            while (cursor < packed.length && shift <= 28) {
                int bite = packed[cursor++] & 255;
                value |= (bite & 127) << shift;
                if ((bite & 128) == 0) break;
                shift += 7;
            }
            int sx = i % width;
            int rest = i / width;
            int sz = rest % length;
            int sy = rest / length;
            int index = ((sz * height) + sy) * width + sx;
            capture.states[index] = value >= 0 && value < byId.length && byId[value] != null ? byId[value] : "minecraft:air";
        }
        readTiles(capture, Nbt.list(root.get("BlockEntities")));
        return capture;
    }

    private static void readTiles(Capture capture, List<Object> tiles) {
        if (tiles == null) return;
        for (int i = 0; i < tiles.size(); i++) {
            Map<String, Object> tile = Nbt.compound(tiles.get(i));
            if (tile == null) continue;
            String data = Nbt.str(tile, "rc");
            if (data == null) continue;
            int x = Nbt.integer(tile, "x", -1);
            int y = Nbt.integer(tile, "y", -1);
            int z = Nbt.integer(tile, "z", -1);
            if (x < 0 || y < 0 || z < 0 || x >= capture.width || y >= capture.height || z >= capture.length) continue;
            capture.tiles[((z * capture.height) + y) * capture.width + x] = data;
        }
    }

    private static String mappedName(Map<String, Object> mapping, int blockId) {
        if (mapping == null) return null;
        Object value = mapping.get(String.valueOf(blockId));
        if (value instanceof String) return (String) value;
        return null;
    }

    private static String legacyName(int blockId) {
        if (blockId < 0 || blockId >= LEGACY.length) return null;
        return LEGACY[blockId];
    }

    private static Map<String, Object> worldData(Capture capture) {
        int volume = capture.states.length;
        Map<String, String> palette = new LinkedHashMap<String, String>();
        palette.put("minecraft:air", "0");
        List<Object> mapping = new ArrayList<Object>();
        mapping.add("minecraft:air");
        byte[] indices = new byte[volume];
        byte[] metas = new byte[volume];
        List<Object> states = new ArrayList<Object>(volume);
        List<Object> tiles = new ArrayList<Object>();
        for (int i = 0; i < volume; i++) {
            String state = capture.states[i] == null ? "minecraft:air" : capture.states[i];
            states.add(state);
            String id = idOf(state);
            String mapped = palette.get(id);
            if (mapped == null) {
                if (mapping.size() < 256) {
                    mapped = String.valueOf(mapping.size());
                    palette.put(id, mapped);
                    mapping.add(id);
                } else {
                    mapped = "0";
                }
            }
            indices[i] = (byte) Integer.parseInt(mapped);
            if (capture.tiles[i] != null) {
                int x = i % capture.width;
                int rest = i / capture.width;
                int y = rest % capture.height;
                int z = rest / capture.height;
                Map<String, Object> tile = new LinkedHashMap<String, Object>();
                tile.put("x", Integer.valueOf(x));
                tile.put("y", Integer.valueOf(y));
                tile.put("z", Integer.valueOf(z));
                tile.put("data", capture.tiles[i]);
                tiles.add(tile);
            }
        }
        Map<String, Object> blockBytes = new LinkedHashMap<String, Object>();
        blockBytes.put("blockBytes", indices);
        Map<String, Object> blocks = new LinkedHashMap<String, Object>();
        blocks.put("width", Integer.valueOf(capture.width));
        blocks.put("height", Integer.valueOf(capture.height));
        blocks.put("length", Integer.valueOf(capture.length));
        blocks.put("mapping", mapping);
        blocks.put("blocks", blockBytes);
        blocks.put("metadata", metas);
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("blockCollection", blocks);
        root.put("rcStates", states);
        root.put("rcTiles", tiles);
        return root;
    }

    private static String structureJson(Session session) {
        StringBuilder json = new StringBuilder();
        json.append("{\"version\":3,\"rotatable\":").append(session.rotatable);
        json.append(",\"mirrorable\":").append(session.mirrorable);
        json.append(",\"metadata\":{\"authors\":\"").append(esc(session.author)).append("\"}");
        if (session.generating) {
            json.append(",\"generationInfos\":[{\"type\":\"natural\",\"generationInfo\":{");
            json.append("\"generationCategory\":\"").append(esc(session.category)).append("\"");
            json.append(",\"generationWeight\":").append(session.weight);
            json.append(",\"generationY\":{\"selectionMode\":\"").append(esc(session.yMode)).append("\"}");
            json.append(",\"biomeWeightsPreset\":\"").append(esc(session.biome)).append("\"");
            json.append(",\"dimensionWeightsPreset\":\"").append(esc(session.dimension)).append("\"}}]");
        }
        json.append(",\"blockTransformers\":[").append(transformerJson(session.transformers)).append("]}");
        return json.toString();
    }

    private static String transformerJson(String text) {
        if (text == null || text.trim().length() == 0) return "";
        StringBuilder json = new StringBuilder();
        String[] parts = text.split(";");
        for (int i = 0; i < parts.length; i++) {
            String[] fields = parts[i].split("\\|");
            if (fields.length < 2 || fields[0].trim().length() == 0) continue;
            if (json.length() > 0) json.append(',');
            String type = fields[0].trim();
            json.append("{\"type\":\"").append(esc(type)).append("\",\"source\":\"").append(esc(fields[1].trim())).append("\"");
            if ("natural".equals(type) || "naturalAir".equals(type)) {
                json.append(",\"naturalExpansionDistance\":").append(num(fields, 2, "naturalAir".equals(type) ? 4 : 4));
                json.append(",\"naturalExpansionRandomization\":").append(num(fields, 3, "naturalAir".equals(type) ? 10 : 6));
            } else if ("ruins".equals(type)) {
                json.append(",\"minDecay\":").append(num(fields, 2, 0));
                json.append(",\"maxDecay\":").append(num(fields, 3, 0.9));
                json.append(",\"decayChaos\":").append(num(fields, 4, 0.3));
                json.append(",\"decayValueDensity\":").append(num(fields, 5, 0.04));
                json.append(",\"blockErosion\":").append(num(fields, 6, 0));
                json.append(",\"vineGrowth\":").append(num(fields, 7, 0));
                json.append(",\"decayDirection\":\"").append(esc(fields.length > 8 ? fields[8].trim() : "DOWN")).append("\"");
            }
            json.append('}');
        }
        return json.toString();
    }

    private static String num(String[] fields, int index, double fallback) {
        if (index >= fields.length) return String.valueOf(fallback);
        try {
            return String.valueOf(Double.parseDouble(fields[index].trim()));
        } catch (NumberFormatException ex) {
            return String.valueOf(fallback);
        }
    }

    private static void assign(Session session, String key, String value) {
        if ("name".equals(key) && structureId(value) != null) session.name = value;
        else if ("author".equals(key)) session.author = value;
        else if ("rot".equals(key)) session.rotatable = flag(value);
        else if ("mir".equals(key)) session.mirrorable = flag(value);
        else if ("gen".equals(key)) session.generating = flag(value);
        else if ("cat".equals(key) && value.length() > 0) session.category = value;
        else if ("weight".equals(key)) {
            try { session.weight = Double.parseDouble(value); } catch (NumberFormatException ignored) { /* keep */ }
        } else if ("ymode".equals(key) && value.length() > 0) session.yMode = value;
        else if ("biome".equals(key) && value.length() > 0) session.biome = value;
        else if ("dim".equals(key) && value.length() > 0) session.dimension = value;
        else if ("tf".equals(key)) session.transformers = value;
    }

    private static boolean flag(String value) {
        return "1".equals(value) || "true".equalsIgnoreCase(value);
    }

    private static String describe(Session session) {
        if (!session.has1 || !session.has2) {
            String one = session.has1 ? session.x1 + " " + session.y1 + " " + session.z1 : "—";
            String two = session.has2 ? session.x2 + " " + session.y2 + " " + session.z2 : "—";
            return "Sélection " + one + " -> " + two;
        }
        int width = Math.abs(session.x2 - session.x1) + 1;
        int height = Math.abs(session.y2 - session.y1) + 1;
        int length = Math.abs(session.z2 - session.z1) + 1;
        return "Sélection " + session.x1 + " " + session.y1 + " " + session.z1 + " -> " + session.x2 + " " + session.y2 + " " + session.z2 + " (" + width + "x" + height + "x" + length + ")";
    }

    private static void line(StringBuilder text, String key, String value) {
        text.append(key).append('=').append(value == null ? "" : value.replace("\n", " ")).append('\n');
    }

    private static String esc(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String structureId(String id) {
        if (id == null) return null;
        id = id.trim();
        if (!id.matches("[A-Za-z0-9_\\-.]{1,64}")) return null;
        return id;
    }

    private static String fileName(String name) {
        if (name == null) return null;
        name = name.trim();
        if (name.endsWith(".schematic")) name = name.substring(0, name.length() - 10);
        if (name.endsWith(".schem")) name = name.substring(0, name.length() - 6);
        if (name.indexOf("..") >= 0 || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) return null;
        if (!name.matches("[A-Za-z0-9_\\-. ]{1,64}")) return null;
        return name;
    }

    private static byte[] readFile(File file) throws Exception {
        FileInputStream in = new FileInputStream(file);
        try {
            byte[] data = new byte[(int) file.length()];
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) break;
                off += n;
            }
            return data;
        } finally {
            in.close();
        }
    }

    private static final String[] LEGACY = new String[256];

    static {
        LEGACY[0] = "minecraft:air";
        LEGACY[1] = "minecraft:stone";
        LEGACY[2] = "minecraft:grass";
        LEGACY[3] = "minecraft:dirt";
        LEGACY[4] = "minecraft:cobblestone";
        LEGACY[5] = "minecraft:planks";
        LEGACY[7] = "minecraft:bedrock";
        LEGACY[8] = "minecraft:water";
        LEGACY[9] = "minecraft:water";
        LEGACY[10] = "minecraft:lava";
        LEGACY[11] = "minecraft:lava";
        LEGACY[12] = "minecraft:sand";
        LEGACY[13] = "minecraft:gravel";
        LEGACY[17] = "minecraft:log";
        LEGACY[18] = "minecraft:leaves";
        LEGACY[20] = "minecraft:glass";
        LEGACY[24] = "minecraft:sandstone";
        LEGACY[35] = "minecraft:wool";
        LEGACY[41] = "minecraft:gold_block";
        LEGACY[42] = "minecraft:iron_block";
        LEGACY[45] = "minecraft:brick_block";
        LEGACY[47] = "minecraft:bookshelf";
        LEGACY[48] = "minecraft:mossy_cobblestone";
        LEGACY[49] = "minecraft:obsidian";
        LEGACY[50] = "minecraft:torch";
        LEGACY[53] = "minecraft:oak_stairs";
        LEGACY[54] = "minecraft:chest";
        LEGACY[58] = "minecraft:crafting_table";
        LEGACY[61] = "minecraft:furnace";
        LEGACY[65] = "minecraft:ladder";
        LEGACY[67] = "minecraft:stone_stairs";
        LEGACY[79] = "minecraft:ice";
        LEGACY[85] = "minecraft:fence";
        LEGACY[87] = "minecraft:netherrack";
        LEGACY[88] = "minecraft:soul_sand";
        LEGACY[89] = "minecraft:glowstone";
        LEGACY[98] = "minecraft:stonebrick";
        LEGACY[112] = "minecraft:nether_brick";
        LEGACY[121] = "minecraft:end_stone";
        LEGACY[155] = "minecraft:quartz_block";
        LEGACY[159] = "minecraft:stained_hardened_clay";
        LEGACY[172] = "minecraft:hardened_clay";
    }

    private static final class Capture {
        int width;
        int height;
        int length;
        String[] states;
        String[] tiles;
    }

    public static final class Session {
        public int x1, y1, z1, x2, y2, z2;
        public boolean has1, has2;
        public String name = "nouvelle_structure";
        public String author = "";
        public boolean rotatable = true;
        public boolean mirrorable;
        public boolean generating;
        public String category = "decoration";
        public double weight = 1;
        public String yMode = "surface";
        public String biome = "overworld";
        public String dimension = "overworld";
        public String transformers = "";
        public String message = "";
        Capture clipboard;
    }
}
