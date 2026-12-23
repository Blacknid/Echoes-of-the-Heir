package util;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.SerializationException;

import data.ItemFactory;
import data.MonsterFactory;
import data.NPCFactory;
import editor.TmxPatcher;
import entity.Entity;
import gfx.Color;
import main.GamePanel;
import main.QuestManager;

/**
 * Shows saved art, maps and data in the running game. A thread looks for changed files in the project's
 * asset folder; everything else happens on the game thread. Only exists when running from the project.
 */
public final class LiveReload {

    private static final long EVERY_MS = 400;
    private static final Color GOOD = new Color(100, 255, 140), BAD = new Color(255, 110, 100);

    private record Stamp(long modified, long size) {}

    private final GamePanel gp;
    private final File assets;
    private final Queue<String> changed = new ConcurrentLinkedQueue<>(); // like "/res/data/items.json"

    // What waits for a moment when the world may change: not in a menu, a talk or a cutscene.
    private final Set<String> groups = new LinkedHashSet<>();
    private boolean items, map;

    public LiveReload(GamePanel gp, File assets) {
        this.gp = gp;
        this.assets = assets;
        Thread t = new Thread(this::watch, "LiveReload");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    // ── Looking for changes ──────────────────────────────────────────────────

    private void watch() {
        Map<String, Stamp> known = null, last = null;
        while (true) {
            try {
                Map<String, Stamp> now = scan();
                if (known == null) known = now;
                for (Map.Entry<String, Stamp> e : now.entrySet()) {
                    // The same twice in a row: whoever is writing it has finished.
                    if (e.getValue().equals(known.get(e.getKey())) || last == null || !e.getValue().equals(last.get(e.getKey()))) continue;
                    known.put(e.getKey(), e.getValue());
                    changed.add(e.getKey());
                }
                last = now;
                Thread.sleep(EVERY_MS);
            } catch (InterruptedException e) {
                return;
            } catch (IOException e) {
                // a folder was moved while we looked; the next round sees it in its new place
            }
        }
    }

    private Map<String, Stamp> scan() throws IOException {
        Map<String, Stamp> out = new HashMap<>();
        Path root = assets.toPath();
        Files.walkFileTree(root.resolve("res"), new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                String name = f.toString();
                if (name.endsWith(".png") || name.endsWith(".tmx") || name.endsWith(".json")) {
                    out.put("/" + root.relativize(f).toString().replace('\\', '/'), new Stamp(a.lastModifiedTime().toMillis(), a.size()));
                }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFileFailed(Path f, IOException e) { return FileVisitResult.CONTINUE; }
        });
        return out;
    }

    // ── Applying them ────────────────────────────────────────────────────────

    /** Game thread, once a tick. */
    public void update() {
        if (gp.multiplayerMode) {
            changed.clear();
            return;
        }
        Set<String> shown = new LinkedHashSet<>();
        for (String path = changed.poll(); path != null; path = changed.poll()) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            boolean used;
            if (path.endsWith(".png")) used = picture(path, name);
            else if (path.endsWith(".tmx")) used = map(path, name);
            else used = data(path, name);
            if (used) shown.add(name);
        }
        if (!shown.isEmpty()) tell("Reloaded " + (shown.size() == 1 ? shown.iterator().next() : shown.size() + " files"), GOOD);

        boolean calm = !gp.mapEditor.isTesting() && gp.gameState == GamePanel.playState && (gp.mapEditor.isActive() || !gp.cameraLocked);
        if (calm && (map || items || !groups.isEmpty())) changeWorld();
    }

    private void changeWorld() {
        if (map && !gp.mapEditor.isDirty()) {
            map = false;
            gp.reloadMap();
        }
        if (items) renewItems();
        if (!groups.isEmpty()) {
            gp.mapManager.rebuildEntities(groups);
            gp.mapEditor.onEntitiesRebuilt(groups);
        }
        items = false;
        groups.clear();
    }

    private boolean picture(String path, String name) {
        switch (ResourceCache.reloadImage(path)) {
            case UNUSED -> { return false; }
            case BROKEN -> {
                tell(name + " cannot be read, kept the old one", BAD);
                return false;
            }
            case RESIZED -> map = true; // tiles and frames are cut out again
            case SAME_SIZE -> { }
        }
        if (path.startsWith("/res/ui/")) gp.cursor.forget();
        // These sheets are trimmed into copies when someone is made.
        String p = path.toLowerCase();
        if (p.contains("/npc/") || p.contains("/monster/") || p.contains("/bosses/")) {
            groups.add("NPCs");
            groups.add("Monsters");
            data.MonsterSheet.forget();
            for (Entity e : gp.monster) if (e != null) e.refreshLook(); // a boss stays as it is, only its pictures are new
        }
        return true;
    }

    private boolean map(String path, String name) {
        if (TmxPatcher.isOurWriting(new File(assets, path))) return false;
        ResourceCache.invalidateXml(path);
        gp.worldGuide.forget();
        if (!path.equalsIgnoreCase(gp.mapManager.mapRegistry.get(gp.mapManager.currentMapId))) return true;
        map = true;
        if (!gp.mapEditor.isDirty()) return true;
        tell("This map also changed on disk. Saving keeps both", GOOD);
        return false;
    }

    private boolean data(String path, String name) {
        if (!path.startsWith("/res/data/")) return false;
        String problem = null;
        try {
            new JsonReader().parse(new String(Files.readAllBytes(new File(assets, path).toPath()), java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException | SerializationException e) {
            problem = e.getMessage();
        }
        boolean ok = problem == null && switch (name) {
            case "npcs.json" -> NPCFactory.reload();
            case "monsters.json" -> MonsterFactory.reload();
            case "items.json" -> ItemFactory.reload();
            case "quests.json" -> QuestManager.reload();
            default -> true;
        };
        if (!ok) {
            System.out.println("[LiveReload] " + path + ": " + problem);
            tell(name + " has a mistake in it, kept the old one", BAD);
            return false;
        }
        switch (name) {
            case "npcs.json" -> groups.add("NPCs");
            case "monsters.json" -> groups.add("Monsters");
            case "items.json" -> items = true;
            case "quests.json" -> gp.questManager.refreshQuests();
            case "plants.json" -> {
                tile.Plants.forget();
                tell("Enter the map again to see the new plants", GOOD);
                return false;
            }
            default -> {
                tell("Restart the game to see the new " + name, GOOD);
                return false;
            }
        }
        return true;
    }

    /** Give what is carried and what lies around the new names, pictures and numbers. */
    private void renewItems() {
        for (int i = 0; i < gp.player.inventory.size(); i++) {
            Entity old = gp.player.inventory.get(i), now = renewed(old);
            gp.player.inventory.set(i, now);
            if (gp.player.currentWeapon == old) gp.player.currentWeapon = now;
            if (gp.player.currentShield == old) gp.player.currentShield = now;
        }
        gp.player.getAttack();
        gp.player.getDefense();
        gp.player.getPlayerAttackImages();
        for (int i = 0; i < gp.obj.length; i++) {
            if (gp.obj[i] == null) continue;
            gp.obj[i].loot = renewed(gp.obj[i].loot);
            Entity old = gp.obj[i];
            gp.obj[i] = renewed(old);
            gp.mapManager.swapLeft(old, gp.obj[i]);
        }
        gp.mapEditor.onEntitiesRebuilt(Set.of("Objects"));
    }

    private Entity renewed(Entity old) {
        Entity now = old == null || old.itemId == null ? null : ItemFactory.create(gp, old.itemId);
        if (now == null || now.getClass() != old.getClass()) return old;
        now.amount = old.amount;
        now.worldX = old.worldX;
        now.worldY = old.worldY;
        now.tmxId = old.tmxId;
        now.onlyDecoration = old.onlyDecoration;
        now.loot = old.loot;
        return now;
    }

    private void tell(String message, Color c) {
        System.out.println("[LiveReload] " + message);
        if (gp.mapEditor.isActive()) gp.mapEditor.say(message);
        else gp.ui.addMessage(message, c, 180);
    }
}
