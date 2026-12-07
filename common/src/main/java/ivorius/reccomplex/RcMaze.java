package ivorius.reccomplex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Assembles maze shells from their room pieces (corridors, turns, junctions, rooms). */
final class RcMaze {
    private static final Map<String, List<Script>> SCRIPTS = new HashMap<String, List<Script>>();
    private static final Map<String, List<Piece>> PIECES = new HashMap<String, List<Piece>>();

    private RcMaze() {}

    static void clear() {
        SCRIPTS.clear();
        PIECES.clear();
    }

    static void read(String structureId, Map<String, Object> root, List<Object> tiles) {
        dropPiece(structureId);
        SCRIPTS.remove(structureId);
        if (root != null) {
            readComponent(structureId, Json.object(root.get("mazeGenerationInfo")));
            List<Object> infos = Json.array(root.get("generationInfos"));
            if (infos != null) {
                for (int i = 0; i < infos.size(); i++) {
                    Map<String, Object> info = Json.object(infos.get(i));
                    if (info != null && "mazeComponent".equals(Json.str(info, "type"))) {
                        readComponent(structureId, Json.object(info.get("generationInfo")));
                    }
                }
            }
        }
        List<Script> scripts = new ArrayList<Script>();
        if (tiles != null) {
            for (int i = 0; i < tiles.size(); i++) {
                Map<String, Object> tile = Nbt.compound(tiles.get(i));
                if (tile == null) continue;
                int x = Nbt.integer(tile, "x", 0);
                int y = Nbt.integer(tile, "y", 0);
                int z = Nbt.integer(tile, "z", 0);
                collectScripts(tile, x, y, z, scripts);
            }
        }
        if (!scripts.isEmpty()) SCRIPTS.put(structureId, scripts);
    }

    static void stamp(RcEngine engine, RcWorld world, String structureId, int originX, int originY, int originZ,
                      int shellWidth, int shellLength, int shellTurns, boolean mirror, Random random) {
        List<Script> scripts = SCRIPTS.get(structureId);
        if (scripts == null) return;
        for (int i = 0; i < scripts.size(); i++) {
            stampOne(engine, world, scripts.get(i), originX, originY, originZ, shellWidth, shellLength, shellTurns, mirror, random);
        }
    }

    private static void stampOne(RcEngine engine, RcWorld world, Script script, int originX, int originY, int originZ,
                                 int shellWidth, int shellLength, int shellTurns, boolean mirror, Random random) {
        List<Piece> catalog = PIECES.get(script.mazeId);
        if (catalog == null || catalog.isEmpty() || script.cells.isEmpty()) return;
        Set<Long> cells = new HashSet<Long>();
        for (int i = 0; i < script.cells.size(); i++) cells.add(Long.valueOf(script.cells.get(i).longValue()));
        Set<Long> open = carve(script.cells, script.entrances, random);
        boolean[] claimed = new boolean[script.cells.size()];
        List<Placement> placements = new ArrayList<Placement>();
        placeLarge(catalog, script, cells, open, claimed, placements, random);
        joinFloors(catalog, script, cells, open, claimed, placements, random);
        for (int i = 0; i < script.cells.size(); i++) {
            if (claimed[i]) continue;
            long cell = script.cells.get(i).longValue();
            int mask = maskOf(open, cell);
            Piece piece = pick(catalog, mask, random);
            int turns = piece == null ? -1 : align(piece, mask);
            if (piece == null) {
                piece = cap(catalog, cell, cells, open);
                turns = piece == null ? -1 : align(piece, maskOf(open, cell));
            }
            if (piece == null || turns < 0) continue;
            placements.add(new Placement(piece.id, unpackX(cell), unpackY(cell), unpackZ(cell), turns, nudge(piece, turns, script)));
        }
        for (int i = 0; i < placements.size(); i++) {
            Placement placement = placements.get(i);
            int localX = script.tileX + script.shiftX + placement.x * script.sizeX + placement.nudgeX;
            int localY = script.tileY + script.shiftY + placement.y * script.sizeY + placement.nudgeY;
            int localZ = script.tileZ + script.shiftZ + placement.z * script.sizeZ + placement.nudgeZ;
            int[] rotated = rotate(localX, localZ, shellWidth, shellLength, shellTurns, mirror);
            int turns = (shellTurns + placement.turns) & 3;
            if (mirror) turns = (4 - turns) & 3;
            engine.placePiece(world, placement.id, originX + rotated[0], originY + localY, originZ + rotated[1], turns, random);
        }
    }

    /** placed, cells, unmatched. Used to check a shell fills its rooms. */
    static int[] coverage(String structureId, Random random) {
        List<Script> scripts = SCRIPTS.get(structureId);
        int placed = 0;
        int cells = 0;
        int missed = 0;
        if (scripts == null) return new int[]{0, 0, 0};
        for (int s = 0; s < scripts.size(); s++) {
            Script script = scripts.get(s);
            cells += script.cells.size();
            List<Piece> catalog = PIECES.get(script.mazeId);
            if (catalog == null || catalog.isEmpty() || script.cells.isEmpty()) {
                missed += script.cells.size();
                continue;
            }
            Set<Long> roomSet = new HashSet<Long>();
            for (int i = 0; i < script.cells.size(); i++) roomSet.add(Long.valueOf(script.cells.get(i).longValue()));
            Set<Long> open = carve(script.cells, script.entrances, random);
            boolean[] claimed = new boolean[script.cells.size()];
            List<Placement> placements = new ArrayList<Placement>();
            placeLarge(catalog, script, roomSet, open, claimed, placements, random);
            joinFloors(catalog, script, roomSet, open, claimed, placements, random);
            for (int i = 0; i < script.cells.size(); i++) {
                if (claimed[i]) continue;
                long cell = script.cells.get(i).longValue();
                Piece piece = pick(catalog, maskOf(open, cell), random);
                if (piece == null) piece = cap(catalog, cell, roomSet, open);
                if (piece == null) missed++;
                else placements.add(new Placement(piece.id, 0, 0, 0, 0, new int[]{0, 0, 0}));
            }
            placed += placements.size();
        }
        return new int[]{placed, cells, missed};
    }

    private static void placeLarge(List<Piece> catalog, Script script, Set<Long> cells, Set<Long> open, boolean[] claimed,
                                   List<Placement> placements, Random random) {
        List<Piece> large = new ArrayList<Piece>();
        for (int i = 0; i < catalog.size(); i++) {
            if (catalog.get(i).rooms.length > 1) large.add(catalog.get(i));
        }
        for (int n = large.size() - 1; n > 0; n--) {
            int swap = random.nextInt(n + 1);
            Piece tmp = large.get(n);
            large.set(n, large.get(swap));
            large.set(swap, tmp);
        }
        for (int p = 0; p < large.size(); p++) {
            Piece piece = large.get(p);
            for (int attempt = 0; attempt < 48; attempt++) {
                int index = random.nextInt(script.cells.size());
                if (claimed[index]) continue;
                long anchor = script.cells.get(index).longValue();
                int turns = piece.rotatable ? random.nextInt(4) : 0;
                int[] fit = fits(piece, turns, unpackX(anchor), unpackY(anchor), unpackZ(anchor), cells, open, script, claimed);
                if (fit == null) continue;
                int marked = 0;
                for (int r = 0; r < fit.length; r += 3) {
                    int before = claimedCount(claimed);
                    claim(script, claimed, fit[r], fit[r + 1], fit[r + 2]);
                    if (claimedCount(claimed) > before) marked++;
                }
                if (marked != fit.length / 3) {
                    for (int r = 0; r < fit.length; r += 3) unclaim(script, claimed, fit[r], fit[r + 1], fit[r + 2]);
                    continue;
                }
                placements.add(new Placement(piece.id, unpackX(anchor), unpackY(anchor), unpackZ(anchor), turns, nudge(piece, turns, script)));
                break;
            }
        }
    }

    /** Puts a stair between floors the horizontal carve left separate. */
    private static void joinFloors(List<Piece> catalog, Script script, Set<Long> cells, Set<Long> open, boolean[] claimed,
                                   List<Placement> placements, Random random) {
        List<Piece> stairs = new ArrayList<Piece>();
        for (int i = 0; i < catalog.size(); i++) {
            if (spanY(catalog.get(i)) > 0) stairs.add(catalog.get(i));
        }
        if (stairs.isEmpty() || script.cells.isEmpty()) return;
        for (int a = stairs.size() - 1; a > 0; a--) {
            for (int b = 0; b < a; b++) {
                Piece left = stairs.get(b);
                Piece right = stairs.get(b + 1);
                if (left.rooms.length > right.rooms.length || (left.rooms.length == right.rooms.length && left.weight < right.weight)) {
                    stairs.set(b, right);
                    stairs.set(b + 1, left);
                }
            }
        }
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (int i = 0; i < script.cells.size(); i++) {
            int y = unpackY(script.cells.get(i).longValue());
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        for (int y = minY; y < maxY; y++) {
            if (!hasLevel(script, y) || !hasLevel(script, y + 1)) continue;
            if (spans(catalog, placements, y, y + 1)) continue;
            List<Integer> order = new ArrayList<Integer>();
            for (int i = 0; i < script.cells.size(); i++) {
                if (unpackY(script.cells.get(i).longValue()) == y) order.add(Integer.valueOf(i));
            }
            for (int n = order.size() - 1; n > 0; n--) {
                int swap = random.nextInt(n + 1);
                Integer tmp = order.get(n);
                order.set(n, order.get(swap));
                order.set(swap, tmp);
            }
            boolean placed = false;
            for (int p = 0; p < stairs.size() && !placed; p++) {
                Piece piece = stairs.get(p);
                int limit = piece.rotatable ? 4 : 1;
                for (int n = 0; n < order.size() && !placed; n++) {
                    int index = order.get(n).intValue();
                    if (claimed[index]) continue;
                    long anchor = script.cells.get(index).longValue();
                    int ax = unpackX(anchor);
                    int ay = unpackY(anchor);
                    int az = unpackZ(anchor);
                    for (int turns = 0; turns < limit && !placed; turns++) {
                        if (!shapeFits(piece, turns, ax, ay, az, cells, script, claimed)) continue;
                        long[] saved = snapDoors(piece, turns, ax, ay, az, open);
                        adoptDoors(piece, turns, ax, ay, az, open);
                        int[] fit = fits(piece, turns, ax, ay, az, cells, open, script, claimed);
                        if (fit == null) {
                            restoreDoors(saved, open);
                            continue;
                        }
                        for (int r = 0; r < fit.length; r += 3) claim(script, claimed, fit[r], fit[r + 1], fit[r + 2]);
                        placements.add(new Placement(piece.id, ax, ay, az, turns, nudge(piece, turns, script)));
                        placed = true;
                    }
                }
            }
        }
    }

    private static boolean spans(List<Piece> catalog, List<Placement> placements, int low, int high) {
        for (int i = 0; i < placements.size(); i++) {
            Placement placement = placements.get(i);
            Piece piece = null;
            for (int p = 0; p < catalog.size(); p++) {
                if (catalog.get(p).id.equals(placement.id)) {
                    piece = catalog.get(p);
                    break;
                }
            }
            if (piece == null) continue;
            int[][] rooms = project(piece, placement.turns);
            boolean atLow = false;
            boolean atHigh = false;
            for (int r = 0; r < rooms.length; r++) {
                int y = placement.y + rooms[r][1];
                if (y == low) atLow = true;
                if (y == high) atHigh = true;
            }
            if (atLow && atHigh) return true;
        }
        return false;
    }

    private static boolean shapeFits(Piece piece, int turns, int ax, int ay, int az, Set<Long> cells, Script script, boolean[] claimed) {
        int[][] rooms = project(piece, turns);
        for (int i = 0; i < rooms.length; i++) {
            int x = ax + rooms[i][0];
            int y = ay + rooms[i][1];
            int z = az + rooms[i][2];
            if (!cells.contains(Long.valueOf(pack(x, y, z)))) return false;
            if (isClaimed(script, claimed, x, y, z)) return false;
            int mask = rooms[i][3];
            for (int dir = 0; dir < 4; dir++) {
                if (containsRoom(rooms, rooms.length, rooms[i][0] + DX[dir], rooms[i][1], rooms[i][2] + DZ[dir])) continue;
                if ((mask & (1 << dir)) == 0) continue;
                int nx = x + DX[dir];
                int nz = z + DZ[dir];
                if (!cells.contains(Long.valueOf(pack(nx, y, nz)))) return false;
            }
        }
        return true;
    }

    /** Door bits touched by one piece: edge, then 1 if it was open. */
    private static long[] snapDoors(Piece piece, int turns, int ax, int ay, int az, Set<Long> open) {
        int[][] rooms = project(piece, turns);
        long[] saved = new long[rooms.length * 8];
        int n = 0;
        for (int i = 0; i < rooms.length; i++) {
            int x = ax + rooms[i][0];
            int y = ay + rooms[i][1];
            int z = az + rooms[i][2];
            long cell = pack(x, y, z);
            for (int dir = 0; dir < 4; dir++) {
                if (containsRoom(rooms, rooms.length, rooms[i][0] + DX[dir], rooms[i][1], rooms[i][2] + DZ[dir])) continue;
                saved[n++] = (cell << 2) | dir;
                saved[n++] = open.contains(Long.valueOf((cell << 2) | dir)) ? 1L : 0L;
            }
        }
        if (n == saved.length) return saved;
        long[] trimmed = new long[n];
        for (int i = 0; i < n; i++) trimmed[i] = saved[i];
        return trimmed;
    }

    private static void adoptDoors(Piece piece, int turns, int ax, int ay, int az, Set<Long> open) {
        int[][] rooms = project(piece, turns);
        for (int i = 0; i < rooms.length; i++) {
            int x = ax + rooms[i][0];
            int y = ay + rooms[i][1];
            int z = az + rooms[i][2];
            long cell = pack(x, y, z);
            int mask = rooms[i][3];
            for (int dir = 0; dir < 4; dir++) {
                if (containsRoom(rooms, rooms.length, rooms[i][0] + DX[dir], rooms[i][1], rooms[i][2] + DZ[dir])) continue;
                if ((mask & (1 << dir)) != 0) link(open, cell, dir);
                else unlink(open, cell, dir);
            }
        }
    }

    private static void restoreDoors(long[] saved, Set<Long> open) {
        for (int i = 0; i + 1 < saved.length; i += 2) {
            long edge = saved[i];
            if (saved[i + 1] == 1L) open.add(Long.valueOf(edge));
            else open.remove(Long.valueOf(edge));
            long cell = edge >>> 2;
            int dir = (int) (edge & 3L);
            int x = unpackX(cell) + DX[dir];
            int y = unpackY(cell);
            int z = unpackZ(cell) + DZ[dir];
            long back = (pack(x, y, z) << 2) | (dir ^ 2);
            if (saved[i + 1] == 1L) open.add(Long.valueOf(back));
            else open.remove(Long.valueOf(back));
        }
    }

    private static void unlink(Set<Long> open, long cell, int dir) {
        open.remove(Long.valueOf((cell << 2) | dir));
        int x = unpackX(cell) + DX[dir];
        int y = unpackY(cell);
        int z = unpackZ(cell) + DZ[dir];
        open.remove(Long.valueOf((pack(x, y, z) << 2) | (dir ^ 2)));
    }

    private static boolean hasLevel(Script script, int y) {
        for (int i = 0; i < script.cells.size(); i++) {
            if (unpackY(script.cells.get(i).longValue()) == y) return true;
        }
        return false;
    }

    private static int spanY(Piece piece) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int i = 0; i < piece.rooms.length; i++) {
            if (piece.rooms[i][1] < min) min = piece.rooms[i][1];
            if (piece.rooms[i][1] > max) max = piece.rooms[i][1];
        }
        return max - min;
    }

    /** Rooms covered, or null. Anchor is the minimum room after rotation. */
    private static int[] fits(Piece piece, int turns, int ax, int ay, int az, Set<Long> cells, Set<Long> open,
                              Script script, boolean[] claimed) {
        int[][] rooms = project(piece, turns);
        int count = rooms.length;
        int[] covered = new int[count * 3];
        for (int i = 0; i < count; i++) {
            int x = ax + rooms[i][0];
            int y = ay + rooms[i][1];
            int z = az + rooms[i][2];
            if (!cells.contains(Long.valueOf(pack(x, y, z)))) return null;
            if (isClaimed(script, claimed, x, y, z)) return null;
            covered[i * 3] = x;
            covered[i * 3 + 1] = y;
            covered[i * 3 + 2] = z;
        }
        for (int i = 0; i < count; i++) {
            int mask = rooms[i][3];
            int x = covered[i * 3];
            int y = covered[i * 3 + 1];
            int z = covered[i * 3 + 2];
            for (int dir = 0; dir < 4; dir++) {
                int nx = x + DX[dir];
                int nz = z + DZ[dir];
                if (containsRoom(rooms, count, rooms[i][0] + DX[dir], rooms[i][1], rooms[i][2] + DZ[dir])) continue;
                boolean exit = (mask & (1 << dir)) != 0;
                boolean mazeOpen = open.contains(Long.valueOf((pack(x, y, z) << 2) | dir));
                if (exit != mazeOpen) return null;
                if (!exit && cells.contains(Long.valueOf(pack(nx, y, nz)))) {
                    // closed face toward another maze cell is already checked via mazeOpen
                }
            }
        }
        return covered;
    }

    private static boolean containsRoom(int[][] rooms, int count, int x, int y, int z) {
        for (int i = 0; i < count; i++) {
            if (rooms[i][0] == x && rooms[i][1] == y && rooms[i][2] == z) return true;
        }
        return false;
    }

    private static int[] nudge(Piece piece, int turns, Script script) {
        int[][] rooms = project(piece, turns);
        int maxX = 0;
        int maxY = 0;
        int maxZ = 0;
        for (int i = 0; i < rooms.length; i++) {
            if (rooms[i][0] > maxX) maxX = rooms[i][0];
            if (rooms[i][1] > maxY) maxY = rooms[i][1];
            if (rooms[i][2] > maxZ) maxZ = rooms[i][2];
        }
        int blockX = (turns & 1) == 1 ? piece.length : piece.width;
        int blockZ = (turns & 1) == 1 ? piece.width : piece.length;
        return new int[]{((maxX + 1) * script.sizeX - blockX) / 2, ((maxY + 1) * script.sizeY - piece.height) / 2, ((maxZ + 1) * script.sizeZ - blockZ) / 2};
    }

    /** Rotated rooms as x,y,z,exitMask, minimum at 0. */
    private static int[][] project(Piece piece, int turns) {
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        for (int i = 0; i < piece.rooms.length; i++) {
            int x = piece.rooms[i][0];
            int z = piece.rooms[i][2];
            if (x < minX) minX = x;
            if (z < minZ) minZ = z;
            if (x > maxX) maxX = x;
            if (z > maxZ) maxZ = z;
            if (piece.rooms[i][1] < minY) minY = piece.rooms[i][1];
        }
        int rw = maxX - minX + 1;
        int rl = maxZ - minZ + 1;
        int[][] out = new int[piece.rooms.length][4];
        int shiftX = Integer.MAX_VALUE;
        int shiftZ = Integer.MAX_VALUE;
        int shiftY = Integer.MAX_VALUE;
        for (int i = 0; i < piece.rooms.length; i++) {
            int[] at = rotate(piece.rooms[i][0] - minX, piece.rooms[i][2] - minZ, rw, rl, turns, false);
            out[i][0] = at[0];
            out[i][1] = piece.rooms[i][1] - minY;
            out[i][2] = at[1];
            if (out[i][0] < shiftX) shiftX = out[i][0];
            if (out[i][2] < shiftZ) shiftZ = out[i][2];
            if (out[i][1] < shiftY) shiftY = out[i][1];
        }
        for (int i = 0; i < out.length; i++) {
            out[i][0] -= shiftX;
            out[i][1] -= shiftY;
            out[i][2] -= shiftZ;
            int mask = 0;
            for (int e = 0; e < piece.exits.length; e++) {
                if (piece.exits[e][0] != i) continue;
                int dir = turnDir(piece.exits[e][1], turns);
                mask |= 1 << dir;
            }
            out[i][3] = mask;
        }
        return out;
    }

    private static Piece pick(List<Piece> catalog, int mask, Random random) {
        double total = 0;
        for (int i = 0; i < catalog.size(); i++) {
            Piece piece = catalog.get(i);
            if (piece.rooms.length != 1) continue;
            if (align(piece, mask) < 0) continue;
            total += piece.weight;
        }
        if (total <= 0) return null;
        double roll = random.nextDouble() * total;
        for (int i = 0; i < catalog.size(); i++) {
            Piece piece = catalog.get(i);
            if (piece.rooms.length != 1) continue;
            if (align(piece, mask) < 0) continue;
            roll -= piece.weight;
            if (roll <= 0) return piece;
        }
        return null;
    }

    /** One-exit piece, doors rewritten so the dead end still gets a room. */
    private static Piece cap(List<Piece> catalog, long cell, Set<Long> cells, Set<Long> open) {
        Piece end = null;
        for (int i = 0; i < catalog.size(); i++) {
            Piece piece = catalog.get(i);
            if (piece.rooms.length != 1 || !piece.rotatable) continue;
            if (Integer.bitCount(exitMask(piece, 0)) != 1) continue;
            if (end == null || piece.weight > end.weight) end = piece;
        }
        if (end == null) return null;
        int from = 0;
        int mask = exitMask(end, 0);
        for (int dir = 0; dir < 4; dir++) if ((mask & (1 << dir)) != 0) from = dir;
        int to = -1;
        int x = unpackX(cell);
        int y = unpackY(cell);
        int z = unpackZ(cell);
        for (int dir = 0; dir < 4; dir++) {
            if (cells.contains(Long.valueOf(pack(x + DX[dir], y, z + DZ[dir])))) {
                to = dir;
                break;
            }
        }
        if (to < 0) to = from;
        for (int dir = 0; dir < 4; dir++) {
            if (dir == to) link(open, cell, dir);
            else unlink(open, cell, dir);
        }
        return end;
    }

    private static int align(Piece piece, int mask) {
        int limit = piece.rotatable ? 4 : 1;
        for (int turns = 0; turns < limit; turns++) {
            if (exitMask(piece, turns) == mask) return turns;
        }
        return -1;
    }

    private static int exitMask(Piece piece, int turns) {
        int mask = 0;
        for (int i = 0; i < piece.exits.length; i++) mask |= 1 << turnDir(piece.exits[i][1], turns);
        return mask;
    }

    private static Set<Long> carve(List<Long> cells, int[] entrances, Random random) {
        Set<Long> open = new HashSet<Long>();
        Set<Long> seen = new HashSet<Long>();
        List<Long> order = new ArrayList<Long>(cells);
        for (int n = order.size() - 1; n > 0; n--) {
            int swap = random.nextInt(n + 1);
            Long tmp = order.get(n);
            order.set(n, order.get(swap));
            order.set(swap, tmp);
        }
        for (int start = 0; start < order.size(); start++) {
            long seed = order.get(start).longValue();
            if (!seen.add(Long.valueOf(seed))) continue;
            List<Long> stack = new ArrayList<Long>();
            stack.add(Long.valueOf(seed));
            while (!stack.isEmpty()) {
                long cell = stack.get(stack.size() - 1).longValue();
                int x = unpackX(cell);
                int y = unpackY(cell);
                int z = unpackZ(cell);
                int choice = -1;
                int offset = random.nextInt(4);
                for (int k = 0; k < 4; k++) {
                    int dir = (k + offset) & 3;
                    long next = pack(x + DX[dir], y, z + DZ[dir]);
                    if (!contains(cells, next) || seen.contains(Long.valueOf(next))) continue;
                    choice = dir;
                    break;
                }
                if (choice < 0) {
                    stack.remove(stack.size() - 1);
                    continue;
                }
                long next = pack(x + DX[choice], y, z + DZ[choice]);
                link(open, cell, choice);
                seen.add(Long.valueOf(next));
                stack.add(Long.valueOf(next));
            }
        }
        for (int i = 0; i < cells.size(); i++) {
            long cell = cells.get(i).longValue();
            int x = unpackX(cell);
            int y = unpackY(cell);
            int z = unpackZ(cell);
            for (int dir = 0; dir < 4; dir++) {
                long next = pack(x + DX[dir], y, z + DZ[dir]);
                if (!contains(cells, next)) continue;
                if (open.contains(Long.valueOf((cell << 2) | dir))) continue;
                if (random.nextFloat() < 0.12f) link(open, cell, dir);
            }
        }
        if (entrances != null) {
            for (int i = 0; i < entrances.length; i += 4) {
                long cell = pack(entrances[i], entrances[i + 1], entrances[i + 2]);
                if (contains(cells, cell)) link(open, cell, entrances[i + 3]);
            }
        }
        return open;
    }

    private static void link(Set<Long> open, long cell, int dir) {
        open.add(Long.valueOf((cell << 2) | dir));
        int x = unpackX(cell) + DX[dir];
        int y = unpackY(cell);
        int z = unpackZ(cell) + DZ[dir];
        open.add(Long.valueOf((pack(x, y, z) << 2) | (dir ^ 2)));
    }

    private static int maskOf(Set<Long> open, long cell) {
        int mask = 0;
        for (int dir = 0; dir < 4; dir++) {
            if (open.contains(Long.valueOf((cell << 2) | dir))) mask |= 1 << dir;
        }
        return mask;
    }

    private static boolean contains(List<Long> cells, long key) {
        return cells.contains(Long.valueOf(key));
    }

    private static int claimedCount(boolean[] claimed) {
        int n = 0;
        for (int i = 0; i < claimed.length; i++) if (claimed[i]) n++;
        return n;
    }

    private static void unclaim(Script script, boolean[] claimed, int x, int y, int z) {
        long key = pack(x, y, z);
        for (int i = 0; i < script.cells.size(); i++) {
            if (script.cells.get(i).longValue() == key) claimed[i] = false;
        }
    }

    private static void claim(Script script, boolean[] claimed, int x, int y, int z) {
        long key = pack(x, y, z);
        for (int i = 0; i < script.cells.size(); i++) {
            if (script.cells.get(i).longValue() == key) claimed[i] = true;
        }
    }

    private static boolean isClaimed(Script script, boolean[] claimed, int x, int y, int z) {
        long key = pack(x, y, z);
        for (int i = 0; i < script.cells.size(); i++) {
            if (script.cells.get(i).longValue() == key) return claimed[i];
        }
        return false;
    }

    private static void readComponent(String structureId, Map<String, Object> info) {
        if (info == null) return;
        String mazeId = Json.str(info, "mazeID");
        Map<String, Object> component = Json.object(info.get("component"));
        if (mazeId == null || component == null) return;
        Piece piece = new Piece();
        piece.id = structureId;
        if (Json.has(component, "weightD")) piece.weight = Json.num(component, "weightD", 1);
        else if (Json.has(component, "weight")) piece.weight = Json.num(component, "weight", 100) * 0.01;
        else piece.weight = 1;
        if (piece.weight <= 0) piece.weight = 0.01;
        piece.rotatable = true;
        List<int[]> rooms = new ArrayList<int[]>();
        List<Object> listed = Json.array(component.get("rooms"));
        if (listed != null) {
            for (int i = 0; i < listed.size(); i++) {
                Map<String, Object> room = Json.object(listed.get(i));
                int[] coord = ints(room == null ? null : room.get("coordinates"));
                if (coord != null) rooms.add(coord);
            }
        }
        List<Object> areas = Json.array(component.get("roomArea"));
        if (areas != null) fillAreas(areas, rooms, true);
        if (rooms.isEmpty()) rooms.add(new int[]{0, 0, 0});
        piece.rooms = new int[rooms.size()][];
        for (int i = 0; i < rooms.size(); i++) piece.rooms[i] = rooms.get(i);
        List<int[]> exits = new ArrayList<int[]>();
        List<Object> exitList = Json.array(component.get("exits"));
        if (exitList != null) {
            for (int i = 0; i < exitList.size(); i++) {
                Map<String, Object> exit = Json.object(exitList.get(i));
                if (exit == null) continue;
                Map<String, Object> source = Json.object(exit.get("source"));
                int[] coord = ints(source == null ? null : source.get("coordinates"));
                if (coord == null) continue;
                int room = roomIndex(piece.rooms, coord);
                if (room < 0) continue;
                exits.add(new int[]{room, direction(Json.num(exit, "pathDimension", 2), Json.bool(exit, "pathGoesUp", true))});
            }
        }
        piece.exits = new int[exits.size()][];
        for (int i = 0; i < exits.size(); i++) piece.exits[i] = exits.get(i);
        List<Piece> list = PIECES.get(mazeId);
        if (list == null) {
            list = new ArrayList<Piece>();
            PIECES.put(mazeId, list);
        }
        list.add(piece);
    }

    static void bindSize(String structureId, int width, int height, int length, boolean rotatable) {
        Iterator<List<Piece>> groups = PIECES.values().iterator();
        while (groups.hasNext()) {
            List<Piece> list = groups.next();
            for (int i = 0; i < list.size(); i++) {
                Piece piece = list.get(i);
                if (!structureId.equals(piece.id)) continue;
                piece.width = width;
                piece.height = height;
                piece.length = length;
                piece.rotatable = rotatable;
                piece.roomX = 3;
                piece.roomY = 4;
                piece.roomZ = 3;
            }
        }
    }

    private static void collectScripts(Object node, int x, int y, int z, List<Script> out) {
        Map<String, Object> map = Nbt.compound(node);
        if (map == null) {
            Map<String, Object> json = Json.object(node);
            map = json;
        }
        if (map == null) return;
        if (map.get("mazeID") != null && (map.get("roomSize") != null)) {
            Script script = scriptFrom(map, x, y, z);
            if (script != null) out.add(script);
        }
        Iterator<Object> values = map.values().iterator();
        while (values.hasNext()) {
            Object value = values.next();
            if (value instanceof Map || value instanceof List) walk(value, x, y, z, out);
        }
    }

    private static void walk(Object node, int x, int y, int z, List<Script> out) {
        if (node instanceof Map) collectScripts(node, x, y, z, out);
        else if (node instanceof List) {
            List<?> list = (List<?>) node;
            for (int i = 0; i < list.size(); i++) walk(list.get(i), x, y, z, out);
        }
    }

    private static Script scriptFrom(Map<String, Object> map, int x, int y, int z) {
        String mazeId = text(map.get("mazeID"));
        int[] size = ints(map.get("roomSize"));
        if (mazeId == null || size == null) return null;
        Script script = new Script();
        script.mazeId = mazeId;
        script.tileX = x;
        script.tileY = y;
        script.tileZ = z;
        script.sizeX = Math.max(1, size[0]);
        script.sizeY = Math.max(1, size[1]);
        script.sizeZ = Math.max(1, size[2]);
        script.shiftX = number(map.get("structureShift_x"));
        script.shiftY = number(map.get("structureShift_y"));
        script.shiftZ = number(map.get("structureShift_z"));
        Set<Long> cells = new HashSet<Long>();
        int[] counts = ints(map.get("roomNumbers"));
        if (counts != null && counts[0] > 0 && counts[1] > 0 && counts[2] > 0) {
            fillBox(cells, new int[]{0, 0, 0}, new int[]{counts[0] - 1, counts[1] - 1, counts[2] - 1}, true);
        }
        Map<String, Object> rooms = Nbt.compound(map.get("rooms"));
        if (rooms == null) rooms = Json.object(map.get("rooms"));
        if (rooms != null) {
            List<Object> areas = Nbt.list(rooms.get("areas"));
            if (areas == null) areas = Json.array(rooms.get("areas"));
            if (areas != null) applyAreas(cells, areas);
        }
        List<Object> blocked = Nbt.list(map.get("blockedRoomAreas"));
        if (blocked == null) blocked = Json.array(map.get("blockedRoomAreas"));
        if (blocked != null) {
            for (int i = 0; i < blocked.size(); i++) {
                Map<String, Object> area = Nbt.compound(blocked.get(i));
                if (area == null) area = Json.object(blocked.get(i));
                if (area == null) continue;
                int[] min = ints(area.get("min"));
                int[] max = ints(area.get("max"));
                if (min == null || max == null) continue;
                fillBox(cells, min, max, false);
            }
        }
        script.cells = new ArrayList<Long>(cells);
        List<Object> exits = Nbt.list(map.get("mazeExits"));
        if (exits == null) exits = Json.array(map.get("mazeExits"));
        List<Integer> entrance = new ArrayList<Integer>();
        if (exits != null) {
            for (int i = 0; i < exits.size(); i++) {
                Map<String, Object> exit = Nbt.compound(exits.get(i));
                if (exit == null) exit = Json.object(exits.get(i));
                if (exit == null) continue;
                int[] source = ints(exit.get("source"));
                if (source == null) {
                    Map<String, Object> wrapped = Nbt.compound(exit.get("source"));
                    if (wrapped == null) wrapped = Json.object(exit.get("source"));
                    if (wrapped != null) source = ints(wrapped.get("coordinates"));
                }
                if (source == null) continue;
                int dir = direction(number(exit.get("pathDimension")), flag(exit.get("pathGoesUp")));
                entrance.add(Integer.valueOf(source[0]));
                entrance.add(Integer.valueOf(source[1]));
                entrance.add(Integer.valueOf(source[2]));
                entrance.add(Integer.valueOf(dir));
            }
        }
        script.entrances = new int[entrance.size()];
        for (int i = 0; i < entrance.size(); i++) script.entrances[i] = entrance.get(i).intValue();
        return script.cells.isEmpty() ? null : script;
    }

    private static void applyAreas(Set<Long> cells, List<Object> areas) {
        for (int i = 0; i < areas.size(); i++) {
            Map<String, Object> area = Nbt.compound(areas.get(i));
            if (area == null) area = Json.object(areas.get(i));
            if (area == null) continue;
            int[] min = ints(area.get("min"));
            int[] max = ints(area.get("max"));
            if (min == null) min = ints(area.get("minCoord"));
            if (max == null) max = ints(area.get("maxCoord"));
            if (min == null || max == null) continue;
            fillBox(cells, min, max, flag(area.get("additive")));
        }
    }

    private static void fillBox(Set<Long> cells, int[] min, int[] max, boolean add) {
        for (int cx = min[0]; cx <= max[0]; cx++) {
            for (int cy = min[1]; cy <= max[1]; cy++) {
                for (int cz = min[2]; cz <= max[2]; cz++) {
                    Long key = Long.valueOf(pack(cx, cy, cz));
                    if (add) cells.add(key);
                    else cells.remove(key);
                }
            }
        }
    }

    private static boolean flag(Object value) {
        if (value instanceof Boolean) return ((Boolean) value).booleanValue();
        return number(value) != 0;
    }

    private static void dropPiece(String structureId) {
        Iterator<List<Piece>> groups = PIECES.values().iterator();
        while (groups.hasNext()) {
            List<Piece> list = groups.next();
            for (int i = list.size() - 1; i >= 0; i--) {
                if (structureId.equals(list.get(i).id)) list.remove(i);
            }
        }
    }

    private static void fillAreas(List<Object> areas, List<int[]> rooms, boolean onlyAdditive) {
        for (int i = 0; i < areas.size(); i++) {
            Map<String, Object> area = Json.object(areas.get(i));
            if (area == null) continue;
            if (onlyAdditive && area.get("additive") instanceof Boolean && !((Boolean) area.get("additive")).booleanValue()) continue;
            int[] min = ints(area.get("minCoord"));
            int[] max = ints(area.get("maxCoord"));
            if (min == null || max == null) continue;
            for (int x = min[0]; x <= max[0]; x++) {
                for (int y = min[1]; y <= max[1]; y++) {
                    for (int z = min[2]; z <= max[2]; z++) rooms.add(new int[]{x, y, z});
                }
            }
        }
    }

    private static int roomIndex(int[][] rooms, int[] coord) {
        for (int i = 0; i < rooms.length; i++) {
            if (rooms[i][0] == coord[0] && rooms[i][1] == coord[1] && rooms[i][2] == coord[2]) return i;
        }
        return -1;
    }

    /** 0 +X, 1 +Z, 2 -X, 3 -Z. Dimension 0 is X, 2 is Z. */
    private static int direction(double dimension, boolean up) {
        int dim = (int) dimension;
        if (dim == 0) return up ? 0 : 2;
        return up ? 1 : 3;
    }

    private static int turnDir(int dir, int turns) {
        for (int i = 0; i < turns; i++) dir = (dir + 3) & 3;
        return dir;
    }

    private static int[] rotate(int x, int z, int width, int length, int turns, boolean mirror) {
        if (mirror) x = width - 1 - x;
        if (turns == 1) return new int[]{z, width - 1 - x};
        if (turns == 2) return new int[]{width - 1 - x, length - 1 - z};
        if (turns == 3) return new int[]{length - 1 - z, x};
        return new int[]{x, z};
    }

    private static int[] ints(Object value) {
        if (value instanceof int[]) {
            int[] raw = (int[]) value;
            if (raw.length < 3) return null;
            return new int[]{raw[0], raw[1], raw[2]};
        }
        List<Object> list = Nbt.list(value);
        if (list == null || list.size() < 3) return null;
        return new int[]{number(list.get(0)), number(list.get(1)), number(list.get(2))};
    }

    private static int number(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    private static String text(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private static final int[] DX = {1, 0, -1, 0};
    private static final int[] DZ = {0, 1, 0, -1};

    private static long pack(int x, int y, int z) {
        return ((long) (x + 512) << 20) | ((long) (y + 512) << 10) | (z + 512);
    }

    private static int unpackX(long key) { return (int) ((key >> 20) & 1023) - 512; }
    private static int unpackY(long key) { return (int) ((key >> 10) & 1023) - 512; }
    private static int unpackZ(long key) { return (int) (key & 1023) - 512; }

    private static final class Script {
        String mazeId;
        int tileX, tileY, tileZ;
        int shiftX, shiftY, shiftZ;
        int sizeX = 3, sizeY = 4, sizeZ = 3;
        List<Long> cells = new ArrayList<Long>();
        int[] entrances = new int[0];
    }

    private static final class Piece {
        String id;
        double weight = 1;
        boolean rotatable = true;
        int width, height, length;
        int roomX = 3, roomY = 4, roomZ = 3;
        int[][] rooms = new int[0][];
        int[][] exits = new int[0][];
    }

    private static final class Placement {
        final String id;
        final int x, y, z, turns, nudgeX, nudgeY, nudgeZ;
        Placement(String id, int x, int y, int z, int turns, int[] nudge) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.z = z;
            this.turns = turns;
            this.nudgeX = nudge[0];
            this.nudgeY = nudge[1];
            this.nudgeZ = nudge[2];
        }
    }
}
