package ui;

import gfx.Color;
import gfx.Font;
import gfx.FontMetrics;
import gfx.GdxRenderer;
import gfx.Sprite;
import gfx.Stroke;
import gfx.geom.Rect;
import gfx.geom.Shape;
import java.util.ArrayList;
import java.util.Comparator;

import entity.Entity;
import main.GamePanel;

/**
 * Handles all rendering: world drawing, entity sorting, hitbox debug, HUD overlays.
 * Extracted from GamePanel to separate rendering from game logic.
 */
public class RenderPipeline {

    private final GamePanel gp;
    // NOTE: the legacy Sprite worldFrame cache (reused for paused/menu states) is dropped
    // for the GPU port, drawWorldLayers re-renders each frame. A FrameBuffer-backed cache can be
    // re-added in the optimization pass if paused-state CPU cost ever matters (it won't on the GPU).
    private boolean worldCacheValid = false;

    private Sprite agroEnemyIndicator, wondersIndicator;

    ArrayList<Entity> entityList = new ArrayList<>(150);
    int entityListIndex = 0;

    // Whose feet are lower on the screen is in front. depthSortYOffset moves that line, for example to the
    // roots of a plant.
    Comparator<Entity> renderSorter = (e1, e2) -> {
        return Integer.compare(line(e1), line(e2));
    };

    /** People are sorted by the waist. What they meet with their feet has its line so much higher too. */
    private static int line(Entity e) {
        int foot = e.worldY + e.solidArea.y + e.solidArea.height + e.depthSortYOffset;
        if (e instanceof tile.Hole w) return w.bottom();
        if (e instanceof entity.Player p) foot = Math.max(foot, p.inHole());
        if (e instanceof entity.Particle p && p.isAbove()) return foot - 18;
        return e.collision && !(e instanceof tile.IT_GrassPatch) && main.CollisionChecker.standsOnGround(e) ? foot - Math.min(18, e.solidArea.height) : foot;
    }

    private static final Color DBG_PLAYER  = new Color(  0, 255,   0, 160); // green, player solid
    private static final Color DBG_ATTACK  = new Color(255, 100,   0, 160); // orange, attack box
    private static final Color DBG_NPC     = new Color( 80, 140, 255, 160); // blue, NPC solid
    private static final Color DBG_MONSTER = new Color(255, 220,   0, 160); // yellow, monster solid
    private static final Color DBG_OBJECT  = new Color(255,  80,  80, 160); // red, objects
    private static final Color DBG_ITILE   = new Color(  0, 230, 230, 160); // cyan, interactive tiles
    private static final Color DBG_PROJ    = new Color(255,   0, 180, 160); // pink, projectiles
    private static final Color DBG_COLLIDE = new Color( 60,  80, 220, 140); // blue, TMX collision shapes
    private static final Color DBG_KNOCK   = new Color(200,   0, 255, 160); // purple, knockback overlay
    private static final Font  DBG_FONT    = new Font("Arial", Font.BOLD, 10);

    public RenderPipeline(GamePanel gp) {
        this.gp = gp;
        cliffShadow = new environment.CliffShadow(gp);
        hillLight = new environment.HillLight(gp);
        hillFront = new environment.HillFront(gp, hillLight);
        agroEnemyIndicator = util.ResourceCache.loadScaledImageIfPresent(
            "/res/effects/aggro_enemy.png", gp.tileSize / 2, gp.tileSize / 2);
        wondersIndicator = util.ResourceCache.loadScaledImageIfPresent("/res/effects/wonders_enemy.png", gp.tileSize / 2, gp.tileSize / 2);
    }

    public void invalidateWorldCache() {
        worldCacheValid = false;
    }

    public void drawCurrentState(GdxRenderer g2) {
        switch (gp.gameState) {
            case GamePanel.titleState:
                invalidateWorldCache();
                if (gp.titleScene.isLive()) drawWorldLayers(g2);
                gp.ui.draw(g2);
                break;
            default:
                // GPU port: re-render the world directly each frame (no Sprite cache).
                gp.beginView(g2);
                try {
                    drawWorldLayers(g2);
                    gp.lightCurtain.draw(g2);
                    if (gp.mapEditor.isActive() && gp.gameState == GamePanel.playState) gp.mapEditor.drawWorld(g2);
                } finally {
                    gp.endView(g2);
                }
                drawWorldOverlays(g2);
                break;
        }
        gp.ui.loading.draw(g2); // over everything, or the last of it fading away
        gp.mapEditor.drawTest(g2);
    }

    // Bloom is HIGH-only and only worth the capture cost when the shader path is live. Threshold keeps
    // only genuinely bright pixels (lights, fire, sparkles) glowing; intensity is the glow strength.
    // Threshold raised so ordinary bright pixels (skin, white/cream clothing on a player or NPC under
    // ambient light) stay below it and never bloom, only genuine light-source hotspots (which the
    // light shader boosts past 1.0 at their core) still glow. Keeps characters crisp, not "blurry".
    private static final float BLOOM_THRESHOLD = 0.97f;
    private static final float BLOOM_INTENSITY = 0.18f;

    private void drawWorldLayers(GdxRenderer g2) {
        // Capture the world+lighting into an offscreen target so bloom can read the finished scene, then
        // blit it back and add glow, all BEFORE the HUD (drawn later on the real screen, so it never
        // blooms). Only on HIGH with working bloom shaders; otherwise render straight to screen.
        // F8 (LightDebug.noBloom) disables the WHOLE post chain (scene capture + grade + rim + bloom):
        // if the dancing stops with it off, the bug lives in the capture/blit path, not the lighting.
        boolean bloom = gp.config.graphicsQuality == main.Config.GRAPHICS_HIGH && g2.bloomAvailable()
                && !gfx.shader.LightDebug.noBloom && gp.viewZoom >= 0.5f; // far out it would be a huge picture
        if (bloom) g2.beginSceneCapture();

        int shakeX = gp.screenShake.getOffsetX();
        int shakeY = gp.screenShake.getOffsetY();
        if (shakeX != 0 || shakeY != 0) {
            g2.translate(shakeX, shakeY);
        }

        // Dialogue camera: pan (recenter on player+NPC midpoint) then zoom about screen center.
        // Wraps only the WORLD pass; cleared before the HUD/dialogue-box pass so the UI stays crisp.
        gp.beginDialogueCamera(g2);

        gp.tileM.prepareVisibleTiles();
        gp.tileM.drawBackground(g2);
        gp.weather.drawGround(g2);
        drawGroundShadows(g2);

        collectRenderableEntities();

        // OPTIMIZATION: Trim to actual count using subList().clear(), O(1) range remove
        // instead of repeated remove() which is O(n) for each element removed.
        if (entityList.size() > entityListIndex) {
            entityList.subList(entityListIndex, entityList.size()).clear();
        }
        findUnder();
        entityList.sort(renderSorter);

        int tpCount = 0;
        if (gp.tileParticleEmitter != null) {
            tpCount = gp.tileParticleEmitter.prepareSortedIndices();
        }
        int tpIdx = 0;
        int depthTileCount = gp.tileM.getDepthTileCount();
        int depthTileIdx = 0;

        playerDrawn = false;
        swingDue = shadowDue = gp.gameState != GamePanel.titleState;
        for (int i = 0; i < entityListIndex; i++) {
            Entity e = entityList.get(i);
            int entityY = e.worldY + (e instanceof tile.IT_Bridge ? 0 : gp.tileSize) + e.depthSortYOffset;
            if (e == gp.player) entityY = Math.max(entityY, gp.player.inHole());

            while (true) {
                while (depthTileIdx < depthTileCount && isTileUnder(depthTileIdx)) depthTileIdx++;
                float nextDepthTileY = depthTileIdx < depthTileCount ? gp.tileM.getDepthTileSortY(depthTileIdx) : Float.MAX_VALUE;
                float nextParticleY = tpIdx < tpCount ? gp.tileParticleEmitter.getSortY(tpIdx) : Float.MAX_VALUE;
                float nextY = Math.min(nextDepthTileY, nextParticleY);

                if (nextY > entityY) break;

                if (nextDepthTileY <= nextParticleY) {
                    g2.setAlpha(1f);
                    swingBeforeTile(g2, depthTileIdx);
                    gp.tileM.drawDepthTile(g2, depthTileIdx);
                    depthTileIdx++;
                } else {
                    gp.tileParticleEmitter.drawSingle(g2, tpIdx);
                    tpIdx++;
                }
            }

            if (e instanceof tile.IT_Bridge b) {
                drawBridge(g2, b);
                continue;
            }
            if (e == gp.player && heroBelow) {
                playerDrawn = true;
                continue;
            }
            swingBeforeEntity(g2, e);
            g2.setAlpha(1f);
            if (e == gp.player) {
                gp.passage.drawDoorway(g2);
                gp.games.drawBehindPlayer(g2);
            }
            if (gp.mapEditor.seesThrough(e)) g2.setAlpha(0.25f);
            g2.setShade(shadeOn(e));
            int sinks = e == gp.player ? 0 : gp.eHandler.secrets.sinks(e) - (e.flight == null ? 0 : e.flight.lift());
            e.worldY += sinks;
            e.draw(g2);
            e.worldY -= sinks;
            g2.setShade(1f);
            g2.setAlpha(1f);
            coverByHill(g2, e, true);
            if (e == gp.player) playerDrawn = true;
            else if (e.type == Entity.TYPE_MONSTER) gp.player.drawFire(g2, e);
        }

        while (depthTileIdx < depthTileCount || tpIdx < tpCount) {
            if (depthTileIdx < depthTileCount && isTileUnder(depthTileIdx)) {
                depthTileIdx++;
                continue;
            }
            float nextDepthTileY = depthTileIdx < depthTileCount ? gp.tileM.getDepthTileSortY(depthTileIdx) : Float.MAX_VALUE;
            float nextParticleY = tpIdx < tpCount ? gp.tileParticleEmitter.getSortY(tpIdx) : Float.MAX_VALUE;

            if (nextDepthTileY <= nextParticleY) {
                g2.setAlpha(1f);
                swingBeforeTile(g2, depthTileIdx);
                gp.tileM.drawDepthTile(g2, depthTileIdx);
                depthTileIdx++;
            } else {
                gp.tileParticleEmitter.drawSingle(g2, tpIdx);
                tpIdx++;
            }
        }
        g2.setAlpha(1f);
        if (shadowDue) gp.player.drawShadowSwing(g2);
        if (swingDue) gp.player.drawSwing(g2);

        // Draw remote players for either transport: the license-bound TCP client (multiplayerMode)
        // OR a local BLE "invite player" session. The BLE path populates its own remotePlayers map
        // but is never TCP-connected, so gating solely on mpClient.isConnected() hid every BLE
        // remote player (host and guests saw only themselves). GamePanel.drawRemotePlayers already
        // guards each source independently, so an empty/inactive source contributes nothing.
        boolean tcpConnected = gp.mpClient != null && gp.mpClient.isConnected();
        boolean bleActive = gp.bleSession != null && gp.bleSession.isActive();
        if (tcpConnected || bleActive) {
            gp.drawRemotePlayers(g2);
        }

        boolean title = gp.gameState == GamePanel.titleState; // scenery only: no player, no hints
        if (!title) {
            gp.player.drawCombatFx(g2);
            gp.traces.draw(g2);
            gp.games.drawInWorld(g2);
            gp.drawLocalPlayerNametag(g2);
        }

        gp.tileM.drawForeground(g2);
        gp.fallenLeaves.drawInAir(g2);
        gp.weather.drawFalling(g2);

        clearRenderableEntities();

        if (!title) {
            drawEnemyAlertIndicators(g2);
        }

        for (int i = 0; i < gp.damageNumbers.size(); i++) {
            entity.DamageNumber dn = gp.damageNumbers.get(i);
            if (dn.alive) dn.draw(g2);
        }

        gp.csManager.draw(g2);

        if (gp.HitBoxes) {
            drawHitboxDebug(g2);
        }

        if (gp.windPainter != null && gp.windPainter.isActive()) {
            gp.windPainter.draw(g2);
        }

        gp.endDialogueCamera(g2);

        if (shakeX != 0 || shakeY != 0) {
            g2.translate(-shakeX, -shakeY);
        }

        boolean suppressLights = gp.gameState == GamePanel.cutsceneState
                && gp.csManager.suppressAmbientLights()
                || gp.mapEditor.isFullBright();
        if (!suppressLights) {
            gp.eManager.draw(g2);
            gp.beginDialogueCamera(g2);
            gp.lightBeams.draw(g2);
            gp.endDialogueCamera(g2);

            if (gp.mapShader != null) {
                gp.mapShader.drawAmbientParticles(g2);
                gp.weather.drawSky(g2);
                gp.mapShader.drawColorGrading(g2);
                gp.mapShader.drawVignette(g2);
            }
        }

        gp.beginDialogueCamera(g2);
        gp.cloudLayer.draw(g2);
        gp.dustFogLayer.draw(g2);
        gp.ambientParticles.draw(g2);
        gp.fireflyLayer.draw(g2);
        gp.endDialogueCamera(g2);

        // Finish scene capture: blit the world back to screen and add the bloom glow (HIGH only). Must
        // run before the HUD (drawWorldOverlays) so UI text/panels stay crisp and un-bloomed.
        if (bloom) {
            g2.setGradeGrey(gp.gameState == GamePanel.titleState ? 0f : Math.max(gp.eHandler.grey, gp.memoryFlashback.grey()));
            g2.endSceneCaptureAndBloom(BLOOM_THRESHOLD, BLOOM_INTENSITY);
        }
    }

    // ── High bridges: first what is below, then the planks, then who is on them ──

    private final java.util.Map<map.Decks.Deck, ArrayList<Entity>> under = new java.util.HashMap<>();
    private final java.util.Map<Integer, map.Decks.Deck> tilesUnder = new java.util.TreeMap<>();

    private map.Decks decks() { return gp.eHandler.secrets.decks; }
    /** Darker in the shadow of a high bridge. */
    private float shadeOn(Entity e) { return e == gp.player ? shadeBelow(e) * gp.passage.heroShade() : shadeBelow(e); }

    private float shadeBelow(Entity e) {
        if (decks().isEmpty() || e.type != Entity.TYPE_PLAYER && e.type != Entity.TYPE_NPC && e.type != Entity.TYPE_MONSTER || decks().on(e) != null) return 1f;
        float most = 0f;
        for (map.Decks.Deck d : decks().all()) most = Math.max(most, d.bridge.shadeAt(e.getCenterX(), e.worldY + gp.tileSize - 6));
        return 1f - 0.22f * most;
    }

    private boolean isTileUnder(int i) { return !tilesUnder.isEmpty() && tilesUnder.containsKey(i); }

    /** Take what the planks cover out of the list. */
    private void findUnder() {
        under.clear();
        tilesUnder.clear();
        int ts = gp.tileSize;
        for (map.Decks.Deck d : decks().drawn()) {
            if (!d.bridge.isInView()) continue;
            ArrayList<Entity> below = new ArrayList<>();
            under.put(d, below);
            entityList.removeIf(e -> {
                if (e instanceof tile.IT_Bridge || e == d.bridge.front() || e == d.bridge.ladder()) return false;
                int foot = e.worldY + e.solidArea.y + e.solidArea.height + e.depthSortYOffset;
                if (!d.covers(e.worldX + e.solidArea.x + e.solidArea.width / 2, foot, e instanceof tile.IT_Prop, ts) || !decks().isBelow(e, d)) return false;
                below.add(e);
                return true;
            });
            below.sort(renderSorter);
            for (int i = 0; i < gp.tileM.getDepthTileCount(); i++) {
                Rect r = gp.tileM.getDepthTileBounds(i);
                if (d.covers(r.x + r.width / 2, gp.tileM.getDepthTileSortY(i), r.height > 2 * ts, ts)) tilesUnder.put(i, d);
            }
        }
        entityListIndex = entityList.size();
    }

    private void drawBridge(GdxRenderer g2, tile.IT_Bridge b) {
        map.Decks.Deck d = b.deck();
        if (d == null) return;
        ArrayList<Entity> below = under.getOrDefault(d, new ArrayList<>());
        int n = 0;
        java.util.Iterator<Integer> tiles = tilesUnder.entrySet().stream().filter(t -> t.getValue() == d).map(java.util.Map.Entry::getKey).iterator();
        int tile = tiles.hasNext() ? tiles.next() : -1;
        while (tile >= 0 || n < below.size()) {
            Entity e = n < below.size() ? below.get(n) : null;
            int foot = e == null ? Integer.MAX_VALUE : e.worldY + gp.tileSize + e.depthSortYOffset;
            g2.setAlpha(1f);
            g2.setShade(0.8f);
            if (tile >= 0 && gp.tileM.getDepthTileSortY(tile) <= foot) {
                gp.tileM.drawDepthTile(g2, tile);
                tile = tiles.hasNext() ? tiles.next() : -1;
            } else {
                if (e == gp.player) gp.games.drawBehindPlayer(g2);
                e.draw(g2);
                coverByHill(g2, e, false);
                if (e == gp.player) playerDrawn = true;
                n++;
            }
        }
        g2.setShade(1f);
        g2.setAlpha(1f);
        boolean hero = below.contains(gp.player);
        if (hero && swingDue) {
            swingDue = false;
            gp.player.drawSwing(g2);
            g2.setAlpha(1f);
        }
        b.showThrough(hero && gp.player.worldY + gp.tileSize / 4 < d.box.y + d.box.height);
        b.drawHigh(g2);
        if (!b.isOpen()) return;
        for (tile.interactiveTile t : gp.iTile) if (t != null && t != b && decks().level(t, d) == map.Decks.UP) {
            t.drawFlat(g2);
            t.drawGroundShadowPass(g2);
        }
        for (Entity[] those : new Entity[][] { gp.obj, gp.npc, gp.monster }) for (Entity e : those) if (e != null && decks().level(e, d) == map.Decks.UP) e.drawGroundShadowPass(g2);
        for (Entity e : gp.particleList) if (e != null && decks().level(e, d) == map.Decks.UP) e.drawGroundShadowPass(g2);
        if (decks().level(gp.player, d) == map.Decks.UP) {
            gp.player.drawGroundShadowPass(g2);
            gp.player.drawOnGround(g2);
        }
        g2.setAlpha(1f);
    }

    /** Its shadow falls on planks, and those are not drawn yet. */
    private boolean isOnBridge(Entity e) { return !decks().isEmpty() && decks().on(e) != null; }

    // A swing is drawn over everybody, so that no monster hides it, but under a tree, a wall or a statue that
    // stands in front of who swings: right before the first of those that covers some of it.
    /** Where a hill hides what somebody holds. */
    public environment.HillFront hillFront() { return hillFront; }

    private boolean playerDrawn, swingDue, shadowDue, heroBelow; // the last: they swim below a flat bridge
    private environment.CliffShadow cliffShadow;
    private environment.HillLight hillLight;
    private environment.HillFront hillFront;

    /** The edge of a hill they stand behind. Plants and what lies flat stay as they are. */
    private void coverByHill(GdxRenderer g2, Entity e, boolean bridges) {
        if (e instanceof tile.IT_GrassPatch || e instanceof tile.IT_LilyPad || e instanceof tile.IT_LeafPile || e instanceof tile.IT_Bridge || map.Beams.isBeam(e)) return;
        g2.setShade(1f);
        g2.setAlpha(1f);
        hillFront.cover(g2, e, bridges);
    }

    private void swingBeforeTile(GdxRenderer g2, int tile) {
        swingBefore(g2, gp.tileM.getDepthTileBounds(tile), gp.tileM.getDepthTileSortY(tile));
    }

    private void swingBeforeEntity(GdxRenderer g2, Entity e) {
        if (!(e instanceof tile.interactiveTile) || e instanceof tile.IT_GrassPatch || e instanceof tile.IT_LilyPad || e instanceof tile.IT_LeafPile) return;
        gfx.geom.Rect art = e.artBounds();
        if (art != null) swingBefore(g2, art, line(e));
    }

    private void swingBefore(GdxRenderer g2, gfx.geom.Rect art, int foot) {
        if (foot - art.y < gp.tileSize * 3 / 2) return; // a pot or a fence hides nobody
        if (gp.gameState != GamePanel.titleState) gp.player.drawSparksBehind(g2, art, foot);
        if (shadowDue && foot > gp.player.shadowFeet() && gp.player.shadowReaches(art.x, art.y, art.width, art.height)) {
            shadowDue = false;
            gp.player.drawShadowSwing(g2);
        }
        if (swingDue && playerDrawn && gp.player.swingReaches(art.x, art.y, art.width, art.height)) {
            swingDue = false;
            gp.player.drawSwing(g2);
        }
        g2.setAlpha(1f);
    }

    /**
     * Flat ground shadows (see Entity.drawGroundShadow) as their own pass, drawn once on the ground
 * right after the background tiles and before ANY entity, never depth-sorted with the entities
     * themselves. They used to be drawn inline inside each caster's own draw() call, which put them at
     * that caster's depth-sort slot: whenever the player or an NPC stood "in front of" (later in the
     * depth order than) a tree, the tree's draw() ran after them and painted its shadow on top of their
     * sprite. Ground shadows conceptually belong to the ground, not the caster's silhouette, so they
     * must always render first, under everyone, regardless of depth order.
     */
    private void drawGroundShadows(GdxRenderer g2) {
        gp.drips.draw(g2);
        gp.eHandler.drawPuddles(g2);
        hillLight.draw(g2);
        cliffShadow.draw(g2);
        for (tile.Flow f : gp.eHandler.flows()) f.draw(g2);
        heroBelow = false;
        if (gp.gameState != GamePanel.titleState) for (tile.interactiveTile t : gp.iTile) heroBelow |= t instanceof tile.IT_Bridge b && gp.player.swimsBelow(b);
        if (heroBelow) gp.player.draw(g2); // before the planks
        g2.setAlpha(1f);
        if (gp.gameState != GamePanel.titleState) gp.games.drawOnWater(g2);
        if (gp.iTile != null) {
            for (tile.interactiveTile t : gp.iTile) if (t != null && (t instanceof tile.IT_Bridge || !isOnBridge(t))) t.drawFlat(g2);
            for (Entity o : gp.obj) if (o instanceof object.OBJ_Note note) note.drawFlat(g2);
            for (Entity e : gp.iTile) if (e != null && !isOnBridge(e)) e.drawGroundShadowPass(g2);
            if (gp.gameState != GamePanel.titleState) gp.mapManager.drawStumps(g2);
            gp.fallenLeaves.drawGround(g2); // over the dark foot of their tree
            for (Entity e : gp.obj) if (e != null && !isOnBridge(e) && gp.isEntityInViewport(e, gp.tileSize)) e.drawGroundShadowPass(g2);
        }
        for (Entity e : gp.npc) if (e != null && !isOnBridge(e)) e.drawGroundShadowPass(g2);
        if (gp.gameState == GamePanel.titleState) return;
        gp.exitSense.drawOnGround(g2);
        gp.traces.drawOnGround(g2);
        for (Entity e : gp.monster) if (e != null && !isOnBridge(e)) e.drawGroundShadowPass(g2);
        for (Entity e : gp.particleList) if (e != null && !isOnBridge(e) && gp.isEntityInViewport(e, gp.tileSize)) e.drawGroundShadowPass(g2);
        gp.drawRemoteShadows(g2);
        gp.fall.draw(g2);
        if (isOnBridge(gp.player)) return;
        gp.player.drawGroundShadowPass(g2);
        gp.player.drawOnGround(g2);
    }

    private void drawWorldOverlays(GdxRenderer g2) {
        // Drawn after lighting so it stays readable on dark maps, and instead of the gameplay HUD.
        if (gp.mapEditor.isActive() && gp.gameState == GamePanel.playState) {
            gp.mapEditor.drawMenu(g2);
            return;
        }

        // Cinematic letterbox bars for dialogue, drawn over the (now-unzoomed) world but under the
        // HUD/dialogue box below. Height eases in/out with the dialogue camera via gp.dlgBars.
        if (gp.dlgBars > 0.01f) {
            int h = Math.round(GamePanel.DLG_BAR_MAX_H * gp.dlgBars);
            g2.setColor(new Color(0, 0, 0, 255));
            g2.fillRect(0, 0, gp.screenWidth, h);
            g2.fillRect(0, gp.screenHeight - h, gp.screenWidth, h);
        }

        if (gp.minimap != null && gp.gameState == GamePanel.playState) gp.minimap.drawPinInWorld(g2);

        if (gp.gameState == GamePanel.playState) {
            gp.keyHints.drawOver(g2);
            gp.ui.drawNpcHints(g2);
            drawBossHpBar(g2);
        }
        gp.ui.draw(g2);

        if (gp.questManager != null && gp.gameState == GamePanel.playState) {
            gp.questManager.drawTracker(g2);
        }

        if (gp.minimap != null && gp.gameState == GamePanel.playState) {
            gp.minimap.drawWorldMap(g2);
        }

        // Dancing-lights diagnostic overlay (F5 toggles; drawn last so it sits over everything).
        LightDebugHud.draw(g2, gp);
    }

    /**
     * Debug-only attack cone visualization, styled after Moonshire (Challacade)'s telegraph: a fan
     * of small rotated rectangular ticks (not continuous lines) radiating out from a gap around the
     * apex, plus a bright glow at the apex. Never drawn outside debug mode (gp.HitBoxes).
     */
    private static final int CONE_DEBUG_RAY_COUNT = 16;
    private static final float CONE_DEBUG_TICK_LEN = 0.62f;    // fraction of radius the tick spans
    private static final float CONE_DEBUG_TICK_INNER = 0.30f;  // fraction of radius before the tick starts (gap at apex)
    private static final float CONE_DEBUG_TICK_WIDTH = 3.5f;   // px, across the ray

    /** How the monsters find their way: the dots around the nearest one, red where it does not fit, and everybody's way. */
    private void drawWays(GdxRenderer g2, int ox, int oy) {
        Entity near = null;
        double best = gp.tileSize * 10;
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying) continue;
            double far = Math.hypot(m.getCenterX() - gp.player.getCenterX(), m.getCenterY() - gp.player.getCenterY());
            if (far >= best) continue;
            best = far;
            near = m;
        }
        if (near == null) return;
        int dot = gp.pFinder.dot(), x0 = near.getCenterX(), y0 = near.getCenterY(), room = gp.tileSize * 5;
        gp.pFinder.look(near, x0 - room - 64, y0 - room - 64, x0 + room + 64, y0 + room + 64);
        for (int y = (y0 - room) / dot * dot; y <= y0 + room; y += dot) {
            for (int x = (x0 - room) / dot * dot; x <= x0 + room; x += dot) {
                boolean shut = gp.pFinder.isShut(x, y);
                g2.setColor(shut ? DOT_SHUT : DOT_FREE);
                g2.fillRect(x + ox - (shut ? 2 : 3), y + oy - (shut ? 2 : 3), shut ? 4 : 6, shut ? 4 : 6);
            }
        }
        g2.setStroke(new Stroke(3f));
        g2.setColor(WAY);
        for (Entity m : gp.monster) {
            if (m == null || !m.alive || m.dying || !m.walker().onTheWay()) continue;
            int x = m.getCenterX(), y = m.getCenterY();
            for (int i = 0; i < m.walker().wayLeft(); i++) {
                int nx = m.walker().wayX(i), ny = m.walker().wayY(i);
                g2.drawLine(x + ox, y + oy, nx + ox, ny + oy);
                g2.fillRect(nx + ox - 4, ny + oy - 4, 8, 8);
                x = nx;
                y = ny;
            }
        }
        g2.setStroke(new Stroke(1.5f));
    }
    private static final Color DOT_FREE = new Color(90, 225, 245, 200), DOT_SHUT = new Color(255, 80, 60, 170), WAY = new Color(240, 70, 210, 230);

    private void drawAttackConeDebug(GdxRenderer g2, gfx.geom.Cone cone) {
        double apexX = cone.apexX, apexY = cone.apexY;
        double radius = cone.radius;

        // Radiating tick marks (small rotated rectangles), evenly spaced across the sector.
        g2.setColor(new Color(255, 255, 255, 210));
        for (int i = 0; i <= CONE_DEBUG_RAY_COUNT; i++) {
            double t = -cone.halfAngle + (2 * cone.halfAngle) * i / (double) CONE_DEBUG_RAY_COUNT;
            double a = cone.centerAngle + t;
            double cosA = Math.cos(a), sinA = Math.sin(a);
            // Perpendicular unit vector (for the tick's width).
            double px = -sinA, py = cosA;

            double rInner = radius * CONE_DEBUG_TICK_INNER;
            double rOuter = radius * (CONE_DEBUG_TICK_INNER + CONE_DEBUG_TICK_LEN);
            double halfW = CONE_DEBUG_TICK_WIDTH / 2.0;

            double ix = apexX + cosA * rInner, iy = apexY + sinA * rInner;
            double ox = apexX + cosA * rOuter, oy = apexY + sinA * rOuter;

            int[] xs = {
                (int) Math.round(ix - px * halfW), (int) Math.round(ix + px * halfW),
                (int) Math.round(ox + px * halfW), (int) Math.round(ox - px * halfW)
            };
            int[] ys = {
                (int) Math.round(iy - py * halfW), (int) Math.round(iy + py * halfW),
                (int) Math.round(oy + py * halfW), (int) Math.round(oy - py * halfW)
            };
            g2.fill(new gfx.geom.IntPolygon(xs, ys, 4));
        }

        // Bright glow at the apex, like a small flash/spark, sits in the gap the ticks leave.
        int glowR = 7;
        g2.setAlpha(0.9f);
        g2.setColor(Color.WHITE);
        g2.fillOval((int) apexX - glowR, (int) apexY - glowR, glowR * 2, glowR * 2);
        g2.setAlpha(1f);

        g2.setColor(Color.WHITE);
        g2.drawString("ATTACK", (int) apexX, (int) apexY - glowR - 6);
    }

    /** Draw what counts of e: filled, where it can be hit; as a pink line, where it stands. One box if both are the same. */
    private void drawEntityOctagon(GdxRenderer g2, Entity e, int offX, int offY, Color fill, Color border, String label) {
        gfx.geom.IntPolygon poly = e.hurtPolygon;
        if (poly != null) {
            poly.translate(e.worldX + offX, e.worldY + offY);
            g2.setColor(fill);
            g2.fill(poly);
            g2.setColor(border);
            g2.draw(poly);
            poly.translate(-(e.worldX + offX), -(e.worldY + offY));
        } else {
            Rect r = e.solidArea;
            g2.setColor(fill);
            g2.fillRect(e.worldX + offX + r.x, e.worldY + offY + r.y, r.width, r.height);
            g2.setColor(border);
            g2.drawRect(e.worldX + offX + r.x, e.worldY + offY + r.y, r.width, r.height);
        }
        if (poly != null && e.collision) { // where it stands: what nobody can walk into
            Rect r = e.solidArea;
            g2.setColor(new Color(255, 20, 147));
            g2.drawRect(e.worldX + offX + r.x, e.worldY + offY + r.y, r.width, r.height);
        }
        if (label != null) {
            Rect r = e.solidArea;
            int lx = e.worldX + offX + r.x;
            int ly = e.worldY + offY + r.y;
            g2.setColor(fill);
            dbgLabel(g2, label, lx, ly, r.width);
        }
    }

    void drawHitboxDebug(GdxRenderer g2) {
        g2.setFont(DBG_FONT);
        Stroke    oldStroke = g2.getStroke();
        g2.setStroke(new Stroke(1.5f));

        int pwx = gp.getCamWorldX();
        int pwy = gp.getCamWorldY();
        int psx = gp.player.screenX;
        int psy = gp.player.screenY;

        // Player
        {
            drawEntityOctagon(g2, gp.player, -pwx + psx, -pwy + psy, DBG_PLAYER, DBG_PLAYER.darker(), "PLAYER");
            // Pink solid rectangle (actual AABB used for tile/wall collision)
            {
                Rect r = gp.player.solidArea;
                int rx = psx + r.x;
                int ry = psy + r.y;
                g2.setAlpha(0.25f);
                g2.setColor(new Color(255, 105, 180));
                g2.fillRect(rx, ry, r.width, r.height);
                g2.setAlpha(1f);
                g2.setColor(new Color(255, 20, 147));
                g2.drawRect(rx, ry, r.width, r.height);
                r = gp.player.feetArea; // for things on the ground
                g2.drawRect(psx + r.x, psy + r.y, r.width, r.height);
            }
            if (gp.player.knockBack) {
                Rect r = gp.player.solidArea;
                int px = psx + r.x;
                int py = psy + r.y;
                g2.setColor(DBG_KNOCK);
                g2.setColor(Color.WHITE);
                g2.drawString("KB:" + gp.player.knockBackPower, px, py - 4);
                int cx = px + r.width / 2;
                int cy = py + r.height / 2;
                int vx = gp.player.knockBackVectorX * 24;
                int vy = gp.player.knockBackVectorY * 24;
                g2.setStroke(new Stroke(2f));
                g2.drawLine(cx, cy, cx + vx, cy + vy);
                g2.fillOval(cx + vx - 3, cy + vy - 3, 6, 6);
                g2.setStroke(new Stroke(1.5f));
            }
        }

        drawWays(g2, -pwx + psx, -pwy + psy);

        // The zone beyond its reach, from which a swing pulls the player to a monster or a crate.
        if (gp.player.isSwinging()) {
            float oldTX = g2.getTranslateX(), oldTY = g2.getTranslateY();
            g2.translate(-pwx + psx, -pwy + psy);
            gfx.geom.Cone zone = gp.player.pullZone();
            g2.setColor(new Color(170, 170, 170, 70));
            g2.fill(zone);
            g2.setColor(new Color(210, 210, 210, 190));
            g2.draw(zone);
            g2.setTranslate(oldTX, oldTY);
        }

        if (gp.player.attacking && gp.player.attackCone != null) {
            // attackCone is stored in world space (apex = player world center); translate into
            // screen space like the tile-collision-shapes debug loop below does.
            float oldTX = g2.getTranslateX(); float oldTY = g2.getTranslateY();
            g2.translate(-pwx + psx, -pwy + psy);
            drawAttackConeDebug(g2, gp.player.attackCone);
            g2.setTranslate(oldTX, oldTY);
        }

        // NPCs
        for (Entity n : gp.npc) {
            if (n == null) continue;
            drawEntityOctagon(g2, n, -pwx + psx, -pwy + psy, DBG_NPC, DBG_NPC.darker(), n.name != null ? n.name : "NPC");
            if (n.interactRange > 0) {
                int ncx = n.worldX - pwx + psx + n.solidArea.x + n.solidArea.width  / 2;
                int ncy = n.worldY - pwy + psy + n.solidArea.y + n.solidArea.height / 2;
                int rad = n.interactRange;
                Color rangeColor = new Color(255, 220, 60, 60);
                Color rangeBorder = new Color(255, 220, 60, 200);
                g2.setAlpha(1f);
                g2.setColor(rangeColor);
                g2.fillOval(ncx - rad, ncy - rad, rad * 2, rad * 2);
                g2.setColor(rangeBorder);
                g2.setStroke(new Stroke(1.5f));
                g2.drawOval(ncx - rad, ncy - rad, rad * 2, rad * 2);
                g2.setAlpha(1f);
                g2.setColor(new Color(255, 220, 60));
                g2.setFont(DBG_FONT);
                g2.drawString("range:" + rad, ncx - 18, ncy + rad + 12);
            }
        }

        // Monsters
        for (Entity m : gp.monster) {
            if (m == null) continue;
            drawEntityOctagon(g2, m, -pwx + psx, -pwy + psy, DBG_MONSTER, DBG_MONSTER.darker(), m.name != null ? m.name : "MON");
            if (m instanceof data.DataDrivenMonster d && m.alive && !m.dying) { // how far it sees
                int far = d.sees(), mx = m.getCenterX() - pwx + psx, my = m.getCenterY() - pwy + psy;
                g2.setColor(DBG_MONSTER);
                g2.drawOval(mx - far, my - far, far * 2, far * 2);
            }
            if (m instanceof entity.Boss boss && boss.isAttackingNow() && boss.attackCone != null) {
                float oldTX = g2.getTranslateX(); float oldTY = g2.getTranslateY();
                g2.translate(-pwx + psx, -pwy + psy);
                drawAttackConeDebug(g2, boss.attackCone);
                g2.setTranslate(oldTX, oldTY);
            }
            if (m.knockBack) {
                Rect r = m.solidArea;
                int mx = m.worldX - pwx + psx + r.x;
                int my = m.worldY - pwy + psy + r.y;
                g2.setColor(DBG_KNOCK);
                g2.setColor(Color.WHITE);
                g2.drawString("KB:" + m.knockBackPower, mx, my - 4);
                int cx = mx + r.width / 2;
                int cy = my + r.height / 2;
                int vx = m.knockBackVectorX * 24;
                int vy = m.knockBackVectorY * 24;
                g2.setStroke(new Stroke(2f));
                g2.drawLine(cx, cy, cx + vx, cy + vy);
                g2.fillOval(cx + vx - 3, cy + vy - 3, 6, 6);
                g2.setStroke(new Stroke(1.5f));
            }
        }

        // Objects
        for (Entity o : gp.obj) {
            if (o == null) continue;
            drawEntityOctagon(g2, o, -pwx + psx, -pwy + psy, DBG_OBJECT, DBG_OBJECT.darker(), o.name != null ? o.name : "OBJ");
        }

        // Interactive tiles
        for (int i = 0; i < gp.iTile.length; i++) {
            if (gp.iTile[i] == null) continue;
            drawEntityOctagon(g2, gp.iTile[i], -pwx + psx, -pwy + psy, DBG_ITILE, DBG_ITILE.darker(), gp.iTile[i].name != null ? gp.iTile[i].name : "iTILE");
        }

        // Projectiles
        for (int i = 0; i < gp.projectilesList.size(); i++) {
            Entity proj = gp.projectilesList.get(i);
            if (proj == null) continue;
            drawEntityOctagon(g2, proj, -pwx + psx, -pwy + psy, DBG_PROJ, DBG_PROJ.darker(), proj.name != null ? proj.name : "PROJ");
        }

        if (gp.tileM.collisionShapes != null && !gp.tileM.collisionShapes.isEmpty()) {
            g2.setColor(DBG_COLLIDE);
            float oldTX = g2.getTranslateX(); float oldTY = g2.getTranslateY();
            g2.translate(-pwx + psx, -pwy + psy);
            for (Shape shape : gp.tileM.collisionShapes) {
                g2.fill(shape);
                g2.setColor(DBG_COLLIDE.darker());
                g2.draw(shape);
                g2.setColor(DBG_COLLIDE);
            }
            g2.setTranslate(oldTX, oldTY);
        }

        if (gp.eHandler != null) {
            gp.eHandler.drawEventDebug(g2, pwx, pwy, psx, psy, gp.tileSize);
        }

        g2.setStroke(oldStroke);
        g2.setAlpha(1f);
        drawHitboxLegend(g2);
    }

    /** Draws a semi-transparent legend box in the top-left corner. */
    private void drawHitboxLegend(GdxRenderer g2) {
        String[] labels = {
            "PLAYER", "ATTACK", "NPC",   "MONSTER",
            "OBJECT", "iTILE",  "PROJ",  "COLLIDE",
            "WARP",   "HEAL",   "TRAP",  "DIAL",
            "GATE",   "SAVE",   "QUEST", "SHAKE",
            "MEM",    "ZONE",   "SP"
        };
        Color[] colors = {
            DBG_PLAYER,               DBG_ATTACK,               DBG_NPC,                  DBG_MONSTER,
            DBG_OBJECT,               DBG_ITILE,                DBG_PROJ,                 DBG_COLLIDE,
            new Color(255,   0, 255), new Color(  0, 220,  80), new Color(220,  40,  40), new Color(255, 230,   0),
            new Color(255, 140,   0), new Color(  0, 220, 220), new Color(180,  80, 255), new Color(220, 220, 220),
            new Color( 60,  80, 255), new Color(255, 160,   0), new Color(160, 255,  80)
        };

        int swatchSize = 11;
        int rowH       = 14;
        int pad        = 6;
        int cols       = 2;
        int rows       = (int) Math.ceil((double) labels.length / cols);
        int colW       = 90;
        int boxW       = cols * colW + pad * 2;
        int boxH       = rows * rowH + pad * 2 + 14; // +14 for title row
        int bx         = 6;
        int by         = 6;

        g2.setColor(new Color(0, 0, 0, 160));
        g2.fillRoundRect(bx, by, boxW, boxH, 8, 8);
        g2.setColor(new Color(200, 200, 200, 180));
        g2.drawRoundRect(bx, by, boxW, boxH, 8, 8);

        g2.setFont(new Font("Arial", Font.BOLD, 10));
        g2.setColor(Color.WHITE);
        g2.drawString("[H] HITBOX DEBUG", bx + pad, by + pad + 9);

        g2.setFont(DBG_FONT);
        for (int i = 0; i < labels.length; i++) {
            int col = i % cols;
            int row = i / cols;
            int ex  = bx + pad + col * colW;
            int ey  = by + pad + 14 + row * rowH;
            g2.setColor(colors[i]);
            g2.fillRect(ex, ey, swatchSize, swatchSize);
            g2.setColor(Color.WHITE);
            g2.drawString(labels[i], ex + swatchSize + 3, ey + swatchSize - 1);
        }
    }

    /** Draws a small centred label above a hitbox rectangle. */
    private void dbgLabel(GdxRenderer g2, String text, int rx, int ry, int rw) {
        FontMetrics fm = g2.getFontMetrics(DBG_FONT);
        int tw = fm.stringWidth(text);
        int tx = rx + (rw - tw) / 2;
        int ty = ry - 2;
        g2.setColor(new Color(0, 0, 0, 140));
        g2.fillRect(tx - 1, ty - 9, tw + 2, 10);
        g2.setColor(Color.WHITE);
        g2.setFont(DBG_FONT);
        g2.drawString(text, tx, ty);
    }

    private void collectRenderableEntities() {
        entityListIndex = 0;

        if (gp.gameState != GamePanel.titleState) addToRenderList(gp.player);

        for (int i = 0; i < gp.npc.length; i++) {
            if (gp.npc[i] != null) addToRenderList(gp.npc[i]);
        }

        for (int i = 0; i < gp.obj.length; i++) {
            if (gp.obj[i] != null) addToRenderList(gp.obj[i]);
        }

        for (int i = 0; i < gp.monster.length; i++) {
            if (gp.monster[i] != null) addToRenderList(gp.monster[i]);
        }

        int projSize = gp.projectilesList.size();
        for (int i = 0; i < projSize; i++) {
            Entity proj = gp.projectilesList.get(i);
            if (proj != null) addToRenderList(proj);
        }

        int partSize = gp.particleList.size();
        for (int i = 0; i < partSize; i++) {
            Entity particle = gp.particleList.get(i);
            if (particle != null) addToRenderList(particle);
        }
        if (gp.gameState != GamePanel.titleState) for (Entity ray : gp.eHandler.secrets.beams.toDraw()) addToRenderList(ray, Integer.MAX_VALUE / 4);

        for (int i = 0; i < gp.iTile.length; i++) {
            // Wide margin: a tree stands on one tile and reaches five further. It looks itself whether
            // some of it can be seen.
            if (gp.iTile[i] == null) continue;
            if (gp.iTile[i] instanceof tile.IT_Bridge b) {
                if (b.isInView()) {
                    addToRenderList(b, Integer.MAX_VALUE / 4);
                    addToRenderList(b.front(), Integer.MAX_VALUE / 4);
                    for (Entity leg : b.legs()) addToRenderList(leg, Integer.MAX_VALUE / 4);
                    if (b.ladder() != null) addToRenderList(b.ladder(), Integer.MAX_VALUE / 4);
                }
                continue;
            }
            addToRenderList(gp.iTile[i], gp.tileSize * 6);
            if (gp.iTile[i] instanceof tile.IT_GrassPatch plant && plant.hides() && gp.isEntityInViewport(plant, gp.tileSize)) addToRenderList(plant.back());
        }
    }

    private void addToRenderList(Entity entity) {
        addToRenderList(entity, gp.tileSize * 2);
    }

    private void addToRenderList(Entity entity, int margin) {
        if (!gp.isEntityInViewport(entity, margin)) return;
        if (entityListIndex < entityList.size()) {
            entityList.set(entityListIndex, entity);
        } else {
            entityList.add(entity);
        }
        entityListIndex++;
    }

    private void clearRenderableEntities() {
        for (int i = 0; i < entityListIndex; i++) {
            entityList.set(i, null);
        }
    }

    private static final int ALERT_DURATION = 60;

    private void drawEnemyAlertIndicators(GdxRenderer g2) {
        if (agroEnemyIndicator == null || gp.gameState != GamePanel.playState) return;
        int pwx = gp.player.worldX, pwy = gp.player.worldY;
        int psx = gp.player.screenX, psy = gp.player.screenY;
        int iw = agroEnemyIndicator.getWidth(), ih = agroEnemyIndicator.getHeight();
        for (Entity m : gp.monster) {
            int left = m == null || m.dying ? 0 : m.alertTick;
            boolean wonders = left <= 0 && m instanceof data.DataDrivenMonster d && !m.dying && (left = d.wonders) > 0 && wondersIndicator != null;
            if (left <= 0) continue;
            float progress = left / (float) ALERT_DURATION; // 1.0 → 0.0
            // Hops up and settles, by whole art pixels and never scaled; blinks away at the end.
            if (progress < 0.2f && left / 3 % 2 == 0) continue;
            float in = Math.min(1f, (1f - progress) / 0.25f);
            int hop = (int) Math.round(Math.sin(in * Math.PI) * 6 - (1 - in) * 4) * Math.max(1, (int) Math.round(gp.scale));
            int drawW = iw, drawH = ih;
            Rect head = HeadTop.of(m);
            int px = Math.max(1, (int) Math.round(gp.scale)), empty = drawH * 5 / 16; // rows below the sign in its picture
            int drawX = Math.floorDiv(head.x + head.width / 2 - drawW / 2, px) * px - pwx + psx;
            int drawY = Math.floorDiv(head.y, px) * px - pwy + psy - drawH + empty - (m.showsLife() ? 9 * px : 2 * px) - hop;
            g2.setAlpha(1f);
            g2.drawImage(wonders ? wondersIndicator : agroEnemyIndicator, drawX, drawY, drawW, drawH);
            g2.setAlpha(1f);
        }
    }

    /**
     * Draws the first in-range boss's HP bar, as a pass separate from the Y-sorted world entity
     * loop. Bosses used to draw their own bar inline inside Boss.draw(), which runs interleaved with
 * depth-sorted tiles (tall foliage/walls/overhangs), a depth tile sorted after the boss could
     * paint over the bar. This overlay always runs after all world/foreground layers, so it can't be
     * covered by anything in the world.
     */
    private void drawBossHpBar(GdxRenderer g2) {
        for (Entity m : gp.monster) {
            if (m != null && m.shouldShowHpBar()) {
                m.drawBossHPBar(g2);
                return;
            }
        }
    }

}
