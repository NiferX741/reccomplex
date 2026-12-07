package ivorius.reccomplex;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Biome and dimension categories used by the 1.7.10 structure rules. */
public final class WorldKinds {
    private WorldKinds() {}

    public static Set<String> biomes(String path) {
        String name = path == null ? "" : path.toLowerCase(Locale.ROOT);
        Set<String> types = new HashSet<String>();
        if (name.contains("ocean")) {
            types.add("OCEAN");
            types.add("WATER");
        }
        if (name.contains("river")) {
            types.add("RIVER");
            types.add("WATER");
        }
        if (name.contains("beach") || name.contains("shore")) types.add("BEACH");
        if (name.contains("desert")) {
            types.add("SANDY");
            types.add("HOT");
        }
        if (name.contains("badlands") || name.contains("mesa")) {
            types.add("MESA");
            types.add("SANDY");
            types.add("WASTELAND");
            types.add("HOT");
        }
        if (name.contains("jungle")) {
            types.add("JUNGLE");
            types.add("HOT");
        }
        if (name.contains("savanna")) {
            types.add("SAVANNA");
            types.add("PLAINS");
            types.add("HOT");
        }
        if (name.contains("swamp")) types.add("SWAMP");
        if (name.contains("mushroom")) types.add("MUSHROOM");
        if (name.contains("nether") || name.contains("hell") || name.contains("soul") || name.contains("basalt")
                || name.contains("crimson") || name.contains("warped")) {
            types.add("NETHER");
        }
        if (name.contains("end")) types.add("END");
        if (name.contains("plains") || name.contains("meadow")) types.add("PLAINS");
        if (name.contains("forest") || name.contains("taiga") || name.contains("grove") || name.contains("wood")) types.add("FOREST");
        if (name.contains("mountain") || name.contains("peak") || name.contains("hill") || name.contains("stony")) {
            types.add("MOUNTAIN");
            types.add("HILLS");
        }
        if (name.contains("snow") || name.contains("ice") || name.contains("frozen")) {
            types.add("SNOWY");
            types.add("COLD");
        }
        if (name.contains("taiga") || name.contains("grove")) types.add("COLD");
        if (types.isEmpty()) types.add("PLAINS");
        return types;
    }

    public static Set<String> dimension(String path) {
        String name = path == null ? "" : path.toLowerCase(Locale.ROOT);
        Set<String> types = new HashSet<String>();
        if (name.contains("nether")) {
            types.add("HELL");
            types.add("TOP_LIMIT");
            types.add("BOTTOM_LIMIT");
        } else if (name.contains("end")) {
            types.add("ENDER");
            types.add("NO_TOP_LIMIT");
            types.add("NO_BOTTOM_LIMIT");
        } else {
            types.add("EARTH");
            types.add("NO_TOP_LIMIT");
            types.add("BOTTOM_LIMIT");
            types.add("INFINITE");
        }
        return types;
    }

    public static String group(String path) {
        String name = path == null ? "" : path.toLowerCase(Locale.ROOT);
        if (name.contains("nether")) return "nether";
        if (name.contains("end")) return "the_end";
        return "overworld";
    }

    public static String surface(String dimension, String biome) {
        if ("nether".equals(dimension)) return "minecraft:netherrack";
        if ("the_end".equals(dimension)) return "minecraft:end_stone";
        String name = biome == null ? "" : biome.toLowerCase(Locale.ROOT);
        if (name.contains("desert") || name.contains("beach") || name.contains("badlands")) return "minecraft:sand";
        if (name.contains("mushroom")) return "minecraft:mycelium";
        return "minecraft:grass_block";
    }

    public static String filler(String dimension, String biome) {
        if ("nether".equals(dimension)) return "minecraft:netherrack";
        if ("the_end".equals(dimension)) return "minecraft:end_stone";
        String name = biome == null ? "" : biome.toLowerCase(Locale.ROOT);
        if (name.contains("desert") || name.contains("beach") || name.contains("badlands")) return "minecraft:sand";
        return "minecraft:dirt";
    }

    public static String stone(String dimension) {
        if ("nether".equals(dimension)) return "minecraft:netherrack";
        if ("the_end".equals(dimension)) return "minecraft:end_stone";
        return "minecraft:stone";
    }
}
