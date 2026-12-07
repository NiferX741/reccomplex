package ivorius.reccomplex;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Loads Recurrent Complex structure packs and places them.
 * Port of the 1.7.10 mod by Ivorius (Lukas Tenbrink), MIT.
 */
public final class RcEngine {
    public static final RcEngine INSTANCE = new RcEngine();
    public static final Logger LOG = LogManager.getLogger("RecurrentComplex");

    public float spawnModifier = 1.0F;
    public float minDistance = 30.0F;
    public boolean avoidOverlap = true;
    public boolean honorMapFeatures = true;

    private final Map<String, Structure> structures = new LinkedHashMap<String, Structure>();
    private final List<VillageHouse> villages = new ArrayList<VillageHouse>();
    private final Map<String, Category> categories = new LinkedHashMap<String, Category>();
    private final Map<String, Loot> loot = new HashMap<String, Loot>();
    private final Map<String, List<String>> poemWords = new HashMap<String, List<String>>();
    private Class<?> anchor;
    private File configDir;
    private boolean busy;
    /** Chest loot is applied after every maze piece, so a later piece cannot spill an already filled chest. */
    private boolean deferChests;
    private final List<PendingChest> pendingChests = new ArrayList<PendingChest>();

    private RcEngine() {}

    public void load(Class<?> anchor, File configDirectory) {
        this.anchor = anchor;
        this.configDir = configDirectory;
        readConfig();
        reload();
    }

    public void reload() {
        structures.clear();
        villages.clear();
        categories.clear();
        loot.clear();
        poemWords.clear();
        RcMaze.clear();
        registerDefaults();
        if (anchor != null) loadBundled();
        if (configDir != null) loadExternal(new File(configDir, "structures"));
        loadVanillaLoot();
        LOG.info("Recurrent Complex loaded {} structures, {} village houses, {} loot tables, {} categories",
                Integer.valueOf(structures.size()), Integer.valueOf(villages.size()),
                Integer.valueOf(loot.size()), Integer.valueOf(categories.size()));
    }

    public List<String> ids() {
        List<String> ids = new ArrayList<String>(structures.keySet());
        Collections.sort(ids);
        return ids;
    }

    public boolean known(String id) {
        return structures.containsKey(id);
    }

    public int structureCount() {
        return structures.size();
    }

    public void generateChunk(RcWorld world, int chunkX, int chunkZ, Random random) {
        if (busy) return;
        if (world.isChunkDone(chunkX, chunkZ)) return;
        world.markChunk(chunkX, chunkZ);
        if (honorMapFeatures && !world.structuresEnabled()) return;
        if ("overworld".equals(world.dimension())) {
            double dx = chunkX * 16 + 8 - world.spawnX();
            double dz = chunkZ * 16 + 8 - world.spawnZ();
            if (dx * dx + dz * dz < (double) minDistance * (double) minDistance) return;
        }
        int x = chunkX * 16 + random.nextInt(16);
        int z = chunkZ * 16 + random.nextInt(16);
        List<String> cats = new ArrayList<String>(categories.keySet());
        for (int c = 0; c < cats.size(); c++) {
            String category = cats.get(c);
            Random catRandom = new Random(random.nextLong());
            List<Choice> choices = choices(category, world, x, z);
            if (choices.isEmpty()) continue;
            Category cat = categories.get(category);
            float chance = cat.chance * Math.min(choices.size() / 20.0F, 1.0F) * spawnModifier;
            if (catRandom.nextFloat() >= chance) continue;
            Choice choice = pick(choices, catRandom);
            if (choice.spawn.maxCount > 0 && count(world, choice.structure.id) >= choice.spawn.maxCount) continue;
            if (place(world, choice.structure, choice.spawn, x, 0, z, catRandom, true, avoidOverlap)) {
                bump(world, choice.structure.id);
            }
        }
    }

    /**
     * Places the bundled village houses inside one vanilla village.
     * The box is the village bounding box. Called once, from the chunk that owns the structure start.
     */
    public void decorateVillage(RcWorld world, int minX, int minZ, int maxX, int maxZ, Random random) {
        if (busy || villages.isEmpty()) return;
        if (!"overworld".equals(world.dimension())) return;
        if (honorMapFeatures && !world.structuresEnabled()) return;
        int spanX = maxX - minX;
        int spanZ = maxZ - minZ;
        if (spanX < 16 || spanZ < 16 || spanX > 512 || spanZ > 512) return;
        int centerX = (minX + maxX) / 2;
        int centerZ = (minZ + maxZ) / 2;
        int span = Math.max(spanX, spanZ);
        int size = span >= 144 ? 3 : span >= 112 ? 2 : span >= 80 ? 1 : 0;
        Set<String> biomes = world.biomeTypes(centerX, centerZ);
        List<VillageHouse> eligible = new ArrayList<VillageHouse>();
        int[] left = new int[villages.size()];
        int[] weights = new int[villages.size()];
        double pool = 0;
        for (int i = 0; i < villages.size(); i++) {
            VillageHouse house = villages.get(i);
            if (structures.get(house.structureId) == null) continue;
            if (!Expr.matches(house.biome, biomes)) continue;
            int limit = houseLimit(house, size, random);
            int weight = (int) Math.floor(house.weight * 10.0 + 0.5);
            if (limit <= 0 || weight <= 0) continue;
            left[i] = limit;
            weights[i] = weight;
            pool += weight;
            eligible.add(house);
        }
        if (eligible.isEmpty() || pool <= 0) return;
        int attempts = span / 16;
        if (attempts < 6) attempts = 6;
        if (attempts > 18) attempts = 18;
        busy = true;
        try {
            for (int n = 0; n < attempts; n++) {
                if (random.nextDouble() >= pool / (pool + 120.0)) continue;
                int index = pickVillage(weights, left, pool, random);
                if (index < 0) continue;
                if (placeVillageHouse(world, villages.get(index), minX, minZ, maxX, maxZ, centerX, centerZ, random)) {
                    left[index]--;
                    if (left[index] <= 0) pool -= weights[index];
                }
            }
        } finally {
            busy = false;
        }
    }

    private static int houseLimit(VillageHouse house, int size, Random random) {
        double min = house.minBase + size * house.minScaled;
        double max = house.maxBase + size * house.maxScaled;
        if (max < min) max = min;
        return (int) Math.floor(min + random.nextDouble() * (max - min) + 0.5);
    }

    private static int pickVillage(int[] weights, int[] left, double pool, Random random) {
        if (pool <= 0) return -1;
        double roll = random.nextDouble() * pool;
        for (int i = 0; i < weights.length; i++) {
            if (left[i] <= 0 || weights[i] <= 0) continue;
            roll -= weights[i];
            if (roll < 0) return i;
        }
        for (int i = weights.length - 1; i >= 0; i--) {
            if (left[i] > 0 && weights[i] > 0) return i;
        }
        return -1;
    }

    private boolean placeVillageHouse(RcWorld world, VillageHouse house, int minX, int minZ, int maxX, int maxZ,
                                      int centerX, int centerZ, Random random) {
        Structure structure = structures.get(house.structureId);
        if (structure == null || structure.width <= 0 || structure.length <= 0) return false;
        int span = Math.max(maxX - minX, maxZ - minZ);
        for (int attempt = 0; attempt < 12; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double radius = (0.28 + random.nextDouble() * 0.5) * span * 0.5;
            int px = centerX + (int) (Math.cos(angle) * radius);
            int pz = centerZ + (int) (Math.sin(angle) * radius);
            int dx = centerX - px;
            int dz = centerZ - pz;
            int facing;
            if (Math.abs(dx) >= Math.abs(dz)) facing = dx >= 0 ? 0 : 2;
            else facing = dz >= 0 ? 3 : 1;
            int turns = turnsForFront(house.front, facing);
            if (!structure.rotatable && turns != 0) continue;
            int rotW = (turns & 1) == 1 ? structure.length : structure.width;
            int rotL = (turns & 1) == 1 ? structure.width : structure.length;
            int[] shift = turnShift(house.shiftX, house.shiftZ, turns);
            int originX = px - rotW / 2 + shift[0];
            int originZ = pz - rotL / 2 + shift[1];
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            int sum = 0;
            for (int s = 0; s < 5; s++) {
                int sx = originX + (s == 0 ? rotW / 2 : (s & 1) == 0 ? 1 : rotW - 2);
                int sz = originZ + (s == 0 ? rotL / 2 : s < 3 ? 1 : rotL - 2);
                int[] ground = new int[1];
                if (!villageGround(world, sx, sz, ground)) {
                    low = Integer.MAX_VALUE;
                    break;
                }
                if (ground[0] < low) low = ground[0];
                if (ground[0] > high) high = ground[0];
                sum += ground[0];
            }
            if (low == Integer.MAX_VALUE || high - low > 3) continue;
            int originY = sum / 5 + house.shiftY;
            if (originY < world.minY() || originY + structure.height >= world.maxY()) continue;
            if (world.overlaps(originX, originY, originZ, originX + rotW - 1, originY + structure.height - 1, originZ + rotL - 1)) {
                continue;
            }
            placePiece(world, house.structureId, originX, originY, originZ, turns, random);
            return true;
        }
        return false;
    }

    private static boolean villageGround(RcWorld world, int x, int z, int[] yOut) {
        int y = world.surfaceY(x, z) - 1;
        if (y <= world.minY() || world.isReplaceable(x, y, z)) return false;
        if (!world.isTerrain(x, y, z) && !world.isTerrain(x, y - 1, z) && !world.isTerrain(x, y - 2, z)) return false;
        if (!world.isReplaceable(x, y + 1, z) || !world.isReplaceable(x, y + 2, z)) return false;
        yOut[0] = y;
        return true;
    }

    /**
     * Engine turns so the structure's front points at {@code facing}.
     * Both use 0 east, 1 north, 2 west, 3 south.
     */
    private static int turnsForFront(int front, int facing) {
        if (front == 2) return (facing + 2) & 3;
        if (front == 3) return (facing + 1) & 3;
        if (front == 1) return (facing + 3) & 3;
        return facing;
    }

    /** Same quarter-turns as block placement: 0 east, 1 north, 2 west, 3 south. */
    private static int[] turnShift(int x, int z, int turns) {
        switch (turns & 3) {
            case 1: return new int[]{z, -x};
            case 2: return new int[]{-x, -z};
            case 3: return new int[]{-z, x};
            default: return new int[]{x, z};
        }
    }

    public boolean spawn(RcWorld world, String id, int x, int y, int z, Random random, boolean naturalY) {
        Structure structure = structures.get(id);
        if (structure == null) return false;
        Spawn spawn = structure.spawns.isEmpty() ? null : structure.spawns.get(0);
        return place(world, structure, spawn, x, y, z, random, naturalY, false);
    }

    /** One structure, bottom at the player's feet, near edge a few blocks along the look direction. */
    public boolean spawnAhead(RcWorld world, String id, int px, int py, int pz, int stepX, int stepZ, Random random) {
        Structure structure = structures.get(id);
        if (structure == null) return false;
        if (stepX == 0 && stepZ == 0) stepZ = 1;
        int reach = Math.max(structure.width, structure.length);
        int ahead = reach / 2 + 4;
        return spawnAtFeet(world, structure, px + stepX * ahead, py, pz + stepZ * ahead, random);
    }

    /** Every structure in a row, starting a few blocks in front of the player. */
    public int spawnRow(RcWorld world, int px, int py, int pz, int stepX, int stepZ, Random random) {
        if (stepX == 0 && stepZ == 0) stepZ = 1;
        List<String> names = ids();
        int cursor = 4;
        int placed = 0;
        for (int i = 0; i < names.size(); i++) {
            Structure structure = structures.get(names.get(i));
            if (structure == null || structure.width <= 0 || structure.length <= 0) continue;
            int reach = Math.max(structure.width, structure.length);
            int center = cursor + reach / 2;
            if (spawnAtFeet(world, structure, px + stepX * center, py, pz + stepZ * center, random)) placed++;
            cursor += reach + 8;
        }
        return placed;
    }

    private boolean spawnAtFeet(RcWorld world, Structure structure, int centerX, int originY, int centerZ, Random random) {
        int reach = Math.max(structure.width, structure.length);
        world.loadArea(centerX - reach, centerZ - reach, centerX + reach, centerZ + reach);
        Spawn spawn = structure.spawns.isEmpty() ? null : structure.spawns.get(0);
        return place(world, structure, spawn, centerX, originY, centerZ, random, false, false);
    }

    private boolean place(RcWorld world, Structure structure, Spawn spawn, int centerX, int bottomY, int centerZ,
                          Random random, boolean naturalY, boolean checkOverlap) {
        int[] planned = plan(world, structure, spawn, centerX, bottomY, centerZ, random, naturalY, checkOverlap, false);
        if (planned == null) return false;
        int originX = planned[5];
        int originY = planned[1];
        int originZ = planned[6];
        int turns = planned[3];
        boolean mirror = planned[4] != 0;
        busy = true;
        deferChests = true;
        try {
            writeBlocks(world, structure, originX, originY, originZ, turns, mirror, random);
            RcMaze.stamp(this, world, structure.id, originX, originY, originZ, structure.width, structure.length, turns, mirror, random);
            for (int i = 0; i < pendingChests.size(); i++) {
                PendingChest chest = pendingChests.get(i);
                giveChest(world, chest.x, chest.y, chest.z, chest.stacks, chest.vanilla);
            }
            world.markBox(originX, originY, originZ, originX + planned[7] - 1, originY + structure.height - 1, originZ + planned[8] - 1);
            world.markStructure(structure.id, planned[0], originY, planned[2]);
            return true;
        } finally {
            pendingChests.clear();
            deferChests = false;
            busy = false;
        }
    }

    /**
     * Same roll as {@link #place} up to the decision to build. When {@code guessTerrain} is set, surface height is
     * not sampled, so an unloaded chunk is not generated. Returns centerX, originY, centerZ, turns, mirror, originX,
     * originZ, rotatedWidth, rotatedLength.
     */
    private int[] plan(RcWorld world, Structure structure, Spawn spawn, int centerX, int bottomY, int centerZ,
                       Random random, boolean naturalY, boolean checkOverlap, boolean guessTerrain) {
        if (structure.width <= 0 || structure.height <= 0 || structure.length <= 0) return null;
        int turns = structure.rotatable ? random.nextInt(4) : 0;
        boolean mirror = structure.mirrorable && random.nextBoolean();
        int rotW = (turns & 1) == 1 ? structure.length : structure.width;
        int rotL = (turns & 1) == 1 ? structure.width : structure.length;
        int originX = centerX - rotW / 2;
        int originZ = centerZ - rotL / 2;
        int originY = bottomY;
        if (naturalY) {
            originY = selectY(world, spawn, originX, originZ, rotW, rotL, random, guessTerrain);
            if (originY < 0) return null;
        }
        if (!guessTerrain) {
            if (originY < world.minY() || originY + structure.height >= world.maxY()) return null;
            if (checkOverlap && world.overlaps(originX, originY, originZ, originX + rotW - 1, originY + structure.height - 1, originZ + rotL - 1)) {
                return null;
            }
        }
        return new int[]{centerX, originY, centerZ, turns, mirror ? 1 : 0, originX, originZ, rotW, rotL};
    }

    /** Nearest generated placement, or the nearest chunk where this structure will still generate. */
    public int[] locate(RcWorld world, String id, int blockX, int blockZ) {
        int[] saved = world.nearestStructure(id, blockX, blockZ);
        int[] predicted = predict(world, id, blockX, blockZ);
        if (predicted == null) return saved;
        if (saved == null) return predicted;
        return dist2(saved[0], saved[2], blockX, blockZ) <= dist2(predicted[0], predicted[2], blockX, blockZ) ? saved : predicted;
    }

    private int[] predict(RcWorld world, String id, int blockX, int blockZ) {
        Structure structure = structures.get(id);
        if (structure == null || structure.spawns.isEmpty()) return null;
        if (honorMapFeatures && !world.structuresEnabled()) return null;
        int radius = searchRadius(structure);
        int pcx = blockX >> 4;
        int pcz = blockZ >> 4;
        int[] best = tryChunk(world, structure, pcx, pcz);
        long bestDist = best == null ? Long.MAX_VALUE : dist2(best[0], best[2], blockX, blockZ);
        for (int ring = 1; ring <= radius; ring++) {
            if (best != null && (long) ring * 16L - 32L > bestDist) break;
            for (int i = -ring; i <= ring; i++) {
                best = closer(best, tryChunk(world, structure, pcx + i, pcz - ring), blockX, blockZ);
                best = closer(best, tryChunk(world, structure, pcx + i, pcz + ring), blockX, blockZ);
            }
            for (int i = -ring + 1; i <= ring - 1; i++) {
                best = closer(best, tryChunk(world, structure, pcx - ring, pcz + i), blockX, blockZ);
                best = closer(best, tryChunk(world, structure, pcx + ring, pcz + i), blockX, blockZ);
            }
            if (best != null) bestDist = dist2(best[0], best[2], blockX, blockZ);
        }
        return best;
    }

    private int[] tryChunk(RcWorld world, Structure structure, int chunkX, int chunkZ) {
        if (world.isChunkDone(chunkX, chunkZ)) return null;
        if ("overworld".equals(world.dimension())) {
            double dx = chunkX * 16 + 8 - world.spawnX();
            double dz = chunkZ * 16 + 8 - world.spawnZ();
            if (dx * dx + dz * dz < (double) minDistance * (double) minDistance) return null;
        }
        Random random = new Random(world.seed() ^ (chunkX * 341873128712L) ^ (chunkZ * 132897987541L));
        int x = chunkX * 16 + random.nextInt(16);
        int z = chunkZ * 16 + random.nextInt(16);
        List<String> cats = new ArrayList<String>(categories.keySet());
        for (int c = 0; c < cats.size(); c++) {
            String category = cats.get(c);
            long catSeed = random.nextLong();
            if (!inCategory(structure, category)) continue;
            Random catRandom = new Random(catSeed);
            List<Choice> choices = choices(category, world, x, z);
            if (choices.isEmpty()) continue;
            Category cat = categories.get(category);
            float chance = cat.chance * Math.min(choices.size() / 20.0F, 1.0F) * spawnModifier;
            if (catRandom.nextFloat() >= chance) continue;
            Choice choice = pick(choices, catRandom);
            if (!structure.id.equals(choice.structure.id)) continue;
            if (choice.spawn.maxCount > 0 && count(world, structure.id) >= choice.spawn.maxCount) continue;
            world.realizeChunk(chunkX, chunkZ);
            return world.structureInChunk(structure.id, chunkX, chunkZ);
        }
        return null;
    }

    private int searchRadius(Structure structure) {
        int radius = 32;
        for (int i = 0; i < structure.spawns.size(); i++) {
            Spawn spawn = structure.spawns.get(i);
            Category cat = categories.get(spawn.category);
            if (cat == null || cat.chance <= 0.0F) continue;
            int competitors = 0;
            Iterator<Structure> it = structures.values().iterator();
            while (it.hasNext()) {
                if (inCategory(it.next(), spawn.category)) competitors++;
            }
            float scale = Math.min(competitors / 20.0F, 1.0F);
            double per = cat.chance * spawnModifier * scale / (double) Math.max(1, competitors);
            if (per <= 0.0) continue;
            int need = (int) Math.ceil(6.0 / per);
            int ring = (int) Math.ceil(Math.sqrt(need / Math.PI)) + 8;
            if (ring > radius) radius = ring;
        }
        if (radius < 96) radius = 96;
        if (radius > 400) radius = 400;
        return radius;
    }

    private static boolean inCategory(Structure structure, String category) {
        for (int i = 0; i < structure.spawns.size(); i++) {
            if (category.equals(structure.spawns.get(i).category)) return true;
        }
        return false;
    }

    private static int[] closer(int[] best, int[] next, int blockX, int blockZ) {
        if (next == null) return best;
        if (best == null) return next;
        return dist2(next[0], next[2], blockX, blockZ) < dist2(best[0], best[2], blockX, blockZ) ? next : best;
    }

    private static long dist2(int x, int z, int blockX, int blockZ) {
        long dx = (long) x - blockX;
        long dz = (long) z - blockZ;
        return dx * dx + dz * dz;
    }

    void placePiece(RcWorld world, String id, int originX, int originY, int originZ, int turns, Random random) {
        Structure structure = structures.get(id);
        if (structure == null) return;
        turns &= 3;
        writeBlocks(world, structure, originX, originY, originZ, turns, false, random);
        int rotW = (turns & 1) == 1 ? structure.length : structure.width;
        int rotL = (turns & 1) == 1 ? structure.width : structure.length;
        world.markBox(originX, originY, originZ, originX + rotW - 1, originY + structure.height - 1, originZ + rotL - 1);
        world.markStructure(id, originX + rotW / 2, originY, originZ + rotL / 2);
    }

    private void writeBlocks(RcWorld world, Structure structure, int originX, int originY, int originZ, int turns, boolean mirror, Random random) {
        expandNatural(world, structure, originX, originY, originZ, turns, mirror, random);
        for (int pass = 0; pass < 2; pass++) {
        for (int ly = 0; ly < structure.height; ly++) {
            for (int lz = 0; lz < structure.length; lz++) {
                for (int lx = 0; lx < structure.width; lx++) {
                    int index = structure.index(lx, ly, lz);
                    int paletteAt = structure.paletteIndex[index];
                    if (paletteAt < 0 || paletteAt >= structure.palette.length) continue;
                    String id = cellId(structure, index, paletteAt);
                    String state = structure.states != null && index < structure.states.length ? structure.states[index] : null;
                    int meta = state != null ? 0 : structure.metas[index] & 255;
                    Resolved resolved = resolve(structure, id, meta, turns, mirror, random);
                    if (resolved.kind == LegacyBlocks.SKIP) continue;
                    int[] rotated = rotate(lx, lz, structure.width, structure.length, turns, mirror);
                    int wx = originX + rotated[0];
                    int wy = originY + ly;
                    int wz = originZ + rotated[1];
                    if ("minecraft:oak_door".equals(resolved.id) && resolved.props.indexOf("half=upper") >= 0 && ly > 0) {
                        int below = structure.index(lx, ly - 1, lz);
                        int belowPalette = structure.paletteIndex[below];
                        if (belowPalette >= 0 && belowPalette < structure.palette.length) {
                            Resolved lower = resolve(structure, structure.palette[belowPalette], structure.metas[below] & 255, turns, mirror, random);
                            String facing = prop(lower.props, "facing");
                            if (facing != null) resolved.props = replaceProp(resolved.props, "facing", facing);
                        }
                    }
                    Tile tile = structure.tiles.get(Integer.valueOf(index));
                    if (tile != null && "skull".equals(tile.kind)) {
                        LegacyBlocks.Out skull = LegacyBlocks.Out.place(skullBlock(tile.extra), "rotation=" + (tile.rot & 15));
                        resolved.kind = LegacyBlocks.PLACE;
                        resolved.id = skull.id;
                        resolved.props = skull.props;
                    }
                    if (state != null && resolved.kind == LegacyBlocks.PLACE && id.equals(resolved.id)) {
                        String turned = RcEdit.turn(state, turns, mirror);
                        resolved.id = RcEdit.idOf(turned);
                        resolved.props = RcEdit.propsOf(turned);
                    }
                    boolean hang = resolved.kind == LegacyBlocks.PLACE && hangs(resolved.id);
                    if (hang != (pass == 1)) continue;
                    if (resolved.kind == LegacyBlocks.PLACE && resolved.id != null && resolved.id.indexOf("torch") >= 0) {
                        aimTorch(world, wx, wy, wz, resolved);
                    }
                    if (resolved.kind == LegacyBlocks.AIR) {
                        world.setBlock(wx, wy, wz, "minecraft:air", "");
                    } else if (resolved.kind == LegacyBlocks.NATURAL) {
                        placeNatural(world, wx, wy, wz, ly + 1 < structure.height);
                    } else if (resolved.kind == LegacyBlocks.PLACE && resolved.id != null) {
                        world.setBlock(wx, wy, wz, resolved.id, resolved.props);
                    }
                }
            }
        }
        }
        ruin(world, structure, originX, originY, originZ, turns, mirror, random);
        anchorDecorations(world, structure, originX, originY, originZ, turns);
        Iterator<Tile> tiles = structure.tiles.values().iterator();
        while (tiles.hasNext()) {
            Tile tile = tiles.next();
            int[] rotated = rotate(tile.x, tile.z, structure.width, structure.length, turns, mirror);
            int wx = originX + rotated[0];
            int wy = originY + tile.y;
            int wz = originZ + rotated[1];
            if ("chest".equals(tile.kind)) {
                List<RcStack> stacks = rollChest(tile, random);
                String vanilla = vanillaTable(tile);
                if (deferChests) pendingChests.add(new PendingChest(wx, wy, wz, stacks, vanilla));
                else giveChest(world, wx, wy, wz, stacks, vanilla);
            } else if ("sign".equals(tile.kind)) {
                world.setSign(wx, wy, wz, tile.lines);
            } else if ("spawner".equals(tile.kind)) {
                world.setSpawner(wx, wy, wz, entityId(tile.name));
            } else if ("raw".equals(tile.kind) && tile.name != null) {
                world.putTile(wx, wy, wz, tile.name);
            }
        }
    }

    private void expandNatural(RcWorld world, Structure structure, int originX, int originY, int originZ, int turns, boolean mirror, Random random) {
        for (int i = 0; i < structure.transforms.size(); i++) {
            Xform xform = structure.transforms.get(i);
            boolean air = "naturalAir".equals(xform.type);
            if (!air && !"natural".equals(xform.type)) continue;
            for (int ly = 0; ly < structure.height; ly++) {
                for (int lz = 0; lz < structure.length; lz++) {
                    for (int lx = 0; lx < structure.width; lx++) {
                        int index = structure.index(lx, ly, lz);
                        int paletteAt = structure.paletteIndex[index];
                        if (paletteAt < 0 || paletteAt >= structure.palette.length) continue;
                        String id = cellId(structure, index, paletteAt);
                        int meta = structure.states != null && structure.states[index] != null ? 0 : structure.metas[index] & 255;
                        if (!blockMatches(xform.expr, id, meta)) continue;
                        int[] rotated = rotate(lx, lz, structure.width, structure.length, turns, mirror);
                        int wx = originX + rotated[0];
                        int wy = originY + ly;
                        int wz = originZ + rotated[1];
                        if (air) floodAir(world, wx, wy - 4, wz, xform.spread, xform.spreadRandom, random);
                        else floodGround(world, wx, wy, wz, xform.spread, xform.spreadRandom, random);
                    }
                }
            }
        }
    }

    private void floodGround(RcWorld world, int x, int y, int z, double distance, double randomization, Random random) {
        boolean stone = stoneAbove(world, x, y, z);
        Set<Long> current = new HashSet<Long>();
        Set<Long> next = new HashSet<Long>();
        next.add(Long.valueOf(column(x, z)));
        int floor = Math.max(world.minY(), y - 48);
        for (int yy = y; yy > floor && !next.isEmpty(); yy--) {
            Set<Long> swap = current;
            current = next;
            next = swap;
            next.clear();
            Iterator<Long> columns = current.iterator();
            while (columns.hasNext()) {
                long packed = columns.next().longValue();
                int cx = (int) (packed >> 32);
                int cz = (int) packed;
                if (cx < x - 24 || cx > x + 24 || cz < z - 24 || cz > z + 24) continue;
                boolean replaceable = yy == y || world.isReplaceable(cx, yy, cz);
                if (replaceable) {
                    String block = stone ? world.stoneBlock() : (openAbove(world, cx, yy, cz) ? world.surfaceBlock(cx, cz) : world.fillerBlock(cx, cz));
                    world.setBlock(cx, yy, cz, block, "");
                }
                if (!replaceable) continue;
                if (!within(x, y, z, cx, y * 0.3 + yy * 0.7, cz, distance, randomization, random)) continue;
                spread(next, cx, cz);
            }
            if (next.size() > 4000) next.clear();
        }
    }

    private void floodAir(RcWorld world, int x, int y, int z, double distance, double randomization, Random random) {
        Set<Long> current = new HashSet<Long>();
        Set<Long> next = new HashSet<Long>();
        next.add(Long.valueOf(column(x, z)));
        int ceiling = Math.min(world.maxY(), y + 48);
        for (int yy = y; yy < ceiling && !next.isEmpty(); yy++) {
            Set<Long> swap = current;
            current = next;
            next = swap;
            next.clear();
            Iterator<Long> columns = current.iterator();
            while (columns.hasNext()) {
                long packed = columns.next().longValue();
                int cx = (int) (packed >> 32);
                int cz = (int) packed;
                if (cx < x - 24 || cx > x + 24 || cz < z - 24 || cz > z + 24) continue;
                String name = world.blockName(cx, yy, cz);
                boolean replaceable = yy == y || world.isReplaceable(cx, yy, cz) || world.isPlant(cx, yy, cz) || world.isTerrain(cx, yy, cz)
                        || name.equals(world.surfaceBlock(cx, cz)) || name.equals(world.fillerBlock(cx, cz));
                if (replaceable) world.setBlock(cx, yy, cz, "minecraft:air", "");
                if (!replaceable && !isAir(name)) continue;
                if (!within(x, y, z, cx, yy, cz, distance, randomization, random)) continue;
                spread(next, cx, cz);
            }
            if (next.size() > 4000) next.clear();
        }
    }

    private static void spread(Set<Long> next, int x, int z) {
        if (next.size() > 4000) return;
        next.add(Long.valueOf(column(x, z)));
        next.add(Long.valueOf(column(x - 1, z)));
        next.add(Long.valueOf(column(x + 1, z)));
        next.add(Long.valueOf(column(x, z - 1)));
        next.add(Long.valueOf(column(x, z + 1)));
    }

    private static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private static boolean within(int ox, double oy, int oz, int x, double y, int z, double distance, double randomization, Random random) {
        double dx = ox - x;
        double dy = oy - y;
        double dz = oz - z;
        double dist = dx * dx + dy * dy + dz * dz;
        double add = (random.nextDouble() - random.nextDouble()) * randomization;
        dist += add < 0 ? -(add * add) : add * add;
        return dist < distance * distance;
    }

    private static boolean stoneAbove(RcWorld world, int x, int y, int z) {
        String stone = world.stoneBlock();
        int top = Math.min(world.maxY() - 1, y + 60);
        for (int yy = y; yy <= top; yy++) {
            if (stone.equals(world.blockName(x, yy, z))) return true;
        }
        return false;
    }

    private static boolean openAbove(RcWorld world, int x, int y, int z) {
        return world.isReplaceable(x, y + 1, z) || world.isPlant(x, y + 1, z);
    }

    private void ruin(RcWorld world, Structure structure, int originX, int originY, int originZ, int turns, boolean mirror, Random random) {
        for (int i = 0; i < structure.transforms.size(); i++) {
            Xform xform = structure.transforms.get(i);
            if (!"ruins".equals(xform.type)) continue;
            if (xform.minDecay > 0 || xform.maxDecay > 0) decay(world, structure, xform, originX, originY, originZ, turns, mirror, random);
            if (xform.erosion > 0 || xform.vines > 0) weather(world, structure, xform, originX, originY, originZ, turns, mirror, random);
        }
    }

    private void decay(RcWorld world, Structure structure, Xform xform, int originX, int originY, int originZ, int turns, boolean mirror, Random random) {
        int[] travel = decayAxis(xform.direction);
        int axis = travel[0];
        int sign = travel[1];
        int[] size = new int[]{structure.width, structure.height, structure.length};
        if (size[0] <= 0 || size[1] <= 0 || size[2] <= 0) return;
        int[] fieldSize = new int[]{size[0], size[1], size[2]};
        fieldSize[axis] = 1;
        float chaos = random.nextFloat() * xform.chaos;
        if (xform.maxDecay - xform.minDecay > chaos) chaos = xform.maxDecay - xform.minDecay;
        float center = random.nextFloat() * (xform.maxDecay - xform.minDecay) + xform.minDecay;
        Blur field = new Blur(fieldSize[0], fieldSize[1], fieldSize[2], random, center, chaos, xform.density);
        int along = size[axis];
        int u = (axis + 1) % 3;
        int v = (axis + 2) % 3;
        int[] coord = new int[3];
        for (int a = 0; a < size[u]; a++) {
            for (int b = 0; b < size[v]; b++) {
                coord[u] = a;
                coord[v] = b;
                coord[axis] = 0;
                float amount = field.get(coord[0], coord[1], coord[2]);
                int removed = (int) Math.floor(amount * along + 0.5);
                if (removed > along) removed = along;
                for (int step = 0; step < removed; step++) {
                    coord[axis] = sign > 0 ? step : along - 1 - step;
                    int lx = coord[0];
                    int ly = coord[1];
                    int lz = coord[2];
                    if (lx < 0 || ly < 0 || lz < 0 || lx >= structure.width || ly >= structure.height || lz >= structure.length) continue;
                    int index = structure.index(lx, ly, lz);
                    int paletteAt = structure.paletteIndex[index];
                    if (paletteAt < 0 || paletteAt >= structure.palette.length) continue;
                    String id = cellId(structure, index, paletteAt);
                    int meta = structure.states != null && structure.states[index] != null ? 0 : structure.metas[index] & 255;
                    Resolved resolved = resolve(structure, id, meta, turns, mirror, random);
                    if (resolved.kind != LegacyBlocks.PLACE) continue;
                    int[] rotated = rotate(lx, lz, structure.width, structure.length, turns, mirror);
                    world.setBlock(originX + rotated[0], originY + ly, originZ + rotated[1], "minecraft:air", "");
                }
            }
        }
    }

    private void weather(RcWorld world, Structure structure, Xform xform, int originX, int originY, int originZ, int turns, boolean mirror, Random random) {
        for (int ly = structure.height - 1; ly >= 0; ly--) {
            for (int lz = 0; lz < structure.length; lz++) {
                for (int lx = 0; lx < structure.width; lx++) {
                    int[] rotated = rotate(lx, lz, structure.width, structure.length, turns, mirror);
                    int wx = originX + rotated[0];
                    int wy = originY + ly;
                    int wz = originZ + rotated[1];
                    String id = world.blockName(wx, wy, wz);
                    String next = id;
                    if (xform.erosion > 0 && random.nextFloat() < xform.erosion && "minecraft:stone_bricks".equals(next)) {
                        next = "minecraft:cracked_stone_bricks";
                    }
                    if (xform.vines > 0 && random.nextFloat() < xform.vines) {
                        if ("minecraft:stone_bricks".equals(next) || "minecraft:cracked_stone_bricks".equals(next)) {
                            next = "minecraft:mossy_stone_bricks";
                        } else if ("minecraft:cobblestone".equals(next)) {
                            next = "minecraft:mossy_cobblestone";
                        } else if ("minecraft:cobblestone_wall".equals(next)) {
                            next = "minecraft:mossy_cobblestone_wall";
                        } else if (isAir(next)) {
                            growVine(world, wx, wy, wz, xform.vines, random);
                        }
                    }
                    if (!next.equals(id)) world.setBlock(wx, wy, wz, next, "");
                }
            }
        }
    }

    /** Vine face is the side of the solid wall, matching TransformerRuins.vineMetadata. */
    private void growVine(RcWorld world, int x, int y, int z, float vines, Random random) {
        String face = vineFace(world, x, y, z, null, random);
        if (face == null) return;
        int span = (int) Math.floor(vines * 10.0f + 3.0f);
        if (span < 1) span = 1;
        int length = 1 + random.nextInt(span);
        for (int d = 0; d < length; d++) {
            int yy = y - d;
            if (yy <= world.minY()) break;
            if (!isAir(world.blockName(x, yy, z))) break;
            if (!solidFace(world, x, yy, z, face)) {
                face = vineFace(world, x, yy, z, null, random);
                if (face == null) break;
            }
            world.setBlock(x, yy, z, "minecraft:vine", vineProps(face));
        }
    }

    /** One vine face, on the full block it actually touches at this cell. */
    private String vineFace(RcWorld world, int x, int y, int z, String prefer, Random random) {
        if (prefer != null && solidFace(world, x, y, z, prefer)) return prefer;
        String[] faces = new String[]{"south", "north", "east", "west"};
        for (int i = faces.length - 1; i > 0; i--) {
            int swap = random.nextInt(i + 1);
            String tmp = faces[i];
            faces[i] = faces[swap];
            faces[swap] = tmp;
        }
        for (int i = 0; i < faces.length; i++) {
            if (solidFace(world, x, y, z, faces[i])) return faces[i];
        }
        return null;
    }

    private static String vineProps(String face) {
        return "north=false,south=false,east=false,west=false,up=false".replace(face + "=false", face + "=true");
    }

    private static boolean isAir(String id) {
        return "minecraft:air".equals(id) || "minecraft:cave_air".equals(id) || "minecraft:void_air".equals(id);
    }

    /** Axis 0 is X, 1 is Y, 2 is Z. Sign is the direction decay travels. */
    private static int[] decayAxis(String name) {
        if ("UP".equalsIgnoreCase(name)) return new int[]{1, 1};
        if ("NORTH".equalsIgnoreCase(name)) return new int[]{2, -1};
        if ("SOUTH".equalsIgnoreCase(name)) return new int[]{2, 1};
        if ("WEST".equalsIgnoreCase(name)) return new int[]{0, -1};
        if ("EAST".equalsIgnoreCase(name)) return new int[]{0, 1};
        return new int[]{1, -1};
    }

    private void placeNatural(RcWorld world, int x, int y, int z, boolean covered) {
        String top = covered ? world.fillerBlock(x, z) : world.surfaceBlock(x, z);
        world.setBlock(x, y, z, top, "");
        for (int d = 1; d <= 4; d++) {
            int yy = y - d;
            if (yy <= world.minY()) break;
            if (!world.isReplaceable(x, yy, z) && !world.isPlant(x, yy, z)) break;
            world.setBlock(x, yy, z, d < 3 ? world.fillerBlock(x, z) : world.stoneBlock(), "");
        }
    }

    private int selectY(RcWorld world, Spawn spawn, int x, int z, int w, int l, Random random, boolean guessTerrain) {
        String mode = spawn == null ? "surface" : spawn.yMode;
        int shift = 0;
        if (spawn != null) {
            int span = spawn.yMax - spawn.yMin;
            shift = span <= 0 ? spawn.yMin : spawn.yMin + random.nextInt(span + 1);
        }
        if (guessTerrain && !"bedrock".equals(mode) && !"top".equals(mode) && !"sealevel".equals(mode)) {
            return world.seaLevel() + shift;
        }
        if ("bedrock".equals(mode)) return shift;
        if ("top".equals(mode)) return world.maxY() + shift - 1;
        if ("sealevel".equals(mode)) return world.seaLevel() + shift;
        boolean floor = "underwater".equals(mode) || "lowest_edge".equals(mode);
        int step = Math.max(1, Math.max(w, l) / 16);
        int total = 0;
        int count = 0;
        int lowest = Integer.MAX_VALUE;
        for (int sx = x; sx < x + w; sx += step) {
            for (int sz = z; sz < z + l; sz += step) {
                int sy = floor ? floorY(world, sx, sz) : world.surfaceY(sx, sz);
                total += sy;
                count++;
                if (sy < lowest) lowest = sy;
            }
        }
        if (count == 0) return -1;
        int base = "lowest_edge".equals(mode) ? lowest : total / count;
        if (base <= 3) return -1;
        return base + shift;
    }

    private static int floorY(RcWorld world, int x, int z) {
        int y = world.surfaceY(x, z);
        if (!world.isReplaceable(x, y, z)) return y;
        while (y > world.minY() && world.isReplaceable(x, y, z)) y--;
        return y + 1;
    }

    private List<Choice> choices(String category, RcWorld world, int x, int z) {
        Set<String> biomes = world.biomeTypes(x, z);
        Set<String> dims = world.dimensionTypes();
        List<Choice> list = new ArrayList<Choice>();
        Iterator<Structure> it = structures.values().iterator();
        while (it.hasNext()) {
            Structure structure = it.next();
            for (int i = 0; i < structure.spawns.size(); i++) {
                Spawn spawn = structure.spawns.get(i);
                if (!category.equals(spawn.category)) continue;
                double weight = spawn.baseWeight * matchWeight(spawn.biomes, biomes) * matchWeight(spawn.dimensions, dims);
                if (weight > 0) list.add(new Choice(structure, spawn, weight));
            }
        }
        return list;
    }

    private static double matchWeight(List<Rule> rules, Set<String> types) {
        for (int i = 0; i < rules.size(); i++) {
            Rule rule = rules.get(i);
            if (Expr.matches(rule.expr, types)) return rule.weight;
        }
        return 0;
    }

    private static Choice pick(List<Choice> choices, Random random) {
        double total = 0;
        for (int i = 0; i < choices.size(); i++) total += choices.get(i).weight;
        double roll = random.nextDouble() * total;
        for (int i = 0; i < choices.size(); i++) {
            roll -= choices.get(i).weight;
            if (roll <= 0) return choices.get(i);
        }
        return choices.get(choices.size() - 1);
    }

    private int count(RcWorld world, String id) {
        return world.spawnCount(id);
    }

    private void bump(RcWorld world, String id) {
        world.countSpawn(id);
    }

    private List<RcStack> rollChest(Tile tile, Random random) {
        List<RcStack> stacks = new ArrayList<RcStack>();
        for (int i = 0; i < tile.calls.size(); i++) {
            LootCall call = tile.calls.get(i);
            int span = call.max - call.min;
            int rolls = call.min + (span <= 0 ? 0 : random.nextInt(span + 1));
            for (int n = 0; n < rolls; n++) stacks.addAll(rollLootOnce(call.name, random));
        }
        return stacks;
    }

    private List<RcStack> rollLoot(String name, Random random) {
        List<RcStack> stacks = new ArrayList<RcStack>();
        if (name == null) return stacks;
        Loot table = findLoot(name);
        if (table == null) return stacks;
        int span = Math.max(0, table.max - table.min);
        int rolls = table.min + (span == 0 ? 0 : random.nextInt(span + 1));
        for (int i = 0; i < rolls; i++) stacks.addAll(rollLootOnce(name, random));
        return stacks;
    }

    private List<RcStack> rollLootOnce(String name, Random random) {
        List<RcStack> stacks = new ArrayList<RcStack>();
        Loot table = findLoot(name);
        if (table == null || table.entries.isEmpty()) return stacks;
        LootEntry entry = pickLoot(table, random);
        if (entry == null) return stacks;
        if ("book".equals(entry.item)) {
            stacks.add(new RcStack("minecraft:written_book", 1, "Notes", bookPages(random)));
            return stacks;
        }
        if ("artifact".equals(entry.item)) {
            stacks.add(new RcStack("minecraft:golden_apple", 1, "Ancient Artifact", null));
            return stacks;
        }
        int countSpan = Math.max(0, entry.genMax - entry.genMin);
        int count = Math.max(1, Math.min(64, entry.genMin + (countSpan == 0 ? 0 : random.nextInt(countSpan + 1))));
        stacks.add(new RcStack(entry.item, count, null, null));
        return stacks;
    }

    private Loot findLoot(String name) {
        if (name == null) return null;
        Loot table = loot.get(name);
        if (table != null) return table;
        String folded = name.toLowerCase(Locale.ROOT);
        Iterator<Map.Entry<String, Loot>> it = loot.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Loot> entry = it.next();
            if (entry.getKey().toLowerCase(Locale.ROOT).equals(folded)) return entry.getValue();
        }
        return null;
    }

    private LootEntry pickLoot(Loot table, Random random) {
        double total = 0;
        for (int i = 0; i < table.entries.size(); i++) total += table.entries.get(i).weight;
        if (total <= 0) return null;
        double roll = random.nextDouble() * total;
        for (int i = 0; i < table.entries.size(); i++) {
            roll -= table.entries.get(i).weight;
            if (roll <= 0) return table.entries.get(i);
        }
        return table.entries.get(table.entries.size() - 1);
    }

    private List<String> bookPages(Random random) {
        List<String> nouns = poemWords.containsKey("concrete") ? poemWords.get("concrete") : null;
        List<String> many = poemWords.containsKey("plural") ? poemWords.get("plural") : null;
        List<String> ideas = poemWords.containsKey("abstract") ? poemWords.get("abstract") : null;
        List<String> pages = new ArrayList<String>();
        StringBuilder page = new StringBuilder();
        for (int line = 0; line < 8; line++) {
            String a = word(nouns, random, "stone");
            String b = word(ideas, random, "time");
            String c = word(many, random, "rivers");
            page.append("The ").append(a).append(" of ").append(b).append("\n");
            page.append("under ").append(c).append("\n");
        }
        pages.add(page.toString());
        return pages;
    }

    private static String word(List<String> words, Random random, String fallback) {
        if (words == null || words.isEmpty()) return fallback;
        return words.get(random.nextInt(words.size()));
    }

    private void loadBundled() {
        InputStream indexIn = anchor.getResourceAsStream("/assets/reccomplex/structure-index.txt");
        if (indexIn == null) {
            LOG.warn("Missing structure index");
            return;
        }
        String index = new String(readFully(indexIn), java.nio.charset.StandardCharsets.UTF_8);
        String[] lines = index.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String path = lines[i].trim();
            if (path.length() == 0) continue;
            InputStream in = anchor.getResourceAsStream("/" + path);
            if (in == null) continue;
            byte[] bytes = readFully(in);
            accept(path, bytes, false);
        }
    }

    private void loadExternal(File root) {
        if (root == null || !root.isDirectory()) return;
        File[] files = root.listFiles();
        if (files == null) return;
        for (int i = 0; i < files.length; i++) {
            File file = files[i];
            if (file.isDirectory()) {
                loadExternal(file);
                continue;
            }
            String name = file.getName().toLowerCase(Locale.ROOT);
            if (!(name.endsWith(".rcst") || name.endsWith(".rcig") || name.endsWith(".rcnc") || name.endsWith(".rcpt"))) continue;
            try {
                java.io.FileInputStream in = new java.io.FileInputStream(file);
                try {
                    accept(file.getName(), readFully(in), true);
                } finally {
                    in.close();
                }
            } catch (Exception ex) {
                LOG.warn("Could not read {}", file.getName(), ex);
            }
        }
    }

    private void accept(String path, byte[] bytes, boolean external) {
        String base = baseName(path);
        try {
            if (path.endsWith(".rcst") || path.endsWith(".RCST")) {
                Structure structure = readStructure(base, bytes);
                if (structure != null) structures.put(base, structure);
            } else if (path.endsWith(".rcig")) {
                Loot table = readLoot(bytes);
                if (table != null) loot.put(base, table);
            } else if (path.endsWith(".rcnc")) {
                Category category = readCategory(bytes);
                if (category != null) categories.put(base, category);
            } else if (path.endsWith(".rcpt")) {
                readPoem(new String(bytes, "UTF-8"));
            }
        } catch (Exception ex) {
            LOG.warn("Failed to load {}", path, ex);
        }
    }

    private Structure readStructure(String id, byte[] zipBytes) throws Exception {
        String json = null;
        byte[] nbt = null;
        ZipInputStream zip = new ZipInputStream(new java.io.ByteArrayInputStream(zipBytes));
        try {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                byte[] data = readFully(zip, false);
                if ("structure.json".equals(entry.getName())) json = new String(data, "UTF-8");
                else if ("worldData.nbt".equals(entry.getName())) nbt = data;
                zip.closeEntry();
            }
        } finally {
            zip.close();
        }
        if (json == null || nbt == null) return null;
        Map<String, Object> root = Json.object(Json.parse(json));
        Map<String, Object> world = Nbt.readGzip(nbt);
        Map<String, Object> blocks = Nbt.compound(world.get("blockCollection"));
        if (root == null || blocks == null) return null;
        Structure structure = new Structure();
        structure.id = id;
        structure.width = Nbt.integer(blocks, "width", 0);
        structure.height = Nbt.integer(blocks, "height", 0);
        structure.length = Nbt.integer(blocks, "length", 0);
        int volume = structure.width * structure.height * structure.length;
        if (volume <= 0) return null;
        List<Object> mapping = Nbt.list(blocks.get("mapping"));
        structure.palette = new String[mapping == null ? 0 : mapping.size()];
        for (int i = 0; mapping != null && i < mapping.size(); i++) {
            structure.palette[i] = String.valueOf(mapping.get(i));
        }
        Map<String, Object> blockTag = Nbt.compound(blocks.get("blocks"));
        structure.paletteIndex = new int[volume];
        if (blockTag != null && blockTag.get("blockBytes") instanceof byte[]) {
            byte[] raw = (byte[]) blockTag.get("blockBytes");
            for (int i = 0; i < volume && i < raw.length; i++) structure.paletteIndex[i] = raw[i] & 255;
        } else if (blockTag != null) {
            Map<String, Object> compressed = Nbt.compound(blockTag.get("blocksCompressed"));
            if (compressed != null) {
                byte[] packed = Nbt.bytes(compressed, "data_bytes");
                int bits = Nbt.integer(compressed, "data_bitLength", 0);
                int len = Nbt.integer(compressed, "data_length", volume);
                if (packed != null && bits > 0) {
                    int[] vals = BytePack.unpack(packed, bits, len);
                    for (int i = 0; i < volume && i < vals.length; i++) structure.paletteIndex[i] = vals[i];
                }
            }
        }
        structure.metas = Nbt.bytes(blocks, "metadata");
        if (structure.metas == null || structure.metas.length < volume) {
            structure.metas = new byte[volume];
        }
        structure.rotatable = Json.bool(root, "rotatable", false);
        structure.mirrorable = Json.bool(root, "mirrorable", false);
        readGeneration(structure, root);
        readTransformers(structure, root.get("transformers"));
        readTransformers(structure, root.get("blockTransformers"));
        ensureDefaultTransformers(structure);
        List<Object> tiles = Nbt.list(world.get("tileEntities"));
        readTiles(structure, tiles);
        readRawTiles(structure, Nbt.list(world.get("rcTiles")));
        List<Object> stateList = Nbt.list(world.get("rcStates"));
        if (stateList != null) {
            structure.states = new String[volume];
            for (int i = 0; i < volume && i < stateList.size(); i++) {
                if (stateList.get(i) instanceof String && ((String) stateList.get(i)).length() > 0) {
                    structure.states[i] = (String) stateList.get(i);
                }
            }
        }
        RcMaze.read(structure.id, root, tiles);
        RcMaze.bindSize(structure.id, structure.width, structure.height, structure.length, structure.rotatable);
        return structure;
    }

    private void readGeneration(Structure structure, Map<String, Object> root) {
        for (int i = villages.size() - 1; i >= 0; i--) {
            if (structure.id.equals(villages.get(i).structureId)) villages.remove(i);
        }
        int version = (int) Json.num(root, "version", 3);
        List<Object> infos = Json.array(root.get("generationInfos"));
        if (infos != null) {
            for (int i = 0; i < infos.size(); i++) {
                Map<String, Object> info = Json.object(infos.get(i));
                if (info == null) continue;
                String type = Json.str(info, "type");
                if ("vanilla".equals(type)) {
                    VillageHouse house = readVillage(structure.id, Json.object(info.get("generationInfo")));
                    if (house != null) villages.add(house);
                    continue;
                }
                if (!"natural".equals(type)) continue;
                Spawn spawn = readSpawn(Json.object(info.get("generationInfo")), false);
                if (spawn != null) structure.spawns.add(spawn);
            }
        }
        if (version == 1 || Json.has(root, "generationCategory")) {
            Spawn spawn = readSpawn(root, true);
            if (spawn != null && spawn.category != null) structure.spawns.add(spawn);
        }
        if (Json.has(root, "naturalGenerationInfo")) {
            Spawn spawn = readSpawn(Json.object(root.get("naturalGenerationInfo")), false);
            if (spawn != null) structure.spawns.add(spawn);
        }
    }

    private Spawn readSpawn(Map<String, Object> json, boolean flat) {
        if (json == null) return null;
        Spawn spawn = new Spawn();
        spawn.category = Json.str(json, "generationCategory");
        if (spawn.category == null) spawn.category = "decoration";
        spawn.baseWeight = Json.has(json, "generationWeight") ? Json.num(json, "generationWeight", 1) : 1;
        Map<String, Object> y = Json.object(json.get("generationY"));
        if (y == null) y = Json.object(json.get("y"));
        spawn.yMode = y == null ? "surface" : String.valueOf(y.get("selectionMode")).toLowerCase(Locale.ROOT);
        if ("null".equals(spawn.yMode)) spawn.yMode = "surface";
        spawn.yMin = y == null ? 0 : (int) Json.num(y, "minY", 0);
        spawn.yMax = y == null ? 0 : (int) Json.num(y, "maxY", 0);
        String biomePreset = Json.str(json, "biomeWeightsPreset");
        String dimPreset = Json.str(json, "dimensionWeightsPreset");
        if (flat) dimPreset = "overworld";
        if (biomePreset != null && PRESET_BIOMES.containsKey(biomePreset)) {
            spawn.biomes = copyRules(PRESET_BIOMES.get(biomePreset));
        } else if (Json.has(json, "generationBiomes")) {
            spawn.biomes = readRules(Json.array(json.get("generationBiomes")), true);
        } else {
            spawn.biomes = copyRules(PRESET_BIOMES.get("overworld"));
        }
        if (dimPreset != null && PRESET_DIMS.containsKey(dimPreset)) {
            spawn.dimensions = copyRules(PRESET_DIMS.get(dimPreset));
        } else if (Json.has(json, "generationDimensions")) {
            spawn.dimensions = readRules(Json.array(json.get("generationDimensions")), false);
        } else {
            spawn.dimensions = copyRules(PRESET_DIMS.get("overworld"));
        }
        Map<String, Object> limit = Json.object(json.get("spawnLimitation"));
        if (limit != null) spawn.maxCount = (int) Json.num(limit, "maxCount", 1);
        return spawn;
    }

    private static VillageHouse readVillage(String structureId, Map<String, Object> json) {
        if (json == null) return null;
        VillageHouse house = new VillageHouse();
        house.structureId = structureId;
        house.weight = Json.has(json, "generationWeight") ? Json.num(json, "generationWeight", 1) : 1;
        house.minBase = Json.num(json, "minBaseLimit", 0);
        house.maxBase = Json.num(json, "maxBaseLimit", 0);
        house.minScaled = Json.num(json, "minScaledLimit", 0);
        house.maxScaled = Json.num(json, "maxScaledLimit", 0);
        house.shiftX = (int) Json.num(json, "spawnShiftX", 0);
        house.shiftY = (int) Json.num(json, "spawnShiftY", 0);
        house.shiftZ = (int) Json.num(json, "spawnShiftZ", 0);
        house.front = frontCode(Json.str(json, "front"));
        house.biome = Json.str(json, "biomeExpression");
        if (house.biome == null) house.biome = "";
        return house;
    }

    private static int frontCode(String name) {
        if (name == null) return 1;
        if ("EAST".equalsIgnoreCase(name)) return 0;
        if ("WEST".equalsIgnoreCase(name)) return 2;
        if ("SOUTH".equalsIgnoreCase(name)) return 3;
        return 1;
    }

    private static List<Rule> readRules(List<Object> array, boolean biome) {
        List<Rule> rules = new ArrayList<Rule>();
        if (array == null) return rules;
        for (int i = 0; i < array.size(); i++) {
            Map<String, Object> obj = Json.object(array.get(i));
            if (obj == null) continue;
            String expr = Json.str(obj, biome ? "biomes" : "dimensions");
            if (expr == null) expr = Json.str(obj, biome ? "biome" : "dimension");
            if (expr == null) continue;
            if (expr.startsWith("Type:")) expr = "$" + expr.substring(5).replace(",", " & $");
            double weight = Json.has(obj, "weight") ? Json.num(obj, "weight", 1) : 1;
            rules.add(new Rule(expr, weight));
        }
        return rules;
    }

    private void readTransformers(Structure structure, Object node) {
        List<Object> list = Json.array(node);
        if (list == null) return;
        for (int i = 0; i < list.size(); i++) {
            Map<String, Object> wrap = Json.object(list.get(i));
            if (wrap == null) continue;
            Xform xform = new Xform();
            xform.type = Json.str(wrap, "type");
            Map<String, Object> body = Json.object(wrap.get("transformer"));
            if (body == null) body = wrap;
            String source = Json.str(body, "source");
            if (source != null) {
                if (Json.has(body, "sourceMetadata")) xform.expr = source + " & #" + (int) Json.num(body, "sourceMetadata", 0);
                else xform.expr = source;
            } else {
                xform.expr = Json.str(body, "sourceExpression");
            }
            xform.erosion = (float) Json.num(body, "blockErosion", 0);
            xform.vines = (float) Json.num(body, "vineGrowth", 0);
            xform.direction = Json.str(body, "decayDirection");
            if (xform.direction == null) xform.direction = "DOWN";
            boolean ruins = "ruins".equals(xform.type);
            xform.minDecay = (float) Json.num(body, "minDecay", 0);
            xform.maxDecay = (float) Json.num(body, "maxDecay", ruins ? 0.9 : 0);
            xform.chaos = (float) Json.num(body, "decayChaos", ruins ? 0.3 : 0);
            xform.density = (float) Json.num(body, "decayValueDensity", ruins ? 0.04 : 0);
            if ("natural".equals(xform.type) || "naturalAir".equals(xform.type)) {
                xform.spread = Json.num(body, "naturalExpansionDistance", 4);
                xform.spreadRandom = Json.num(body, "naturalExpansionRandomization", "naturalAir".equals(xform.type) ? 10 : 6);
            }
            String dest = Json.str(body, "dest");
            if (dest != null) {
                xform.destId = dest;
                List<Object> metas = Json.array(body.get("destMetadata"));
                xform.destMeta = metas == null || metas.isEmpty() || !(metas.get(0) instanceof Number) ? 0 : ((Number) metas.get(0)).intValue();
            }
            List<Object> destination = Json.array(body.get("destination"));
            if (destination != null && !destination.isEmpty()) {
                Map<String, Object> first = Json.object(destination.get(0));
                if (first != null && Json.str(first, "block") != null) {
                    xform.destId = Json.str(first, "block");
                    xform.destMeta = (int) Json.num(first, "metadata", 0);
                }
            }
            if (xform.type != null) structure.transforms.add(xform);
        }
    }

    /**
     * Every structure starts with these four, then the file's own transformers are added on top.
     * A file that already names the same block and metadata is left alone so the air flood does not run twice.
     */
    private void ensureDefaultTransformers(Structure structure) {
        if (!covered(structure, "naturalAir", "reccomplex:generic_space", 1)) {
            structure.transforms.add(0, marker("naturalAir", "reccomplex:generic_space & #1", null, 4, 10));
        }
        if (!covered(structure, "negativeSpace", "reccomplex:generic_space", 0)) {
            structure.transforms.add(0, marker("negativeSpace", "reccomplex:generic_space & #0", null, 4, 6));
        }
        if (!covered(structure, "natural", "reccomplex:generic_solid", 0)) {
            structure.transforms.add(0, marker("natural", "reccomplex:generic_solid & #0", null, 4, 6));
        }
        if (!covered(structure, "replace", "reccomplex:generic_solid", 1)) {
            structure.transforms.add(0, marker("replace", "reccomplex:generic_solid & #1", "minecraft:air", 4, 6));
        }
    }

    private boolean covered(Structure structure, String type, String block, int meta) {
        for (int i = 0; i < structure.transforms.size(); i++) {
            Xform xform = structure.transforms.get(i);
            if (type.equals(xform.type) && blockMatches(xform.expr, block, meta)) return true;
        }
        return false;
    }

    private static Xform marker(String type, String expr, String dest, double spread, double spreadRandom) {
        Xform xform = new Xform();
        xform.type = type;
        xform.expr = expr;
        xform.destId = dest;
        xform.spread = spread;
        xform.spreadRandom = spreadRandom;
        return xform;
    }

    private void readTiles(Structure structure, List<Object> tiles) {
        if (tiles == null) return;
        for (int i = 0; i < tiles.size(); i++) {
            Map<String, Object> tag = Nbt.compound(tiles.get(i));
            if (tag == null) continue;
            Tile tile = new Tile();
            tile.x = Nbt.integer(tag, "x", 0);
            tile.y = Nbt.integer(tag, "y", 0);
            tile.z = Nbt.integer(tag, "z", 0);
            String type = Nbt.str(tag, "id");
            if ("Chest".equals(type) || "Trap".equals(type)) {
                tile.kind = "chest";
                tile.calls.addAll(chestCalls(tag));
                if (!tile.calls.isEmpty()) tile.name = tile.calls.get(0).name;
            } else if ("Sign".equals(type)) {
                tile.kind = "sign";
                tile.lines = new String[]{signLine(tag, "Text1"), signLine(tag, "Text2"), signLine(tag, "Text3"), signLine(tag, "Text4")};
            } else if ("MobSpawner".equals(type)) {
                tile.kind = "spawner";
                tile.name = Nbt.str(tag, "EntityId");
            } else if ("Skull".equals(type)) {
                tile.kind = "skull";
                tile.rot = Nbt.integer(tag, "Rot", 0);
                tile.extra = Nbt.integer(tag, "SkullType", 0);
            } else {
                continue;
            }
            if (tile.x < 0 || tile.y < 0 || tile.z < 0 || tile.x >= structure.width || tile.y >= structure.height || tile.z >= structure.length) continue;
            structure.tiles.put(Integer.valueOf(structure.index(tile.x, tile.y, tile.z)), tile);
        }
    }

    private void readRawTiles(Structure structure, List<Object> tiles) {
        if (tiles == null) return;
        for (int i = 0; i < tiles.size(); i++) {
            Map<String, Object> tag = Nbt.compound(tiles.get(i));
            if (tag == null) continue;
            String data = Nbt.str(tag, "data");
            if (data == null) continue;
            Tile tile = new Tile();
            tile.kind = "raw";
            tile.name = data;
            tile.x = Nbt.integer(tag, "x", 0);
            tile.y = Nbt.integer(tag, "y", 0);
            tile.z = Nbt.integer(tag, "z", 0);
            if (tile.x < 0 || tile.y < 0 || tile.z < 0 || tile.x >= structure.width || tile.y >= structure.height || tile.z >= structure.length) continue;
            structure.tiles.put(Integer.valueOf(structure.index(tile.x, tile.y, tile.z)), tile);
        }
    }

    private static List<LootCall> chestCalls(Map<String, Object> tag) {
        List<LootCall> calls = new ArrayList<LootCall>();
        List<Object> items = Nbt.list(tag.get("Items"));
        if (items == null) return calls;
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> item = Nbt.compound(items.get(i));
            if (item == null) continue;
            int kind = generatorKind(item.get("id"));
            if (kind < 0) continue;
            Map<String, Object> itemTag = Nbt.compound(item.get("tag"));
            String key = null;
            int min = 4;
            int max = 8;
            if (itemTag != null) {
                key = Nbt.str(itemTag, "itemCollectionKey");
                if (key == null) {
                    Map<String, Object> display = Nbt.compound(itemTag.get("display"));
                    if (display != null) key = Nbt.str(display, "Name");
                }
                if (itemTag.get("itemCountMin") instanceof Number) min = ((Number) itemTag.get("itemCountMin")).intValue();
                if (itemTag.get("itemCountMax") instanceof Number) max = ((Number) itemTag.get("itemCountMax")).intValue();
            }
            if (key == null) continue;
            LootCall call = new LootCall();
            call.name = key;
            if (kind == 0 || vanillaChest(key)) {
                call.min = min;
                call.max = max < min ? min : max;
            } else {
                call.min = 1;
                call.max = 1;
            }
            calls.add(call);
        }
        return calls;
    }

    /** 0 = multi tag (item 4098), 1 = single or component tag. -1 = a normal item. */
    private static int generatorKind(Object id) {
        if (id instanceof Number) {
            int num = ((Number) id).intValue();
            if (num == 4098) return 0;
            if (num == 4099 || num == 4100) return 1;
            return -1;
        }
        if (id instanceof String) {
            String text = ((String) id).toLowerCase(Locale.ROOT);
            if (text.indexOf("component") >= 0 || text.indexOf("single") >= 0) return 1;
            if (text.indexOf("inventory") >= 0) return 0;
        }
        return -1;
    }

    private static String signLine(Map<String, Object> tag, String key) {
        String line = Nbt.str(tag, key);
        if (line == null) return "";
        if (line.startsWith("\"") && line.endsWith("\"") && line.length() >= 2) line = line.substring(1, line.length() - 1);
        return line;
    }

    private static Resolved resolve(Structure structure, String id, int meta, int turns, boolean mirror, Random random) {
        for (int i = 0; i < structure.transforms.size(); i++) {
            Xform xform = structure.transforms.get(i);
            if (!"replace".equals(xform.type) || xform.destId == null) continue;
            if (!blockMatches(xform.expr, id, meta)) continue;
            id = xform.destId;
            meta = xform.destMeta;
        }
        LegacyBlocks.Out out = LegacyBlocks.convert(id, meta, turns, mirror);
        int kind = out.kind;
        for (int i = 0; i < structure.transforms.size(); i++) {
            Xform xform = structure.transforms.get(i);
            if (xform.expr == null || !blockMatches(xform.expr, id, meta)) continue;
            if ("naturalAir".equals(xform.type)) kind = LegacyBlocks.AIR;
            else if ("negativeSpace".equals(xform.type)) kind = LegacyBlocks.SKIP;
            else if ("natural".equals(xform.type)) kind = LegacyBlocks.NATURAL;
        }
        Resolved resolved = new Resolved();
        resolved.kind = kind;
        resolved.id = out.id;
        resolved.props = out.props;
        return resolved;
    }

    private static boolean blockMatches(String expr, String id, int meta) {
        if (expr == null || expr.length() == 0) return false;
        String[] parts = expr.split("&");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            if (part.startsWith("#")) {
                int want;
                try {
                    want = Integer.parseInt(part.substring(1).trim());
                } catch (NumberFormatException ex) {
                    return false;
                }
                if (meta != want) return false;
            } else if (!sameBlock(part, id)) {
                return false;
            }
        }
        return true;
    }

    /** generic_space is stored as negativeSpace in the old structure files, and it is the same block. */
    private static boolean sameBlock(String saved, String placed) {
        return canonBlock(saved).equals(canonBlock(placed));
    }

    private static String canonBlock(String id) {
        if ("reccomplex:negativeSpace".equals(id) || "reccomplex:generic_space".equals(id)) return "reccomplex:generic_space";
        if ("reccomplex:genericSolid".equals(id) || "reccomplex:generic_solid".equals(id)) return "reccomplex:generic_solid";
        return id == null ? "" : id;
    }

    /** Standing torches stay on their post. A wall torch keeps a facing only when the flame points into air. */
    private void aimTorch(RcWorld world, int x, int y, int z, Resolved resolved) {
        boolean redstone = resolved.id.indexOf("redstone") >= 0;
        String facing = prop(resolved.props, "facing");
        if (facing == null && holdsTorch(world, x, y, z)) return;
        String side = torchFacing(world, x, y, z, facing);
        if (side != null) {
            resolved.id = redstone ? "minecraft:redstone_wall_torch" : "minecraft:wall_torch";
            resolved.props = "facing=" + side;
            return;
        }
        if (holdsTorch(world, x, y, z)) {
            resolved.id = redstone ? "minecraft:redstone_torch" : "minecraft:torch";
            resolved.props = "";
            return;
        }
        String buried = sturdySide(world, x, y, z);
        if (buried == null) return;
        resolved.id = redstone ? "minecraft:redstone_wall_torch" : "minecraft:wall_torch";
        resolved.props = "facing=" + buried;
    }

    /** After decay, drop decorations whose support is gone and put vines back on a full face. */
    private void anchorDecorations(RcWorld world, Structure structure, int originX, int originY, int originZ, int turns) {
        int rotW = (turns & 1) == 1 ? structure.length : structure.width;
        int rotL = (turns & 1) == 1 ? structure.width : structure.length;
        int y1 = originY + structure.height - 1;
        if (y1 >= world.maxY()) y1 = world.maxY() - 1;
        for (int y = y1; y >= originY; y--) {
            for (int z = originZ; z < originZ + rotL; z++) {
                for (int x = originX; x < originX + rotW; x++) {
                    String state = world.blockState(x, y, z);
                    if (state == null) continue;
                    if (state.startsWith("minecraft:ladder")) anchorLadder(world, x, y, z, state);
                    else if (state.indexOf("torch") >= 0) anchorTorch(world, x, y, z, state);
                    else if (state.startsWith("minecraft:vine")) anchorVine(world, x, y, z, state);
                }
            }
        }
    }

    private void anchorLadder(RcWorld world, int x, int y, int z, String state) {
        String facing = prop(state, "facing");
        if (facing != null && solidFace(world, x, y, z, opposite(facing))) return;
        String side = sturdySide(world, x, y, z);
        if (side == null) world.setBlock(x, y, z, "minecraft:air", "");
        else world.setBlock(x, y, z, "minecraft:ladder", "facing=" + side);
    }

    private void anchorTorch(RcWorld world, int x, int y, int z, String state) {
        boolean redstone = state.indexOf("redstone") >= 0;
        boolean wall = state.indexOf("wall_torch") >= 0;
        String facing = prop(state, "facing");
        if (!wall && holdsTorch(world, x, y, z)) return;
        String side = torchFacing(world, x, y, z, wall ? facing : null);
        if (side != null) {
            if (wall && side.equals(facing)) return;
            world.setBlock(x, y, z, redstone ? "minecraft:redstone_wall_torch" : "minecraft:wall_torch", "facing=" + side);
            return;
        }
        if (holdsTorch(world, x, y, z)) {
            world.setBlock(x, y, z, redstone ? "minecraft:redstone_torch" : "minecraft:torch", "");
            return;
        }
        String buried = sturdySide(world, x, y, z);
        if (buried == null) world.setBlock(x, y, z, "minecraft:air", "");
        else world.setBlock(x, y, z, redstone ? "minecraft:redstone_wall_torch" : "minecraft:wall_torch", "facing=" + buried);
    }

    private void anchorVine(RcWorld world, int x, int y, int z, String state) {
        String[] faces = {"north", "south", "east", "west"};
        StringBuilder props = new StringBuilder();
        boolean any = false;
        for (int i = 0; i < faces.length; i++) {
            boolean on = "true".equals(prop(state, faces[i])) && solidFace(world, x, y, z, faces[i]);
            if (on) any = true;
            if (props.length() > 0) props.append(',');
            props.append(faces[i]).append('=').append(on);
        }
        boolean up = "true".equals(prop(state, "up")) && solidFace(world, x, y, z, "up");
        if (up) any = true;
        props.append(",up=").append(up);
        if (any) {
            world.setBlock(x, y, z, "minecraft:vine", props.toString());
            return;
        }
        for (int i = 0; i < faces.length; i++) {
            if (!solidFace(world, x, y, z, faces[i])) continue;
            world.setBlock(x, y, z, "minecraft:vine", vineProps(faces[i]));
            return;
        }
        world.setBlock(x, y, z, "minecraft:air", "");
    }

    /** Facing whose base is a full block and whose flame points into air. prefer wins when it still qualifies. */
    private String torchFacing(RcWorld world, int x, int y, int z, String prefer) {
        if (prefer != null && solidFace(world, x, y, z, opposite(prefer)) && !solidFace(world, x, y, z, prefer)) return prefer;
        String[] faces = {"north", "south", "east", "west"};
        for (int i = 0; i < faces.length; i++) {
            if (solidFace(world, x, y, z, opposite(faces[i])) && !solidFace(world, x, y, z, faces[i])) return faces[i];
        }
        return null;
    }

    /** Facing that looks away from the first full neighbor, or null. */
    private String sturdySide(RcWorld world, int x, int y, int z) {
        String[] faces = {"north", "south", "east", "west"};
        for (int i = 0; i < faces.length; i++) {
            if (solidFace(world, x, y, z, opposite(faces[i]))) return faces[i];
        }
        return null;
    }

    /** Standing torches sit on a full top or on a fence post. */
    private boolean holdsTorch(RcWorld world, int x, int y, int z) {
        if (solidFace(world, x, y, z, "down")) return true;
        String below = world.blockName(x, y - 1, z);
        return below != null && below.indexOf("fence") >= 0 && below.indexOf("fence_gate") < 0;
    }

    private boolean solidFace(RcWorld world, int x, int y, int z, String from) {
        int nx = x + ( "east".equals(from) ? 1 : "west".equals(from) ? -1 : 0);
        int ny = y + ("down".equals(from) ? -1 : "up".equals(from) ? 1 : 0);
        int nz = z + ("south".equals(from) ? 1 : "north".equals(from) ? -1 : 0);
        if (ny < world.minY() || ny >= world.maxY()) return false;
        String name = world.blockName(nx, ny, nz);
        if (name == null || isAir(name) || world.isReplaceable(nx, ny, nz) || world.isPlant(nx, ny, nz)) return false;
        return name.indexOf("fence") < 0 && name.indexOf("torch") < 0 && name.indexOf("rail") < 0
                && name.indexOf("ladder") < 0 && name.indexOf("vine") < 0 && name.indexOf("sign") < 0
                && name.indexOf("chest") < 0 && name.indexOf("lever") < 0 && name.indexOf("button") < 0
                && name.indexOf("door") < 0 && name.indexOf("carpet") < 0 && name.indexOf("pressure_plate") < 0
                && name.indexOf("glass") < 0 && name.indexOf("bars") < 0 && name.indexOf("leaves") < 0
                && name.indexOf("stairs") < 0 && name.indexOf("slab") < 0 && name.indexOf("bed") < 0;
    }

    private static String opposite(String face) {
        if ("north".equals(face)) return "south";
        if ("south".equals(face)) return "north";
        if ("east".equals(face)) return "west";
        if ("west".equals(face)) return "east";
        if ("up".equals(face)) return "down";
        return "up";
    }

    private void giveChest(RcWorld world, int x, int y, int z, List<RcStack> stacks, String vanilla) {
        if (!stacks.isEmpty()) {
            world.fillChest(x, y, z, stacks);
            return;
        }
        if (vanilla != null) world.setLootTable(x, y, z, vanilla);
    }

    /** Vanilla chest hooks used by the original structures. A single tag of one of these still fills a whole chest. */
    private static boolean vanillaChest(String name) {
        return vanillaTableName(name) != null;
    }

    /** Vanilla chest hooks used by the original structures. Opening the chest rolls this table. */
    private static String vanillaTable(Tile tile) {
        for (int i = 0; i < tile.calls.size(); i++) {
            String table = vanillaTableName(tile.calls.get(i).name);
            if (table != null) return table;
        }
        return null;
    }

    private static String vanillaTableName(String name) {
        if (name == null) return null;
        String key = name.toLowerCase(Locale.ROOT);
        if ("mineshaftcorridor".equals(key)) return "minecraft:chests/abandoned_mineshaft";
        if ("dungeonchest".equals(key)) return "minecraft:chests/simple_dungeon";
        if ("pyramidjunglechest".equals(key)) return "minecraft:chests/jungle_temple";
        if ("pyramiddesertychest".equals(key)) return "minecraft:chests/desert_pyramid";
        if ("strongholdlibrary".equals(key)) return "minecraft:chests/stronghold_library";
        if ("strongholdcorridor".equals(key)) return "minecraft:chests/stronghold_corridor";
        if ("strongholdcrossing".equals(key)) return "minecraft:chests/stronghold_crossing";
        if ("villageblacksmith".equals(key)) return "minecraft:chests/village/village_weaponsmith";
        return null;
    }

    /** Blocks that pop unless the block they hang on is already in the world. */
    private static boolean hangs(String id) {
        if (id == null) return false;
        return "minecraft:ladder".equals(id) || "minecraft:vine".equals(id) || "minecraft:lever".equals(id)
                || "minecraft:tripwire_hook".equals(id) || "minecraft:tripwire".equals(id)
                || "minecraft:redstone_wire".equals(id) || "minecraft:snow".equals(id)
                || id.endsWith("_torch") || id.endsWith("_sign") || id.endsWith("_wall_sign")
                || id.endsWith("_button") || id.endsWith("_carpet") || id.endsWith("_pressure_plate")
                || id.endsWith("_rail") || "minecraft:rail".equals(id);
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

    private static String prop(String props, String key) {
        if (props == null) return null;
        String[] parts = props.split(",");
        for (int i = 0; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq > 0 && parts[i].substring(0, eq).equals(key)) return parts[i].substring(eq + 1);
        }
        return null;
    }

    private static String replaceProp(String props, String key, String value) {
        String[] parts = props.split(",");
        StringBuilder sb = new StringBuilder();
        boolean found = false;
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].length() == 0) continue;
            int eq = parts[i].indexOf('=');
            String k = eq > 0 ? parts[i].substring(0, eq) : parts[i];
            String v = k.equals(key) ? value : (eq > 0 ? parts[i].substring(eq + 1) : "");
            if (k.equals(key)) found = true;
            if (sb.length() > 0) sb.append(',');
            sb.append(k).append('=').append(v);
        }
        if (!found) {
            if (sb.length() > 0) sb.append(',');
            sb.append(key).append('=').append(value);
        }
        return sb.toString();
    }

    private static String skullBlock(int type) {
        if (type == 1) return "minecraft:wither_skeleton_skull";
        if (type == 2) return "minecraft:zombie_head";
        if (type == 3) return "minecraft:player_head";
        if (type == 4) return "minecraft:creeper_head";
        return "minecraft:skeleton_skull";
    }

    static String entityId(String raw) {
        if (raw == null || raw.length() == 0) return "minecraft:zombie";
        if (raw.indexOf(':') >= 0) return raw;
        if ("PigZombie".equals(raw)) return "minecraft:zombified_piglin";
        if ("LavaSlime".equals(raw)) return "minecraft:magma_cube";
        if ("CaveSpider".equals(raw)) return "minecraft:cave_spider";
        if ("EntityHorse".equals(raw)) return "minecraft:horse";
        if ("VillagerGolem".equals(raw)) return "minecraft:iron_golem";
        if ("SnowMan".equals(raw)) return "minecraft:snow_golem";
        if ("Ozelot".equals(raw)) return "minecraft:ocelot";
        if ("MushroomCow".equals(raw)) return "minecraft:mooshroom";
        if ("Giant".equals(raw)) return "minecraft:zombie";
        StringBuilder sb = new StringBuilder("minecraft:");
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Character.isUpperCase(c) && i > 0) sb.append('_');
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    private Loot readLoot(byte[] bytes) {
        Map<String, Object> json = Json.object(Json.parse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)));
        if (json == null) return null;
        Loot table = new Loot();
        table.min = (int) Json.num(json, "minItems", 1);
        table.max = (int) Json.num(json, "maxItems", table.min);
        List<Object> contents = Json.array(json.get("contents"));
        if (contents != null) {
            for (int i = 0; i < contents.size(); i++) {
                Map<String, Object> entry = Json.object(contents.get(i));
                if (entry == null) continue;
                Map<String, Object> item = Json.object(entry.get("item"));
                if (item == null) continue;
                LootEntry lootEntry = new LootEntry();
                lootEntry.weight = Json.num(entry, "weight", 1);
                lootEntry.genMin = (int) Json.num(entry, "genMin", 1);
                lootEntry.genMax = (int) Json.num(entry, "genMax", lootEntry.genMin);
                lootEntry.item = itemId(Json.str(item, "id"), (int) Json.num(item, "damage", 0));
                table.entries.add(lootEntry);
            }
        }
        return table;
    }

    private static String itemId(String id, int damage) {
        if (id == null) return "minecraft:stone";
        if ("reccomplex:bookGenerationTag".equals(id) || "minecraft:bookGenerationTag".equals(id)) return "book";
        if ("reccomplex:artifactGenerationTag".equals(id)) return "artifact";
        if ("minecraft:red_flower".equals(id)) return LegacyBlocks.convert("minecraft:red_flower", damage, 0, false).id;
        if ("minecraft:yellow_flower".equals(id)) return "minecraft:dandelion";
        if ("minecraft:double_plant".equals(id)) return LegacyBlocks.convert("minecraft:double_plant", damage, 0, false).id;
        if ("minecraft:fish".equals(id)) {
            if (damage == 1) return "minecraft:salmon";
            if (damage == 2) return "minecraft:tropical_fish";
            if (damage == 3) return "minecraft:pufferfish";
            return "minecraft:cod";
        }
        if ("minecraft:dye".equals(id)) return dye(damage);
        if ("minecraft:web".equals(id)) return "minecraft:cobweb";
        if ("minecraft:melon_block".equals(id)) return "minecraft:melon";
        if ("minecraft:speckled_melon".equals(id)) return "minecraft:glistering_melon_slice";
        if ("minecraft:fire_charge".equals(id)) return "minecraft:fire_charge";
        if ("minecraft:potion".equals(id)) return "minecraft:potion";
        if ("minecraft:sapling".equals(id)) return "minecraft:oak_sapling";
        if ("minecraft:reeds".equals(id)) return "minecraft:sugar_cane";
        if ("minecraft:skull".equals(id)) return skullItem(damage);
        return id;
    }

    private static String skullItem(int damage) {
        if (damage == 1) return "minecraft:wither_skeleton_skull";
        if (damage == 2) return "minecraft:zombie_head";
        if (damage == 3) return "minecraft:player_head";
        if (damage == 4) return "minecraft:creeper_head";
        return "minecraft:skeleton_skull";
    }

    private void loadVanillaLoot() {
        vanilla("dungeonChest",
                "minecraft:saddle", 1, 1, 10, "minecraft:iron_ingot", 1, 4, 10, "minecraft:bread", 1, 1, 10,
                "minecraft:wheat", 1, 4, 10, "minecraft:gunpowder", 1, 4, 10, "minecraft:string", 1, 4, 10,
                "minecraft:bucket", 1, 1, 10, "minecraft:golden_apple", 1, 1, 1, "minecraft:redstone", 1, 4, 10,
                "minecraft:music_disc_13", 1, 1, 4, "minecraft:music_disc_cat", 1, 1, 4, "minecraft:name_tag", 1, 1, 10,
                "minecraft:golden_horse_armor", 1, 1, 2, "minecraft:iron_horse_armor", 1, 1, 5, "minecraft:diamond_horse_armor", 1, 1, 1);
        vanilla("mineshaftCorridor",
                "minecraft:iron_ingot", 1, 5, 10, "minecraft:gold_ingot", 1, 3, 5, "minecraft:redstone", 4, 9, 5,
                "minecraft:lapis_lazuli", 4, 9, 5, "minecraft:diamond", 1, 2, 3, "minecraft:coal", 3, 8, 10,
                "minecraft:bread", 1, 3, 15, "minecraft:iron_pickaxe", 1, 1, 1, "minecraft:rail", 4, 8, 1,
                "minecraft:melon_seeds", 2, 4, 10, "minecraft:pumpkin_seeds", 2, 4, 10, "minecraft:saddle", 1, 1, 3,
                "minecraft:iron_horse_armor", 1, 1, 1);
        vanilla("pyramidJungleChest",
                "minecraft:diamond", 1, 3, 3, "minecraft:iron_ingot", 1, 5, 10, "minecraft:gold_ingot", 2, 7, 15,
                "minecraft:emerald", 1, 3, 2, "minecraft:bone", 4, 6, 20, "minecraft:rotten_flesh", 3, 7, 16,
                "minecraft:saddle", 1, 1, 3, "minecraft:iron_horse_armor", 1, 1, 1, "minecraft:golden_horse_armor", 1, 1, 1,
                "minecraft:diamond_horse_armor", 1, 1, 1);
        vanilla("pyramidDesertyChest",
                "minecraft:diamond", 1, 3, 3, "minecraft:iron_ingot", 1, 5, 10, "minecraft:gold_ingot", 2, 7, 15,
                "minecraft:emerald", 1, 3, 2, "minecraft:bone", 4, 6, 20, "minecraft:rotten_flesh", 3, 7, 16,
                "minecraft:saddle", 1, 1, 3, "minecraft:iron_horse_armor", 1, 1, 1, "minecraft:golden_horse_armor", 1, 1, 1,
                "minecraft:diamond_horse_armor", 1, 1, 1, "minecraft:enchanted_book", 1, 1, 1);
        vanilla("strongholdLibrary",
                "minecraft:book", 1, 3, 20, "minecraft:paper", 2, 7, 20, "minecraft:map", 1, 1, 1,
                "minecraft:compass", 1, 1, 1, "minecraft:enchanted_book", 1, 1, 10);
        vanilla("strongholdCorridor",
                "minecraft:ender_pearl", 1, 1, 10, "minecraft:diamond", 1, 3, 3, "minecraft:iron_ingot", 1, 5, 10,
                "minecraft:gold_ingot", 1, 3, 5, "minecraft:redstone", 4, 9, 5, "minecraft:bread", 1, 3, 15,
                "minecraft:apple", 1, 3, 15, "minecraft:iron_pickaxe", 1, 1, 5, "minecraft:iron_sword", 1, 1, 5,
                "minecraft:iron_chestplate", 1, 1, 5, "minecraft:iron_helmet", 1, 1, 5, "minecraft:iron_leggings", 1, 1, 5,
                "minecraft:iron_boots", 1, 1, 5, "minecraft:golden_apple", 1, 1, 1, "minecraft:saddle", 1, 1, 1,
                "minecraft:iron_horse_armor", 1, 1, 1, "minecraft:golden_horse_armor", 1, 1, 1, "minecraft:diamond_horse_armor", 1, 1, 1);
        vanilla("strongholdCrossing",
                "minecraft:iron_ingot", 1, 5, 10, "minecraft:gold_ingot", 1, 3, 5, "minecraft:redstone", 4, 9, 5,
                "minecraft:bread", 1, 3, 15, "minecraft:apple", 1, 3, 15, "minecraft:iron_pickaxe", 1, 1, 5,
                "minecraft:iron_sword", 1, 1, 5, "minecraft:iron_chestplate", 1, 1, 5, "minecraft:iron_helmet", 1, 1, 5,
                "minecraft:iron_leggings", 1, 1, 5, "minecraft:iron_boots", 1, 1, 5, "minecraft:golden_apple", 1, 1, 1,
                "minecraft:saddle", 1, 1, 1, "minecraft:iron_horse_armor", 1, 1, 1, "minecraft:golden_horse_armor", 1, 1, 1,
                "minecraft:diamond_horse_armor", 1, 1, 1);
        vanilla("villageBlacksmith",
                "minecraft:diamond", 1, 3, 3, "minecraft:iron_ingot", 1, 5, 10, "minecraft:gold_ingot", 1, 3, 5,
                "minecraft:bread", 1, 3, 15, "minecraft:apple", 1, 3, 15, "minecraft:iron_pickaxe", 1, 1, 5,
                "minecraft:iron_sword", 1, 1, 5, "minecraft:iron_chestplate", 1, 1, 5, "minecraft:iron_helmet", 1, 1, 5,
                "minecraft:iron_leggings", 1, 1, 5, "minecraft:iron_boots", 1, 1, 5, "minecraft:obsidian", 3, 7, 5,
                "minecraft:oak_sapling", 3, 7, 5, "minecraft:saddle", 1, 1, 3, "minecraft:iron_horse_armor", 1, 1, 1,
                "minecraft:diamond_horse_armor", 1, 1, 1);
        vanilla("bonusChest",
                "minecraft:stick", 1, 3, 10, "minecraft:oak_planks", 1, 3, 10, "minecraft:oak_log", 1, 3, 10,
                "minecraft:stone_axe", 1, 1, 3, "minecraft:wooden_axe", 1, 1, 3, "minecraft:stone_pickaxe", 1, 1, 3,
                "minecraft:wooden_pickaxe", 1, 1, 3, "minecraft:apple", 2, 3, 5);
    }

    private void vanilla(String name, Object... rows) {
        if (loot.containsKey(name)) return;
        Loot table = new Loot();
        for (int i = 0; i + 3 < rows.length; i += 4) {
            LootEntry entry = new LootEntry();
            entry.item = String.valueOf(rows[i]);
            entry.genMin = ((Integer) rows[i + 1]).intValue();
            entry.genMax = ((Integer) rows[i + 2]).intValue();
            entry.weight = ((Integer) rows[i + 3]).intValue();
            table.entries.add(entry);
        }
        loot.put(name, table);
    }

    private static String dye(int damage) {
        switch (damage & 15) {
            case 0: return "minecraft:ink_sac";
            case 1: return "minecraft:red_dye";
            case 2: return "minecraft:green_dye";
            case 3: return "minecraft:cocoa_beans";
            case 4: return "minecraft:lapis_lazuli";
            case 5: return "minecraft:purple_dye";
            case 6: return "minecraft:cyan_dye";
            case 7: return "minecraft:light_gray_dye";
            case 8: return "minecraft:gray_dye";
            case 9: return "minecraft:pink_dye";
            case 10: return "minecraft:lime_dye";
            case 11: return "minecraft:yellow_dye";
            case 12: return "minecraft:light_blue_dye";
            case 13: return "minecraft:magenta_dye";
            case 14: return "minecraft:orange_dye";
            default: return "minecraft:white_dye";
        }
    }

    private Category readCategory(byte[] bytes) {
        Map<String, Object> json = Json.object(Json.parse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)));
        if (json == null) return null;
        Category category = new Category();
        category.chance = (float) Json.num(json, "defaultSpawnChance", 0.01);
        return category;
    }

    private void readPoem(String text) {
        String section = "";
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.startsWith("***")) {
                String title = line.substring(3).trim().toLowerCase(Locale.ROOT);
                if (title.indexOf("plural") >= 0) section = "plural";
                else if (title.indexOf("abstract") >= 0) section = "abstract";
                else if (title.indexOf("concrete") >= 0) section = "concrete";
                else section = "";
                continue;
            }
            if (section.length() == 0 || line.length() == 0) continue;
            List<String> list = poemWords.get(section);
            if (list == null) {
                list = new ArrayList<String>();
                poemWords.put(section, list);
            }
            list.add(line);
        }
    }

    private void readConfig() {
        if (configDir == null) return;
        File file = new File(configDir, "reccomplex.cfg");
        if (!file.isFile()) {
            try {
                if (!configDir.isDirectory()) configDir.mkdirs();
                java.io.PrintWriter out = new java.io.PrintWriter(file, "UTF-8");
                try {
                    out.println("# Recurrent Complex");
                    out.println("spawnChance=1.0");
                    out.println("minDistance=30");
                    out.println("avoidOverlap=true");
                    out.println("honorMapFeatures=true");
                } finally {
                    out.close();
                }
            } catch (Exception ignored) {
                return;
            }
        }
        java.util.Properties properties = new java.util.Properties();
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(file);
            try {
                properties.load(in);
            } finally {
                in.close();
            }
        } catch (Exception ex) {
            LOG.warn("Could not read reccomplex.cfg", ex);
            return;
        }
        spawnModifier = parseFloat(properties.getProperty("spawnChance"), 1.0F);
        minDistance = parseFloat(properties.getProperty("minDistance"), 30.0F);
        avoidOverlap = !"false".equalsIgnoreCase(properties.getProperty("avoidOverlap"));
        honorMapFeatures = !"false".equalsIgnoreCase(properties.getProperty("honorMapFeatures"));
    }

    private static float parseFloat(String raw, float fallback) {
        if (raw == null) return fallback;
        try {
            return Float.parseFloat(raw.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String baseName(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static byte[] readFully(InputStream in) {
        return readFully(in, true);
    }

    private static byte[] readFully(InputStream in, boolean close) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return out.toByteArray();
        } catch (Exception ex) {
            return new byte[0];
        } finally {
            if (close) {
                try { in.close(); } catch (Exception ignored) {}
            }
        }
    }

    private void registerDefaults() {
        categories.put("decoration", new Category(0.0125F));
        categories.put("frequent", new Category(0.0666F));
        categories.put("adventure", new Category(0.002F));
        categories.put("rare", new Category(0.0004F));
        categories.put("ultrarare", new Category(0.000125F));
    }

    private static List<Rule> copyRules(List<Rule> rules) {
        return new ArrayList<Rule>(rules);
    }

    private static final Map<String, List<Rule>> PRESET_BIOMES = new HashMap<String, List<Rule>>();
    private static final Map<String, List<Rule>> PRESET_DIMS = new HashMap<String, List<Rule>>();

    static {
        List<Rule> overworld = new ArrayList<Rule>();
        overworld.add(new Rule("$WATER", 0));
        String[] types = {"PLAINS", "FOREST", "MOUNTAIN", "HILLS", "SWAMP", "SANDY", "MESA", "SAVANNA", "WASTELAND", "MUSHROOM", "JUNGLE"};
        for (int i = 0; i < types.length; i++) overworld.add(new Rule("$" + types[i], 1));
        PRESET_BIOMES.put("overworld", overworld);
        List<Rule> underground = new ArrayList<Rule>();
        String[] under = {"PLAINS", "FOREST", "MOUNTAIN", "HILLS", "SWAMP", "SANDY", "MESA", "SAVANNA", "RIVER", "OCEAN", "WASTELAND", "MUSHROOM", "JUNGLE"};
        for (int i = 0; i < under.length; i++) underground.add(new Rule("$" + under[i], 1));
        PRESET_BIOMES.put("underground", underground);
        List<Rule> ocean = new ArrayList<Rule>();
        ocean.add(new Rule("$OCEAN & $SNOWY", 0));
        ocean.add(new Rule("$OCEAN", 1));
        PRESET_BIOMES.put("ocean", ocean);
        PRESET_BIOMES.put("clear", new ArrayList<Rule>());

        PRESET_DIMS.put("overworld", rules("$UNCATEGORIZED", "$NO_TOP_LIMIT & $BOTTOM_LIMIT & $INFINITE & $EARTH"));
        PRESET_DIMS.put("anyplanet", rules("$UNCATEGORIZED", "$NO_TOP_LIMIT & $BOTTOM_LIMIT & $INFINITE"));
        PRESET_DIMS.put("nether", rules("$HELL & $TOP_LIMIT & $BOTTOM_LIMIT"));
        PRESET_DIMS.put("end", rules("$ENDER & $NO_TOP_LIMIT & $NO_BOTTOM_LIMIT"));
        PRESET_DIMS.put("clear", new ArrayList<Rule>());
    }

    private static List<Rule> rules(String... exprs) {
        List<Rule> list = new ArrayList<Rule>();
        for (int i = 0; i < exprs.length; i++) list.add(new Rule(exprs[i], 1));
        return list;
    }

    private static final class Structure {
        String id;
        int width, height, length;
        String[] palette = new String[0];
        int[] paletteIndex = new int[0];
        byte[] metas = new byte[0];
        String[] states;
        boolean rotatable;
        boolean mirrorable;
        final List<Spawn> spawns = new ArrayList<Spawn>();
        final List<Xform> transforms = new ArrayList<Xform>();
        final Map<Integer, Tile> tiles = new HashMap<Integer, Tile>();

        int index(int x, int y, int z) {
            return ((z * height) + y) * width + x;
        }
    }

    private static String cellId(Structure structure, int index, int paletteAt) {
        if (structure.states != null && index >= 0 && index < structure.states.length && structure.states[index] != null) {
            return RcEdit.idOf(structure.states[index]);
        }
        if (paletteAt < 0 || paletteAt >= structure.palette.length) return "minecraft:air";
        return structure.palette[paletteAt];
    }

    private static final class VillageHouse {
        String structureId;
        double weight = 1;
        double minBase, maxBase, minScaled, maxScaled;
        int shiftX, shiftY, shiftZ;
        int front = 1;
        String biome = "";
    }

    private static final class Spawn {
        String category;
        double baseWeight = 1;
        String yMode = "surface";
        int yMin, yMax;
        int maxCount;
        List<Rule> biomes = new ArrayList<Rule>();
        List<Rule> dimensions = new ArrayList<Rule>();
    }

    private static final class Rule {
        final String expr;
        final double weight;
        Rule(String expr, double weight) { this.expr = expr; this.weight = weight; }
    }

    private static final class Xform {
        String type;
        String expr;
        String destId;
        int destMeta;
        float erosion;
        float vines;
        float minDecay, maxDecay, chaos, density;
        String direction = "DOWN";
        double spread = 4;
        double spreadRandom = 6;
    }

    private static final class Tile {
        int x, y, z, rot, extra;
        String kind, name;
        String[] lines;
        final List<LootCall> calls = new ArrayList<LootCall>();
    }

    private static final class LootCall {
        String name;
        int min = 1;
        int max = 1;
    }

    private static final class PendingChest {
        final int x, y, z;
        final List<RcStack> stacks;
        final String vanilla;

        PendingChest(int x, int y, int z, List<RcStack> stacks, String vanilla) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.stacks = stacks;
            this.vanilla = vanilla;
        }
    }

    private static final class Blur {
        final float[] value;
        final int[] px, py, pz;

        Blur(int sx, int sy, int sz, Random random, float center, float chaos, float density) {
            long grid = (long) sx * (long) sy * (long) sz;
            int count = (int) Math.min(4096L, (long) Math.floor(grid * density + 0.5));
            if (count < 0) count = 0;
            value = new float[count];
            px = new int[count];
            py = new int[count];
            pz = new int[count];
            for (int i = 0; i < count; i++) {
                px[i] = sx <= 1 ? 0 : random.nextInt(sx);
                py[i] = sy <= 1 ? 0 : random.nextInt(sy);
                pz[i] = sz <= 1 ? 0 : random.nextInt(sz);
                value[i] = center + (random.nextFloat() - random.nextFloat()) * chaos * 2.0f;
            }
        }

        float get(int x, int y, int z) {
            if (value.length == 0) return 0;
            float total = 0;
            float[] weight = new float[value.length];
            for (int i = 0; i < value.length; i++) {
                double dx = x - px[i];
                double dy = y - py[i];
                double dz = z - pz[i];
                double dist = dx * dx + dy * dy + dz * dz;
                dist *= dist;
                dist *= dist;
                if (dist <= 0.0001) return value[i];
                weight[i] = (float) (1.0 / dist);
                total += weight[i];
            }
            if (total == 0) return 0;
            float sum = 0;
            for (int i = 0; i < value.length; i++) sum += value[i] * (weight[i] / total);
            return sum;
        }
    }

    private static final class Category {
        float chance;
        Category() {}
        Category(float chance) { this.chance = chance; }
    }

    private static final class Loot {
        int min = 1, max = 1;
        final List<LootEntry> entries = new ArrayList<LootEntry>();
    }

    private static final class LootEntry {
        double weight = 1;
        int genMin = 1, genMax = 1;
        String item;
    }

    private static final class Choice {
        final Structure structure;
        final Spawn spawn;
        final double weight;
        Choice(Structure structure, Spawn spawn, double weight) {
            this.structure = structure;
            this.spawn = spawn;
            this.weight = weight;
        }
    }

    private static final class Resolved {
        int kind;
        String id;
        String props = "";
    }

    private static final class Expr {
        static boolean matches(String expr, Set<String> types) {
            if (expr == null || expr.trim().length() == 0) return false;
            return new Parser(expr).parseOr(types);
        }

        private static final class Parser {
            final String text;
            int i;
            Parser(String text) { this.text = text; }

            boolean parseOr(Set<String> types) {
                boolean value = parseAnd(types);
                while (true) {
                    skip();
                    if (peek('|')) { i++; value = parseAnd(types) || value; }
                    else break;
                }
                return value;
            }

            boolean parseAnd(Set<String> types) {
                boolean value = parseUnary(types);
                while (true) {
                    skip();
                    if (peek('&')) { i++; value = parseUnary(types) && value; }
                    else break;
                }
                return value;
            }

            boolean parseUnary(Set<String> types) {
                skip();
                if (peek('!')) { i++; return !parseUnary(types); }
                if (peek('(')) { i++; boolean v = parseOr(types); skip(); if (peek(')')) i++; return v; }
                if (peek('$')) i++;
                int start = i;
                while (i < text.length()) {
                    char c = text.charAt(i);
                    if (Character.isLetterOrDigit(c) || c == '_') i++;
                    else break;
                }
                String name = text.substring(start, i).trim();
                return types.contains(name);
            }

            void skip() {
                while (i < text.length() && text.charAt(i) <= ' ') i++;
            }

            boolean peek(char c) { return i < text.length() && text.charAt(i) == c; }
        }
    }
}
