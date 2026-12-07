package ivorius.reccomplex;

/**
 * Maps Minecraft 1.7.10 block ids and metadata onto modern block ids and properties.
 * Rotation follows the structure: counter-clockwise around Y, in quarter turns.
 */
public final class LegacyBlocks {
    public static final int PLACE = 0;
    public static final int AIR = 1;
    public static final int SKIP = 2;
    public static final int NATURAL = 3;

    private static final String[] COLOR = {
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"
    };
    private static final String[] WOOD = {"oak", "spruce", "birch", "jungle", "acacia", "dark_oak"};
    private static final int[] STAIR_TURN = {3, 2, 0, 1};

    private LegacyBlocks() {}

    public static final class Out {
        public final int kind;
        public final String id;
        public final String props;

        public Out(int kind, String id, String props) {
            this.kind = kind;
            this.id = id;
            this.props = props == null ? "" : props;
        }

        public static Out place(String id, String props) {
            return new Out(PLACE, id, props);
        }

        public static Out place(String id) {
            return new Out(PLACE, id, "");
        }
    }

    public static Out convert(String id, int meta, int turns, boolean mirror) {
        meta &= 15;
        if (id == null) return new Out(SKIP, null, "");
        if ("minecraft:air".equals(id)) return new Out(AIR, "minecraft:air", "");
        if ("reccomplex:naturalFloor".equals(id)) return new Out(NATURAL, id, "");
        // generic_space is also saved under its 1.7 name, negativeSpace. Metadata 0 leaves the
        // world block alone; metadata 1 is a natural-air marker. generic_solid metadata 0 becomes
        // the local ground, metadata 1 becomes air.
        if ("reccomplex:negativeSpace".equals(id) || "reccomplex:generic_space".equals(id)) {
            return meta == 1 ? new Out(AIR, "minecraft:air", "") : new Out(SKIP, id, "");
        }
        if ("reccomplex:generic_solid".equals(id) || "reccomplex:genericSolid".equals(id)) {
            return meta == 1 ? new Out(AIR, "minecraft:air", "") : new Out(NATURAL, id, "");
        }
        if (id.startsWith("reccomplex:")) return new Out(SKIP, id, "");

        if (id.endsWith("_stairs") || "minecraft:stone_stairs".equals(id)) {
            return stairs(stairBlock(id), meta, turns, mirror);
        }
        if ("minecraft:log".equals(id)) return log(meta, turns);
        if ("minecraft:leaves".equals(id)) return leaves(meta);
        if ("minecraft:planks".equals(id)) return Out.place("minecraft:" + wood(meta) + "_planks");
        if ("minecraft:stone".equals(id)) return Out.place(stone(meta));
        if ("minecraft:dirt".equals(id)) return Out.place(meta == 1 ? "minecraft:coarse_dirt" : meta == 2 ? "minecraft:podzol" : "minecraft:dirt");
        if ("minecraft:grass".equals(id)) return Out.place("minecraft:grass_block", "snowy=false");
        if ("minecraft:sand".equals(id)) return Out.place(meta == 1 ? "minecraft:red_sand" : "minecraft:sand");
        if ("minecraft:sandstone".equals(id)) return Out.place(meta == 1 ? "minecraft:chiseled_sandstone" : meta == 2 ? "minecraft:cut_sandstone" : "minecraft:sandstone");
        if ("minecraft:stonebrick".equals(id)) return Out.place(stonebrick(meta));
        if ("minecraft:quartz_block".equals(id)) return quartz(meta, turns);
        if ("minecraft:wool".equals(id)) return Out.place("minecraft:" + color(meta) + "_wool");
        if ("minecraft:carpet".equals(id)) return Out.place("minecraft:" + color(meta) + "_carpet");
        if ("minecraft:stained_hardened_clay".equals(id)) return Out.place("minecraft:" + color(meta) + "_terracotta");
        if ("minecraft:hardened_clay".equals(id)) return Out.place("minecraft:terracotta");
        if ("minecraft:stained_glass".equals(id)) return Out.place("minecraft:" + color(meta) + "_stained_glass");
        if ("minecraft:stained_glass_pane".equals(id)) return Out.place("minecraft:" + color(meta) + "_stained_glass_pane");
        if ("minecraft:stone_slab".equals(id)) return slab(stoneSlab(meta & 7), meta);
        if ("minecraft:wooden_slab".equals(id)) return slab("minecraft:" + wood(meta) + "_slab", meta);
        if ("minecraft:double_stone_slab".equals(id)) return Out.place(doubleStone(meta & 7));
        if ("minecraft:double_wooden_slab".equals(id)) return Out.place("minecraft:" + wood(meta) + "_planks");
        if ("minecraft:monster_egg".equals(id)) return Out.place(infested(meta));
        if ("minecraft:sapling".equals(id)) return Out.place("minecraft:" + wood(meta) + "_sapling", "stage=" + ((meta & 8) != 0 ? "1" : "0"));
        if ("minecraft:tallgrass".equals(id)) return Out.place(meta <= 0 ? "minecraft:dead_bush" : meta == 2 ? "minecraft:fern" : "minecraft:grass");
        if ("minecraft:double_plant".equals(id)) return doublePlant(meta);
        if ("minecraft:red_flower".equals(id)) return Out.place(flower(meta));
        if ("minecraft:yellow_flower".equals(id)) return Out.place("minecraft:dandelion");
        if ("minecraft:torch".equals(id)) return torch("minecraft:torch", "minecraft:wall_torch", meta, turns, mirror);
        if ("minecraft:redstone_torch".equals(id)) return torch("minecraft:redstone_torch", "minecraft:redstone_wall_torch", meta, turns, mirror);
        if ("minecraft:ladder".equals(id) || "minecraft:wall_sign".equals(id) || "minecraft:chest".equals(id)
                || "minecraft:trapped_chest".equals(id) || "minecraft:furnace".equals(id) || "minecraft:lit_furnace".equals(id)
                || "minecraft:dropper".equals(id) || "minecraft:dispenser".equals(id)) {
            return facingBlock(modernFacingBlock(id), meta, turns, mirror);
        }
        if ("minecraft:wooden_door".equals(id)) return door(meta, turns, mirror);
        if ("minecraft:bed".equals(id)) return bed(meta, turns, mirror);
        if ("minecraft:fence_gate".equals(id)) return gate(meta, turns, mirror);
        if ("minecraft:trapdoor".equals(id)) return trapdoor(meta, turns, mirror);
        if ("minecraft:stone_button".equals(id) || "minecraft:wooden_button".equals(id)) return button(id, meta, turns, mirror);
        if ("minecraft:lever".equals(id)) return lever(meta, turns, mirror);
        if ("minecraft:vine".equals(id)) return vine(meta, turns, mirror);
        if ("minecraft:rail".equals(id)) return rail(meta, turns, mirror);
        if ("minecraft:piston".equals(id)) return piston(meta, turns, mirror);
        if ("minecraft:piston_head".equals(id)) return pistonHead(meta, turns, mirror);
        if ("minecraft:skull".equals(id)) return Out.place("minecraft:skeleton_skull", "rotation=0");
        if ("minecraft:water".equals(id) || "minecraft:lava".equals(id)) return fluid(id, meta);
        if ("minecraft:snow_layer".equals(id)) return Out.place("minecraft:snow", "layers=" + Math.max(1, Math.min(8, (meta & 7) + 1)));
        if ("minecraft:cauldron".equals(id)) return Out.place("minecraft:cauldron", "level=" + Math.max(0, Math.min(3, meta)));
        if ("minecraft:wheat".equals(id)) return Out.place("minecraft:wheat", "age=" + Math.min(7, meta));
        if ("minecraft:farmland".equals(id)) return Out.place("minecraft:farmland", "moisture=" + Math.min(7, meta));
        if ("minecraft:redstone_wire".equals(id)) return Out.place("minecraft:redstone_wire", "power=" + Math.min(15, meta));
        if ("minecraft:red_mushroom_block".equals(id)) return mushroom("minecraft:red_mushroom_block", meta);
        if ("minecraft:brown_mushroom_block".equals(id)) return mushroom("minecraft:brown_mushroom_block", meta);
        if ("minecraft:cobblestone_wall".equals(id)) return Out.place(meta == 1 ? "minecraft:mossy_cobblestone_wall" : "minecraft:cobblestone_wall");
        if ("minecraft:anvil".equals(id)) return anvil(meta, turns, mirror);
        if ("minecraft:tripwire_hook".equals(id)) return tripwireHook(meta, turns, mirror);
        if ("minecraft:tripwire".equals(id)) return Out.place("minecraft:tripwire", "powered=" + ((meta & 1) != 0) + ",disarmed=" + ((meta & 4) != 0) + ",attached=" + ((meta & 4) != 0));
        if ("minecraft:reeds".equals(id)) return Out.place("minecraft:sugar_cane");
        if ("minecraft:web".equals(id)) return Out.place("minecraft:cobweb");
        if ("minecraft:mob_spawner".equals(id)) return Out.place("minecraft:spawner");
        if ("minecraft:waterlily".equals(id)) return Out.place("minecraft:lily_pad");
        if ("minecraft:brick_block".equals(id)) return Out.place("minecraft:bricks");
        if ("minecraft:nether_brick".equals(id)) return Out.place("minecraft:nether_bricks");
        if ("minecraft:fence".equals(id)) return Out.place("minecraft:oak_fence");
        if ("minecraft:nether_brick_fence".equals(id)) return Out.place("minecraft:nether_brick_fence");
        if ("minecraft:wooden_pressure_plate".equals(id)) return Out.place("minecraft:oak_pressure_plate");
        if ("minecraft:stone_pressure_plate".equals(id)) return Out.place("minecraft:stone_pressure_plate");
        if ("minecraft:lit_redstone_lamp".equals(id)) return Out.place("minecraft:redstone_lamp", "lit=true");
        if ("minecraft:redstone_lamp".equals(id)) return Out.place("minecraft:redstone_lamp", "lit=false");
        String plain = plain(id);
        if (plain != null) return Out.place(plain);
        if (id.indexOf(':') > 0 && !id.startsWith("reccomplex:")) return Out.place(id);
        return new Out(SKIP, id, "");
    }

    private static String plain(String id) {
        if ("minecraft:stone".equals(id)) return "minecraft:stone";
        if ("minecraft:cobblestone".equals(id)) return "minecraft:cobblestone";
        if ("minecraft:mossy_cobblestone".equals(id)) return "minecraft:mossy_cobblestone";
        if ("minecraft:obsidian".equals(id)) return "minecraft:obsidian";
        if ("minecraft:netherrack".equals(id)) return "minecraft:netherrack";
        if ("minecraft:soul_sand".equals(id)) return "minecraft:soul_sand";
        if ("minecraft:glowstone".equals(id)) return "minecraft:glowstone";
        if ("minecraft:glass".equals(id)) return "minecraft:glass";
        if ("minecraft:glass_pane".equals(id)) return "minecraft:glass_pane";
        if ("minecraft:iron_bars".equals(id)) return "minecraft:iron_bars";
        if ("minecraft:gravel".equals(id)) return "minecraft:gravel";
        if ("minecraft:coal_ore".equals(id)) return "minecraft:coal_ore";
        if ("minecraft:iron_ore".equals(id)) return "minecraft:iron_ore";
        if ("minecraft:redstone_ore".equals(id)) return "minecraft:redstone_ore";
        if ("minecraft:coal_block".equals(id)) return "minecraft:coal_block";
        if ("minecraft:redstone_block".equals(id)) return "minecraft:redstone_block";
        if ("minecraft:crafting_table".equals(id)) return "minecraft:crafting_table";
        if ("minecraft:bookshelf".equals(id)) return "minecraft:bookshelf";
        if ("minecraft:tnt".equals(id)) return "minecraft:tnt";
        if ("minecraft:fire".equals(id)) return "minecraft:fire";
        if ("minecraft:flower_pot".equals(id)) return "minecraft:flower_pot";
        if ("minecraft:end_stone".equals(id)) return "minecraft:end_stone";
        if ("minecraft:jukebox".equals(id)) return "minecraft:jukebox";
        if ("minecraft:brewing_stand".equals(id)) return "minecraft:brewing_stand";
        if ("minecraft:deadbush".equals(id)) return "minecraft:dead_bush";
        if ("minecraft:brown_mushroom".equals(id)) return "minecraft:brown_mushroom";
        if ("minecraft:red_mushroom".equals(id)) return "minecraft:red_mushroom";
        if ("minecraft:bedrock".equals(id)) return "minecraft:bedrock";
        return null;
    }

    private static Out stairs(String block, int meta, int turns, boolean mirror) {
        int facing = meta & 3;
        if (mirror) {
            if (facing == 0) facing = 1;
            else if (facing == 1) facing = 0;
        }
        for (int i = 0; i < turns; i++) facing = STAIR_TURN[facing];
        String face = facing == 0 ? "east" : facing == 1 ? "west" : facing == 2 ? "south" : "north";
        return Out.place(block, "facing=" + face + ",half=" + ((meta & 4) != 0 ? "top" : "bottom") + ",shape=straight");
    }

    private static String stairBlock(String id) {
        if ("minecraft:stone_stairs".equals(id)) return "minecraft:cobblestone_stairs";
        if ("minecraft:oak_stairs".equals(id)) return "minecraft:oak_stairs";
        if ("minecraft:spruce_stairs".equals(id)) return "minecraft:spruce_stairs";
        if ("minecraft:birch_stairs".equals(id)) return "minecraft:birch_stairs";
        if ("minecraft:jungle_stairs".equals(id)) return "minecraft:jungle_stairs";
        if ("minecraft:acacia_stairs".equals(id)) return "minecraft:acacia_stairs";
        if ("minecraft:sandstone_stairs".equals(id)) return "minecraft:sandstone_stairs";
        if ("minecraft:stone_brick_stairs".equals(id)) return "minecraft:stone_brick_stairs";
        if ("minecraft:nether_brick_stairs".equals(id)) return "minecraft:nether_brick_stairs";
        if ("minecraft:quartz_stairs".equals(id)) return "minecraft:quartz_stairs";
        if ("minecraft:brick_stairs".equals(id)) return "minecraft:brick_stairs";
        return "minecraft:oak_stairs";
    }

    private static Out log(int meta, int turns) {
        int type = meta & 3;
        int axis = meta & 12;
        boolean bark = axis == 12;
        if (bark) axis = 0;
        axis = rotateAxis(axis, turns);
        String ax = axis == 4 ? "x" : axis == 8 ? "z" : "y";
        String block = "minecraft:" + WOOD[type] + (bark ? "_wood" : "_log");
        return Out.place(block, "axis=" + ax);
    }

    private static int rotateAxis(int axis, int turns) {
        for (int i = 0; i < turns; i++) {
            if (axis == 4) axis = 8;
            else if (axis == 8) axis = 4;
        }
        return axis;
    }

    private static Out leaves(int meta) {
        int type = meta & 3;
        String wood = type == 1 ? "spruce" : type == 2 ? "birch" : type == 3 ? "jungle" : "oak";
        return Out.place("minecraft:" + wood + "_leaves", "persistent=true,distance=1");
    }

    private static Out quartz(int meta, int turns) {
        if (meta == 1) return Out.place("minecraft:chiseled_quartz_block");
        if (meta >= 2) {
            int axis = meta == 3 ? 4 : meta == 4 ? 8 : 0;
            axis = rotateAxis(axis, turns);
            String ax = axis == 4 ? "x" : axis == 8 ? "z" : "y";
            return Out.place("minecraft:quartz_pillar", "axis=" + ax);
        }
        return Out.place("minecraft:quartz_block");
    }

    private static Out slab(String block, int meta) {
        return Out.place(block, "type=" + ((meta & 8) != 0 ? "top" : "bottom") + ",waterlogged=false");
    }

    private static String stoneSlab(int meta) {
        switch (meta) {
            case 1: return "minecraft:sandstone_slab";
            case 2: return "minecraft:petrified_oak_slab";
            case 3: return "minecraft:cobblestone_slab";
            case 4: return "minecraft:brick_slab";
            case 5: return "minecraft:stone_brick_slab";
            case 6: return "minecraft:nether_brick_slab";
            case 7: return "minecraft:quartz_slab";
            default: return "minecraft:smooth_stone_slab";
        }
    }

    private static String doubleStone(int meta) {
        switch (meta) {
            case 1: return "minecraft:sandstone";
            case 2: return "minecraft:oak_planks";
            case 3: return "minecraft:cobblestone";
            case 4: return "minecraft:bricks";
            case 5: return "minecraft:stone_bricks";
            case 6: return "minecraft:nether_bricks";
            case 7: return "minecraft:quartz_block";
            default: return "minecraft:smooth_stone";
        }
    }

    private static String stone(int meta) {
        switch (meta) {
            case 1: return "minecraft:granite";
            case 2: return "minecraft:polished_granite";
            case 3: return "minecraft:diorite";
            case 4: return "minecraft:polished_diorite";
            case 5: return "minecraft:andesite";
            case 6: return "minecraft:polished_andesite";
            default: return "minecraft:stone";
        }
    }

    private static String stonebrick(int meta) {
        switch (meta & 3) {
            case 1: return "minecraft:mossy_stone_bricks";
            case 2: return "minecraft:cracked_stone_bricks";
            case 3: return "minecraft:chiseled_stone_bricks";
            default: return "minecraft:stone_bricks";
        }
    }

    private static String infested(int meta) {
        switch (meta & 7) {
            case 1: return "minecraft:infested_cobblestone";
            case 2: return "minecraft:infested_stone_bricks";
            case 3: return "minecraft:infested_mossy_stone_bricks";
            case 4: return "minecraft:infested_cracked_stone_bricks";
            case 5: return "minecraft:infested_chiseled_stone_bricks";
            default: return "minecraft:infested_stone";
        }
    }

    private static Out doublePlant(int meta) {
        boolean upper = meta >= 8;
        int type = meta & 7;
        String block;
        switch (type) {
            case 1: block = "minecraft:lilac"; break;
            case 2: block = "minecraft:tall_grass"; break;
            case 3: block = "minecraft:large_fern"; break;
            case 4: block = "minecraft:rose_bush"; break;
            case 5: block = "minecraft:peony"; break;
            default: block = "minecraft:sunflower"; break;
        }
        return Out.place(block, "half=" + (upper ? "upper" : "lower"));
    }

    private static String flower(int meta) {
        switch (meta) {
            case 1: return "minecraft:blue_orchid";
            case 2: return "minecraft:allium";
            case 3: return "minecraft:azure_bluet";
            case 4: return "minecraft:red_tulip";
            case 5: return "minecraft:orange_tulip";
            case 6: return "minecraft:white_tulip";
            case 7: return "minecraft:pink_tulip";
            case 8: return "minecraft:oxeye_daisy";
            default: return "minecraft:poppy";
        }
    }

    private static Out torch(String stand, String wall, int meta, int turns, boolean mirror) {
        int f = meta;
        if (f == 5 || f == 0) return Out.place(stand);
        if (mirror) {
            if (f == 1) f = 2;
            else if (f == 2) f = 1;
        }
        for (int i = 0; i < turns; i++) f = turnWall(f);
        String face = f == 1 ? "east" : f == 2 ? "west" : f == 3 ? "south" : "north";
        return Out.place(wall, "facing=" + face);
    }

    private static String modernFacingBlock(String id) {
        if ("minecraft:ladder".equals(id)) return "minecraft:ladder";
        if ("minecraft:wall_sign".equals(id)) return "minecraft:oak_wall_sign";
        if ("minecraft:trapped_chest".equals(id)) return "minecraft:trapped_chest";
        if ("minecraft:furnace".equals(id) || "minecraft:lit_furnace".equals(id)) return "minecraft:furnace";
        if ("minecraft:dropper".equals(id)) return "minecraft:dropper";
        if ("minecraft:dispenser".equals(id)) return "minecraft:dispenser";
        return "minecraft:chest";
    }

    private static Out facingBlock(String block, int meta, int turns, boolean mirror) {
        int f = rotChest(meta, turns, mirror);
        String props = "facing=" + chestName(f);
        if ("minecraft:furnace".equals(block)) props += ",lit=false";
        if (block.endsWith("chest")) props += ",type=single,waterlogged=false";
        return Out.place(block, props);
    }

    private static int rotChest(int meta, int turns, boolean mirror) {
        int f = meta;
        if (mirror) {
            if (f == 4) f = 5;
            else if (f == 5) f = 4;
        }
        for (int i = 0; i < turns; i++) {
            if (f == 2) f = 4;
            else if (f == 4) f = 3;
            else if (f == 3) f = 5;
            else if (f == 5) f = 2;
        }
        return f;
    }

    private static String chestName(int f) {
        if (f == 3) return "south";
        if (f == 4) return "west";
        if (f == 5) return "east";
        return "north";
    }

    private static Out door(int meta, int turns, boolean mirror) {
        boolean upper = meta >= 8;
        if (upper) {
            String hinge = (meta & 1) != 0 ? "right" : "left";
            return Out.place("minecraft:oak_door", "half=upper,hinge=" + hinge + ",facing=north,open=false");
        }
        int f = meta & 3;
        if (mirror) {
            if (f == 0) f = 2;
            else if (f == 2) f = 0;
        }
        f = (f - turns) & 3;
        String face = f == 0 ? "east" : f == 1 ? "south" : f == 2 ? "west" : "north";
        boolean open = (meta & 4) != 0;
        return Out.place("minecraft:oak_door", "half=lower,hinge=left,facing=" + face + ",open=" + open);
    }

    private static Out bed(int meta, int turns, boolean mirror) {
        int f = rotBed(meta & 3, turns, mirror);
        String face = bedName(f);
        String part = (meta & 8) != 0 ? "head" : "foot";
        return Out.place("minecraft:red_bed", "facing=" + face + ",part=" + part + ",occupied=false");
    }

    private static Out gate(int meta, int turns, boolean mirror) {
        int f = rotBed(meta & 3, turns, mirror);
        boolean open = (meta & 4) != 0;
        return Out.place("minecraft:oak_fence_gate", "facing=" + bedName(f) + ",open=" + open + ",in_wall=false,powered=false");
    }

    private static int rotBed(int f, int turns, boolean mirror) {
        if (mirror) {
            if (f == 1) f = 3;
            else if (f == 3) f = 1;
        }
        return (f - turns) & 3;
    }

    private static String bedName(int f) {
        if (f == 0) return "south";
        if (f == 1) return "west";
        if (f == 2) return "north";
        return "east";
    }

    private static Out trapdoor(int meta, int turns, boolean mirror) {
        int f = meta & 3;
        if (mirror) {
            if (f == 2) f = 3;
            else if (f == 3) f = 2;
        }
        for (int i = 0; i < turns; i++) {
            if (f == 0) f = 2;
            else if (f == 2) f = 1;
            else if (f == 1) f = 3;
            else f = 0;
        }
        String face = f == 0 ? "south" : f == 1 ? "north" : f == 2 ? "east" : "west";
        return Out.place("minecraft:oak_trapdoor", "facing=" + face + ",half=" + ((meta & 8) != 0 ? "top" : "bottom")
                + ",open=" + ((meta & 4) != 0) + ",powered=false,waterlogged=false");
    }

    private static Out button(String id, int meta, int turns, boolean mirror) {
        String block = "minecraft:wooden_button".equals(id) ? "minecraft:oak_button" : "minecraft:stone_button";
        int f = meta & 7;
        String face = "wall";
        String facing = "north";
        if (f == 0) { face = "ceiling"; facing = "east"; }
        else if (f == 5) { face = "floor"; facing = "north"; }
        else {
            if (mirror) {
                if (f == 1) f = 2;
                else if (f == 2) f = 1;
            }
            for (int i = 0; i < turns; i++) f = turnWall(f);
            facing = f == 1 ? "east" : f == 2 ? "west" : f == 3 ? "south" : "north";
        }
        return Out.place(block, "face=" + face + ",facing=" + facing + ",powered=false");
    }

    private static Out lever(int meta, int turns, boolean mirror) {
        boolean powered = (meta & 8) != 0;
        int f = meta & 7;
        String face = "wall";
        String facing = "north";
        if (f == 0 || f == 7) { face = f == 0 ? "ceiling" : "floor"; facing = "east"; }
        else if (f == 5 || f == 6) { face = f == 5 ? "floor" : "ceiling"; facing = "south"; }
        else {
            if (mirror && (f == 1 || f == 2)) f = f == 1 ? 2 : 1;
            for (int i = 0; i < turns; i++) f = turnWall(f);
            facing = f == 1 ? "east" : f == 2 ? "west" : f == 3 ? "south" : "north";
        }
        return Out.place("minecraft:lever", "face=" + face + ",facing=" + facing + ",powered=" + powered);
    }

    private static Out vine(int meta, int turns, boolean mirror) {
        boolean south = (meta & 1) != 0;
        boolean west = (meta & 2) != 0;
        boolean north = (meta & 4) != 0;
        boolean east = (meta & 8) != 0;
        if (mirror) {
            boolean t = west; west = east; east = t;
        }
        for (int i = 0; i < turns; i++) {
            boolean ns = west;
            boolean nw = north;
            boolean nn = east;
            boolean ne = south;
            south = ns; west = nw; north = nn; east = ne;
        }
        boolean up = !(south || west || north || east);
        return Out.place("minecraft:vine", "south=" + south + ",west=" + west + ",north=" + north + ",east=" + east + ",up=" + up);
    }

    private static Out rail(int meta, int turns, boolean mirror) {
        int shape = meta & 15;
        if (shape > 9) shape = 0;
        if (mirror) {
            if (shape == 2) shape = 3;
            else if (shape == 3) shape = 2;
            else if (shape == 6) shape = 7;
            else if (shape == 7) shape = 6;
            else if (shape == 8) shape = 9;
            else if (shape == 9) shape = 8;
        }
        for (int i = 0; i < turns; i++) shape = railTurn(shape);
        return Out.place("minecraft:rail", "shape=" + railName(shape));
    }

    /** Torch and button metadata: 1 east, 2 west, 3 south, 4 north. */
    private static int turnWall(int f) {
        if (f == 1) return 4;
        if (f == 4) return 2;
        if (f == 2) return 3;
        if (f == 3) return 1;
        return f;
    }

    private static int railTurn(int shape) {
        switch (shape) {
            case 0: return 1;
            case 1: return 0;
            case 2: return 4;
            case 3: return 5;
            case 4: return 3;
            case 5: return 2;
            case 6: return 9;
            case 7: return 6;
            case 8: return 7;
            case 9: return 8;
            default: return 0;
        }
    }

    private static String railName(int shape) {
        switch (shape) {
            case 1: return "east_west";
            case 2: return "ascending_east";
            case 3: return "ascending_west";
            case 4: return "ascending_north";
            case 5: return "ascending_south";
            case 6: return "south_east";
            case 7: return "south_west";
            case 8: return "north_west";
            case 9: return "north_east";
            default: return "north_south";
        }
    }

    private static Out piston(int meta, int turns, boolean mirror) {
        boolean extended = (meta & 8) != 0;
        return Out.place("minecraft:piston", "facing=" + pistonFace(meta & 7, turns, mirror) + ",extended=" + extended);
    }

    private static Out pistonHead(int meta, int turns, boolean mirror) {
        return Out.place("minecraft:piston_head", "facing=" + pistonFace(meta & 7, turns, mirror) + ",type=normal,short=false");
    }

    private static String pistonFace(int f, int turns, boolean mirror) {
        if (f <= 1) return f == 1 ? "up" : "down";
        int chest = f == 2 ? 2 : f == 3 ? 3 : f == 4 ? 4 : 5;
        return chestName(rotChest(chest, turns, mirror));
    }

    private static Out fluid(String id, int meta) {
        String block = "minecraft:lava".equals(id) ? "minecraft:lava" : "minecraft:water";
        int level = meta & 7;
        if (level == 0) return Out.place(block);
        return Out.place(block, "level=" + level);
    }

    private static Out mushroom(String block, int meta) {
        if (meta == 0 || meta == 10 || meta == 15) return Out.place("minecraft:mushroom_stem");
        boolean up = true;
        boolean down = meta == 14;
        boolean north = meta == 1 || meta == 2 || meta == 3 || meta == 14;
        boolean east = meta == 3 || meta == 6 || meta == 9 || meta == 14;
        boolean south = meta == 7 || meta == 8 || meta == 9 || meta == 14;
        boolean west = meta == 1 || meta == 4 || meta == 7 || meta == 14;
        return Out.place(block, "up=" + up + ",down=" + down + ",north=" + north + ",east=" + east + ",south=" + south + ",west=" + west);
    }

    private static Out anvil(int meta, int turns, boolean mirror) {
        int damage = (meta >> 2) & 3;
        String block = damage == 1 ? "minecraft:chipped_anvil" : damage >= 2 ? "minecraft:damaged_anvil" : "minecraft:anvil";
        int f = rotBed(meta & 3, turns, mirror);
        return Out.place(block, "facing=" + bedName(f));
    }

    private static Out tripwireHook(int meta, int turns, boolean mirror) {
        int f = rotBed(meta & 3, turns, mirror);
        boolean attached = (meta & 4) != 0;
        boolean powered = (meta & 8) != 0;
        return Out.place("minecraft:tripwire_hook", "facing=" + bedName(f) + ",attached=" + attached + ",powered=" + powered);
    }

    private static String color(int meta) {
        int i = meta & 15;
        return COLOR[i];
    }

    private static String wood(int meta) {
        int i = meta & 7;
        if (i >= WOOD.length) i = 0;
        return WOOD[i];
    }
}
