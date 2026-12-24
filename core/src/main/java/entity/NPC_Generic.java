package entity;

import gfx.Sprite;
import java.util.Random;

import main.GamePanel;

/**
 * NPC condus de date, toate dialogurile, sprite-urile, comportamentul si proprietatile
 * fragmentelor de memorie sunt setate extern (de obicei de MapObjectLoader citind
 * proprietatile din Tiled), nu hardcodate.
 *
 * Proprietati Tiled consumate de MapObjectLoader → NPC_Generic:
 *   sprite           (String)  calea resursei fara extensie, ex: "/res/npc/Villager_walk-sheet"
 *   dialogue_S_L     (String)  set S, linia L de dialog (ex: dialogue_0_0, dialogue_1_2)
 *   memoryFragmentId (String)  id-ul fragmentului de memorie dat de acest NPC la obtinere
 *   memoryFragmentName(String) numele afisat al fragmentului
 *   memoryText0..4   (String)  linii de text pentru flashback
 *   fragmentTrigger  (String)  "talk" (implicit) | "defeat" | "quest"
 *   dialogueChoices  (String)  etichete optiuni separate prin |, ex: "Accept|Refuz"
 *   choiceNextSet    (String)  indici set urmator separati prin |, ex: "2|3"
 * dialogue_0_0 = "Uhm... hello?"
 * dialogue_0_1 = "I don't really remember much, but I think I got hurt near here..."
 * dialogue_0_2 = "Please take my sword, it might help you on your journey."
 * dialogue_0_3 = "... Help me later too, I don't want to be alone here."
 * 
 */
public class NPC_Generic extends Entity {

    // Masina de stari bazata pe conditii: evalueaza progresul quest/fragment/boss/poveste
    // pentru a alege animatia, pozitia, directia si dialogul NPC-ului.
    // Starile sunt incarcate din npcs.json via NPCFactory sau din proprietatile Tiled.
    // Ultima stare care se potriveste castiga (index mai mare = prioritate mai mare).

    /** O singura stare de activitate in care poate fi NPC-ul, in functie de conditiile jocului. */
    public static class NPCActivityState {
        public String id;                           // "forjare", "magazin_inactiv", "dormit"
        public String animationKey  = null;         // cheie in activityAnimations (null = inactiv implicit)
        public int    direction     = -1;           // directie fortata (-1 = nu suprascrie)
        public int    posCol        = -1;           // coloana tile unde sta (-1 = ramane pe loc)
        public int    posRow        = -1;           // randul tile unde sta (-1 = ramane pe loc)
        public int    dialogueSet   = -1;           // setul de dialog de folosit (-1 = nu suprascrie)
        public String dialogueName  = null;          // cheie dialog dupa nume (rezolvata via dialogueNameMap)
        public boolean stationary   = false;        // blocheaza NPC-ul in loc in aceasta activitate

        // Conditii, TOATE trebuie sa fie satisfacute pentru activarea starii (logica AND)
        public String requiredQuestComplete = null; // ID quest care trebuie finalizat
        public String requiredQuestActive   = null; // ID quest care trebuie activ (nefinalizat)
        public int    requiredFragments     = -1;   // numar minim de fragmente (-1 = ignora)
        public int    requiredBoss          = -1;   // boss care trebuie invins (-1 = ignora)
        public int    requiredStoryAct      = -1;   // act minim al povestii (-1 = ignora)
        public int    requiredLevel         = -1;   // nivel minim al jucatorului (-1 = ignora)
        public String npcNotMet             = null; // conditie: NPC-ul cu acest objectId NU e inca in gp.metNPCs
        public boolean marksNpcMet          = false; // cand dialogul se termina, adauga npc.objectId in gp.metNPCs
        public String requiredFragmentId    = null;  // a memory the player must have
        public String once                  = null;  // a mark (see EventHandler.mark): the state is over once its dialogue was heard
    }

    /**
     * A few sentences of small talk. npcs.json: chat. Each is said once before anything is repeated, news first.
     * When it fits: after (a quest done), during (a quest running), before (a quest not done), boss (its number),
     * memory (its id), time (day or night), weather (rain), stone (there or taken: the sword in the stone, if a map has one).
     */
    public record Chat(int number, String[] say, java.util.Map<String, String> when) {
        boolean fits(main.GamePanel gp) {
            for (var w : when.entrySet()) {
                String v = w.getValue();
                boolean ok = switch (w.getKey()) {
                    case "after"   -> gp.questManager.isComplete(v);
                    case "during"  -> gp.questManager.hasQuest(v) && !gp.questManager.isComplete(v);
                    case "before"  -> !gp.questManager.isComplete(v);
                    case "boss"    -> switch (v) { case "1" -> gp.boss1Defeated; case "2" -> gp.boss2Defeated; case "3" -> gp.boss3Defeated; default -> gp.boss4Defeated; };
                    case "memory"  -> gp.memoryJournal != null && gp.memoryJournal.has(v);
                    case "time"    -> gp.eManager.isNight() == "night".equals(v);
                    case "weather" -> gp.eManager.isRainy() == "rain".equals(v);
                    case "stone"   -> object.OBJ_SwordStone.isSomewhere(gp) && object.OBJ_SwordStone.wasTaken(gp) == "taken".equals(v);
                    default        -> false;
                };
                if (!ok) return false;
            }
            return true;
        }
    }
    public java.util.List<Chat> chat = java.util.List.of();

    /** The shop opens once this quest is done; null: it is always open. npcs.json: shop.afterQuest. */
    public String shopAfterQuest;
    public boolean trades() {
        return shopItems != null && !shopItems.isEmpty() && (shopAfterQuest == null || shopAfterQuest.isBlank() || gp.questManager.isComplete(shopAfterQuest));
    }

    /** What this vendor pays for things they do not sell. npcs.json: shop.buys. */
    public java.util.Map<String, Integer> shopBuys = java.util.Map.of();

    /** The minigame one can play with them, see minigame.Games. npcs.json: game, gameAsk and gameTired. */
    public String game, gameAsk, gameTired;
    /** What the answer to play is called. npcs.json: gameYes. */
    public String gameYes;
    /** "Play" was chosen. */
    public boolean playsNow;
    private boolean chatted;

    /** After some small talk: ask for a game. True if there is one more box to read now. */
    public boolean offerGame() {
        if (!chatted) return false;
        chatted = false;
        if (game == null || !gp.games.has(game)) return false;
        String[][] d = ensureDialogues();
        int last = d.length - 1;
        boolean tired = gp.games.tired(game);
        String ask = tired ? gameTired : gameAsk;
        if (ask == null) { if (tired) return false; ask = "Do you want to play?"; }
        d[last] = new String[d[0].length];
        d[last][0] = ask;
        dialogueSet = last;
        dialogueIndex = 0;
        if (!tired) {
            dialogueChoices = new String[] { gameYes == null ? "Play" : gameYes, "Not now" };
            choiceResultKey = "game";
            choiceNextSet = null;
            selectedChoice = 0;
        }
        return true;
    }

    /** Something they hand over the first time one talks to them. npcs.json: gift, with the dialogue "gift". */
    public String gift;

    private boolean giveGift() {
        if (gift == null || !gp.games.allowed() || gp.shopStock.containsKey("gift:" + objectId)) return false;
        gp.shopStock.put("gift:" + objectId, 1);
        startNamedDialogue(this, "gift");
        gp.player.take(gift);
        return true;
    }

    /** They say this now, box by box. */
    public void tells(String... boxes) {
        String[][] d = ensureDialogues();
        int last = d.length - 1;
        d[last] = new String[d[0].length];
        System.arraycopy(boxes, 0, d[last], 0, Math.min(boxes.length, d[last].length - 1));
        startDialogue(this, last);
    }

    private String chatKey(Object what) { return objectId + "/" + what; }

    /** What somebody says who has nothing to do with your quests right now: first what is up with them, then small talk. */
    private boolean smallTalk() {
        if (chat.isEmpty()) return false;
        chatted = true;
        String[][] d = ensureDialogues();
        NPCActivityState st = activeState;
        int set = st == null ? -1 : walkToDialogueSet;
        if (set >= 0 && set < d.length && d[set] != null && d[set][0] != null) {
            boolean waits = st.requiredQuestActive != null && !st.requiredQuestActive.isBlank();
            String key = chatKey("state/" + st.id);
            boolean justSaid = waits && gp.questManager.markFor(objectId) == main.QuestManager.Mark.WAITING; // by the quest itself
            if (!justSaid && gp.heard.add(key)) {
                startDialogue(this, set);
                if (st.once != null) gp.eHandler.mark(st.once);
                return true;
            }
            if (waits) gp.heard.remove(key);            // what they wait for, every second time
        }
        Chat next = nextChat();
        if (next == null) {                             // all said: from the start, but not the same twice in a row
            for (Chat c : chat) if (c != lastChat) gp.heard.remove(chatKey(c.number));
            next = nextChat();
            if (next == null) next = lastChat;
            if (next == null) return false;
        }
        lastChat = next;
        gp.heard.add(chatKey(next.number));
        int last = d.length - 1;
        d[last] = new String[d[0].length];
        System.arraycopy(next.say, 0, d[last], 0, Math.min(next.say.length, d[last].length - 1));
        startDialogue(this, last);
        return true;
    }

    private Chat lastChat;

    private Chat nextChat() {
        Chat plain = null;
        for (Chat c : chat) {
            if (gp.heard.contains(chatKey(c.number)) || !c.fits(gp)) continue;
            if (!c.when.isEmpty()) return c;
            if (plain == null) plain = c;
        }
        return plain;
    }

    /** Somebody who is at x,y only after one quest is done and until another one is (either may be empty); see EventHandler. */
    /** Quests must be done, marks raised. untilMark can name several with |, any of them will do. */
    public record Visit(int x, int y, String afterQuest, String untilQuest, String afterMark, String untilMark) { }
    public Visit visit;

    /** Lista ordonata de stari de activitate. Indexul 0 = implicit/fallback, ultima potrivire castiga. */
    public final java.util.ArrayList<NPCActivityState> activityStates = new java.util.ArrayList<>();
    /** Starea activa curenta (rezolvata de evaluateActivityState). */
    public NPCActivityState activeState = null;
    private String lastStateId = null;
    /** Pozitia tile de spawn (pozitia implicita inainte de orice suprascrie de stare). */
    public int spawnCol = -1, spawnRow = -1;

    /**
     * Multiplayer: this NPC is hosted by the server (see SERVERS/multiplayer_server/npc.py).
 * Its dialogue lines, activity state and shop stock are NOT in this process, the client
     * holds only the sprites needed to draw it. speak() therefore sends an npc_interact intent
     * and waits; the server replies with the lines this player is allowed to see, which
     * MultiplayerClient feeds back via {@link #applyServerDialogue}.
     *
     * <p>Singleplayer NPCs leave this false and keep running everything locally.
     */
    public boolean serverDriven = false;
    /** Server-side instance id, used to address this NPC in npc_interact / shop_buy. */
    public int serverNpcId = -1;
    /**
     * True from the moment we send npc_interact until the server's npc_dialogue comes back.
     *
     * <p>Needed because the state flip into dialogueState is what normally stops Player.update()
 * from calling speak() again, and for a server-driven NPC that flip is a network round-trip
     * away. Without this, every frame the player holds Enter fires another npc_interact, so a
     * single conversation floods the server and re-opens the box on each reply.
     */
    public boolean awaitingServerDialogue = false;
    /**
     * Named dialogue key a quest step asked for on this interaction, captured instead of played
 * (a server-driven NPC has no dialogue text locally, see speak()). Sent with npc_interact so
     * the server, which does hold the lines, resolves it. Null = ordinary conversation, server
     * picks the line from the NPC's state machine.
     */
    public String serverDialogueRequest = null;

    /** Things said in passing, when the player comes near. npcs.json: greetings. */
    public String[] greetings;

    /** Other things said in passing, by what is going on: see {@link ui.NpcHints}. npcs.json: reactions. */
    public java.util.Map<String, String[]> reactions = java.util.Map.of();

    /** Stands on a table or the like: the shadow is drawn on that, not on the floor below it. npcs.json: standsOnProp. */
    public boolean standsOnProp;

    @Override
    public void drawGroundShadowPass(gfx.GdxRenderer g2) { if (!standsOnProp) super.drawGroundShadowPass(g2); }

    @Override
    public void draw(gfx.GdxRenderer g2) {
        if (standsOnProp) super.drawGroundShadowPass(g2);
        super.draw(g2);
    }

    /** A small hop, as when a talk begins. */
    public void hop() { hopFrom = System.nanoTime(); }

    private long hopFrom; // a little hop when a talk begins

    @Override
    protected int poseY() {
        long ms = (System.nanoTime() - hopFrom) / 1_000_000;
        if (hopFrom == 0 || ms > 240) return 0;
        return -(ms < 60 || ms > 180 ? 1 : 3) * (int) Math.round(gp.scale);
    }

    @Override
    public void startDialogue(Entity entity, int setNum) {
        if (entity == this && gp.gameState == GamePanel.playState) hopFrom = System.nanoTime();
        super.startDialogue(entity, setNum);
    }

    /** Calea sprite-ului setata de MapObjectLoader; incarcata lazy in getImage(). */
    public String spritePath = null;
    /** Calea foii de sprite inactiv; incarcata lazy in getImage(). */
    public String idleSpritePath = null;
    /**
     * Numarul de cadre pe fiecare rand de directie (JOS, STANGA, DREAPTA, SUS) pentru foaia walk,
 * respectiv idle, ex: [6,7,6,7]. O foaie cu un singur rand foloseste doar primul element si
     * randul e refolosit pe toate cele 4 directii (vezi Entity.loadSheetVariable). Implicit: 4x6.
     */
    public int[] walkFramesPerRow = {6, 6, 6, 6};
    public int[] idleFramesPerRow = {6, 6, 6, 6};
    private boolean imageLoaded = false;

    public NPC_Generic(GamePanel gp) {
        super(gp);

        direction = DIR_DOWN;
        speed = 1;
        walkFrameCount = 6;
        collision = true;

        dialogueSet = -1;

        solidArea.x = gp.tileSize * 20 / 64;
        solidArea.y = gp.tileSize * 22 / 64;
        solidArea.width  = gp.tileSize * 24 / 64;
        solidArea.height = gp.tileSize * 22 / 64;
        solidAreaDefaultX = solidArea.x;
        solidAreaDefaultY = solidArea.y;

        int hcx = solidArea.x + solidArea.width  / 2;
        int hcy = solidArea.y + solidArea.height / 2;
        int hr  = Math.min(solidArea.width, solidArea.height) / 2;
        setOctagonHurt(hcx, hcy, hr);
    }

    /** Cheama dupa setarea spritePath / idleSpritePath pentru a incarca foile. Sigur de apelat de mai multe ori. */
    // GPU port: visible-pixel bounding-box cropping uses Sprite.getRGB; the per-frame
    // crop+scale+bottom-align uses Sprite.croppedBottomAligned (Pixmap composite at load time).
    public void getImage() {
        if (imageLoaded) return;
        // Batch CPU pixel reads: getRGB()/croppedBottomAligned() below are called thousands of
        // times per sheet; without batching each call re-decodes the whole PNG (~12s on class
        // select). The batch decodes each source texture once and disposes it at the end.
        Sprite.beginPixelBatch();
        try {
        if (spritePath != null) {
            try {
                // Plain fixed-grid slice by explicit per-row frame count (row 0=DOWN, 1=LEFT,
                // 2=RIGHT, 3=UP), same mechanism monsters.json uses (Entity.loadSheetVariable).
                // A single-row sheet is duplicated across all 4 directions automatically.
                Sprite[][] frames = loadSheetVariable(spritePath, walkFramesPerRow);
                walkFrames = new Sprite[4][];
                walkFrames[DIR_DOWN]  = frames[0];
                walkFrames[DIR_LEFT]  = frames.length > 1 ? frames[1] : frames[0];
                walkFrames[DIR_RIGHT] = frames.length > 2 ? frames[2] : frames[0];
                walkFrames[DIR_UP]    = frames.length > 3 ? frames[3] : frames[0];
            } catch (Exception e) {
                System.out.println("NPC_Generic: Failed to load walk sprite '" + spritePath + "': " + e.getMessage());
            }
        }
        // Idle sheet, same plain fixed-grid slice, row order DOWN/LEFT/RIGHT/UP.
        if (idleSpritePath != null) {
            try {
                Sprite[][] frames = loadSheetVariable(idleSpritePath, idleFramesPerRow);
                idleFrames = new Sprite[4][];
                idleFrames[DIR_DOWN]  = frames[0];
                idleFrames[DIR_LEFT]  = frames.length > 1 ? frames[1] : frames[0];
                idleFrames[DIR_RIGHT] = frames.length > 2 ? frames[2] : frames[0];
                idleFrames[DIR_UP]    = frames.length > 3 ? frames[3] : frames[0];
            } catch (RuntimeException e) {
                System.out.println("NPC_Generic: Failed to load idle sprite '" + idleSpritePath + "': " + e.getMessage());
            }
        }
        } finally {
            Sprite.endPixelBatch();
        }
        imageLoaded = true;
    }

    @Override
    public void tickActivityState() {
        evaluateActivityState();
    }

    @Override
    public void setAction() {
        if (onPath) {
            int goalCol = (walkToCol >= 0) ? walkToCol : 0;
            int goalRow = (walkToRow >= 0) ? walkToRow : 0;
            searchPath(goalCol, goalRow);
        } else if (activeState != null && activeState.stationary) {
            // In a stationary activity: don't wander
        } else if (!staticNPC && !guardMode) {
            boolean turn = ++actionLockCounter >= 120;
            if (turn) actionLockCounter = 0;
            walker().stroll(turn);
        }
    }

    /**
     * Evalueaza toate starile de activitate in ordine. Ultima stare ale carei conditii
     * sunt toate satisfacute devine activa. La schimbarea starii: seteaza animatia, calculeaza
     * calea catre pozitie, suprascrie directia si setul de dialog.
     */
    public void evaluateActivityState() {
        // Server-hosted NPC: the state machine runs on the server against progress WE don't
        // hold (see npc.py NpcWorld.resolve_state). There is nothing to evaluate here, the
        // server pushes the resolved state with each npc_dialogue reply.
        if (serverDriven) return;
        if (activityStates.isEmpty()) return;
        if (gp == null) return;

        NPCActivityState candidate = null;
        for (NPCActivityState state : activityStates) {
            if (matchesConditions(state)) {
                candidate = state;
            }
        }

        // Nicio stare nu s-a potrivit, resetare la valorile implicite
        if (candidate == null) {
            if (activeState != null) {
                activeState = null;
                lastStateId = null;
                currentActivity = null;
                activitySpriteNum = 1;
                activitySpriteCounter = 0;
                // Intoarcere la pozitia de spawn daca exista
                if (spawnCol >= 0 && spawnRow >= 0) {
                    walkToCol = spawnCol;
                    walkToRow = spawnRow;
                    onPath = true;
                }
            }
            return;
        }

        // Aceeasi stare ca inainte, nicio tranzitie necesara, dar aplica directia odata ajuns
        if (candidate.id != null && candidate.id.equals(lastStateId)) {
            if (!onPath && candidate.direction >= 0) {
                direction = candidate.direction;
            }
            return;
        }

        activeState = candidate;
        lastStateId = candidate.id;

        currentActivity = candidate.animationKey;
        activitySpriteNum = 1;
        activitySpriteCounter = 0;

        // Position: pathfind to the state's position (or stay put)
        if (candidate.posCol >= 0 && candidate.posRow >= 0) {
            walkToCol = candidate.posCol;
            walkToRow = candidate.posRow;
            onPath = true;
            guardMode = false; // temporarily unlock movement for pathfinding
        }

        // Directie: aplicata dupa sosire (sau imediat daca nu e nevoie de deplasare)
        if (candidate.direction >= 0 && candidate.posCol < 0) {
            direction = candidate.direction;
            if (idleDirection < 0) idleDirection = candidate.direction;
        }

        // Suprascrie setul de dialog, suporta chei de dialog dupa nume
        if (candidate.dialogueName != null && dialogueNameMap != null) {
            Integer idx = dialogueNameMap.get(candidate.dialogueName);
            if (idx != null) walkToDialogueSet = idx;
        } else if (candidate.dialogueSet >= 0) {
            walkToDialogueSet = candidate.dialogueSet;
        }

        if (candidate.stationary) {
            staticNPC = true;
        }
    }

    /** Verifica daca TOATE conditiile unei stari sunt satisfacute. */
    private boolean matchesConditions(NPCActivityState state) {
        if (state.requiredQuestComplete != null && !state.requiredQuestComplete.isBlank()) {
            if (gp.questManager == null || !gp.questManager.isComplete(state.requiredQuestComplete)) {
                return false;
            }
        }
        if (state.requiredQuestActive != null && !state.requiredQuestActive.isBlank()) {
            if (gp.questManager == null) return false;
            if (!gp.questManager.hasQuest(state.requiredQuestActive)) return false;
            if (gp.questManager.isComplete(state.requiredQuestActive)) return false;
        }
        if (state.requiredFragments >= 0) {
            if (gp.memoryJournal == null || gp.memoryJournal.getCount() < state.requiredFragments) {
                return false;
            }
        }
        if (state.requiredBoss >= 0) {
            boolean bossDefeated = switch (state.requiredBoss) {
                case 1 -> gp.boss1Defeated;
                case 2 -> gp.boss2Defeated;
                case 3 -> gp.boss3Defeated;
                case 4 -> gp.boss4Defeated;
                default -> false;
            };
            if (!bossDefeated) return false;
        }
        if (state.requiredStoryAct >= 0) {
            if (gp.storyAct < state.requiredStoryAct) {
                return false;
            }
        }
        if (state.requiredLevel >= 0) {
            if (gp.player == null || gp.player.level < state.requiredLevel) {
                return false;
            }
        }
        if (state.requiredFragmentId != null && !state.requiredFragmentId.isBlank()
                && (gp.memoryJournal == null || !gp.memoryJournal.has(state.requiredFragmentId))) return false;
        if (state.once != null && !state.once.isBlank() && gp.eHandler.isMarked(state.once)) return false;
        if (state.npcNotMet != null && !state.npcNotMet.isBlank()) {
            if (gp.metNPCs.contains(state.npcNotMet)) return false;
        }
        return true;
    }

    @Override
    public void speak() {
        facePlayer();
        chatted = playsNow = false;

        // Server-hosted NPC: we don't know what it says, ask. The server checks we're actually
        // standing next to it, resolves its state against OUR server-held progress, and replies
        // with npc_dialogue (+ npc_shop if it's a vendor). applyServerDialogue() opens the box.
        if (serverDriven) {
            if (!awaitingServerDialogue
                    && gp.mpClient != null && gp.mpClient.isConnected()) {
                awaitingServerDialogue = true;
                // Quests still run on the client, and talking to an NPC is how a "talk" step
                // advances: QuestManager hands over the step's item and names the line to play.
                // We can't play that line ourselves, a server-driven NPC holds no dialogue text
                //, so we run the step for its effects, capture the name it asked for, and let
                // the server look it up. requestedDialogue stays null for ordinary conversation,
                // in which case the server picks the line from the NPC's own state machine.
                serverDialogueRequest = null;
                if (gp.questManager != null && objectId != null) {
                    gp.questManager.executeStepForNpc(objectId, this);
                }
                gp.mpClient.sendNpcInteract(serverNpcId, serverDialogueRequest);
            }
            return;
        }

        if (gp.games.range.greets(this)) return;

        syncQuestDrivenNpcState();

        // Re-evalueaza in caz ca starea quest-ului s-a schimbat de la ultimul tick
        evaluateActivityState();

        if (gp.questManager != null && objectId != null) {
            if (gp.questManager.executeStepForNpc(objectId, this)) {
                return;
            }
        }

        if (giveGift()) return;

        if (trades()) {
            if (smallTalk()) return;
            // Play the NPC's greeting line first; UI.updateDialogueState() opens the
            // Enter/Leave shop prompt once that dialogue finishes (see there for why).
            startDialogue(this, 0);
            return;
        }

        if (giveItemId != null && !giveItemGiven) {
            Entity item = data.ItemFactory.create(gp, giveItemId);
            if (item != null) gp.player.canObtainItem(item);
            giveItemGiven = true;
            if (giveItemQuestId != null && gp.questManager != null) {
                gp.questManager.addQuest(giveItemQuestId);
            }
            startDialogue(this, giveItemDialogueSet);
            return;
        }

        if (checkRequiredItemDialogue()) return;

        // Obtinere fragment de memorie: daca NPC-ul are unul si nu a fost colectat inca
        if (memoryFragmentId != null && !memoryFragmentClaimed) {
            boolean canClaim = true;
            if (fragmentRequiredCount > 0 && gp.memoryJournal != null
                    && gp.memoryJournal.getCount() < fragmentRequiredCount) {
                canClaim = false;
            }
            if (canClaim && memoryFragmentClaimed) canClaim = false;

            if (canClaim) {
                claimFragment();
                return;
            }
        }

        if (npcSteps.isEmpty() && (giveItem2Id == null || giveItem2Given) && smallTalk()) return;

        // Lant de pasi (dialog cu pathfinding in mai multi pasi)
        if (!npcSteps.isEmpty()) {
            int dlg = (walkToDialogueSet >= 0) ? walkToDialogueSet : 0;
            startDialogue(this, dlg);
            if (walkToCol >= 0 && walkToRow >= 0) onPath = true;
            return;
        }

        // Dialog post-deplasare (NPC-ul a ajuns la destinatie)
        if (walkToCol < 0 && walkToDialogueSet >= 0) {
            if (giveItem2Id != null && !giveItem2Given) {
                Entity item2 = data.ItemFactory.create(gp, giveItem2Id);
                if (item2 != null) gp.player.canObtainItem(item2);
                giveItem2Given = true;
                int dlg = (giveItem2DialogueSet >= 0) ? giveItem2DialogueSet : walkToDialogueSet;
                startDialogue(this, dlg);
                return;
            }
            startDialogue(this, walkToDialogueSet);
            if (activeState != null && activeState.once != null) gp.eHandler.mark(activeState.once);
            return;
        }

        // Implicit: avanseaza setul de dialog la fiecare interactiune
        dialogueSet++;
        String[][] d = ensureDialogues();
        if (dialogueSet >= d.length || d[dialogueSet] == null || d[dialogueSet][0] == null) {
            dialogueSet = 0; // reincepe de la inceput
        }
        startDialogue(this, dialogueSet);
    }

    // ── Server-hosted NPC: applying what the server decided ─────────────────

    /**
     * Apply an npc_dialogue reply: the server resolved this NPC's activity state against our
     * server-held progress and sent back the lines we're allowed to see. We copy them into
 * dialogue set 0 (the whole set the server sent, there is no other set on the client for
     * a server-driven NPC) and open the box.
     *
     * <p>Must run on the render thread: startDialogue() flips gameState and touches the UI.
     */
    public void applyServerDialogue(java.util.List<String> lines, String animation,
                                    int stateDirection, boolean stationary,
                                    int posCol, int posRow) {
        // Clear first, and unconditionally: an empty/rejected reply must still re-arm speak(),
        // or a single out-of-range interact would leave this NPC permanently unable to talk.
        awaitingServerDialogue = false;
        if (lines == null || lines.isEmpty()) return;

        String[][] d = ensureDialogues();
        java.util.Arrays.fill(d[0], null);
        for (int i = 0; i < lines.size() && i < d[0].length; i++) {
            d[0][i] = lines.get(i).replace("\\n", "\n");
        }

        currentActivity = (animation != null && !animation.isBlank()) ? animation : null;
        activitySpriteNum = 1;
        activitySpriteCounter = 0;
        if (stationary) staticNPC = true;
        if (stateDirection >= 0) {
            direction = stateDirection;
            if (idleDirection < 0) idleDirection = stateDirection;
        }
        if (posCol >= 0 && posRow >= 0) {
            walkToCol = posCol;
            walkToRow = posRow;
            onPath = true;
            guardMode = false; // temporarily unlock movement so pathfinding can run
        }

        // A vendor greets first; UI.updateDialogueState() opens the Enter Shop prompt once the
        // greeting finishes, exactly as it does for a local shop NPC.
        startDialogue(this, 0);
    }

    /**
     * Apply an npc_shop reply: the vendor's live stock as the SERVER sees it for this player.
 * Prices and remaining units are the server's numbers, we only render them. Buying and
     * selling go back over the wire (see UI.buyItem/sellItem) rather than mutating anything here.
     */
    public void applyServerShop(float sellMultiplier, java.util.List<ui.ShopListing> listings) {
        this.shopSellMultiplier = sellMultiplier;
        this.shopItems = listings;
        if (this.shopId == null) this.shopId = objectId;
    }

    /** Obtine fragmentul de memorie purtat de acest NPC si declanseaza flashback-ul. */
    private void claimFragment() {
        memoryFragmentClaimed = true;

        if (gp.memoryJournal != null) {
            gp.memoryJournal.collect(memoryFragmentId);
        }
        if ("frag_cave".equals(memoryFragmentId) && gp.questManager != null) {
            gp.questManager.progress("find_exit", 1);
        }

        if (gp.memoryFlashback != null && memoryFragmentText != null) {
            data.MemoryJournal.MemoryFragment frag = (gp.memoryJournal != null)
                    ? gp.memoryJournal.getFragment(memoryFragmentId) : null;
            if (frag != null) {
                gp.memoryFlashback.trigger(frag);
            }
        }
    }
}
