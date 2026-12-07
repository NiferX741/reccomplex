package ivorius.reccomplex;

import java.util.List;
import java.util.Set;

/**
 * Version-specific world operations. The shared structure logic never imports Minecraft.
 */
public interface RcWorld {
    long seed();

    int minY();

    int maxY();

    int seaLevel();

    /** overworld, nether or the_end. */
    String dimension();

    Set<String> dimensionTypes();

    Set<String> biomeTypes(int x, int z);

    /** Y of the surface block (ground, or the top of a water column). */
    int surfaceY(int x, int z);

    boolean isReplaceable(int x, int y, int z);

    boolean isPlant(int x, int y, int z);

    boolean isTerrain(int x, int y, int z);

    String surfaceBlock(int x, int z);

    String fillerBlock(int x, int z);

    String stoneBlock();

    void setBlock(int x, int y, int z, String id, String props);

    /** Registry id of the block at this position, for example minecraft:stone_bricks. */
    String blockName(int x, int y, int z);

    /** Full state, for example minecraft:oak_stairs[facing=east,half=bottom]. */
    String blockState(int x, int y, int z);

    /** Opaque block-entity snapshot, or null when the position has none. */
    String tileData(int x, int y, int z);

    void putTile(int x, int y, int z, String data);

    void fillChest(int x, int y, int z, List<RcStack> stacks);

    /** Vanilla loot table rolled the first time the chest is opened. No-op when the version cannot set one. */
    void setLootTable(int x, int y, int z, String table);

    void setSign(int x, int y, int z, String[] lines);

    void setSpawner(int x, int y, int z, String entityId);

    boolean isChunkDone(int chunkX, int chunkZ);

    void markChunk(int chunkX, int chunkZ);

    boolean overlaps(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);

    void markBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);

    int spawnX();

    int spawnZ();

    boolean structuresEnabled();

    /** How many times this structure has already been generated in this dimension. */
    int spawnCount(String id);

    void countSpawn(String id);

    /** Remember a placed structure so /locate can find it in this dimension. */
    void markStructure(String id, int x, int y, int z);

    /** Nearest recorded placement of this structure, or null. */
    int[] nearestStructure(String id, int x, int z);

    /** Load every chunk covering this block area so a command can place into it. */
    void loadArea(int minX, int minZ, int maxX, int maxZ);

    /** Load the chunk and run structure generation if it has not been decided yet. */
    void realizeChunk(int chunkX, int chunkZ);

    /** Recorded placement of this structure whose center lies in the chunk, or null. */
    int[] structureInChunk(String id, int chunkX, int chunkZ);
}
