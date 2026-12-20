package main;

import gfx.Color;
import gfx.GdxRenderer;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ui.PixelUi;

/**
 * Quest-Step system.  Quests define WHAT HAPPENS; NPCs define WHO SAYS WHAT.
 *
 * <pre>{@code
 * {
 *   "id":           "help_soldier",
 *   "name":         "Help the Wounded Soldier",
 *   "description":  "A wounded soldier needs a bandage.",
 *   "prerequisite": "",
 *   "steps": [
 *     { "action": "talk",    "npc": "soldier", "dialogue": "intro", "give": "wooden_sword" },
 *     { "action": "deliver", "npc": "soldier", "item": "bandage", "consume": true,
 *       "dialogue": "thanks", "failDialogue": "waiting" }
 *   ],
 *   "rewardCoins":    25,
 *   "rewardItemId":   "",
 *   "rewardFragmentId": "",
 *   "chainQuestId":   "meet_soldier_later"
 * }
 * }</pre>
 *
 * Step actions:
 * <ul>
 * <li><b>talk</b>, NPC plays dialogue, optionally gives item. Auto-advances.</li>
 * <li><b>deliver</b>, Player must have item. Consume + dialogue + advance on success.
 *                        Plays failDialogue when item is missing.</li>
 * <li><b>collect</b>, Advance via {@link #progress} calls. Step {@code count} = target.</li>
 * <li><b>kill</b>, Same as collect, tracked by monster-kill progress() calls.</li>
 * <li><b>go</b>, Same as collect, triggered by map events / triggers.</li>
 * </ul>
 *
 * Quests WITHOUT a {@code steps} array still work exactly as before
 * (flat current/target counter incremented by {@link #progress}).
 */
public class QuestManager {


    /** One step in a multi-step quest. */
    public static class QuestStep {
        public final String action;        // talk | deliver | collect | kill | go
        public final String npc;           // npc objectId (for talk / deliver)
        public final String dialogue;      // named dialogue to play on success
        public final String failDialogue;  // dialogue when player lacks required item
        public final String give;          // ItemFactory id to give the player
        public final String item;          // item required (deliver) or to collect
        public final String map;           // map id required (for go action)
        public final String enemy;         // monster id (for defeat / kill), only used to point at it
        public final int    count;         // target count (collect / kill, default 1)
        public final boolean consume;      // consume the delivered item
        public final String mark;          // mark: the mark to wait for, "map#word"
        public final boolean unhurt;       // kill: a hit taken starts the count again
        public final int    seconds;       // kill: all of them within this time, from the first blow on
        public final String with;          // kill: only these moves count ("dash|spin|finish|focus") or weapons
        private final String description;  // step description shown in quest log
        /** Smaller goals on the way, shown one after the other: "map#mark=Text|map#mark=Text", see EventHandler.mark. */
        private final String[] before;

        QuestStep(Map<String, String> m) {
            this.action       = strVal(m, "action", "talk");
            this.npc          = m.get("npc");
            this.dialogue     = m.get("dialogue");
            this.failDialogue = m.get("failDialogue");
            this.give         = m.get("give");
            this.item         = m.get("item");
            this.map          = m.get("map");
            this.enemy        = m.get("enemy");
            this.count        = intVal(m, "count", 1);
            this.consume      = "true".equals(m.get("consume"));
            this.mark         = m.get("mark");
            this.unhurt       = "true".equals(m.get("unhurt"));
            this.seconds      = intVal(m, "seconds", 0);
            this.with         = strVal(m, "with", "");
            this.description  = m.get("description");
            String small = strVal(m, "before", "");
            this.before       = small.isEmpty() ? new String[0] : small.split("\\|");
        }

        /** Is this one of the monsters to kill? No "enemy" means any but a boss. */
        public boolean wants(String monsterId) {
            if (!"kill".equals(action) || monsterId == null) return false;
            if (enemy == null || enemy.isBlank()) return !data.MonsterFactory.isBoss(monsterId) && !data.MonsterFactory.isQuestOnly(monsterId);
            for (String e : enemy.split("\\|")) if (e.trim().equalsIgnoreCase(monsterId)) return true;
            return false;
        }

        boolean isHere(GamePanel gp) { return map == null || map.isBlank() || map.equalsIgnoreCase(gp.mapManager.currentMapId); }

        private boolean countsWith(String way, String weapon) {
            if (with.isEmpty()) return true;
            for (String w : with.split("\\|")) if (w.trim().equals(way) || w.trim().equals(weapon)) return true;
            return false;
        }

        /** What there is to do now. */
        public String describe(GamePanel gp) {
            for (String b : before) {
                int eq = b.indexOf('=');
                if (eq > 0 && !gp.eHandler.isMarked(b.substring(0, eq).trim())) return b.substring(eq + 1).trim();
            }
            return description;
        }
    }

    /** Read-only snapshot of a quest (used by SaveLoad). */
    public static class QuestState {
        public final String id;
        public final String name;
        public final String description;
        public final int current;
        public final int target;

        // Step tracking (≥ 0 for step-based quests, -1 for legacy)
        public final int currentStep;
        public final int stepProgress;

        public QuestState(String id, String name, String description,
                          int current, int target,
                          int currentStep, int stepProgress) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.current = current;
            this.target = target;
            this.currentStep = currentStep;
            this.stepProgress = stepProgress;
        }
    }


    private static class QuestDef {
        Map<String, String> props = new HashMap<>();
        ArrayList<Map<String, String>> stepDefs = new ArrayList<>();
    }

    private static final ArrayList<QuestDef> registry = new ArrayList<>();
    private static boolean registryLoaded = false;

    private static void loadRegistry() {
        if (registryLoaded) return;
        registryLoaded = true;
        // In DEBUG_MODE, read directly from the source folder so edits to
        // quests.json are picked up immediately without a resource sync step.
        if (Main.DEBUG_MODE) {
            File devFile = new File(System.getProperty("user.dir") + "/core/assets/res/data/quests.json");
            if (devFile.exists()) {
                try (InputStream is = new FileInputStream(devFile)) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    parseJsonArray(sb.toString());
                    System.out.println("[QuestManager] Loaded " + registry.size() + " quest definitions (dev src)");
                    return;
                } catch (Exception e) {
                    System.out.println("[QuestManager] Dev load failed, falling back to classpath: " + e.getMessage());
                    registry.clear();
                }
            }
        }
        try (InputStream is = util.ResourceCache.openClasspathStream("/res/data/quests.json")) {
            if (is == null) { System.out.println("[QuestManager] quests.json not found"); return; }
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            parseJsonArray(sb.toString());
            System.out.println("[QuestManager] Loaded " + registry.size() + " quest definitions");
        } catch (Exception e) {
            System.out.println("[QuestManager] Error loading quests.json: " + e.getMessage());
        }
    }

    /** Read quests.json again. If nothing usable is in it the old quests stay, and this is false. */
    public static boolean reload() {
        ArrayList<QuestDef> old = new ArrayList<>(registry);
        registryLoaded = false;
        loadRegistry();
        if (!registry.isEmpty()) return true;
        registry.addAll(old);
        return false;
    }

    /** Give the started quests the steps and texts quests.json has now; how far they are stays. */
    public void refreshQuests() {
        ArrayList<QuestState> states = getQuestStates();
        clearQuests();
        for (QuestState s : states) {
            QuestDef def = findDef(s.id);
            String name = def == null ? s.name : strVal(def.props, "name", s.name);
            String text = def == null ? s.description : strVal(def.props, "description", s.description);
            restoreQuest(s.id, name, text, s.target, s.current, s.currentStep, s.stepProgress);
        }
    }

    /** Look up a quest template by id. Returns null if not in the registry. */
    private static QuestDef findDef(String id) {
        loadRegistry();
        for (int i = 0, n = registry.size(); i < n; i++) {
            QuestDef def = registry.get(i);
            if (id.equals(def.props.get("id"))) return def;
        }
        return null;
    }


    private final GamePanel gp;
    private final ArrayList<Quest> quests = new ArrayList<>();
    private boolean logOpen = false;

    // Display colours / fonts (cached, not allocated per frame)
    private static final Color COMPLETE        = new Color(80, 200, 80);
    private static final Color NEW_QUEST       = new Color(255, 220, 80);


    // Scroll state for the quest log
    private int logScrollOffset = 0;
    private int logScrollMax    = 0;

    /** Scroll the quest log. dir = -1 (up) or +1 (down). */
    public void scrollLog(int dir) {
        logScrollOffset = Math.max(0, Math.min(logScrollMax, logScrollOffset + dir * 8));
    }

    public QuestManager(GamePanel gp) {
        this.gp = gp;
        loadRegistry();
        // Do NOT call startAutoQuests() here, quests are started by the
        // awakening cutscene on New Game, or restored from save on Load Game.
        // Calling it here would queue a "New quest" notification that fires
        // a second time once the cutscene ends, causing a duplicate.
    }


    /**
     * Start a quest by its id (looks it up in quests.json).
     * If the quest is already active it is silently ignored.
 * Checks prerequisite, quest won't start unless prerequisite is complete.
     */
    public void addQuest(String id) {
        QuestDef def = findDef(id);
        if (def == null) {
            System.out.println("[QuestManager] WARNING — quest id '" + id + "' not found in quests.json");
            return;
        }
        // Prerequisite check
        String prereq = strVal(def.props, "prerequisite", "");
        if (!prereq.isEmpty() && !isComplete(prereq)) {
            System.out.println("[QuestManager] Prerequisite '" + prereq + "' not met for '" + id + "'");
            return;
        }
        String name = strVal(def.props, "name", id);
        String desc = strVal(def.props, "description", "");
        int target  = intVal(def.props, "target", 1);
        QuestStep[] steps = buildSteps(def);
        addQuestInternal(id, name, desc, target, steps, 0, 0, 0, true);
    }

    /**
     * Start a quest with explicit parameters (backward-compatible).
     * Used by Tiled QuestDefinition events and legacy code.
     */
    public void addQuest(String id, String name, String description, int target) {
        addQuestInternal(id, name, description, target, null, 0, 0, 0, true);
    }

    /** Restore a quest from a save file (old format, no step data). */
    public void restoreQuest(String id, String name, String description, int target, int current) {
        restoreQuest(id, name, description, target, current, -1, 0);
    }

    /** Restore a quest from a save file (new format with step data). */
    public void restoreQuest(String id, String name, String description,
                             int target, int current,
                             int savedStep, int savedStepProgress) {
        QuestDef def = findDef(id);
        QuestStep[] steps = (def != null) ? buildSteps(def) : null;
        int stepIdx  = (savedStep >= 0 && steps != null) ? savedStep : 0;
        int stepProg = (savedStep >= 0) ? savedStepProgress : 0;
        addQuestInternal(id, name, description, target, steps, current, stepIdx, stepProg, false);
    }

    /** Remove a quest entirely (active or completed). Returns true if it was found. */
    public boolean removeQuest(String id) {
        for (int i = 0; i < quests.size(); i++) {
            if (quests.get(i).id.equals(id)) {
                quests.remove(i);
                return true;
            }
        }
        return false;
    }

    /** Remove all active quests (used before loading a save). */
    public void clearQuests() {
        quests.clear();
        lastLife = -1;
        offered.clear();
        comeBack = 1;
    }

    /** Check whether a quest with this id is currently tracked (complete or not). */
    public boolean hasQuest(String id) {
        for (int i = 0, n = quests.size(); i < n; i++) {
            if (quests.get(i).id.equals(id)) return true;
        }
        return false;
    }

    /** Every tracked quest as {id -> complete?}. Used by MultiplayerClient's progress_sync to
     *  tell the server which quests we hold, since NPC states there gate on them. */
    public java.util.Map<String, Boolean> questCompletionMap() {
        java.util.Map<String, Boolean> out = new java.util.LinkedHashMap<>();
        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            out.put(q.id, q.isComplete());
        }
        return out;
    }

    /** What a quest in progress is waiting for. */
    public record ActiveStep(String quest, QuestStep step) { }

    /** The current step of every unfinished quest that has steps. */
    public List<ActiveStep> activeSteps() {
        List<ActiveStep> out = new ArrayList<>();
        for (Quest q : quests) if (!q.isComplete() && q.steps != null) out.add(new ActiveStep(q.name, q.steps[q.currentStep]));
        return out;
    }

    /** Check if a quest is complete. Returns false if quest doesn't exist. */
    public boolean isComplete(String id) {
        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            if (q.id.equals(id)) return q.isComplete();
        }
        return false;
    }

    /**
     * Increment progress for a quest.
     * <ul>
     *   <li>Step-based quests: applies to the current collect/kill/go step.</li>
     *   <li>Legacy quests: increments the flat counter.</li>
     * </ul>
     * Returns {@code true} if the quest <i>just now</i> became complete.
     */
    public boolean progress(String id, int amount) {
        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            if (!q.id.equals(id) || q.isComplete()) continue;

            if (q.steps != null) {
                // Step-based: progress only applies to collect / kill / go steps
                if (q.currentStep >= q.steps.length) return false;
                QuestStep step = q.steps[q.currentStep];
                String a = step.action;
                if ("collect".equals(a) || "kill".equals(a) || "defeat".equals(a) || "go".equals(a)) {
                    q.stepProgress = Math.min(q.stepProgress + amount, step.count);
                    if (q.stepProgress >= step.count) {
                        q.currentStep++;
                        q.stepProgress = 0;
                        if (q.isComplete()) {
                            gp.ui.addMessage("Quest complete: " + q.name + "!", COMPLETE);
                            grantRewards(q.id);
                            chainNext(q.id);
                            return true;
                        }
                    }
                }
                return false;
            }

            // Legacy counter-based
            q.current = Math.min(q.current + amount, q.target);
            if (q.isComplete()) {
                gp.ui.addMessage("Quest complete: " + q.name + "!", COMPLETE);
                grantRewards(q.id);
                chainNext(q.id);
                return true;
            }
            return false;
        }
        return false;
    }

    /**
     * Called whenever the player enters a new map.
     * Automatically completes any active {@code go} step whose {@code map} matches {@code mapId}.
     */
    public void notifyMapEntered(String mapId) {
        if (mapId == null) return;
        offered.clear();
        comeBack = 1;
        arrived = true;
        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            if (q.isComplete()) continue;

            // Step-based quest with a go step
            if (q.steps != null && q.currentStep < q.steps.length) {
                QuestStep step = q.steps[q.currentStep];
                if ("go".equals(step.action) && mapId.equalsIgnoreCase(step.map)) {
                    q.currentStep++;
                    q.stepProgress = 0;
                    if (q.isComplete()) {
                        gp.ui.addMessage("Quest complete: " + q.name + "!", COMPLETE);
                        grantRewards(q.id);
                        chainNext(q.id);
                    }
                }
            }
        }
    }

    /**
     * Execute the current quest step for a given NPC.
     * Called from {@code NPC_Generic.speak()}.
     *
     * @param npcId  the NPC's objectId (matches step {@code "npc"} field)
     * @param npc    the NPC entity (used for dialogue / item giving)
     * @return true if a step was executed (dialogue was started)
     */
    public boolean executeStepForNpc(String npcId, entity.Entity npc) {
        if (npcId == null) return false;

        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            if (q.isComplete() || q.steps == null || q.currentStep >= q.steps.length) continue;

            QuestStep step = q.steps[q.currentStep];
            if (step.npc == null || !step.npc.equals(npcId)) continue;

            switch (step.action) {
                case "talk" -> {
                    if (noRoomFor(q)) return true;
                    // Give item if specified
                    if (step.give != null && !step.give.isBlank()) {
                        entity.Entity item = data.ItemFactory.create(gp, step.give);
                        if (item != null) gp.player.receive(item);
                    }
                    // Play dialogue
                    if (step.dialogue != null) {
                        npc.startNamedDialogue(npc, step.dialogue);
                    } else {
                        npc.startDialogue(npc, 0);
                    }
                    // Advance step
                    advance(q);
                    return true;
                }
                case "deliver" -> {
                    // Check player has the required item, in the required quantity
                    if (step.item != null) {
                        int idx = gp.player.searchItemInInventory(step.item);
                        int have = idx != 999 ? Math.max(1, gp.player.inventory.get(idx).amount) : 0;
                        if (idx == 999 || have < step.count) {
                            // Player doesn't have enough, play fail dialogue, every second time: else there is never small talk
                            String told = npcId + "/waits/" + q.id;
                            if (npc instanceof entity.NPC_Generic g && !g.chat.isEmpty() && !gp.heard.add(told)) {
                                gp.heard.remove(told);
                                return false;
                            }
                            if (step.failDialogue != null) {
                                npc.startNamedDialogue(npc, step.failDialogue);
                            } else {
                                npc.startDialogue(npc, 0);
                            }
                            return true;
                        }
                        if (noRoomFor(q)) return true;
                        // Consume the required amount
                        if (step.consume) {
                            entity.Entity item = gp.player.inventory.get(idx);
                            if (item.amount > step.count) item.amount -= step.count;
                            else gp.player.inventory.remove(idx);
                        }
                    }
                    // Give reward item if specified
                    if (step.give != null && !step.give.isBlank()) {
                        entity.Entity item = data.ItemFactory.create(gp, step.give);
                        if (item != null) gp.player.receive(item);
                    }
                    // Play dialogue
                    if (step.dialogue != null) {
                        npc.startNamedDialogue(npc, step.dialogue);
                    } else {
                        npc.startDialogue(npc, 0);
                    }
                    // Advance step
                    advance(q);
                    return true;
                }
                // collect / kill / go steps are NOT executed via NPC talk
                default -> { /* no-op */ }
            }
        }

        // No active quest step for this NPC, auto-start quests whose first step
        // is a "talk" action targeting this NPC (prerequisite must be met).
        loadRegistry();
        for (int r = 0, rn = registry.size(); r < rn; r++) {
            QuestDef def = registry.get(r);
            String defId = def.props.get("id");
            if (defId == null || hasQuest(defId)) continue;
            if (def.stepDefs.isEmpty()) continue;
            Map<String, String> firstStep = def.stepDefs.get(0);
            if (!npcId.equals(firstStep.get("npc"))) continue;
            if (!"talk".equals(firstStep.getOrDefault("action", "talk"))) continue;
            if (!canBeDone(def)) continue;
            // Check prerequisite
            String prereq = strVal(def.props, "prerequisite", "");
            if (!prereq.isEmpty() && !isComplete(prereq)) continue;
            // Auto-start and execute
            addQuest(defId);
            return executeStepForNpc(npcId, npc);
        }

        return false;
    }

    /** What somebody has to do with your quests: news for you, they get what they asked for, or still wait for it. */
    public enum Mark { NEW, READY, WAITING }

    /** The same search as {@link #executeStepForNpc}, without doing anything. Null: just a chat. */
    public Mark markFor(String npcId) {
        for (Quest q : quests) {
            if (q.isComplete() || q.steps == null || q.currentStep >= q.steps.length) continue;
            QuestStep step = q.steps[q.currentStep];
            if (!npcId.equals(step.npc)) continue;
            if ("talk".equals(step.action)) return Mark.NEW;
            if (!"deliver".equals(step.action)) continue;
            if (step.item == null) return Mark.READY;
            int idx = gp.player.searchItemInInventory(step.item);
            int have = idx != 999 ? Math.max(1, gp.player.inventory.get(idx).amount) : 0;
            return idx != 999 && have >= step.count ? Mark.READY : Mark.WAITING;
        }
        loadRegistry();
        for (QuestDef def : registry) {
            String id = def.props.get("id");
            if (id == null || def.stepDefs.isEmpty() || hasQuest(id)) continue;
            Map<String, String> first = def.stepDefs.get(0);
            if (!npcId.equals(first.get("npc")) || !"talk".equals(first.getOrDefault("action", "talk"))) continue;
            String before = strVal(def.props, "prerequisite", "");
            if ((before.isEmpty() || isComplete(before)) && canBeDone(def)) return Mark.NEW;
        }
        return null;
    }

    /** Get a read-only snapshot of all quests (for SaveLoad). */
    public ArrayList<QuestState> getQuestStates() {
        ArrayList<QuestState> states = new ArrayList<>();
        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            int step     = (q.steps != null) ? q.currentStep   : -1;
            int stepProg = (q.steps != null) ? q.stepProgress  : 0;
            states.add(new QuestState(q.id, q.name, q.description,
                    q.current, q.target, step, stepProg));
        }
        return states;
    }


    public void toggleLog() { logOpen = !logOpen; }
    public boolean isLogOpen() { return logOpen; }


    /** Draw the current objective tracker (small HUD overlay). */
    public void drawTracker(GdxRenderer g2) {
        Quest active = null;
        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            if (!q.isComplete()) { active = q; break; }
        }
        if (active == null) {
            minigame.Wishes.Wish w = gp.games.wishes.nextToDo();
            if (w != null) gp.ui.drawQuestTracker(g2, w.title(), gp.games.wishes.ready(w) ? "Done! Hand it in at the board." : w.text() + " (" + gp.games.wishes.state(w) + ")");
            return;
        }

        String detail = null;
        if (active.steps == null) {
            detail = active.current + "/" + active.target;
        } else if (active.currentStep < active.steps.length) {
            QuestStep step = active.steps[active.currentStep];
            detail = step.describe(gp);
            if (step.count > 1) detail = (detail == null ? "" : detail + " ") + "(" + active.stepProgress + "/" + step.count + ")";
            if (active.clock > 0) detail += "  " + time(active.clock);
        }
        gp.ui.drawQuestTracker(g2, active.name, detail);
    }

    private final PixelUi ui = new PixelUi(PixelUi.WOOD);

    /** Draw the full quest log screen. All sizes are in art pixels, see {@link PixelUi}. */
    public void drawLog(GdxRenderer g2) {
        if (!logOpen) return;

        PixelUi.Theme t = ui.theme;
        ui.begin(g2, gp.screenWidth, gp.screenHeight, -1, -1);
        int w = Math.min(230, ui.w - 12), h = Math.min(190, ui.h - 12);
        int x = (ui.w - w) / 2, y = (ui.h - h) / 2;
        ui.window(x, y, w, h);

        int done = 0;
        for (Quest q : quests) if (q.isComplete()) done++;
        ui.text("Quest Log", x + 10, y + 9, t.gold());
        String summary = (quests.size() - done) + " active, " + done + " done";
        ui.text(summary, x + w - 10 - ui.textWidth(summary), y + 9, t.dim());
        ui.rect(x + 8, y + 20, w - 16, 1, t.edgeLo());

        int top = y + 23, bottom = y + h - 18;
        g2.setClip(x * ui.p, top * ui.p, w * ui.p, (bottom - top) * ui.p);
        int qy = top - logScrollOffset;
        for (Quest q : quests) if (!q.isComplete()) qy += drawQuest(q, x + 8, qy, w - 16) + 3;
        java.util.List<minigame.Wishes.Wish> wishes = gp.games.wishes.carried();
        if (!wishes.isEmpty()) {
            ui.text("Wishes", x + 10, qy + 4, t.dim());
            qy += 16;
            for (minigame.Wishes.Wish wish : wishes) qy += drawWish(wish, x + 8, qy, w - 16) + 3;
        }
        if (done > 0) {
            ui.text("Completed", x + 10, qy + 4, t.dim());
            qy += 16;
            for (Quest q : quests) {
                if (!q.isComplete()) continue;
                ui.rect(x + 12, qy + 2, 3, 3, COMPLETE);
                ui.text(q.name, x + 20, qy, t.text());
                qy += 11;
            }
        }
        logScrollMax = Math.max(0, qy + logScrollOffset - bottom);
        logScrollOffset = Math.min(logScrollOffset, logScrollMax);
        g2.clearClip();

        ui.textCentered(logScrollMax > 0 ? "Up/Down: Scroll   Q: Close" : "Q: Close", x, y + h - 14, w, t.dim());
        ui.end();
    }

    /** A wish from the board that was taken. */
    private int drawWish(minigame.Wishes.Wish wish, int x, int y, int w) {
        PixelUi.Theme t = ui.theme;
        var all = gp.games.wishes;
        List<String> lines = ui.wrap(wish.text() + (all.ready(wish) ? " Hand it in at the board." : ""), w - 14);
        int h = 19 + lines.size() * 11 + 7, now = all.progress(wish);
        ui.box(x, y, w, h, t.button(), t.edgeLo());
        String p = all.state(wish);
        ui.text(p, x + w - 7 - ui.textWidth(p), y + 6, all.ready(wish) ? COMPLETE : t.dim());
        ui.text(ui.fit(wish.title() + ", for " + gp.ui.nameOf(wish.from()), w - 20 - ui.textWidth(p)), x + 7, y + 6, t.gold());
        for (int i = 0; i < lines.size(); i++) ui.text(lines.get(i), x + 7, y + 17 + i * 11, t.text());
        ui.bar(x + 7, y + h - 9, w - 14, 5, now / (float) wish.count(), now / (float) wish.count(), wish.count(), all.ready(wish) ? COMPLETE : t.gold());
        return h;
    }

    /** One quest still being worked on. Returns how tall it came out. */
    private int drawQuest(Quest q, int x, int y, int w) {
        PixelUi.Theme t = ui.theme;
        String objective = q.description, progress = null;
        int now = 0, goal = 1;
        if (q.steps != null && q.currentStep < q.steps.length) {
            QuestStep step = q.steps[q.currentStep];
            if (step.description != null && !step.description.isEmpty()) objective = step.describe(gp);
            if (step.count > 1) {
                now = q.stepProgress;
                goal = step.count;
                progress = now + "/" + goal + (q.clock > 0 ? "  " + time(q.clock) : "");
            } else if (q.steps.length > 1) {
                now = q.currentStep;
                goal = q.steps.length;
                progress = "Step " + (now + 1) + "/" + goal;
            }
        } else if (q.steps == null && q.target > 1) {
            now = q.current;
            goal = q.target;
            progress = now + "/" + goal;
        }

        List<String> lines = objective == null || objective.isEmpty() ? List.of() : ui.wrap(objective, w - 14);
        int h = 19 + lines.size() * 11 + (progress != null ? 7 : 0);
        ui.box(x, y, w, h, t.button(), t.edgeLo());
        int nameW = w - 14;
        if (progress != null) {
            int pw = ui.textWidth(progress);
            ui.text(progress, x + w - 7 - pw, y + 6, t.dim());
            nameW -= pw + 6;
            float part = now / (float) goal;
            ui.bar(x + 7, y + h - 9, w - 14, 5, part, part, goal, t.gold());
        }
        ui.text(ui.fit(q.name, nameW), x + 7, y + 6, t.gold());
        for (int i = 0; i < lines.size(); i++) ui.text(lines.get(i), x + 7, y + 17 + i * 11, t.text());
        return h;
    }

    //  INTERNAL HELPERS

    /** Start all quests marked "autoStart": true in the registry. */
    public void startAutoQuests() {
        for (QuestDef def : registry) {
            if ("true".equals(def.props.get("autoStart"))) {
                String id = def.props.get("id");
                // bypass prerequisite for auto-starts
                String name = strVal(def.props, "name", id);
                String desc = strVal(def.props, "description", "");
                int target  = intVal(def.props, "target", 1);
                QuestStep[] steps = buildSteps(def);
                addQuestInternal(id, name, desc, target, steps, 0, 0, 0, true);
            }
        }
    }

    /** Build runtime QuestStep[] from a QuestDef. Returns null if no steps. */
    private static QuestStep[] buildSteps(QuestDef def) {
        if (def == null || def.stepDefs.isEmpty()) return null;
        QuestStep[] steps = new QuestStep[def.stepDefs.size()];
        for (int i = 0; i < def.stepDefs.size(); i++) {
            steps[i] = new QuestStep(def.stepDefs.get(i));
        }
        return steps;
    }

    private void addQuestInternal(String id, String name, String description, int target,
                                   QuestStep[] steps, int current,
                                   int currentStep, int stepProgress,
                                   boolean announce) {
        // If already tracked, just update metadata
        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            if (q.id.equals(id)) {
                q.name = name;
                q.description = description;
                q.target = Math.max(1, target);
                q.current = Math.max(0, Math.min(current, q.target));
                return;
            }
        }
        Quest q = new Quest(id, name, description, Math.max(1, target));
        q.steps = steps;
        q.current = Math.max(0, Math.min(current, q.target));
        q.currentStep = steps != null ? Math.max(0, currentStep) : currentStep; // a quest that had no steps yet when the game was saved
        q.stepProgress = stepProgress;
        quests.add(q);
        if (announce) gp.ui.addMessage("New quest: " + name, NEW_QUEST);
    }

    /** The words quests wait for on a map: the signals its riddles and notes can send. */
    public static List<String> signalsFor(String map) {
        loadRegistry();
        List<String> out = new ArrayList<>();
        for (QuestDef def : registry) for (Map<String, String> s : def.stepDefs) {
            String mark = s.get("mark");
            int at = mark == null ? -1 : mark.indexOf('#');
            if (at > 0 && mark.substring(0, at).equalsIgnoreCase(map) && !out.contains(mark.substring(at + 1))) out.add(mark.substring(at + 1));
        }
        return out;
    }

    // ── Hunting, challenges and marks ────────────────────────────────────────

    private static final int MARKS_EVERY = 15, LOOK_AGAIN = 60, NONE_LEFT = 900;
    private int ticks, lastLife = -1;
    /** Ticks until the monsters a quest needs are put back where they belong, 0 = all are there. */
    private int comeBack = 1;
    private boolean arrived = true;                              // just came here: nobody sees them appear
    private final Map<String, Boolean> offered = new HashMap<>(); // can it be done? asked often, so it is remembered

    private static String time(int clock) {
        int s = (clock + 59) / 60;
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    private static QuestStep stepOf(Quest q) { return q.steps == null || q.currentStep >= q.steps.length ? null : q.steps[q.currentStep]; }

    private void advance(Quest q) {
        q.currentStep++;
        q.stepProgress = q.clock = 0;
        comeBack = 1;
        checkCompletion(q);
    }

    private void startAgain(Quest q, String why) {
        q.stepProgress = q.clock = 0;
        comeBack = 1;
        gp.ui.addMessage(why + " Start again.", new Color(255, 150, 110));
        gp.playSE(audio.SFX.MENU_SELECT, 0.8f, 0.6f);
    }

    /** Once per tick of the game. */
    public void tick() {
        ticks++;
        int life = gp.player.life;
        boolean hurt = life < lastLife;
        lastLife = life;
        for (int i = 0; i < quests.size(); i++) {
            Quest q = quests.get(i);
            QuestStep s = stepOf(q);
            if (s == null) continue;
            if ("mark".equals(s.action)) {
                if (ticks % MARKS_EVERY == 0 && s.mark != null && gp.eHandler.isMarked(s.mark)) advance(q);
            } else if ("kill".equals(s.action)) {
                if (s.seconds > 0 && q.clock == 0) q.stepProgress = 0;      // loaded in the middle of it
                if (q.clock > 0 && --q.clock == 0) startAgain(q, "Time is up!");
                else if (hurt && s.unhurt && q.stepProgress > 0) startAgain(q, "You were hit.");
            }
        }
        if (comeBack > 0 && --comeBack == 0) bringBack();
        else if (comeBack == 0 && ticks % LOOK_AGAIN == 0 && lacksMonsters()) comeBack = NONE_LEFT;
    }

    /** Is a quest after this monster on this map right now? */
    public boolean wants(String monsterId) {
        for (Quest q : quests) {
            QuestStep s = stepOf(q);
            if (s != null && s.wants(monsterId) && s.isHere(gp)) return true;
        }
        return false;
    }

    private boolean lacksMonsters() {
        boolean any = false;
        for (Quest q : quests) {
            QuestStep s = stepOf(q);
            any |= s != null && "kill".equals(s.action) && s.isHere(gp);
        }
        if (!any) return false;
        for (entity.Entity m : gp.monster) if (m != null && m.alive && wants(m.monsterId)) return false;
        return true;
    }

    private void bringBack() {
        for (int i = 0; i < gp.monster.length; i++) {
            entity.Entity m = gp.monster[i];
            if (m != null && m.questOnly && !m.dying && !wants(m.monsterId)) gp.monster[i] = null;
        }
        if (gp.multiplayerMode || gp.mapEditor.isActive()) return;
        boolean kills = false;
        for (Quest q : quests) kills |= stepOf(q) != null && "kill".equals(stepOf(q).action) && stepOf(q).isHere(gp);
        if (kills && !gp.mapObjectLoader.bringBack(this::wants, arrived ? 4 : 11, arrived ? 4 : 7)) comeBack = LOOK_AGAIN; // the player stands there
        arrived = false;
    }

    /** A blow landed: the time of a challenge starts to run. */
    public void struck(entity.Entity m) {
        for (Quest q : quests) {
            QuestStep s = stepOf(q);
            if (s != null && s.seconds > 0 && q.clock == 0 && s.wants(m.monsterId) && s.isHere(gp)) q.clock = s.seconds * 60;
        }
    }

    /** A monster died by the player's hand. */
    public void killed(entity.Entity m) {
        String weapon = gp.player.currentWeapon == null ? "" : gp.player.currentWeapon.itemId;
        for (int i = 0, n = quests.size(); i < n; i++) {
            Quest q = quests.get(i);
            QuestStep s = stepOf(q);
            if (s == null || !s.wants(m.monsterId) || !s.isHere(gp) || !s.countsWith(m.slainBy, weapon)) continue;
            if (++q.stepProgress >= s.count) {
                if (s.count > 1 || s.seconds > 0) gp.ui.addMessage("Done: " + q.name, COMPLETE);
                advance(q);
            }
        }
    }

    /** Nobody gets a quest for which something is missing on the maps: its monsters, or the things that raise its marks. */
    private boolean canBeDone(QuestDef def) {
        return offered.computeIfAbsent(def.props.get("id"), id -> {
            for (Map<String, String> step : def.stepDefs) {
                String action = step.getOrDefault("action", "talk"), map = step.get("map");
                boolean there = switch (action) {
                    case "kill" -> gp.worldGuide.hasEnemy(step.get("enemy") == null ? null : step.get("enemy").split("\\|"), map);
                    case "mark" -> step.get("mark") == null || gp.worldGuide.hasSignal(step.get("mark"));
                    case "deliver" -> {
                        List<String> from = step.get("item") == null ? List.of() : data.MonsterFactory.droppers(step.get("item"));
                        yield from.isEmpty() || gp.worldGuide.hasEnemy(from.toArray(new String[0]), null);
                    }
                    default -> true;
                };
                if (!there) return false;
            }
            return true;
        });
    }

    /** The last step of a quest, its reward is something for the bag, and that is full. */
    private boolean noRoomFor(Quest q) {
        if (q.currentStep != q.steps.length - 1) return false;
        QuestDef def = findDef(q.id);
        if (def == null) return false;
        QuestStep s = q.steps[q.currentStep];
        int free = gp.player.maxInventorySize - gp.player.inventory.size();
        if (s.consume && s.item != null && gp.player.countOf(s.item) == s.count) free++;
        for (String id : strVal(def.props, "rewardItemId", "").split(",")) {
            entity.Entity e = id.isBlank() ? null : data.ItemFactory.create(gp, id.trim());
            if (e != null && !(e.stackable && gp.player.countOf(e.name) > 0)) free--;
        }
        if (free >= 0 || strVal(def.props, "rewardItemId", "").isEmpty()) return false;
        gp.ui.addMessage("Your bag is full. Make some room first.", new Color(255, 170, 120));
        return true;
    }

    /** Check if quest just completed and handle rewards + chaining. */
    private void checkCompletion(Quest q) {
        if (q.isComplete()) {
            gp.ui.addMessage("Quest complete: " + q.name + "!", COMPLETE);
            grantRewards(q.id);
            chainNext(q.id);
            if ("visit_elder_after_boss".equals(q.id)) {
                gp.csManager.sceneNum = gp.csManager.ending;
                gp.csManager.scenePhase = 0;
                gp.csManager.counter = 0;
                gp.gameState = GamePanel.cutsceneState;
            }
        }
    }

    /** Grant rewards defined in quests.json when a quest completes. */
    private void grantRewards(String questId) {
        QuestDef def = findDef(questId);
        if (def == null) return;

        int coins = intVal(def.props, "rewardCoins", 0);
        if (coins > 0) {
            gp.player.coin += coins;
            gp.ui.addMessage("Received " + coins + " coins!", NEW_QUEST);
        }

        for (String itemId : strVal(def.props, "rewardItemId", "").split(",")) if (!itemId.isBlank()) gp.player.take(itemId.trim());

        int points = intVal(def.props, "rewardSkillPoints", 0);
        if (points > 0) {
            gp.player.skillPoints += points;
            gp.ui.addMessage(points == 1 ? "You got a skill point!" : "You got " + points + " skill points!", NEW_QUEST);
        }

        String fragId = strVal(def.props, "rewardFragmentId", "");
        if (!fragId.isEmpty() && gp.memoryJournal != null) {
            gp.memoryJournal.addById(fragId);
        }
    }

    /** Auto-start the next quest in the chain (if configured). */
    private void chainNext(String questId) {
        QuestDef def = findDef(questId);
        if (def == null) return;
        String nextId = strVal(def.props, "chainQuestId", "");
        if (!nextId.isEmpty()) {
            // Chaining bypasses prerequisite check, use addQuest directly
            QuestDef nextDef = findDef(nextId);
            if (nextDef != null) {
                String name = strVal(nextDef.props, "name", nextId);
                String desc = strVal(nextDef.props, "description", "");
                int target  = intVal(nextDef.props, "target", 1);
                QuestStep[] steps = buildSteps(nextDef);
                addQuestInternal(nextId, name, desc, target, steps, 0, 0, 0, true);
            } else {
                System.out.println("[QuestManager] Chain target '" + nextId + "' not found in quests.json");
            }
        }
    }

    // ── Internal Quest data ──

    private static class Quest {
        String id;
        String name;
        String description;
        int current;
        int target;

        QuestStep[] steps;        // null = legacy counter-based quest
        int currentStep = 0;      // which step we're on (0-indexed)
        int stepProgress = 0;     // progress within current step (for collect/kill/go)
        int clock = 0;            // ticks left for a step with a time, 0 = not running

        Quest(String id, String name, String description, int target) {
            this.id = id;
            this.name = name;
            this.description = description;
            this.current = 0;
            this.target = target;
        }

        boolean isComplete() {
            if (steps != null) return currentStep >= steps.length;
            return current >= target;
        }
    }

    //  JSON PARSING

    private static String strVal(Map<String, String> m, String key, String fallback) {
        String v = m.get(key);
        return (v == null || v.isEmpty()) ? fallback : v;
    }

    private static int intVal(Map<String, String> m, String key, int fallback) {
        String v = m.get(key);
        if (v == null) return fallback;
        try { return Integer.parseInt(v.trim()); }
        catch (NumberFormatException e) { return fallback; }
    }

    private static void parseJsonArray(String json) {
        registry.clear();
        json = json.trim();
        if (!json.startsWith("[") || !json.endsWith("]")) return;
        json = json.substring(1, json.length() - 1).trim();

        int depth = 0, start = -1;
        boolean inString = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"' && (i == 0 || json.charAt(i - 1) != '\\')) { inString = !inString; continue; }
            if (inString) continue;
            if (c == '{') { if (depth == 0) start = i; depth++; }
            else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) { parseQuestObject(json.substring(start + 1, i)); start = -1; }
            }
        }
    }

    private static void parseQuestObject(String obj) {
        QuestDef def = new QuestDef();

        // Extract "steps": [ ... ] array before flat key-value parsing
        int stepsIdx = obj.indexOf("\"steps\"");
        if (stepsIdx >= 0) {
            int bracketStart = obj.indexOf('[', stepsIdx);
            if (bracketStart >= 0) {
                int bracketEnd = findMatchingBracket(obj, bracketStart);
                if (bracketEnd >= 0) {
                    String stepsJson = obj.substring(bracketStart + 1, bracketEnd);
                    parseStepArray(stepsJson, def.stepDefs);
                    // Remove the steps section so it doesn't interfere with flat parsing
                    obj = obj.substring(0, stepsIdx) + obj.substring(bracketEnd + 1);
                }
            }
        }

        parseKeyValues(obj, def.props);
        if (def.props.containsKey("id")) registry.add(def);
    }

    /** Parse an array of step objects: { ... }, { ... } */
    private static void parseStepArray(String json, ArrayList<Map<String, String>> steps) {
        int i = 0;
        while (i < json.length()) {
            // Find opening brace (skip strings)
            int braceStart = -1;
            boolean inStr = false;
            for (int j = i; j < json.length(); j++) {
                char c = json.charAt(j);
                if (c == '"' && (j == 0 || json.charAt(j - 1) != '\\')) { inStr = !inStr; continue; }
                if (!inStr && c == '{') { braceStart = j; break; }
            }
            if (braceStart < 0) break;
            int braceEnd = findMatchingBrace(json, braceStart);
            if (braceEnd < 0) break;

            Map<String, String> stepMap = new HashMap<>();
            parseKeyValues(json.substring(braceStart + 1, braceEnd), stepMap);
            steps.add(stepMap);
            i = braceEnd + 1;
        }
    }

    private static int findMatchingBrace(String text, int open) {
        int depth = 0;
        boolean inStr = false;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' && (i == 0 || text.charAt(i - 1) != '\\')) { inStr = !inStr; continue; }
            if (inStr) continue;
            if (c == '{') depth++;
            else if (c == '}') { depth--; if (depth == 0) return i; }
        }
        return -1;
    }

    private static int findMatchingBracket(String text, int open) {
        int depth = 0;
        boolean inStr = false;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"' && (i == 0 || text.charAt(i - 1) != '\\')) { inStr = !inStr; continue; }
            if (inStr) continue;
            if (c == '[') depth++;
            else if (c == ']') { depth--; if (depth == 0) return i; }
        }
        return -1;
    }

    private static void parseKeyValues(String text, Map<String, String> map) {
        int i = 0;
        while (i < text.length()) {
            int ks = text.indexOf('"', i);       if (ks < 0) break;
            int ke = text.indexOf('"', ks + 1);  if (ke < 0) break;
            String key = text.substring(ks + 1, ke);
            int colon = text.indexOf(':', ke);    if (colon < 0) break;
            int vs = colon + 1;
            while (vs < text.length() && text.charAt(vs) == ' ') vs++;

            String value;
            if (vs < text.length() && text.charAt(vs) == '"') {
                int ve = vs + 1;
                while (ve < text.length()) {
                    char vc = text.charAt(ve);
                    if (vc == '\\') { ve += 2; continue; }
                    if (vc == '"') break;
                    ve++;
                }
                if (ve >= text.length()) break;
                value = text.substring(vs + 1, ve)
                        .replace("\\n", "\n").replace("\\t", "\t")
                        .replace("\\\"", "\"").replace("\\\\", "\\");
                i = ve + 1;
            } else {
                int ve = vs;
                while (ve < text.length() && text.charAt(ve) != ',' && text.charAt(ve) != '}') ve++;
                value = text.substring(vs, ve).trim();
                i = ve + 1;
            }
            map.put(key, value);
        }
    }
}
