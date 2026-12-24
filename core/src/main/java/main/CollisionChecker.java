package main;

import gfx.geom.IntPolygon;
import gfx.geom.Rect;
import gfx.geom.Shape;
import java.util.ArrayList;
import java.util.Arrays;

import entity.Entity;

public class CollisionChecker {

    GamePanel gp;
    
    // OPTIMIZATION: Reuse Rect objects to avoid allocation overhead
    private Rect tempRect = new Rect();

    // OPTIMIZATION: Spatial grid for collision rectangles
    // Divides the world into cells; only check rects in nearby cells
    private static final int GRID_CELL_SIZE = 128; // pixels per grid cell (2 tiles)
    private ArrayList<Integer>[] spatialGrid;
    private int gridCols, gridRows;

    // OPTIMIZATION: Generation-counter dedup for getCollisionBoundsInRect.
    // Replaces O(n) contains() calls with O(1) array lookup; each query bumps the gen
    // so stale marks from previous calls auto-expire without touching the array.
    private int[] seenGen;
    private int currentGen = 0;

    public CollisionChecker(GamePanel gp) {
        this.gp = gp;
    }

    // OPTIMIZATION: Build spatial grid index for collision rectangles
    @SuppressWarnings("unchecked")
    public void updateCollisionRectsCache() {
        wallsVersion++;
        int shapeCount = gp.tileM.collisionShapes.size();

        // Allocate / grow dedup array to match shape count
        if (seenGen == null || seenGen.length < shapeCount) {
            seenGen = new int[Math.max(shapeCount, 64)];
            currentGen = 0;
        }

        // Build spatial grid using bounding boxes for broad-phase
        gridCols = (gp.worldWidth / GRID_CELL_SIZE) + 2;
        gridRows = (gp.worldHeight / GRID_CELL_SIZE) + 2;
        int totalCells = gridCols * gridRows;
        spatialGrid = new ArrayList[totalCells];
        fineCols = gp.worldWidth / FINE + 1;
        fineRows = gp.worldHeight / FINE + 1;
        fine = new byte[fineCols * fineRows];
        
        for (int i = 0; i < shapeCount; i++) {
            Rect r = gp.tileM.collisionBounds.get(i);
            int minCellX = Math.max(0, r.x / GRID_CELL_SIZE);
            int minCellY = Math.max(0, r.y / GRID_CELL_SIZE);
            int maxCellX = Math.min(gridCols - 1, (r.x + r.width) / GRID_CELL_SIZE);
            int maxCellY = Math.min(gridRows - 1, (r.y + r.height) / GRID_CELL_SIZE);
            
            for (int cy = minCellY; cy <= maxCellY; cy++) {
                for (int cx = minCellX; cx <= maxCellX; cx++) {
                    int idx = cy * gridCols + cx;
                    if (idx >= 0 && idx < totalCells) {
                        if (spatialGrid[idx] == null) {
                            spatialGrid[idx] = new ArrayList<>(4);
                        }
                        spatialGrid[idx].add(i);
                    }
                }
            }
        }
    }

    private int wallsVersion;
    /** Another number each time the walls of the map have changed. */
    public int wallsVersion() { return wallsVersion; }

    private map.Decks decks() { return gp.eHandler.secrets.decks; }

    /** One is on a high bridge and the other one below it. */
    private boolean apart(Entity a, Entity b) { return !decks().isEmpty() && decks().apart(a, b); }

    /** The same, or a hill is between them: too high or too low for a blow. */
    private boolean outOfReach(Entity a, Entity b) { return gp.eHandler.secrets.apart(a, b); }

    /**
     * Checks whether a Rect hits any collision shape using the spatial grid.
     * O(k) where k = shapes in nearby cells, vs the previous O(n) full scan.
     * Used by PathFinder to avoid iterating all collision bounds per A* node.
     */
    public boolean rectHitsCollision(Rect r) { return rectHitsCollision(null, r); }

    /** @param who for whom, because of high bridges; null: somebody on the ground */
    public boolean rectHitsCollision(Entity who, Rect r) {
        if (who != null && !decks().isEmpty() && decks().concerns(r)) return decks().isHit(who, r, true, this::shapesHit);
        if (gp.eHandler.secrets.hasWays()) {
            java.util.List<Rect> beside = gp.eHandler.secrets.besideWays(r);
            if (beside != null) {
                for (Rect p : beside) if (shapesHit(p)) return true;
                return false;
            }
        }
        return shapesHit(r);
    }

    private boolean shapesHit(Rect r) {
        if (spatialGrid != null && gridCols > 0) {
            int minCX = Math.max(0, r.x / GRID_CELL_SIZE);
            int minCY = Math.max(0, r.y / GRID_CELL_SIZE);
            int maxCX = Math.min(gridCols - 1, (r.x + r.width)  / GRID_CELL_SIZE);
            int maxCY = Math.min(gridRows - 1, (r.y + r.height) / GRID_CELL_SIZE);
            for (int cy = minCY; cy <= maxCY; cy++) {
                for (int cx = minCX; cx <= maxCX; cx++) {
                    int idx = cy * gridCols + cx;
                    if (idx >= 0 && idx < spatialGrid.length && spatialGrid[idx] != null) {
                        ArrayList<Integer> cell = spatialGrid[idx];
                        for (int j = 0, n = cell.size(); j < n; j++) {
                            if (gp.tileM.collisionShapes.get(cell.get(j)).intersects(r)) return true;
                        }
                    }
                }
            }
            return false;
        }
        // Fallback: linear scan of bounds rectangles
        ArrayList<Rect> rects = gp.tileM.collisionBounds;
        for (int i = 0, size = rects.size(); i < size; i++) {
            if (r.intersects(rects.get(i))) return true;
        }
        return false;
    }

    /** A wall: a shape of the map, or a tile that blocks as a whole. */
    public boolean hitsWall(Rect r) { return hitsWall(null, r, true); }

    /** The same on a way that is only looked for; see Decks.plan. */
    public boolean hitsWall(boolean[] overBridges, Rect r) {
        return !decks().isEmpty() && decks().concerns(r) ? decks().isHit(overBridges, r, this::wallHits) : hitsWall(r);
    }

    /** @param who for whom, because of high bridges; null: somebody on the ground. {@code ropes}: whether those hold them */
    public boolean hitsWall(Entity who, Rect r, boolean ropes) {
        if (who != null && !decks().isEmpty() && decks().concerns(r)) return decks().isHit(who, r, ropes, this::wallHits);
        if (gp.eHandler.secrets.hasWays()) {
            java.util.List<Rect> beside = gp.eHandler.secrets.besideWays(r);
            if (beside != null) {
                for (Rect p : beside) if (wallHits(p)) return true;
                return false;
            }
        }
        return wallHits(r);
    }

    /** Somebody can stand here: no wall and nobody else. */
    public boolean isFree(Rect feet) {
        if (feet.x < 0 || feet.y < 0 || feet.x + feet.width > gp.tileM.currentMapCols * gp.tileSize || feet.y + feet.height > gp.tileM.currentMapRows * gp.tileSize) return false;
        if (hitsWall(feet)) return false;
        for (Entity[] all : java.util.List.of(gp.obj, gp.iTile, gp.npc, gp.monster)) {
            for (Entity e : all) {
                if (e != null && (e.collision || all == gp.npc || all == gp.monster)
                    && new Rect(e.worldX + e.solidArea.x, e.worldY + e.solidArea.y, e.solidArea.width, e.solidArea.height).intersects(feet)) return false;
            }
        }
        return true;
    }

    /** Only what the map says, without bridges and broken walls. */
    public boolean wallHits(Rect r) {
        if (!gp.tileM.collisionTileLayers.isEmpty()) {
            int ts = gp.tileSize;
            for (int row = r.y / ts; row <= (r.y + r.height) / ts; row++)
                for (int col = r.x / ts; col <= (r.x + r.width) / ts; col++) if (gp.tileM.isTileBlocking(col, row)) return true;
        }
        if (fine == null || r.x < 0 || r.y < 0 || (r.x + r.width) / FINE >= fineCols || (r.y + r.height) / FINE >= fineRows) return shapesHit(r);
        boolean near = false;
        for (int y = r.y / FINE; y <= (r.y + r.height) / FINE; y++) {
            for (int x = r.x / FINE; x <= (r.x + r.width) / FINE; x++) {
                int n = y * fineCols + x;
                if (fine[n] == 0) {
                    cell.setBounds(x * FINE, y * FINE, FINE, FINE);
                    if (!shapesHit(cell)) fine[n] = 1;
                    else {
                        cell.setBounds(x * FINE + FINE / 2, y * FINE + FINE / 2, 1, 1);
                        fine[n] = (byte) (shapesHit(cell) ? 3 : 2);
                    }
                }
                if (fine[n] == 3 && r.x <= x * FINE + FINE / 2 && r.x + r.width > x * FINE + FINE / 2
                    && r.y <= y * FINE + FINE / 2 && r.y + r.height > y * FINE + FINE / 2) return true;
                near |= fine[n] > 1;
            }
        }
        return near && shapesHit(r);
    }

    // What is known of the walls in small squares, found out when somebody asks: 1 = none, 2 = some, 3 = in the middle of it too.
    // Most places are far from a wall or deep in one, and need no look at the shapes themselves.
    private static final int FINE = 8;
    private byte[] fine;
    private int fineCols, fineRows;
    private final Rect cell = new Rect();

    private final Rect stepTo = new Rect();

    /** Whether somebody can move by this much. Out of somebody they already stand in is always possible. */
    public boolean mayStep(Entity me, int dx, int dy) {
        Rect b = me.solidArea;
        stepTo.setBounds(me.worldX + b.x + dx, me.worldY + b.y + dy, b.width, b.height);
        return !hitsWall(me, stepTo, true) && !runsInto(me, gp.obj, dx, dy) && !runsInto(me, gp.iTile, dx, dy) && !runsInto(me, gp.npc, dx, dy)
            && !runsInto(me, gp.monster, dx, dy) && !(runsInto(me, gp.player, dx, dy) && !apart(me, gp.player));
    }

    private boolean runsInto(Entity me, Entity[] those, int dx, int dy) {
        for (Entity e : those) {
            if (e == null || e == me || !e.collision || e.type == Entity.TYPE_MONSTER && (e.dying || !e.alive) || those == gp.obj && e.lightSource) continue;
            if (runsInto(me, e, dx, dy) && !apart(me, e)) return true;
        }
        return false;
    }

    private static boolean runsInto(Entity me, Entity e, int dx, int dy) {
        Rect b = me.solidArea, o = e.solidArea;
        int x = me.worldX + b.x, y = me.worldY + b.y, ox = e.worldX + o.x, oy = e.worldY + o.y;
        if (x + dx >= ox + o.width || x + dx + b.width <= ox || y + dy >= oy + o.height || y + dy + b.height <= oy) return false;
        if (x >= ox + o.width || x + b.width <= ox || y >= oy + o.height || y + b.height <= oy) return true;
        int cx = 2 * x + b.width - 2 * ox - o.width, cy = 2 * y + b.height - 2 * oy - o.height;
        return cx * dx + cy * dy <= 0; // already in it: only away from its middle
    }

    /**
     * Return a list of collision bounding rectangles that intersect the given rectangle.
     * Uses the spatial grid for fast broad-phase lookup when available.
     */
    public java.util.ArrayList<Rect> getCollisionBoundsInRect(Rect r) {
        java.util.ArrayList<Rect> out = new java.util.ArrayList<>();
        getCollisionBoundsInRect(r, out);
        return out;
    }

    /**
     * Fill an existing list with axis-aligned light occluder rectangles that intersect r.
 * Uses tileM.lightOccluderRects, a subset of collision shapes that are guaranteed to be
     * non-rotated rectangles, so their shape exactly matches their bounding box.
     * Only these are safe to use as shadow casters; polygon/ellipse/rotated bounding boxes
     * are too large and cause false shadow projections.
     * Simple linear scan is fine: called only when player moves or on map load.
     */
    public void getLightOccludersInRect(Rect r, ArrayList<Rect> out) {
        ArrayList<Rect> occ = gp.tileM.lightOccluderRects;
        for (int i = 0, n = occ.size(); i < n; i++) {
            Rect br = occ.get(i);
            if (br.intersects(r)) out.add(br);
        }
    }

    /**
     * Fill an existing list with collision bounding rectangles that intersect r.
     * Caller must clear the list before calling. Avoids any ArrayList allocation.
     *
     * OPTIMIZATION: Uses a generation-counter dedup (O(1) per shape) instead of
     * ArrayList.contains() (O(n) per shape), which previously made this method
     * O(n²) when many shapes span the query region.
     */
    public void getCollisionBoundsInRect(Rect r, java.util.ArrayList<Rect> out) {
        // Bump generation, every shapeIdx with seenGen[idx] != gen is "unseen"
        int gen = ++currentGen;
        // Handle overflow (wraps back to 0 and re-clears the array)
        if (gen == 0) {
            Arrays.fill(seenGen, 0);
            gen = ++currentGen;
        }

        if (spatialGrid != null && gridCols > 0) {
            int minCX = Math.max(0, r.x / GRID_CELL_SIZE);
            int minCY = Math.max(0, r.y / GRID_CELL_SIZE);
            int maxCX = Math.min(gridCols - 1, (r.x + r.width) / GRID_CELL_SIZE);
            int maxCY = Math.min(gridRows - 1, (r.y + r.height) / GRID_CELL_SIZE);
            java.util.ArrayList<Rect> bounds = gp.tileM.collisionBounds;
            int[] seen = seenGen;
            int seenLen = seen.length;
            for (int cy = minCY; cy <= maxCY; cy++) {
                for (int cx = minCX; cx <= maxCX; cx++) {
                    int idx = cy * gridCols + cx;
                    if (idx >= 0 && idx < spatialGrid.length && spatialGrid[idx] != null) {
                        java.util.ArrayList<Integer> cell = spatialGrid[idx];
                        for (int j = 0, n = cell.size(); j < n; j++) {
                            int shapeIdx = cell.get(j);
                            if (shapeIdx >= seenLen || seen[shapeIdx] == gen) continue;
                            seen[shapeIdx] = gen;
                            Rect br = bounds.get(shapeIdx);
                            if (br.intersects(r)) out.add(br);
                        }
                    }
                }
            }
        } else {
            java.util.ArrayList<Rect> rects = gp.tileM.collisionBounds;
            for (int i = 0, n = rects.size(); i < n; i++) {
                Rect br = rects.get(i);
                if (br.intersects(r)) out.add(br); // no dedup needed, linear scan visits each once
            }
        }
    }

    // OPTIMIZATION: Use spatial grid for tile collision checks
    // Uses swept collision: extends the rect along the movement direction so that
    // walls between the current position and the destination are never skipped,
    // even at very high speeds (e.g. dash).
    public void checkTile(Entity entity) {

        tempRect.x = entity.worldX + entity.solidArea.x;
        tempRect.y = entity.worldY + entity.solidArea.y;
        tempRect.width = entity.solidArea.width;
        tempRect.height = entity.solidArea.height;

        // Swept collision: extend rect from current to predicted position
        switch(entity.direction) {
            case Entity.DIR_UP:    tempRect.y -= entity.speed; tempRect.height += entity.speed; break;
            case Entity.DIR_DOWN:  tempRect.height += entity.speed; break;
            case Entity.DIR_LEFT:  tempRect.x -= entity.speed; tempRect.width += entity.speed; break;
            case Entity.DIR_RIGHT: tempRect.width += entity.speed; break;
        }

        entity.collisionOn = false;
        if (onWay(entity)) return;

        // --- Tile-layer collision (only if collisionTileLayers is configured) ---
        if (!gp.tileM.collisionTileLayers.isEmpty()) {
            int ts = gp.tileSize;
            int leftCol   = tempRect.x / ts;
            int rightCol  = (tempRect.x + tempRect.width) / ts;
            int topRow    = tempRect.y / ts;
            int bottomRow = (tempRect.y + tempRect.height) / ts;
            for (int row = topRow; row <= bottomRow && !entity.collisionOn; row++) {
                for (int col = leftCol; col <= rightCol && !entity.collisionOn; col++) {
                    if (gp.tileM.isTileBlocking(col, row)) {
                        entity.collisionOn = true;
                    }
                }
            }
        }

        // --- Shape collision (from Tiled objectgroup layers, rects, rotated rects, polygons, ellipses) ---
        if (!entity.collisionOn) {
            if (spatialGrid != null && gridCols > 0) {
                int minCX = Math.max(0, tempRect.x / GRID_CELL_SIZE);
                int minCY = Math.max(0, tempRect.y / GRID_CELL_SIZE);
                int maxCX = Math.min(gridCols - 1, (tempRect.x + tempRect.width) / GRID_CELL_SIZE);
                int maxCY = Math.min(gridRows - 1, (tempRect.y + tempRect.height) / GRID_CELL_SIZE);
                
                for (int cy = minCY; cy <= maxCY && !entity.collisionOn; cy++) {
                    for (int cx = minCX; cx <= maxCX && !entity.collisionOn; cx++) {
                        int idx = cy * gridCols + cx;
                        if (idx >= 0 && idx < spatialGrid.length && spatialGrid[idx] != null) {
                            ArrayList<Integer> cell = spatialGrid[idx];
                            for (int j = 0; j < cell.size(); j++) {
                                Shape shape = gp.tileM.collisionShapes.get(cell.get(j));
                                if (shape.intersects(tempRect)) {
                                    entity.collisionOn = true;
                                    break;
                                }
                            }
                        }
                    }
                }
            } else {
                ArrayList<Shape> shapes = gp.tileM.collisionShapes;
                for (int i = 0; i < shapes.size(); i++) {
                    if (shapes.get(i).intersects(tempRect)) {
                        entity.collisionOn = true;
                        break;
                    }
                }
            }
        }
    }

    /** Where a bridge or a broken wall makes a way, only what is beside it counts. */
    private boolean onWay(Entity entity) {
        if (!decks().isEmpty() && decks().concerns(tempRect)) {
            entity.collisionOn = decks().isHit(entity, tempRect, true, this::wallHits);
            return true;
        }
        if (!gp.eHandler.secrets.hasWays()) return false;
        java.util.List<Rect> beside = gp.eHandler.secrets.besideWays(tempRect);
        if (beside == null) return false;
        for (Rect p : beside) entity.collisionOn |= wallHits(p);
        return true;
    }

    // OPTIMIZATION: Use spatial grid for next-position collision checks
    public void checkTileNext(Entity entity, int nextX, int nextY) {
        entity.collisionOn = false;
    
        tempRect.x = nextX + entity.solidArea.x;
        tempRect.y = nextY + entity.solidArea.y;
        tempRect.width = entity.solidArea.width;
        tempRect.height = entity.solidArea.height;
        if (onWay(entity)) return;

        // Tile-layer collision (only if collisionTileLayers is configured)
        if (!gp.tileM.collisionTileLayers.isEmpty()) {
            int ts = gp.tileSize;
            int leftCol   = tempRect.x / ts;
            int rightCol  = (tempRect.x + tempRect.width) / ts;
            int topRow    = tempRect.y / ts;
            int bottomRow = (tempRect.y + tempRect.height) / ts;
            for (int row = topRow; row <= bottomRow && !entity.collisionOn; row++) {
                for (int col = leftCol; col <= rightCol && !entity.collisionOn; col++) {
                    if (gp.tileM.isTileBlocking(col, row)) {
                        entity.collisionOn = true;
                    }
                }
            }
        }

        // Shape collision
        if (!entity.collisionOn) {
            if (spatialGrid != null && gridCols > 0) {
                int minCX = Math.max(0, tempRect.x / GRID_CELL_SIZE);
                int minCY = Math.max(0, tempRect.y / GRID_CELL_SIZE);
                int maxCX = Math.min(gridCols - 1, (tempRect.x + tempRect.width) / GRID_CELL_SIZE);
                int maxCY = Math.min(gridRows - 1, (tempRect.y + tempRect.height) / GRID_CELL_SIZE);
                
                for (int cy = minCY; cy <= maxCY && !entity.collisionOn; cy++) {
                    for (int cx = minCX; cx <= maxCX && !entity.collisionOn; cx++) {
                        int idx = cy * gridCols + cx;
                        if (idx >= 0 && idx < spatialGrid.length && spatialGrid[idx] != null) {
                            ArrayList<Integer> cell = spatialGrid[idx];
                            for (int j = 0; j < cell.size(); j++) {
                                Shape shape = gp.tileM.collisionShapes.get(cell.get(j));
                                if (shape.intersects(tempRect)) {
                                    entity.collisionOn = true;
                                    break;
                                }
                            }
                        }
                    }
                }
            } else {
                ArrayList<Shape> shapes = gp.tileM.collisionShapes;
                for (int i = 0; i < shapes.size(); i++) {
                    if (shapes.get(i).intersects(tempRect)) {
                        entity.collisionOn = true;
                        break;
                    }
                }
            }
        }
    }

    /**
     * Would {@code entity}'s solidArea, placed at the explicit position (nextX, nextY), overlap any
     * solid (collision == true) obj/iTile/npc/monster? Unlike checkObject/checkEntity (which predict
     * one step of the entity's own speed in its current facing direction), this takes an arbitrary
 * target position, needed for the attack lunge (applyAttackKick), which pushes the player by a
     * variable, eased distance each frame rather than a fixed per-tick speed. Without this, the lunge
     * only checked static tile collision (checkTileNext) and could push the player straight through a
     * solid interactive tile/object (a chest, a pot, an unbroken destructible) it was attacking.
     */
    public boolean isSolidAt(Entity entity, int nextX, int nextY) { return isSolidAt(entity, nextX, nextY, true); }

    public boolean isSolidAt(Entity entity, int nextX, int nextY, boolean monstersToo) {
        int entityX = nextX + entity.solidArea.x;
        int entityY = nextY + entity.solidArea.y;
        int entityR = entityX + entity.solidArea.width;
        int entityB = entityY + entity.solidArea.height;
        if (overlapsSolid(entity, gp.obj, entityX, entityY, entityR, entityB)) return true;
        if (overlapsSolid(entity, gp.iTile, entityX, entityY, entityR, entityB)) return true;
        if (overlapsSolid(entity, gp.npc, entityX, entityY, entityR, entityB)) return true;
        if (monstersToo && overlapsSolid(entity, gp.monster, entityX, entityY, entityR, entityB)) return true;
        return false;
    }

    /** The hero meets all that stands on the ground with the feet, but walls and what belongs to them, people and monsters with the waist. */
    private static boolean byFeet(Entity self, Entity e) { return self instanceof entity.Player && standsOnGround(e); }

    public static boolean standsOnGround(Entity e) {
        if (e instanceof tile.interactiveTile) return !(e instanceof tile.IT_Gate || e instanceof tile.IT_InkWall || e instanceof tile.Hole
            || e instanceof tile.IT_Bridge || e instanceof tile.IT_FightArea || e instanceof tile.IT_Spike);
        return e.type != Entity.TYPE_NPC && e.type != Entity.TYPE_MONSTER && !(e instanceof object.OBJ_Door);
    }

    /** Whether the feet of the hero would be in it at this place. Who is in it already may go out. */
    private static boolean feetIn(entity.Player p, Entity e, int x, int y) {
        if (!feetOver(p, e, x, y)) return false;
        if (x == p.worldX && y == p.worldY || !feetOver(p, e, p.worldX, p.worldY)) return true;
        double cx = e.worldX + e.solidArea.x + e.solidArea.width / 2.0 - p.feetArea.x - p.feetArea.width / 2.0, cy = e.worldY + e.solidArea.y + e.solidArea.height / 2.0 - p.feetArea.y - p.feetArea.height / 2.0;
        return Math.hypot(cx - x, cy - y) <= Math.hypot(cx - p.worldX, cy - p.worldY);
    }

    private static boolean feetOver(entity.Player p, Entity e, int x, int y) {
        Rect f = p.feetArea, s = e.solidArea;
        return x + f.x < e.worldX + s.x + s.width && x + f.x + f.width > e.worldX + s.x && y + f.y < e.worldY + s.y + s.height && y + f.y + f.height > e.worldY + s.y;
    }

    private boolean overlapsSolid(Entity self, Entity[] arr, int entityX, int entityY, int entityR, int entityB) {
        if (arr == null) return false;
        for (Entity e : arr) {
            if (e == null || e == self || !e.collision) continue;
            int dx = self.worldX - e.worldX;
            int dy = self.worldY - e.worldY;
            if (dx * dx + dy * dy > COLLISION_RANGE_SQ) continue;
            if (byFeet(self, e)) {
                if (feetIn((entity.Player) self, e, entityX - self.solidArea.x, entityY - self.solidArea.y) && !apart(self, e)) return true;
                continue;
            }
            int ex = e.worldX + e.solidArea.x;
            int ey = e.worldY + e.solidArea.y;
            if (entityX < ex + e.solidArea.width && entityR > ex &&
                entityY < ey + e.solidArea.height && entityB > ey && !apart(self, e)) {
                return true;
            }
        }
        return false;
    }

    // OPTIMIZATION: Reduce redundant coordinate modifications
    private static final int COLLISION_RANGE_SQ = 320 * 320; // ~5 tiles range squared

    public int checkObject(Entity entity, boolean player) {
        int index = 999;

        for (int i = 0; i < gp.obj.length; i++) {
            if (gp.obj[i] != null) {
                // Light sources and other non-interactive markers are never collidable
                if (gp.obj[i].lightSource) continue;

                // Quick distance pre-filter: skip objects far away
                int dx = entity.worldX - gp.obj[i].worldX;
                int dy = entity.worldY - gp.obj[i].worldY;
                if (dx * dx + dy * dy > COLLISION_RANGE_SQ) continue;

                // Setup entity bounds
                int entityX = entity.worldX + entity.solidArea.x;
                int entityY = entity.worldY + entity.solidArea.y;
                
                // Setup object bounds
                int objX = gp.obj[i].worldX + gp.obj[i].solidArea.x;
                int objY = gp.obj[i].worldY + gp.obj[i].solidArea.y;

                // Apply predicted movement
                switch(entity.direction) {
                    case Entity.DIR_UP    -> entityY -= entity.speed;
                    case Entity.DIR_DOWN  -> entityY += entity.speed;
                    case Entity.DIR_LEFT  -> entityX -= entity.speed;
                    case Entity.DIR_RIGHT -> entityX += entity.speed;
                }

                // Check intersection; things can be used and picked up from the waist as well
                boolean feet = byFeet(entity, gp.obj[i]), in = feet && feetIn((entity.Player) entity, gp.obj[i], entityX - entity.solidArea.x, entityY - entity.solidArea.y);
                if ((in || entityX < objX + gp.obj[i].solidArea.width &&
                    entityX + entity.solidArea.width > objX &&
                    entityY < objY + gp.obj[i].solidArea.height &&
                    entityY + entity.solidArea.height > objY) && !apart(entity, gp.obj[i])) {
                    if (gp.obj[i].collision && (in || !feet)) entity.collisionOn = true;
                    if (player && !gp.obj[i].onlyDecoration) index = i;
                }
            }
        }

        return index;
    }

    // OPTIMIZATION: Reduce redundant coordinate modifications
    public int checkEntity(Entity entity, Entity[] target) {
        int index = 999;

        for (int i = 0; i < target.length; i++) {
            if (target[i] != null && target[i] != entity) {
                // skip dead/dying monsters so player can walk through
                if (target[i].type == Entity.TYPE_MONSTER &&
                    (target[i].dying || !target[i].alive)) {
                    continue;
                }

                // Quick distance pre-filter: skip entities far away
                int dx = entity.worldX - target[i].worldX;
                int dy = entity.worldY - target[i].worldY;
                if (dx * dx + dy * dy > COLLISION_RANGE_SQ) continue;

                // Setup entity bounds
                int entityX = entity.worldX + entity.solidArea.x;
                int entityY = entity.worldY + entity.solidArea.y;
                
                // Setup target bounds
                int targetX = target[i].worldX + target[i].solidArea.x;
                int targetY = target[i].worldY + target[i].solidArea.y;

                // Apply predicted movement
                switch(entity.direction) {
                    case Entity.DIR_UP    -> entityY -= entity.speed;
                    case Entity.DIR_DOWN  -> entityY += entity.speed;
                    case Entity.DIR_LEFT  -> entityX -= entity.speed;
                    case Entity.DIR_RIGHT -> entityX += entity.speed;
                }

                // Something that flies hits the body; walking is about where they stand
                boolean hit, feet = byFeet(entity, target[i]), in = feet && feetIn((entity.Player) entity, target[i], entityX - entity.solidArea.x, entityY - entity.solidArea.y);
                if (entity instanceof entity.Projectile && target[i].hurtPolygon != null) {
                    // Translate the local-space polygon to world space for this check
                    IntPolygon wp = target[i].hurtPolygon;
                    Rect attackRect = new Rect(
                        entityX, entityY, entity.solidArea.width, entity.solidArea.height);
                    // Temporarily translate polygon to world coords
                    wp.translate(target[i].worldX, target[i].worldY);
                    hit = wp.intersects(attackRect);
                    wp.translate(-target[i].worldX, -target[i].worldY);
                } else {
                    hit = in || entityX < targetX + target[i].solidArea.width &&
                          entityX + entity.solidArea.width > targetX &&
                          entityY < targetY + target[i].solidArea.height &&
                          entityY + entity.solidArea.height > targetY;
                }
                if (hit && !apart(entity, target[i])) {
                    if (target[i].collision && (in || !feet)) {
                        entity.collisionOn = true;
                    }
                    index = i;
                }
            }
        }

        return index;
    }

    /** Whether an attack touches somebody or something: its body if it has one, else the box it stands with. */
    public static boolean touches(gfx.geom.Cone cone, Entity e) {
        if (e.hurtPolygon != null) return cone.touches(e.hurtPolygon, e.worldX, e.worldY);
        Rect r = e.solidArea;
        return cone.intersects(e.worldX + r.x, e.worldY + r.y, r.width, r.height);
    }

    private static boolean canBeHit(Entity e) {
        return e != null && (e.type != Entity.TYPE_MONSTER || e.alive && !e.dying);
    }

    /** The first one an attack touches, or 999. */
    public int checkEntityCone(Entity by, gfx.geom.Cone cone, Entity[] target) {
        for (int i = 0; i < target.length; i++) if (canBeHit(target[i]) && touches(cone, target[i]) && !outOfReach(by, target[i])) return i;
        return 999;
    }

    /** Everyone an attack touches. */
    public java.util.List<Integer> checkEntityConeAll(gfx.geom.Cone cone, Entity[] target) { return checkEntityConeAll(gp.player, cone, target); }

    public java.util.List<Integer> checkEntityConeAll(Entity by, gfx.geom.Cone cone, Entity[] target) {
        java.util.List<Integer> hits = new java.util.ArrayList<>();
        for (int i = 0; i < target.length; i++) if (canBeHit(target[i]) && touches(cone, target[i]) && !outOfReach(by, target[i])) hits.add(i);
        return hits;
    }

    /**
     * Whether a swing ends on something solid that does not give way: a wall, a chest, somebody to talk to.
     * Monsters, and what breaks from this swing, do not count. The point where it does goes into {@code at}.
     */
    public boolean checkAttackEnvironmentHit(gfx.geom.Cone cone, Rect at) {
        if (!decks().isEmpty() && decks().on(gp.player) != null) return hitsSolid(cone, gp.obj, at) || hitsSolid(cone, gp.iTile, at) || hitsSolid(cone, gp.npc, at);
        Rect cb = cone.getBounds();
        int ts = gp.tileSize;
        if (!gp.tileM.collisionTileLayers.isEmpty()) {
            for (int row = cb.y / ts; row <= (cb.y + cb.height) / ts; row++) {
                for (int col = cb.x / ts; col <= (cb.x + cb.width) / ts; col++) {
                    if (!gp.tileM.isTileBlocking(col, row)) continue;
                    Rect tile = new Rect(col * ts, row * ts, ts, ts);
                    if (cone.touches(tile)) return meets(cone, tile, 0, 0, at);
                }
            }
        }
        for (Shape shape : gp.tileM.collisionShapes) {
            if (shape.intersects(cb) && cone.touches(shape)) return meets(cone, shape, 0, 0, at);
        }
        return hitsSolid(cone, gp.obj, at) || hitsSolid(cone, gp.iTile, at) || hitsSolid(cone, gp.npc, at);
    }

    private boolean hitsSolid(gfx.geom.Cone cone, Entity[] arr, Rect at) {
        if (arr == null) return false;
        for (Entity e : arr) {
            if (e == null || !e.collision || e instanceof tile.IT_CrackedFloor || !touches(cone, e) || outOfReach(gp.player, e)) continue;
            if (e instanceof tile.interactiveTile t && t.destructible && t.isCorrectItem(gp.player)) continue;
            return e.hurtPolygon != null ? meets(cone, e.hurtPolygon, e.worldX, e.worldY, at)
                                         : meets(cone, e.solidArea, e.worldX, e.worldY, at);
        }
        return false;
    }

    /** Where the middle of the swing meets a shape that lies at dx, dy; its tip if it goes past. Always true. */
    private static boolean meets(gfx.geom.Cone cone, Shape s, int dx, int dy, Rect at) {
        double cos = Math.cos(cone.centerAngle), sin = Math.sin(cone.centerAngle), d = 8;
        while (d < cone.radius && !s.contains(cone.apexX + cos * d - dx, cone.apexY + sin * d - dy)) d += 3;
        at.x = (int) (cone.apexX + cos * d);
        at.y = (int) (cone.apexY + sin * d);
        return true;
    }

    // OPTIMIZATION: Reduce redundant coordinate modifications
    public boolean checkPlayer(Entity entity) {
        boolean contactPlayer = false;

        // Setup entity bounds
        int entityX = entity.worldX + entity.solidArea.x;
        int entityY = entity.worldY + entity.solidArea.y;
        
        // Setup player bounds
        int playerX = gp.player.worldX + gp.player.solidArea.x;
        int playerY = gp.player.worldY + gp.player.solidArea.y;

        // Apply predicted movement
        switch(entity.direction) {
            case Entity.DIR_UP    -> entityY -= entity.speed;
            case Entity.DIR_DOWN  -> entityY += entity.speed;
            case Entity.DIR_LEFT  -> entityX -= entity.speed;
            case Entity.DIR_RIGHT -> entityX += entity.speed;
        }

        // Check intersection
        if (entityX < playerX + gp.player.solidArea.width &&
            entityX + entity.solidArea.width > playerX &&
            entityY < playerY + gp.player.solidArea.height &&
            entityY + entity.solidArea.height > playerY && !apart(entity, gp.player)) {
            entity.collisionOn = true;
            contactPlayer = true;
        }

        return contactPlayer;
    }
}
