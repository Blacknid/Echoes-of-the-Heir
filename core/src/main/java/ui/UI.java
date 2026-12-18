package ui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import entity.Entity;
import gfx.Color;
import gfx.Font;
import gfx.FontMetrics;
import gfx.GdxRenderer;
import gfx.Gradient;
import gfx.Sprite;
import gfx.Stroke;
import main.Config;
import main.GamePanel;
import main.SkillTree;
import util.ResourceCache;
import util.UtilityTool;

public class UI {

    GamePanel gp;
    GdxRenderer g2;
    Font arial_40, arial_80B;
    public Sprite Compas;
    public Sprite titleBackground;
    private Sprite titleBackgroundRaw;

    // Animated title screen background (TitleScreen.gif, pre-extracted to numbered PNG frames
    // since the engine has no GIF decoder). Falls back to the static titleBackground if absent.
    private static final String TITLE_ANIM_DIR = "/res/titlescreen_anim/frame_%03d.png";
    private static final int TITLE_ANIM_FRAME_COUNT = 130;
    private static final int TITLE_ANIM_TICKS_PER_FRAME = 6; // ~100ms/frame at 60 UPS
    private static final int TITLE_ANIM_LOAD_PER_TICK = 4; // frames decoded/uploaded per draw call
    private Sprite[] titleAnimFrames;
    private int titleAnimLoadedCount = 0;

    private Sprite selectedSlotIcon; // loaded selected.png, or null → inventory cursor falls back to the vector highlight
    private Sprite inventorySlotIcon; // loaded Slots.png, or null → inventory slots fall back to the vector background
    private Sprite backArrowIcon; // loaded arrow_back.png, or null → every selected-row arrow (see drawSelectionArrow) falls back to no icon

    /** Whether the slot-selection cursor (inventory/shop) should be drawn this frame. False right
     *  after a menu opens or once the mouse leaves every slot with no keyboard/controller nav since
 *, set true by KeyHandler.pollMenuDirections() on any menu-direction press, and by
     *  MouseHandler's hover code only while actually over a slot. Prevents a cursor "stuck" on a
     *  slot the player never actually navigated to or is no longer pointing at. */
    public boolean selectionVisible = false;
    // Text and accent colors of the menus; frames and buttons come from PixelUi.WOOD.
    public record PanelTheme(Color main, Color shadow, Color highlight, Color highlight2) {
        static PanelTheme of(String main, String shadow, String highlight, String highlight2) {
            return new PanelTheme(hex(main), hex(shadow), hex(highlight), hex(highlight2));
        }
    }

    /** Parse a "#RRGGBB" (or "RRGGBB") hex color. */
    private static Color hex(String s) {
        String h = s.startsWith("#") ? s.substring(1) : s;
        return new Color(Integer.parseInt(h, 16));
    }

    // Per-window themes, main / shadow / highlight / 2nd-highlight, as hex codes.
    private static final PixelUi.Theme WOOD = PixelUi.WOOD;
    private static final PanelTheme THEME_DEFAULT   = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    private static final PanelTheme THEME_JOURNAL   = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    private static final PanelTheme THEME_OPTIONS   = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    private static final PanelTheme THEME_CHARACTER = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    private static final PanelTheme THEME_INVENTORY = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    private static final PanelTheme THEME_LEVELUP   = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    private static final PanelTheme THEME_SKILLTREE = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    private static final PanelTheme THEME_PAUSE     = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    private static final PanelTheme THEME_SHOP      = PanelTheme.of("#422D26", "#744632", "#B07648", "#FFD46C");
    public boolean messageOn = false;
    ArrayList<String> message = new ArrayList<>();
    ArrayList<Integer> messageCounter = new ArrayList<>();
    ArrayList<Color> messageColor = new ArrayList<>();
    ArrayList<Sprite> messageIcon = new ArrayList<>();
    ArrayList<Integer> messageDuration = new ArrayList<>();
    public boolean gameFinished = false;
    public String currentDialogue = "";
    public int commandNum = 0;

    // ── Friends list (titleScreenState 5) ────────────────────────────────────
    // Row order: friends entries, then pending-request entries, then the menu options
    // (ADD FRIEND / CLAIM USERNAME / BACK). friendsAddMode/friendsClaimMode reuse the same
    // text-entry widget for "add friend by username" and "claim my username" respectively.
    public int friendsSelection = 0;
    public boolean friendsAddMode = false;   // true while typing a friend's username to add
    public boolean friendsClaimMode = false; // true while typing a username to claim
    public String friendsNewName = "";
    public String friendsStatusMessage = ""; // last server response, shown briefly under the panel
    public int friendsStatusTimer = 0;
    // On Android, ADD FRIEND starts NFC reader mode instead of friendsAddMode's text entry, see
    // platform.NfcFriend and KeyHandler.handleFriendsListState. Desktop has no NFC hardware and
    // never sets this; platform.NfcFriend.isSupported() is what actually gates the two flows.
    public volatile boolean friendsNfcWaiting = false;

    // ── Join Game (titleScreenState 6), guest side of local BLE multiplayer ──────────────────
    // See main.BleMultiplayerSession's class doc. Tapping the host's phone here decodes an
    // NfcInvitePayload and connects directly over BLE; Android-only, same gating as Friends' NFC.
    public volatile boolean joinGameNfcWaiting = false;
    public volatile String joinGameStatusMessage = "";

    /** Whether a save file exists, decides if the title screen shows a "CONTINUE" entry. */
    public boolean titleHasSave() {
        return platform.GameStorage.exists("save.dat");
    }

    /** Set while CONTINUE is loading, so the title screen can say so and ignore a second press. */
    public volatile boolean continueLoading = false;
    public volatile String continueStatusMessage = "";

    /**
 * CONTINUE, load the save, then enter the game.
     *
     * <p>This used to be {@code gp.saveLoad.load(); gp.keyH.startGame();} inline on the render
     * thread, which was wrong twice over:
     *
     * <ul>
     *   <li><b>It raced license activation.</b> {@code SaveLoad.load()} asks the save server for the
     *       cloud save, but {@code CloudSaveService.download()} refuses unless
 * {@code License.verifyCurrent()} is already true, and activation runs on a background
     *       thread started in {@code MichiGame.create()}. Press CONTINUE before that lands (which is
     *       most of the time: it's a multi-second network round trip and the title screen is up
     *       immediately) and the download was silently skipped, quietly loading a STALE LOCAL save
     *       instead of the real cloud one. Same button, different behaviour depending on how fast
     *       you clicked. That is the "loading is buggy" bug.</li>
     *   <li><b>It blocked the render thread.</b> download() does a real network round trip
     *       (pingPool() + the transfer), so the window locked up mid-load.</li>
     * </ul>
     *
 * Now: wait for activation to SETTLE (succeeded or failed, either is a real answer) on a worker
     * thread, then do the load itself back ON the render thread via postRunnable. The split matters:
 * the wait is pure blocking I/O and must not freeze the window, but the load is NOT thread-safe
     * it rebuilds entities and re-bakes the minimap, which create GPU Textures/Pixmaps, and libGDX
     * requires a current GL context for those. Running the load on the worker would mean GL calls
     * with no context.
     */
    private void continueGame() {
        if (continueLoading) return;   // already in flight, ignore the double-press
        continueLoading = true;
        continueStatusMessage = "Loading…";

        new Thread(() -> {
            // Wait for the licence answer rather than racing it. Bounded, because an unreachable
            // server must not strand the player on the title screen forever, on timeout we fall
            // through and load whatever we have locally.
            if (!platform.LicenseActivation.awaitSettled(15_000)) {
                System.out.println("[Load] License activation still pending after 15s — "
                        + "loading from local save only.");
            }

            // Network half off-thread (blocking round trip), state half back on the render thread.
            data.GameState fetched = null;
            try {
                fetched = gp.saveLoad.fetch();
            } catch (RuntimeException e) {
                System.out.println("[Load] Cloud fetch failed, using local save: " + e);
            }

            final data.GameState state = fetched;
            com.badlogic.gdx.Gdx.app.postRunnable(() -> {
                try {
                    // Start from a clean slate: applying a save layers it over whatever is already
                    // in memory, so without this a CONTINUE after a previous run (or a multiplayer
                    // session) inherits its leftover world/inventory/flags.
                    gp.resetSession();
                    gp.saveLoad.applyFetched(state);
                    // Enter the game only once the save is actually applied.
                    gp.keyH.startGame();
                    continueStatusMessage = ""; // clear the "Loading…" overlay on success
                } catch (Throwable e) {
                    System.out.println("[Load] Continue failed: " + e);
                    continueStatusMessage = "Couldn't load your save.";
                    gp.gameState = GamePanel.titleState;
                } finally {
                    continueLoading = false;
                }
            });
        }, "ContinueLoad").start();
    }

    /** Title screen main-menu labels, "CONTINUE" prepended only when a save file exists. */
    public String[] titleMenuItems() {
        return titleHasSave()
            ? new String[]{"CONTINUE", "NEW GAME", "MULTIPLAYER", "QUIT"}
            : new String[]{"NEW GAME", "MULTIPLAYER", "QUIT"};
    }
    public int titleScreenState = 0; // 0 : the first screen, 1: the second screen

    // Set true for a brief moment when the player tries to proceed (Enter/click Play, etc.)
    // without having entered a username yet, so the box can flash red to draw the eye to it.
    public int usernameNagTimer = 0;

    /** Username box geometry (top-right corner of the main title screen), shared by draw + hit-test. */
    public boolean usernameBoxContains(int px, int py) {
        int[] b = title.nameBox();
        return px >= b[0] && px < b[0] + b[2] && py >= b[1] && py < b[1] + b[3];
    }

    /**
     * Gate for every "leave the main title screen" action (Continue/New Game/Multiplayer/Friends,
     * by click or Enter): a blank username blocks the action, focuses the box, and flashes it red
 * instead. QUIT is exempt, the player must always be able to close the game. Returns true if
     * the action was blocked.
     */
    public boolean blockIfNoUsername(String actionLabel) {
        if (!playerUsername.isBlank() || "QUIT".equals(actionLabel)) return false;
        usernameFieldFocused = true;
        usernameNagTimer = 40; // ~0.67s at 60 UPS
        gp.playSE(audio.SFX.MENU_SELECT);
        return true;
    }

    // ── Declarative menus (built lazily, cached). Each owns its item list + actions so a button is
    //    declared in ONE place; navigation flows through the Menu instead of hand-mapped indices. ──
    private Menu titleMenu;      // title main menu (state 0), count changes with save presence
    private boolean titleMenuHadSave; // last titleHasSave() used to build titleMenu; rebuild on change
    private boolean titleMenuHadNfc;  // last NfcFriend.isSupported() used to build titleMenu; rebuild on change
    private Menu classMenu;      // class select (state 1)
    private Menu gameOverMenu;   // game over (Retry / Quit)
    private Menu optionsMenu;    // options/settings top screen (subState 0)
    private Menu pauseMenu;      // pause screen (RESUME / INVITE PLAYER [Android] / QUIT TO TITLE)

    // ── Pause menu / BLE "invite player" status (see main.BleMultiplayerSession) ──────────────
    public String pauseBleStatusMessage = ""; // brief status line shown under the pause menu

    /**
     * Title main-menu items + actions, in ONE list. Rebuilt only when save-presence changes (which
     * adds/removes the CONTINUE entry). KeyHandler navigates via this Menu instead of index math.
     */
    public Menu titleMenu() {
        boolean hasSave = titleHasSave();
        boolean hasNfc = platform.NfcFriend.isSupported();
        if (titleMenu == null || hasSave != titleMenuHadSave || hasNfc != titleMenuHadNfc) {
            titleMenu = Menu.of(null, THEME_PAUSE).onNavigate(() -> gp.playSE(audio.SFX.MENU_SELECT));
            if (hasSave) {
                titleMenu.button("CONTINUE", this::continueGame);
            }
            titleMenu.button("NEW GAME",    () -> { titleScreenState = 1; commandNum = 0; });
            titleMenu.button("MULTIPLAYER", () -> {
                titleScreenState = 3;
                mpServerSelection = 0;
                commandNum = 0;
                gp.playSE(audio.SFX.MENU_SELECT);
            });
            titleMenu.button("FRIENDS", () -> {
                titleScreenState = 5;
                friendsSelection = 0;
                friendsAddMode = false;
                friendsClaimMode = false;
                friendsNfcWaiting = false;
                friendsStatusMessage = "";
                commandNum = 0;
                gp.playSE(audio.SFX.MENU_SELECT);
                new Thread(() -> {
                    gp.friendsListManager.refresh();
                    gp.friendsListManager.retryPendingAdds(); // in case connectivity returned since last visit
                    // Keeps the emulated NFC tag's identity current for the rest of this screen
                    // visit (and while backgrounded, see platform.NfcFriendService's class doc).
                    String friendId = gp.friendsListManager.getMyFriendId();
                    String username = gp.friendsListManager.getClaimedUsername();
                    if (friendId != null && username != null) {
                        platform.NfcFriend.setEmulatedPayload(friendId, username);
                    }
                }, "Friends-Refresh").start();
            });
            if (hasNfc) {
                titleMenu.button("JOIN GAME", () -> {
                    titleScreenState = 6;
                    joinGameStatusMessage = "";
                    commandNum = 0;
                    gp.playSE(audio.SFX.MENU_SELECT);
                    startJoinGameNfcRead();
                });
            }
            titleMenu.button("QUIT", () -> System.exit(0));
            titleMenuHadSave = hasSave;
            titleMenuHadNfc = hasNfc;
        }
        return titleMenu;
    }

    /**
     * Class-select items + actions (Fighter / Ronin / Magician / Back), in ONE list. Uses the full
     * windowed {@link Menu#draw} panel look. setPlayerStats MUST run after startNewGame() so class
     * stats land on top of the defaults (see the original inline comment).
     */
    public Menu classMenu() {
        if (classMenu == null) {
            classMenu = Menu.of("Choose Your Class", THEME_DEFAULT)
                .onNavigate(() -> gp.playSE(audio.SFX.MENU_SELECT))
                .button("Fighter",  () -> { gp.keyH.startNewGame(); gp.player.setPlayerStats(10, 2, 1, 4, 3); })
                .button("Ronin",    () -> { gp.keyH.startNewGame(); gp.player.setPlayerStats(6, 3, 3, 5, 2); })
                .button("Magician", () -> { gp.keyH.startNewGame(); gp.player.setPlayerStats(8, 1, 2, 5, 5); })
                .item(MenuItem.button("Back", () -> { titleScreenState = 0; commandNum = 0; gp.playSE(audio.SFX.MENU_SELECT); }).separator().centered());
        }
        return classMenu;
    }

    // Rebuild trigger for pauseMenu(): whether BLE is available/hosting, and (while hosting) the
    // guest count, the INVITE PLAYER label needs to reflect both, and MenuItem.label is immutable
    // by design (see MenuItem's SELECTOR precedent for dynamic values), so a change rebuilds the
    // item list. Tracked as the 3 primitive values themselves (not a concatenated String) since
    // this is checked every frame while paused, avoids a string allocation/boxing per frame for
    // what's fundamentally a cheap 2-bool-1-int comparison. The Menu instance itself is still
    // cached/reused otherwise, so the rects drawItems() records stay valid for
    // MouseHandler.clickPause()'s hit-testing between frames.
    private boolean pauseMenuHadBle;
    private boolean pauseMenuWasHosting;
    private int pauseMenuLastPlayerCount = -1;

    /**
     * Pause menu (RESUME / INVITE PLAYER [Android+BLE only] / QUIT TO TITLE). Cached like
 * titleMenu/classMenu, MouseHandler.clickPause() calls this same cached instance, not a fresh
     * one, so its previously-drawn item rects stay valid for hit-testing.
     */
    public Menu pauseMenu() {
        boolean hosting = gp.bleSession.isHosting();
        boolean guesting = gp.bleSession.isGuesting();
        int playerCount = gp.bleSession.totalPlayerCount();
        // isHostingSupported() does a real permission-check IPC (Binder call to PackageManager)
        // skip it once hosting has actually started, since hosting==true already implies support
        // and re-checking every frame while paused would otherwise cost that IPC 60x/sec for no
        // reason (support/permission state doesn't change mid-frame). A guest never sees INVITE
        // PLAYER at all, only the host of a session can invite further guests (see
        // main.BleMultiplayerSession's class doc: the host is the single source of truth for the
        // session, and hosting from inside someone else's session isn't a supported topology).
        boolean hasBle = !guesting && (hosting || platform.BleMultiplayer.isHostingSupported());

        if (pauseMenu == null || hasBle != pauseMenuHadBle || hosting != pauseMenuWasHosting
                || (hosting && playerCount != pauseMenuLastPlayerCount)) {
            pauseMenu = Menu.of(null, THEME_PAUSE).onNavigate(() -> gp.playSE(audio.SFX.MENU_SELECT));
            pauseMenu.button("RESUME", () -> gp.gameState = GamePanel.playState);
            if (hasBle) {
                String label = hosting
                    ? "STOP HOSTING (" + playerCount + "/" + (main.BleMultiplayerSession.MAX_GUESTS + 1) + ")"
                    : "INVITE PLAYER";
                pauseMenu.button(label, this::toggleBleHosting);
            }
            pauseMenu.button("QUIT TO TITLE", () -> {
                boolean wasHosting = gp.bleSession.isHosting();
                // Wipe the run we're leaving, world, stats, inventory, story flags, and drop any
                // live TCP/BLE session. Quitting used to leave all of it in memory, so the next
                // singleplayer game started on top of the multiplayer world and character.
                gp.resetSession();
                if (wasHosting) restoreDefaultNfcPayload();
                platform.NfcFriend.stopReading();
                gp.gameState = GamePanel.titleState;
                titleScreenState = 0;
                commandNum = 0;
            });
            pauseMenuHadBle = hasBle;
            pauseMenuWasHosting = hosting;
            pauseMenuLastPlayerCount = playerCount;
        }
        return pauseMenu;
    }

    private void toggleBleHosting() {
        if (gp.bleSession.isHosting()) {
            gp.bleSession.stopHosting();
            restoreDefaultNfcPayload();
            pauseBleStatusMessage = "Hosting stopped";
            return;
        }
        // Hosting completes asynchronously (GATT service registration, and possibly a Bluetooth
        // permission prompt first), so the real verdict arrives on this listener rather than from
        // startHosting()'s return value, see BleHostService#setOnHostingStarted.
        platform.BleMultiplayer.setOnHostingStarted(started -> {
            if (started) {
                publishInvitePayload();
            } else {
                gp.bleSession.stopHosting();
                restoreDefaultNfcPayload();
                pauseBleStatusMessage = "Couldn't start hosting (check Bluetooth is on)";
            }
        });

        if (!gp.bleSession.startHosting()) {
            // Not necessarily a failure: a pending permission prompt also lands here, and the
            // listener above will report the outcome once the player answers it.
            pauseBleStatusMessage = "Starting…";
            return;
        }
        publishInvitePayload();
    }

    /**
     * Arms the phone's emulated NFC tag with this session's invite so a guest tapping it gets the
     * session token + map id. Called once hosting is confirmed live, from either the immediate
     * path or the permission-deferred one (see toggleBleHosting).
     */
    private void publishInvitePayload() {
        String invitePayload = platform.NfcInvitePayload.encode(
                gp.bleSession.getSessionToken(), gp.bleSession.getHostMapId(), gp.bleSession.getHostDisplayName());
        platform.NfcFriend.setEmulatedPayloadRaw(invitePayload);
        pauseBleStatusMessage = "Waiting for guests — have them tap your phone";
    }

    /**
 * Stops the phone from answering NFC taps with the (now-stale) BLE invite once hosting ends
     * otherwise the emulated tag would keep offering a session token/MAC that no longer accepts
     * connections indefinitely, since HCE payloads are otherwise long-lived (see
     * NfcFriendService's class doc). Restores the player's own friend-add payload if they've
     * claimed a username (so tap-to-add-friend keeps working), or clears the tag entirely
 * otherwise, either way, a fresh INVITE PLAYER tap is required to broadcast an invite again.
     */
    private void restoreDefaultNfcPayload() {
        String friendId = gp.friendsListManager.getMyFriendId();
        String username = gp.friendsListManager.getClaimedUsername();
        if (friendId != null && username != null) {
            platform.NfcFriend.setEmulatedPayload(friendId, username);
        } else {
            platform.NfcFriend.setEmulatedPayloadRaw(null);
        }
    }

    /**
     * Entry point for platform.NfcLaunch's cold-launch auto-join (see GamePanel.update()): the
 * player's first tap already got them here (Android's AAR cold-launched the app, see
     * androidlauncher.nfc.Ndef4Service), so this jumps straight past the title menu into the same
 * waiting-for-tap state JOIN GAME uses, and starts reading immediately, from the player's
     * perspective it's one continuous "tap and hold the phones together" gesture, even though
     * technically the first NFC read (the AAR) and this second one (the real invite payload, over
     * FriendHceService's custom-AID channel) are two separate taps a moment apart.
     */
    public void startJoinGameFromNfcLaunch() {
        titleScreenState = 6;
        joinGameStatusMessage = "";
        commandNum = 0;
        startJoinGameNfcRead();
    }

    /**
     * Starts NFC reader mode for JOIN GAME (titleScreenState 6): on a successful tap, decodes the
     * host's NfcInvitePayload and connects over BLE via main.BleMultiplayerSession#joinHost, which
 * on success loads the host's map and drops the local player in at spawn with default stats
     * see that method's class doc for why no map data needs to be transmitted.
     */
    private void startJoinGameNfcRead() {
        joinGameNfcWaiting = true;
        platform.NfcFriend.startReading(this::onJoinGameTagRead);
    }

    /**
 * Fires once per NFC tag Android's reader mode detects, including a misread (wrong tag,
     * mid-tap glitch), which comes through as {@code payload == null}. Reader mode itself keeps
     * polling underneath regardless (see NfcFriendServiceImpl#startReading), so a failed decode
 * here just re-arms silently rather than surfacing a dead-end "try again", this is what makes
     * the cold-launch flow feel like one continuous "hold the phones together" gesture instead of
     * needing a deliberate second tap (see startJoinGameFromNfcLaunch's class doc).
     */
    private void onJoinGameTagRead(String payload) {
        System.out.println("[BleJoin] onJoinGameTagRead payload=" + payload);
        platform.NfcInvitePayload.Decoded invite =
                payload != null ? platform.NfcInvitePayload.decode(payload) : null;
        System.out.println("[BleJoin] decoded invite=" + invite);
        if (invite == null) {
            if (joinGameNfcWaiting) startJoinGameNfcRead(); // re-arm; still on the join screen
            return;
        }
        joinGameNfcWaiting = false;
        platform.NfcFriend.stopReading(); // got what we needed, no reason to keep scanning
        joinGameStatusMessage = "Connecting…";
        gp.bleSession.joinHost(invite, accepted -> {
            if (accepted) {
                gp.gameState = GamePanel.playState;
                gp.multiplayerMode = false; // BLE session, not the TCP MultiplayerClient path
            } else {
                joinGameStatusMessage = "Couldn't join — host may be full or out of range";
            }
        });
    }

    public int slotCol = 0;
    public int slotRow = 0;
    public int subState = 0;
    public int controlScroll = 0;
    int counter = 0;
    public Entity npc;
    int charIndex = 0;
    public float transitionAlpha = 0f;
    // OPTIMIZATION: typewriter text accumulator, replaces String += String concatenation
    // (which allocated a fresh String every character). StringBuilder reuses internal char[].
    private final StringBuilder dialogueBuilder = new StringBuilder(256);
    String combinedText = "";

    // OPTIMIZATION: word-wrap cache for the active dialogue line.
    // wrapText() is expensive (FontMetrics.stringWidth per word per frame). The wrapped result
    // is invariant for a given (text, width, font) triple, recompute only when one of those
    // changes. Saves ~1-3ms per frame on long dialogue lines on weak hardware.
    private final java.util.ArrayList<String> dialogueWrapCache = new java.util.ArrayList<>();
    private String dialogueWrapKeyText = null;
    private int    dialogueWrapKeyWidth = -1;
    private Font   dialogueWrapKeyFont  = null;

    public int mpInputField = 0;          // 0=name, 1=ip, 2=port
    public String mpServerName = "";
    public String mpServerIP = "";
    public String mpServerPort = "7777";
    public int mpServerSelection = 0;     // selected index in server list + menu
    public boolean mpInputMode = false;   // true when in text input screen (titleScreenState 4)
    public boolean mpAddMode = false;     // true=add server, false=direct connect
    public String mpStatusMessage = "";   // connection status text

    public String playerUsername = "";    // username set on title screen, shown above player head
    public boolean usernameFieldFocused = false; // true when the username field is being typed into

    /**
     * Commit the typed name: mirror it onto the player and persist it, so the next session starts
     * with it already filled in.
     *
     * <p>Called when the field loses focus rather than on every keystroke — writing config.txt per
     * character would mean 20 file writes to type a name, on Android's slower storage no less.
     */
    public void commitUsername() {
        String trimmed = playerUsername == null ? "" : playerUsername.trim();
        playerUsername = trimmed;
        gp.player.name = trimmed;
        if (!trimmed.equals(gp.config.playerUsername)) {
            gp.config.playerUsername = trimmed;
            gp.config.saveConfig();
        }
    }

    private final PixelHud hud;
    private final NpcHints npcHints;
    private final PixelCharacter character;
    private final PixelDialogue dialogueBox;
    private final PixelTitle title;

    private int animTick = 0;          // global UI animation ticker
    private float smoothLife = -1f;    // for smooth health bar interpolation
    private float smoothMana = -1f;    // for smooth mana bar interpolation
    private float smoothExp  = -1f;    // for smooth XP bar interpolation
    private float gameOverAlpha = 0f;  // fade-in for game over screen
    private float pauseAlpha = 0f;     // fade-in for pause overlay

    // ── HP bar "hit juice": trailing damage chunk, flash, shake ──────────────────────────────
    // Everything below is self-contained in UI.java and driven purely by watching gp.player.life
    // change frame to frame in updateAnimations(), no changes needed anywhere damage is dealt.
    private float lastSeenLife = -1f;   // life value last tick, to detect "damage just happened"
    private float chunkLife = -1f;      // trailing chunk edge (0..1), catches down to smoothLife
    private int hpFlashTimer = 0;       // ticks remaining on the on-hit flash overlay
    private int hpShakeTimer = 0;       // ticks remaining on the on-hit bar shake
    private float hpShakeStrength = 0f; // current shake magnitude in px, decays over hpShakeTimer

    // ---- Tune the HP bar "feel" here, every knob for drain/chunk/flash/shake/color lives in
    // ---- this one block, nothing else needs touching to change how damage reads on the bar.
    private static final float HP_DRAIN_IN_RATE   = 0.35f;  // main bar: fast catch-up toward target
    private static final float HP_DRAIN_MID_RATE  = 0.06f;  // main bar: slow drift once close
    private static final float HP_DRAIN_MID_BAND  = 0.15f;  // |target-current| below this = "close", use MID rate
    private static final float HP_CHUNK_RATE       = 0.05f; // trailing chunk: how fast it catches down to the main bar
    private static final int   HP_FLASH_DURATION   = 10;    // ticks the on-hit flash overlay lasts
    private static final int   HP_SHAKE_DURATION   = 10;    // ticks the on-hit bar shake lasts
    private static final float HP_SHAKE_STRENGTH   = 3f;    // on-hit bar shake magnitude in px
    // Color-by-fullness: continuous gradient from red (empty) through orange/yellow to green (full).
    // More stops = finer/less steppy transition, add/remove/reorder {fullnessThreshold 0..1, r, g, b}
    // rows freely, they just need ascending thresholds from 0.0 to 1.0.
    private static final float[][] HP_COLOR_STOPS = {
        { 0.00f, 210, 45, 45 },   // empty: red
        { 0.25f, 220, 100, 45 },  // orange
        { 0.50f, 225, 195, 60 },  // yellow
        { 0.75f, 165, 205, 60 },  // yellow-green
        { 1.00f, 70, 200, 90 },   // full: green
    };

    private String actTitleText = null;
    private int actTitleTimer = 0;
    private static final int ACT_TITLE_FADE_IN  = 60;   // 1 sec
    private static final int ACT_TITLE_HOLD     = 120;  // 2 sec
    private static final int ACT_TITLE_FADE_OUT = 60;   // 1 sec
    private static final int ACT_TITLE_TOTAL    = ACT_TITLE_FADE_IN + ACT_TITLE_HOLD + ACT_TITLE_FADE_OUT;

    private static final Color HP_BAR_FILL    = new Color(230, 55, 70);
    private static final Color MP_BAR_FILL    = new Color(50, 140, 255);
    private static final Color LVL_BADGE      = new Color(255, 200, 70);
    private static final String[] SKILL_TREE_BRANCH_NAMES = {"Warrior", "Rogue", "Arcane", "Survival"};
    private static final Color[] SKILL_TREE_BRANCH_COLORS = {
        new Color(230, 90, 80),
        new Color(220, 195, 70),
        new Color(90, 155, 255),
        new Color(90, 200, 130)
    };

    private static final Stroke STROKE_1  = new Stroke(1f);
    private static final Stroke STROKE_2  = new Stroke(2f);

    private final HashMap<Float, Stroke> strokeCache = new HashMap<>();
    private Stroke cachedStroke(float width) {
        return strokeCache.computeIfAbsent(width, Stroke::new);
    }

    private final HashMap<Long, Font> fontCache = new HashMap<>();
    private final HashMap<Integer, Color> colorCache = new HashMap<>();
    /** Cached Color lookup â€” avoids short-lived Color objects every frame. */
    private Color cachedColor(int r, int g, int b, int a) {
        int key = (r << 24) | (g << 16) | (b << 8) | a;
        Color c = colorCache.get(key);
        if (c == null) { c = new Color(r, g, b, a); colorCache.put(key, c); }
        return c;
    }
    private Color cachedColor(int r, int g, int b) {
        return cachedColor(r, g, b, 255);
    }
    private final HashMap<Font, FontMetrics> fmCache = new HashMap<>();
    private FontMetrics cachedFM() {
        Font f = g2.getFont();
        // Safety cap: if the cache somehow grows large (e.g. Font objects created outside
        // the cachedFont() path), clear it so it stays bounded. Normal cap is ~20 entries.
        if (fmCache.size() > 100) fmCache.clear();
        return fmCache.computeIfAbsent(f, k -> g2.getFontMetrics(k));
    }
    private FontMetrics cachedFM(Font font) {
        if (fmCache.size() > 100) fmCache.clear();
        return fmCache.computeIfAbsent(font, k -> g2.getFontMetrics(k));
    }
    private static final Color STAT_BAR_OUTLINE = new Color(200, 200, 220, 25);
    private static final Color STAT_BAR_TIP     = new Color(255, 255, 255, 50);

    private final HashMap<Long, Gradient> gradientCache = new HashMap<>();
    private Gradient cachedGradient(int x1, int y1, Color c1, int x2, int y2, Color c2) {
        long key = ((long) x1 * 92821 + y1) * 31 + ((long) x2 * 92821 + y2) * 17
                 + c1.hashCode() * 7L + c2.hashCode();
        return gradientCache.computeIfAbsent(key,
            k -> new Gradient(x1, y1, c1, x2, y2, c2));
    }

    // Replaces Math.sin(animTick * k) calls in every draw method.
    // All pulse animations do: sinLUT[(animTick * SPEED) & 511]  → range -1..1
    // The table is built once at class-load time; lookup is a single array access + int mask.
    private static final int SIN_LUT_SIZE = 512;
    private static final float[] sinLUT = new float[SIN_LUT_SIZE];
    static {
        for (int i = 0; i < SIN_LUT_SIZE; i++) {
            sinLUT[i] = (float) Math.sin(i * (2.0 * Math.PI / SIN_LUT_SIZE));
        }
    }
    /** Fast sin lookup. {@code freq} controls speed: 1=slowest, higher=faster. Result is -1..1. */
    private static float fastSin(int tick, int freq) {
        return sinLUT[(tick * freq) & (SIN_LUT_SIZE - 1)];
    }
    /** Convenience: returns (sin+1)/2 → range 0..1 (pulse form). */
    private static float fastPulse(int tick, int freq) {
        return (fastSin(tick, freq) + 1.0f) * 0.5f;
    }

    private int[] skillTreeNodeX = new int[0];
    private int[] skillTreeNodeY = new int[0];
    private int[] skillTreeReqIndex = new int[0];
    private boolean[] skillTreeRevealed = new boolean[0];
    private boolean[] skillTreeCanUnlock = new boolean[0];

    private void ensureSkillTreeCacheCapacity(int size) {
        if (skillTreeNodeX.length >= size) {
            return;
        }
        skillTreeNodeX = new int[size];
        skillTreeNodeY = new int[size];
        skillTreeReqIndex = new int[size];
        skillTreeRevealed = new boolean[size];
        skillTreeCanUnlock = new boolean[size];
    }


    public UI(GamePanel gp) {
        this.gp = gp;
        hud = new PixelHud(gp);
        npcHints = new NpcHints(gp);
        character = new PixelCharacter(gp);
        dialogueBox = new PixelDialogue(gp);
        title = new PixelTitle(gp);

        Font pixelBase;
        try {
            pixelBase = Font.createFont(Font.TRUETYPE_FONT,
                    ResourceCache.openClasspathStream("/res/fonts/Pixeloid Sans.ttf"),
                    "Pixeloid Sans");
        } catch (Exception e) {
            System.out.println("[UI] Pixeloid Sans font not found, falling back to Segoe UI");
            pixelBase = new Font("Segoe UI", Font.PLAIN, 12);
        }
        arial_40 = pixelBase.deriveFont(Font.PLAIN, 40);
        arial_80B = pixelBase.deriveFont(Font.BOLD, 80);

        try {
            titleBackgroundRaw = ResourceCache.loadImageIfPresent(getTitleScreenBackgroundImage());
            if (titleBackgroundRaw != null) {
                titleBackground = UtilityTool.scaleImage(titleBackgroundRaw, gp.screenWidth, gp.screenHeight);
                System.out.println("Title background loaded successfully!");
            } else {
                System.out.println("Title background file found but could not be loaded");
            }

            // Frames are loaded lazily, a few per draw tick (see loadNextTitleAnimFrames()), instead
            // of all 130 here, decoding/uploading them all up front made the game freeze/"Not
            // Responding" for several seconds on launch.
            titleAnimFrames = new Sprite[TITLE_ANIM_FRAME_COUNT];

            // Inventory slot-selection icon (optional; falls back to the vector cursor highlight if absent).
            selectedSlotIcon = ResourceCache.loadImageIfPresent("/res/ui/selected.png");

            // Inventory slot background icon (optional; falls back to the vector slot background if absent).
            inventorySlotIcon = ResourceCache.loadImageIfPresent("/res/ui/Slots1.png");

            // Back-row icon (optional; falls back to plain "Back" text if absent). Pixeloid Sans has
            // no left-arrow glyph, so the class-select "Back" row used to silently draw a tofu box.
            backArrowIcon = ResourceCache.loadImageIfPresent("/res/ui/arrow_back.png");
        } catch(Exception e) {
            System.out.println("Title background not found at /res/background.png, using default black background");
            e.printStackTrace();
        }

    }

    /** Cached font lookup â€” avoids expensive deriveFont() every frame. */
    private Font cachedFont(int style, float size) {
        // Round to integer size, keeps pixel fonts crisp (avoids sub-pixel rounding blur).
        float roundedSize = (float) Math.round(size);
        long key = ((long) style << 32) | Float.floatToIntBits(roundedSize);
        Font f = fontCache.get(key);
        if (f == null) {
            f = arial_40.deriveFont(style, roundedSize);
            fontCache.put(key, f);
        }
        return f;
    }

    /** Rescales the title background when the logical resolution changes. */
    public void onResolutionChanged() {
        fmCache.clear();
        if (titleBackgroundRaw != null) {
            titleBackground = UtilityTool.scaleImage(titleBackgroundRaw, gp.screenWidth, gp.screenHeight);
        }
    }

    public void addMessage(String text, Color color) {
        addMessage(text, color, (Sprite) null, 180);
    }

    public void addMessage(String text, Color color, int duration) {
        addMessage(text, color, (Sprite) null, duration);
    }

    public void addMessage(String text, Color color, Sprite icon) {
        addMessage(text, color, icon, 180);
    }

    public void addMessage(String text, Color color, Sprite icon, int duration) {
        message.add(text);
        messageColor.add(color);
        messageCounter.add(0);
        messageIcon.add(icon);
        messageDuration.add(Math.max(50, duration));
    }
    public void draw(GdxRenderer g2) {

        this.g2 = g2;

        // Pixel-sharp rendering: GPU textures use nearest-neighbor filtering (set on the
        // textures themselves), so the old AWT rendering hints are no longer needed.

        g2.setFont(arial_40);
        g2.setColor(Color.white);

        if (gp.gameState != GamePanel.gameOverState) gameOverAlpha = 0f;
        if (gp.gameState != GamePanel.pauseState) pauseAlpha = 0f;

        if(gp.gameState == GamePanel.titleState) {
            drawTitleScreen();
        }

        if(gp.gameState == GamePanel.playState) {
            drawPlayerLife();
            drawMessage();
            drawLevelUpBanner();
            drawInteractionPrompt();
            if (gp.thoughts != null) gp.thoughts.draw(g2);
        }

        if(gp.gameState == GamePanel.pauseState) {
            drawPlayerLife();
            drawPauseScreen();
        }

        //DIALOGUE STATE
        if(gp.gameState == GamePanel.dialogueState){
            drawDialogueScreen();
        }

        if ( gp.gameState == GamePanel.characterState ) {
            character.draw(g2, animTick);
            drawInventory();
        }

        if(gp.gameState == GamePanel.optionsState){
            drawOptionsScreen();
        }

        if(gp.gameState == GamePanel.gameOverState){
            drawGameOverScreen();
        }
        if (gp.gameState == GamePanel.transitionState) {
            drawTransition(g2);
        }

        if (gp.gameState == GamePanel.levelUpState) {
            drawPlayerLife();
            drawLevelUpScreen();
        }

        if (gp.gameState == GamePanel.skillTreeState) {
            drawPlayerLife();
            drawSkillTreeScreen();
        }

        if ( gp.gameState == GamePanel.cutsceneState ) {
            drawDialogueScreen();
            if (gp.thoughts != null) gp.thoughts.draw(g2);
        }

        if ( gp.gameState == GamePanel.journalState ) {
            drawJournalScreen();
        }

        if ( gp.gameState == GamePanel.shopState ) {
            drawShopScreen();
        }

        if (actTitleTimer > 0) {
            drawActTitle();
        }

        if( gameFinished ) {

            g2.setFont(arial_40);
            g2.setColor(Color.white);

            String text;
            int textLenght;
            int x;
            int y;

            text = "To Be Continued ! ";
            textLenght = cachedFM().stringWidth(text);
            x = gp.screenWidth/2 - textLenght/2;
            y = gp.screenHeight/2 - (gp.tileSize*3);
            g2.drawString(text, x, y);

            g2.setFont(arial_80B);
            g2.setColor(Color.blue);
            text = "Congratulations!";
            textLenght = cachedFM().stringWidth(text);
            x = gp.screenWidth/2 - textLenght/2;
            y = gp.screenHeight/2 + (gp.tileSize*2);
            g2.drawString(text, x, y);

            gp.gameThread = null;
        }
        else {

            if(gp.gameState == GamePanel.characterState) {

                g2.setFont(arial_40);
                g2.setColor(Color.white);
                //g2.drawString("x "+ gp.player.hasKey, 95, 80);
            }
    } 
}
    /** Trigger an act title card to fade in, hold, and fade out. Called from MapManager after map load. */
    public void showActTitle(String title) {
        if (title == null || title.isBlank()) return;
        actTitleText = title;
        actTitleTimer = ACT_TITLE_TOTAL;
    }

    private void drawActTitle() {
        if (actTitleText == null) return;
        int elapsed = ACT_TITLE_TOTAL - actTitleTimer;
        actTitleTimer--;

        // Compute alpha: fade in â†’ hold â†’ fade out
        float alpha;
        if (elapsed < ACT_TITLE_FADE_IN) {
            alpha = (float) elapsed / ACT_TITLE_FADE_IN;
        } else if (elapsed < ACT_TITLE_FADE_IN + ACT_TITLE_HOLD) {
            alpha = 1f;
        } else {
            alpha = 1f - (float)(elapsed - ACT_TITLE_FADE_IN - ACT_TITLE_HOLD) / ACT_TITLE_FADE_OUT;
        }
        alpha = Math.max(0f, Math.min(1f, alpha));

        g2.setAlpha(alpha);

        int bannerH = 80;
        int bannerY = gp.screenHeight / 2 - bannerH / 2;
        g2.setColor(cachedColor(0, 0, 0, 160));
        g2.fillRect(0, bannerY, gp.screenWidth, bannerH);

        g2.setFont(cachedFont(Font.BOLD | Font.ITALIC, 36F));
        g2.setColor(cachedColor(240, 220, 170));
        int tw = cachedFM().stringWidth(actTitleText);
        int tx = gp.screenWidth / 2 - tw / 2;
        int ty = gp.screenHeight / 2 + 12;
        g2.setColor(cachedColor(0, 0, 0, 180));
        g2.drawString(actTitleText, tx + 2, ty + 2);
        g2.setColor(cachedColor(240, 220, 170));
        g2.drawString(actTitleText, tx, ty);

        g2.setAlpha(1f);

        if (actTitleTimer <= 0) actTitleText = null;
    }

    /** Called once per game-logic update (60 Hz). Advances animation state independently of render FPS.
     *  Must be called from GamePanel.update() so animations run at a fixed rate on weak hardware. */
    public void updateAnimations() {
        animTick++;
        if (usernameNagTimer > 0) usernameNagTimer--;
        updateHpBarJuice();
    }

    /**
     * Watches gp.player.life for a drop and, when one happens, kicks off the flash + shake + resets
     * the trailing damage chunk to the pre-hit value so it can catch down. No hook needed anywhere
 * damage is dealt, this just compares life to what it was last tick, the same way smoothLife
     * already tracks targetLife in drawPlayerLife().
     */
    private void updateHpBarJuice() {
        float life = gp.player.life;
        if (lastSeenLife < 0) lastSeenLife = life; // first tick: nothing to compare against yet
        if (life < lastSeenLife) {
            hpFlashTimer = HP_FLASH_DURATION;
            hpShakeTimer = HP_SHAKE_DURATION;
            hpShakeStrength = HP_SHAKE_STRENGTH;
            // Chunk starts at the OLD (pre-hit) ratio so it visibly sits ahead of the newly-drained
            // main bar, then eases down to meet it, if already mid-catch-up from an earlier hit,
            // don't snap backwards, keep whichever edge is further out.
            float preHitRatio = lastSeenLife / Math.max(1, gp.player.maxLife);
            chunkLife = Math.max(chunkLife, preHitRatio);
        }
        lastSeenLife = life;

        if (hpFlashTimer > 0) hpFlashTimer--;
        if (hpShakeTimer > 0) {
            hpShakeTimer--;
            hpShakeStrength *= 0.85f; // decay so the shake settles instead of stopping abruptly
        } else {
            hpShakeStrength = 0f;
        }
    }

    /**
     * Fast-in, slow-middle, fast-out drain: far from the target it closes the gap quickly, near the
     * target it eases gently, and once it's essentially arrived it speeds back up to snap the last
     * sliver shut instead of crawling forever. The rate blends smoothly between HP_DRAIN_IN_RATE and
 * HP_DRAIN_MID_RATE as a function of distance (no hard threshold switch, an earlier version
     * hard-switched rate at HP_DRAIN_MID_BAND, which produced a visible "kick" right at that distance;
     * this version ramps the rate continuously instead, so there's no single point where the speed
     * jumps). Hand-tuned lerp, matching the rest of the codebase's inline-lerp style instead of
     * pulling in an easing library.
     */
    private static float drainTowards(float current, float target) {
        float diff = target - current;
        // 0 at/beyond HP_DRAIN_MID_BAND away, ramps to 1 as it approaches the target, smoothstep,
        // not a hard cutoff, so the blended rate below has no discontinuity.
        float closeness = 1f - Math.min(1f, Math.abs(diff) / HP_DRAIN_MID_BAND);
        closeness = closeness * closeness * (3f - 2f * closeness); // smoothstep
        float rate = HP_DRAIN_IN_RATE + (HP_DRAIN_MID_RATE - HP_DRAIN_IN_RATE) * closeness;
        float next = current + diff * rate;
        // Snap the last sliver shut so it doesn't asymptotically crawl forever without ever landing.
        return (Math.abs(target - next) < 0.001f) ? target : next;
    }

    /** Green-at-full -> yellow-at-half -> red-at-empty, interpolated between HP_COLOR_STOPS. */
    private static Color hpFullnessColor(float ratio) {
        ratio = Math.max(0f, Math.min(1f, ratio));
        for (int i = 0; i < HP_COLOR_STOPS.length - 1; i++) {
            float[] lo = HP_COLOR_STOPS[i], hi = HP_COLOR_STOPS[i + 1];
            if (ratio <= hi[0]) {
                float t = (ratio - lo[0]) / Math.max(0.0001f, hi[0] - lo[0]);
                int r = (int) (lo[1] + (hi[1] - lo[1]) * t);
                int g = (int) (lo[2] + (hi[2] - lo[2]) * t);
                int b = (int) (lo[3] + (hi[3] - lo[3]) * t);
                return new Color(r, g, b);
            }
        }
        float[] last = HP_COLOR_STOPS[HP_COLOR_STOPS.length - 1];
        return new Color((int) last[1], (int) last[2], (int) last[3]);
    }

    public void drawPlayerLife() {

        float targetLife = (float) gp.player.life / Math.max(1, gp.player.maxLife);
        float targetMana = (float) gp.player.mana / Math.max(1, gp.player.maxMana);
        float targetExp  = (gp.player.nextLevelExp > 0) ? (float) gp.player.exp / gp.player.nextLevelExp : 0;
        if (smoothLife < 0) smoothLife = targetLife;
        if (smoothMana < 0) smoothMana = targetMana;
        if (smoothExp  < 0) smoothExp  = targetExp;
        if (chunkLife  < 0) chunkLife  = targetLife;
        // Main HP bar: fast-in/slow-mid/fast-out (see drainTowards). Mana/XP keep the original flat
        // lerp, only HP got the "juice" treatment per the rework.
        smoothLife = drainTowards(smoothLife, targetLife);
        smoothMana += (targetMana - smoothMana) * 0.08f;
        smoothExp  += (targetExp  - smoothExp)  * 0.08f;
        // Trailing damage chunk: always sits at or ahead of the main bar, catching down to it at its
        // own (slower) rate, reset to the pre-hit ratio in updateHpBarJuice() the instant HP drops.
        chunkLife = Math.max(targetLife, chunkLife + (smoothLife - chunkLife) * HP_CHUNK_RATE);

        Color lifeColor = smoothLife < 0.3f && fastPulse(animTick, 3) > 0.5f ? PixelUi.RED : hpFullnessColor(smoothLife);
        int shake = hpShakeStrength > 0.5f ? (hpShakeTimer / 2 % 2 == 0 ? 1 : -1) : 0;
        hud.life(g2, smoothLife, chunkLife, smoothMana, smoothExp, lifeColor, hpFlashTimer > HP_FLASH_DURATION / 2, shake);
        hud.pockets(g2, gp.gameState != GamePanel.playState);

        if (gp.teleportation) hud.blink(g2, readiness(gp.keyH.teleportCooldown, gp.player.getTeleportCooldownMax()));

        int row = 0;
        if (gp.player.overdriveUnlocked)
            hud.skill(g2, row++, "Overdrive", readiness(gp.player.getOverdriveCooldown(), gp.player.getOverdriveCooldownMax()), cachedColor(255, 150, 90));
        if (gp.player.frostNovaUnlocked)
            hud.skill(g2, row++, "Frost Nova", readiness(gp.player.getFrostNovaCooldown(), gp.player.getFrostNovaCooldownMax()), cachedColor(145, 210, 255));
        if (gp.player.voidSnareUnlocked)
            hud.skill(g2, row++, "Void Snare", readiness(gp.player.getVoidSnareCooldown(), gp.player.getVoidSnareCooldownMax()), cachedColor(178, 148, 255));
        if (gp.player.shockwaveUnlocked)
            hud.skill(g2, row, "Shockwave", readiness(gp.player.getShockwaveCooldown(), gp.player.getShockwaveCooldownMax()), cachedColor(255, 185, 95));
    }

    /** 0 = just used, 1 = ready again. */
    private static float readiness(int cooldown, int max) {
        return max <= 0 || cooldown <= 0 ? 1f : Math.max(0f, 1f - (float) cooldown / max);
    }

    public void drawMessage() {
        int top = 0;
        for (int i = 0; i < message.size(); i++) {
            int count = messageCounter.get(i) + 1;
            messageCounter.set(i, count);
            int duration = messageDuration.get(i), leaving = count - (duration - 40);

            // Slide in over 12 frames, slide back out over the last 40.
            float t = count < 12 ? 1f - count / 12f : leaving > 0 ? Math.min(1f, leaving / 40f) : 0f;
            top += hud.message(g2, message.get(i), messageColor.get(i), messageIcon.get(i), top, t * t);

            if (count > duration) {
                message.remove(i);
                messageCounter.remove(i);
                messageColor.remove(i);
                messageIcon.remove(i);
                messageDuration.remove(i);
                i--;
            }
        }
    }

    /** Clear all pending HUD notification messages (e.g. on New Game start). */
    public void clearMessages() {
        message.clear();
        messageCounter.clear();
        messageColor.clear();
        messageIcon.clear();
        messageDuration.clear();
    }

    /** The health of a boss, at the top of the screen. marks are the parts of it at which something changes. */
    public void drawBossBar(GdxRenderer g2, String name, String says, float life, float trail, Color c, float... marks) { hud.boss(g2, name, says, life, trail, c, marks); }

    /** Names, quest marks and greetings over people. */
    public void drawNpcHints(GdxRenderer g2) { npcHints.draw(g2); }

    /** Small panel under the coins naming the current quest and what to do next. */
    public void drawQuestTracker(GdxRenderer g2, String name, String detail) { hud.quest(g2, name, detail); }

    private int promptBobCounter = 0;

    public void drawInteractionPrompt() {
        Entity target = gp.nearbyInteractable;
        if (target == null) { promptBobCounter = 0; return; }

        String text = "ENTER";
        if (target instanceof object.OBJ_Door door && door.promptText != null) {
            text = door.promptText;
        }

        promptBobCounter++;
        int bob = (int)(fastSin(promptBobCounter, 1) * 3); // gentle bob

        int screenX = target.worldX - gp.getCamWorldX() + gp.player.screenX;
        int screenY = target.worldY - gp.getCamWorldY() + gp.player.screenY;

        int entityW = (target.solidArea.width  > 0) ? target.solidArea.width  : gp.tileSize;
        int entityH = (target.solidArea.height > 0) ? target.solidArea.height : gp.tileSize;
        hud.prompt(g2, text, screenX + target.solidArea.x + entityW / 2, screenY + target.solidArea.y + entityH / 2 + bob);
    }

    /**
 * Decodes/uploads a handful of title-animation frames per call instead of all 130 up front
     * doing them all in the UI constructor made the game freeze ("Not Responding") for several
     * seconds on launch. Cheap to call every draw: once fully loaded it's just a length check.
     */
    private void loadNextTitleAnimFrames() {
        if (titleAnimFrames == null || titleAnimLoadedCount >= TITLE_ANIM_FRAME_COUNT) return;

        int end = Math.min(titleAnimLoadedCount + TITLE_ANIM_LOAD_PER_TICK, TITLE_ANIM_FRAME_COUNT);
        for (int i = titleAnimLoadedCount; i < end; i++) {
            Sprite sprite = ResourceCache.loadImageIfPresent(String.format(TITLE_ANIM_DIR, i));
            if (sprite == null) { titleAnimFrames = null; return; } // extraction missing: fall back
            titleAnimFrames[i] = sprite;
        }
        titleAnimLoadedCount = end;
    }

    public void drawTitleScreen() {

        boolean live = gp.titleScene.isLive(); // the world is already drawn behind us
        if (!live) loadNextTitleAnimFrames();

        if (live) {
            // nothing to paint
        } else if (titleAnimLoadedCount > 0) {
            int frame = (animTick / TITLE_ANIM_TICKS_PER_FRAME) % titleAnimLoadedCount;
            Sprite sprite = titleAnimFrames[frame];
            if (sprite != null) g2.drawImage(sprite, 0, 0, gp.screenWidth, gp.screenHeight);
        } else if (titleBackground != null) {
            g2.drawImage(titleBackground, 0, 0);
        } else {
            g2.setColor(cachedColor(0, 0, 0));
            g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
        }

        if (titleScreenState == 0) {
            title.draw(g2, this, animTick);
        }
        else if ( titleScreenState == 1) {

            int panelW = 500, panelH = 420;
            int px = (gp.screenWidth - panelW) / 2;
            int py = (gp.screenHeight - panelH) / 2;

            drawSubWindow(px, py, panelW, panelH);

            g2.setFont(cachedFont(Font.PLAIN, 32F));
            g2.setColor(WOOD.gold());
            String text = "Choose Your Class";
            int tw = cachedFM().stringWidth(text);
            g2.drawString(text, px + (panelW - tw) / 2, py + 48);

            drawRule(px + 30, py + 62, panelW - 60);

            // Class options, labels come from classMenu() (declared once); the desc/color
            // presentation stays here, keyed by row index. Item 3 is the "Back" row.
            java.util.List<MenuItem> classItems = classMenu().items();
            String[] classes = {classItems.get(0).label, classItems.get(1).label, classItems.get(2).label};
            String[] descs = {"High HP, Strong defense", "Fast attacks, High crit", "Powerful magic, High mana"};
            Color[] classColors = { SKILL_TREE_BRANCH_COLORS[0], SKILL_TREE_BRANCH_COLORS[1], SKILL_TREE_BRANCH_COLORS[2] };

            int optY = py + 85;
            int optW = panelW - 60;
            int optH = 60;
            int optX = px + 30;

            // Record button rects so the mouse hover/click hit-test (MouseHandler) matches exactly
            // what we draw here, the Menu owns hit-testing for this custom-styled screen too.
            classMenu().beginRects();

            for (int i = 0; i < 3; i++) {
                int oy = optY + i * (optH + 14);
                boolean sel = (commandNum == i);
                classMenu().recordRect(optX, oy, optW, optH);

                drawButton(optX, oy, optW, optH, sel);

                g2.setColor(classColors[i]);
                g2.fillRect(optX + 12, oy + 12, 6, optH - 24);

                g2.setFont(cachedFont(Font.PLAIN, 32F));
                g2.setColor(sel ? Color.WHITE : WOOD.dim());
                g2.drawString(classes[i], optX + 30, oy + 30);

                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(sel ? WOOD.text() : WOOD.dim());
                g2.drawString(descs[i], optX + 30, oy + 51);
            }

            int backY = optY + 3 * (optH + 14) + 10;
            boolean backSel = (commandNum == 3);
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            text = "Back";
            tw = cachedFM().stringWidth(text);
            Color backCol = backSel ? WOOD.gold() : WOOD.dim();
            g2.setColor(backCol);
            // Selection arrow instead of a leading "\u2190": see drawSelectionArrow's doc for why.
            if (backSel && hasSelectionArrow()) {
                int ascent = cachedFM().getAscent();
                int peak = selectionArrowPeakSize(ascent);
                int gap = 6;
                int totalW = peak + gap + tw;
                int startX = px + (panelW - totalW) / 2;
                drawSelectionArrow(g2, startX + peak / 2, backY, ascent, backCol);
                g2.drawString(text, startX + peak + gap, backY);
            } else {
                g2.drawString(text, px + (panelW - tw) / 2, backY);
            }
            // Back hitbox spans the panel width, centered on the text baseline (matches its click area).
            classMenu().recordRect(optX, backY - 20, optW, 30);

            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.dim());
            String hint = "W/S: Choose   Enter: Select";
            int hw = cachedFM().stringWidth(hint);
            g2.drawString(hint, px + (panelW - hw) / 2, py + panelH - 15);
        }
        else if ( titleScreenState == 2 ) {

            int panelW = 560, panelH = 480;
            int px = (gp.screenWidth - panelW) / 2;
            int py = (gp.screenHeight - panelH) / 2;

            drawSubWindow(px, py, panelW, panelH);

            g2.setFont(cachedFont(Font.PLAIN, 32F));
            g2.setColor(WOOD.gold());
            String text = "Update Log  " + Config.getVersionString();
            int tw = cachedFM().stringWidth(text);
            g2.drawString(text, px + (panelW - tw) / 2, py + 42);

            drawRule(px + 40, py + 55, panelW - 80);

            String[] entries = {
                "New map system with TMX loading",
                "Combat: Dodge roll, 3-hit combos",
                "New enemy: Skeleton Archer",
                "Level-up stat selection screen",
                "Breakable pots with random loot",
                "Quest tracking system",
                "Teleport ability with particles",
                "Floating damage numbers",
                "Screen shake & hit flash FX"
            };

            int entryY = py + 78;
            int entryX = px + 40;

            for (int i = 0; i < entries.length; i++) {
                int ey = entryY + i * 34;
                if (ey > py + panelH - 70) break; // don't overflow

                g2.setColor(WOOD.gold());
                g2.fillRect(entryX, ey - 10, 6, 6);
                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(WOOD.text());
                g2.drawString(entries[i], entryX + 20, ey);
            }

            int ctrlY = py + panelH - 80;
            drawButton(px + 25, ctrlY, panelW - 50, 40, false);
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.dim());
            String keys = "WASD Move   Enter Attack   Space Blink   Shift Roll";
            g2.drawString(keys, px + (panelW - cachedFM().stringWidth(keys)) / 2, ctrlY + 25);

            boolean backSel = (commandNum == 0);
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            text = "Back";
            tw = cachedFM().stringWidth(text);
            int backTextY = py + panelH - 18;
            Color updateBackCol = backSel ? WOOD.gold() : WOOD.dim();
            g2.setColor(updateBackCol);
            // Selection arrow instead of a leading "\u2190": see drawSelectionArrow's doc for why.
            if (backSel && hasSelectionArrow()) {
                int ascent = cachedFM().getAscent();
                int peak = selectionArrowPeakSize(ascent);
                int gap = 6;
                int totalW = peak + gap + tw;
                int startX = px + (panelW - totalW) / 2;
                drawSelectionArrow(g2, startX + peak / 2, backTextY, ascent, updateBackCol);
                g2.drawString(text, startX + peak + gap, backTextY);
            } else {
                g2.drawString(text, px + (panelW - tw) / 2, backTextY);
            }
        }
        else if (titleScreenState == 3) {
            drawMultiplayerBrowser();
        }
        else if (titleScreenState == 4) {
            drawMultiplayerInput();
        }
        else if (titleScreenState == 5) {
            drawFriendsList();
        }
        else if (titleScreenState == 6) {
            drawJoinGameScreen();
        }
    }
    // MULTIPLAYER BROWSER (titleScreenState 3)
    private void drawMultiplayerBrowser() {
        int panelW = 560, panelH = 480;
        int px = (gp.screenWidth - panelW) / 2;
        int py = (gp.screenHeight - panelH) / 2;

        drawSubWindow(px, py, panelW, panelH);

        g2.setFont(cachedFont(Font.PLAIN, 32F));
        g2.setColor(WOOD.gold());
        String text = "MULTIPLAYER";
        int tw = cachedFM().stringWidth(text);
        g2.drawString(text, px + (panelW - tw) / 2, py + 44);

        drawRule(px + 30, py + 58, panelW - 60);

        ArrayList<String[]> servers = gp.serverList.getServers();
        int listStartY = py + 78;
        int entryH = 48;
        int entryW = panelW - 60;
        int entryX = px + 30;
        int maxVisible = 5;
        int scrollOffset = Math.max(0, mpServerSelection - maxVisible + 1);
        if (mpServerSelection >= servers.size()) scrollOffset = 0; // cursor on menu items

        if (servers.isEmpty()) {
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.dim());
            String empty = "No saved servers. Add one below!";
            int ew = cachedFM().stringWidth(empty);
            g2.drawString(empty, px + (panelW - ew) / 2, listStartY + 30);
        } else {
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.dim());
            g2.drawString("SAVED SERVERS", entryX, listStartY - 6);

            for (int i = scrollOffset; i < Math.min(servers.size(), scrollOffset + maxVisible); i++) {
                String[] srv = servers.get(i);
                int ey = listStartY + (i - scrollOffset) * (entryH + 6);
                boolean sel = (mpServerSelection == i);

                drawButton(entryX, ey, entryW, entryH, sel);

                // Server name
                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(sel ? Color.WHITE : WOOD.dim());
                g2.drawString(srv[0], entryX + 16, ey + 22);

                // IP:port
                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(sel ? WOOD.text() : WOOD.dim());
                g2.drawString(srv[1] + ":" + srv[2], entryX + 16, ey + 40);

                g2.setColor(cachedColor(80, 200, 100, sel ? 200 : 100));
                g2.fillRect(entryX + entryW - 20, ey + entryH / 2 - 4, 8, 8);
            }
        }

        int menuStartY = listStartY + Math.min(servers.size(), maxVisible) * (entryH + 6) + 20;
        if (servers.isEmpty()) menuStartY = listStartY + 60;

        String[] options = {"ADD SERVER", "DIRECT CONNECT", "BACK"};
        int optH = 38;
        int optW = panelW - 100;
        int optX = px + 50;

        for (int i = 0; i < options.length; i++) {
            int idx = servers.size() + i;
            int oy = menuStartY + i * (optH + 8);
            boolean sel = (mpServerSelection == idx);

            drawButton(optX, oy, optW, optH, sel);

            g2.setFont(cachedFont(Font.PLAIN, 16F));
            text = options[i];
            tw = cachedFM().stringWidth(text);
            g2.setColor(sel ? WOOD.gold() : WOOD.dim());
            g2.drawString(text, optX + (optW - tw) / 2, oy + optH / 2 + 6);
        }

        if (gp.mpClient != null && !gp.mpClient.connectionStatus.isEmpty()) {
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.gold());
            String status = gp.mpClient.connectionStatus;
            int sw = cachedFM().stringWidth(status);
            g2.drawString(status, px + (panelW - sw) / 2, py + panelH - 42);
        }

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.dim());
        String hint = onAndroid()
            ? "Tap a server to select, tap again to connect"
            : "Enter: Connect   Delete: Remove   Esc: Back";
        int hw = cachedFM().stringWidth(hint);
        g2.drawString(hint, px + (panelW - hw) / 2, py + panelH - 16);
    }

    private static boolean onAndroid() {
        return com.badlogic.gdx.Gdx.app != null
            && com.badlogic.gdx.Gdx.app.getType() == com.badlogic.gdx.Application.ApplicationType.Android;
    }

    // MULTIPLAYER INPUT SCREEN (titleScreenState 4)
    private void drawMultiplayerInput() {
        int panelW = 480, panelH = 350;
        int px = (gp.screenWidth - panelW) / 2;
        int py = (gp.screenHeight - panelH) / 2;

        drawSubWindow(px, py, panelW, panelH);

        g2.setFont(cachedFont(Font.PLAIN, 32F));
        g2.setColor(WOOD.gold());
        String title = mpAddMode ? "ADD SERVER" : "DIRECT CONNECT";
        int ttw = cachedFM().stringWidth(title);
        g2.drawString(title, px + (panelW - ttw) / 2, py + 36);

        drawRule(px + 30, py + 44, panelW - 60);

        String[] labels;
        String[] values;
        if (mpAddMode) {
            labels = new String[]{"Name:", "IP Address:", "Port:"};
            values = new String[]{mpServerName, mpServerIP, mpServerPort};
        } else {
            labels = new String[]{"IP Address:", "Port:"};
            values = new String[]{mpServerIP, mpServerPort};
        }

        int fieldX = px + 40;
        int fieldW = panelW - 80;
        int fieldH = 36;
        int fieldStartY = py + 72;

        for (int i = 0; i < labels.length; i++) {
            int fy = fieldStartY + i * (fieldH + 28);
            boolean active = (mpInputField == i);

            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(active ? WOOD.gold() : WOOD.dim());
            g2.drawString(labels[i], fieldX, fy - 6);

            drawButton(fieldX, fy, fieldW, fieldH, active);

            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(Color.WHITE);
            String displayText = values[i];
            if (active) {
                boolean cursorVisible = (animTick / 20) % 2 == 0;
                displayText = values[i] + (cursorVisible ? "|" : "");
            }
            g2.drawString(displayText, fieldX + 10, fy + fieldH / 2 + 6);
        }

        int btnY = fieldStartY + labels.length * (fieldH + 28) + 10;
        String[] buttons;
        if (mpAddMode) {
            buttons = new String[]{"SAVE & CONNECT", "SAVE", "CANCEL"};
        } else {
            buttons = new String[]{"CONNECT", "CANCEL"};
        }

        int btnH = 36;
        int btnW = (panelW - 80 - (buttons.length - 1) * 12) / buttons.length;

        for (int i = 0; i < buttons.length; i++) {
            int bx = fieldX + i * (btnW + 12);
            int fieldCount = mpAddMode ? 3 : 2;
            boolean sel = (mpInputField == fieldCount + i);

            drawButton(bx, btnY, btnW, btnH, sel);

            g2.setFont(cachedFont(Font.PLAIN, 16F));
            String bText = buttons[i];
            int btw = cachedFM().stringWidth(bText);
            g2.setColor(sel ? WOOD.gold() : WOOD.dim());
            g2.drawString(bText, bx + (btnW - btw) / 2, btnY + btnH / 2 + 5);
        }

        // Connection status (shown after a failed connect attempt)
        if (gp.mpClient != null && !gp.mpClient.connectionStatus.isEmpty()) {
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            String cs = gp.mpClient.connectionStatus;
            boolean isError = cs.contains("taken") || cs.contains("banned") || cs.contains("failed")
                    || cs.contains("timed") || cs.contains("full");
            g2.setColor(isError ? cachedColor(255, 110, 100, 220) : cachedColor(120, 210, 140, 220));
            int csw = cachedFM().stringWidth(cs);
            // Wrap to panel width if too long
            if (csw > panelW - 60) cs = cs.substring(0, Math.min(cs.length(), 48)) + "..";
            csw = cachedFM().stringWidth(cs);
            g2.drawString(cs, px + (panelW - csw) / 2, py + panelH - 36);
        }

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.dim());
        String hint = "Tab: Next field   Enter: Select   Esc: Back";
        int hw = cachedFM().stringWidth(hint);
        g2.drawString(hint, px + (panelW - hw) / 2, py + panelH - 16);
    }

    public void drawPauseScreen() {

        if (pauseAlpha < 1f) pauseAlpha += 0.06f;
        if (pauseAlpha > 1f) pauseAlpha = 1f;

        g2.setColor(cachedColor(8, 8, 15, (int)(160 * pauseAlpha)));
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);

        // Framed nine-slice panel, faded in with pauseAlpha (setAlpha is multiplied by drawImage).
        int frameInset = gp.tileSize * 3;
        float prevAlpha = g2.getAlpha();
        g2.setAlpha(prevAlpha * pauseAlpha);
        drawPanel(frameInset, gp.tileSize * 2, gp.screenWidth - frameInset * 2,
                gp.screenHeight - gp.tileSize * 4, THEME_PAUSE);
        g2.setAlpha(prevAlpha);

        float breathe = fastPulse(animTick, 1);
        g2.setFont(cachedFont(Font.BOLD, 72F));
        String text = "PAUSED";
        int x = getXforCenteredText(text);
        int y = gp.screenHeight / 2 - gp.tileSize;

        g2.setColor(cachedColor(0, 0, 0, (int)(180 * pauseAlpha)));
        g2.drawString(text, x + 3, y + 3);
        int textAlpha = (int)((180 + 75 * breathe) * pauseAlpha);
        g2.setColor(cachedColor(220, 210, 190, Math.min(255, textAlpha)));
        g2.drawString(text, x, y);

        int lineW = gp.tileSize * 4;
        int lineY = y + 14;
        g2.setColor(cachedColor(180, 140, 60, (int)(80 * pauseAlpha)));
        g2.setStroke(STROKE_2);
        g2.drawLine(x - lineW - 20, lineY, x - 20, lineY);
        int textW = cachedFM().stringWidth(text);
        g2.drawLine(x + textW + 20, lineY, x + textW + lineW + 20, lineY);

        g2.setFont(cachedFont(Font.PLAIN, 20F));
        int statsY = y + gp.tileSize + 20;
        String[] quickStats = {
            "Level " + gp.player.level,
            "HP " + gp.player.life + "/" + gp.player.maxLife,
            "Mana " + gp.player.mana + "/" + gp.player.maxMana
        };
        int totalW = 0;
        int gap = gp.tileSize;
        for (String s : quickStats) {
            totalW += cachedFM().stringWidth(s);
        }
        totalW += gap * (quickStats.length - 1);
        int sx = gp.screenWidth / 2 - totalW / 2;
        Color[] statColors = { LVL_BADGE, HP_BAR_FILL, MP_BAR_FILL };
        for (int i = 0; i < quickStats.length; i++) {
            g2.setColor(cachedColor(statColors[i].getRed(), statColors[i].getGreen(),
                    statColors[i].getBlue(), (int)(180 * pauseAlpha)));
            g2.drawString(quickStats[i], sx, statsY);
            sx += cachedFM().stringWidth(quickStats[i]) + gap;
        }

        int menuW = Math.min(360, gp.screenWidth - frameInset * 2 - 60);
        int menuX = gp.screenWidth / 2 - menuW / 2;
        int menuY = statsY + 30;
        Menu pm = pauseMenu();
        pm.setSelected(pauseSelection);
        pm.drawItems(this, g2, menuX, menuY, menuW, pm.size() * 54 + 20);

        if (!pauseBleStatusMessage.isEmpty()) {
            g2.setFont(cachedFont(Font.PLAIN, 14F));
            g2.setColor(cachedColor(230, 200, 140, (int)(220 * pauseAlpha)));
            int msgW = cachedFM().stringWidth(pauseBleStatusMessage);
            g2.drawString(pauseBleStatusMessage, gp.screenWidth / 2 - msgW / 2,
                    menuY + pm.size() * 54 + 30);
        }

        g2.setFont(cachedFont(Font.PLAIN, 14F));
        g2.setColor(cachedColor(150, 145, 130, (int)(120 * pauseAlpha)));
        String hint = "[W/S] Navigate   [Enter] Select   [P/Esc] Resume";
        int hx = getXforCenteredText(hint);
        g2.drawString(hint, hx, gp.screenHeight - gp.tileSize);
    }

    /** Selection index into pauseMenu(), separate from commandNum since pause isn't a titleScreenState. */
    public int pauseSelection = 0;

    private final HashMap<String, Sprite> portraitCache = new HashMap<>();
    private Sprite portraitOf(Entity who) {
        Sprite painted = getPortrait(who.portraitPath);
        return painted != null ? painted : npcHints.face(who);
    }

    private Sprite getPortrait(String path) {
        if (path == null) return null;
        if (portraitCache.containsKey(path)) {
            return portraitCache.get(path);
        }
        Sprite img = ResourceCache.loadScaledImageIfPresent(path, 96, 96);
        portraitCache.put(path, img);
        return img;
    }

    /**
     * Word-wrap text to fit within maxWidth pixels using the given font. Respects existing \n as hard breaks.
     *
 * OPTIMIZATION: scans the input string in a single pass, no split("\n") or split(" ")
     * allocations. Reuses a single StringBuilder for the current line and computes word width
     * once per word using fm.stringWidth on a substring view. This makes wrapping ~3x cheaper
     * for typical dialogue lines on weak hardware.
     */
    private final StringBuilder wrapBuilder = new StringBuilder(256);
    private java.util.List<String> wrapText(String text, Font font, int maxWidth) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (text == null || text.isEmpty()) { lines.add(""); return lines; }
        FontMetrics fm = cachedFM(font);
        int n = text.length();
        int i = 0;
        wrapBuilder.setLength(0);
        while (i < n) {
            // Hard break on '\n'
            char c = text.charAt(i);
            if (c == '\n') {
                lines.add(wrapBuilder.toString());
                wrapBuilder.setLength(0);
                i++;
                continue;
            }
            // Locate end of current word (no spaces, no newlines)
            int wordStart = i;
            while (i < n) {
                char wc = text.charAt(i);
                if (wc == ' ' || wc == '\n') break;
                i++;
            }
            String word = text.substring(wordStart, i);

            if (wrapBuilder.length() == 0) {
                // First word on the line, always fits (even if technically too wide)
                wrapBuilder.append(word);
            } else {
                // Check whether "<current> <word>" fits without building a new String
                int candidateWidth = fm.stringWidth(wrapBuilder.toString()) + fm.charWidth(' ') + fm.stringWidth(word);
                if (candidateWidth > maxWidth) {
                    lines.add(wrapBuilder.toString());
                    wrapBuilder.setLength(0);
                    wrapBuilder.append(word);
                } else {
                    wrapBuilder.append(' ').append(word);
                }
            }
            // Skip a single trailing space (collapse consecutive spaces to one)
            if (i < n && text.charAt(i) == ' ') i++;
        }
        if (wrapBuilder.length() > 0) lines.add(wrapBuilder.toString());
        if (lines.isEmpty()) lines.add("");
        return lines;
    }

    /**
     * Returns the cached wrapped lines for {@code text}, recomputing only if any of
     * (text, font, maxWidth) has changed since the last call. The returned list is owned by
 * the cache, do not mutate.
     */
    private java.util.List<String> wrapTextCached(String text, Font font, int maxWidth) {
        if (maxWidth == dialogueWrapKeyWidth
                && font == dialogueWrapKeyFont
                && text != null && text.equals(dialogueWrapKeyText)) {
            return dialogueWrapCache;
        }
        // Recompute and copy into the persistent cache list
        java.util.List<String> fresh = wrapText(text, font, maxWidth);
        dialogueWrapCache.clear();
        dialogueWrapCache.addAll(fresh);
        dialogueWrapKeyText  = text;
        dialogueWrapKeyWidth = maxWidth;
        dialogueWrapKeyFont  = font;
        return dialogueWrapCache;
    }

    /**
     * Called from {@link main.GamePanel#update()} at 60 UPS.
     * Handles all dialogue state mutations: typewriter tick, Enter input, gameState transitions.
     * Keeping mutations here (not in the draw path) means dialogue speed is always 60 chars/sec
     * regardless of FPS, and the EDT is never starved by rapid wrapText() calls.
     */
    public void updateDialogueState() {
        if (npc == null) return;

        String[][] dlgSets = npc.ensureDialogues();
        String fullLine = (npc.dialogueSet < dlgSets.length
                           && npc.dialogueIndex < dlgSets[npc.dialogueSet].length)
                           ? dlgSets[npc.dialogueSet][npc.dialogueIndex]
                           : null;
        int fullLineLen = (fullLine != null) ? fullLine.length() : 0;

        if (fullLine != null) {
            // Typewriter: one char per update tick (60 UPS = ~60 chars/sec, FPS-independent).
            if (charIndex < fullLineLen) {
                if (charIndex == 0) gp.startDialogueTyping();
                dialogueBuilder.append(fullLine.charAt(charIndex));
                charIndex++;
                if (charIndex >= fullLineLen) gp.stopDialogueTyping();
            }
            // When typing is complete, reuse the original String object so that
            // wrapTextCached()'s reference-equality fast-path fires on every draw frame.
            currentDialogue = (charIndex < fullLineLen) ? dialogueBuilder.toString() : fullLine;

            if (gp.keyH.enterPressed) {
                if (charIndex < fullLineLen) {
                    // Typewriter still running, complete the line instantly, don't advance yet
                    charIndex = fullLineLen;
                    currentDialogue = fullLine;
                    dialogueBuilder.setLength(0);
                    gp.keyH.enterPressed = false;
                    gp.stopDialogueTyping();
                } else {
                    // Line already complete, advance to next
                    charIndex = 0;
                    combinedText = "";
                    dialogueBuilder.setLength(0);
                    gp.stopDialogueTyping();

                    if (gp.gameState == GamePanel.dialogueState || gp.gameState == GamePanel.cutsceneState) {
                        // Choice confirmation: if choices are showing, apply the selected choice
                        if (npc.dialogueChoices != null && npc.dialogueChoices.length > 0) {
                            if ("ending".equals(npc.choiceResultKey)) {
                                gp.endingChosen = npc.selectedChoice + 1;
                            }
                            if (npc.choiceNextSet != null && npc.selectedChoice < npc.choiceNextSet.length) {
                                npc.dialogueSet = npc.choiceNextSet[npc.selectedChoice];
                                npc.dialogueIndex = 0;
                            } else {
                                npc.dialogueIndex++;
                            }
                            npc.dialogueChoices = null;
                            npc.selectedChoice = 0;
                        } else {
                            npc.dialogueIndex++;
                        }
                        gp.keyH.enterPressed = false;
                    }
                }
            }
        } else {
            // End of dialogue
            // If the active state marks this NPC as met, record it so intro won't show again
            if (npc instanceof entity.NPC_Generic) {
                entity.NPC_Generic gNpc = (entity.NPC_Generic) npc;
                if (gNpc.activeState != null && gNpc.activeState.marksNpcMet
                        && gNpc.objectId != null && !gNpc.objectId.isBlank()) {
                    gp.metNPCs.add(gNpc.objectId);
                }
            }
            // Shop NPCs: keep the greeting line on screen (see openShopPrompt/drawShopPrompt) instead
            // of clearing it, must capture it before currentDialogue is wiped below.
            boolean isShopNpc = npc instanceof entity.NPC_Generic gn0 && gn0.shopItems != null && !gn0.shopItems.isEmpty();
            String heldGreeting = isShopNpc ? currentDialogue : null;

            npc.endDialogueActivity();
            npc.dialogueIndex = 0;
            dialogueBuilder.setLength(0);
            currentDialogue = "";
            gp.stopDialogueTyping();

            if (gp.gameState == GamePanel.dialogueState) {
                // Shop NPCs: the greeting line just finished, offer an "Enter Shop" prompt
                // (attached to the SAME dialogue box, which stays visible with the held line)
                // instead of dropping straight back into play. Deliberately skip the camera
                // zoom-out/un-pan/bar-retract below for this case: the box doesn't move or go
                // away, so retracting the cinematic framing right now reads as a jarring snap
                // rather than a real scene change, closeShop() eases it back out later instead.
                if (isShopNpc) {
                    openShopPrompt((entity.NPC_Generic) npc, heldGreeting);
                } else {
                    // Ease the dialogue camera back to neutral (zoom out, un-pan, retract bars).
                    gp.dlgZoomTarget = 1f;
                    gp.dlgPanTargetX = 0f;
                    gp.dlgPanTargetY = 0f;
                    gp.dlgBarsTarget = 0f;
                    gp.gameState = GamePanel.playState;
                }
            }
            if (gp.gameState == GamePanel.cutsceneState) {
                gp.csManager.scenePhase++;
                npc = null;
            }
        }
    }

    public void drawDialogueScreen() {

        if (npc == null) return;

        // All state mutations (typewriter tick, Enter handling, gameState changes) happen in
        // updateDialogueState() at 60 UPS. drawDialogueScreen() is read-only, it only draws.
        String[][] dlgSets = npc.ensureDialogues();
        String fullLine    = (npc.dialogueSet < dlgSets.length
                              && npc.dialogueIndex < dlgSets[npc.dialogueSet].length)
                              ? dlgSets[npc.dialogueSet][npc.dialogueIndex]
                              : null;
        // End-of-dialogue transitions are already handled in updateDialogueState;
        // if fullLine is null here the state change is scheduled, skip drawing.
        if (fullLine == null) return;

        dialogueBox.draw(g2, npc.name, portraitOf(npc), fullLine, Math.min(charIndex, fullLine.length()),
                npc.dialogueChoices, npc.selectedChoice, 0f, animTick);
    }

    /** Index of the answer under the mouse, or -1. */
    public int dialogueAnswerAt(int px, int py) { return dialogueBox.answerAt(px, py); }

    public int journalScroll = 0;
    public int journalSelectedIndex = 0;

    public void drawJournalScreen() {

        data.MemoryJournal journal = gp.memoryJournal;
        if (journal == null) return;

        g2.setColor(cachedColor(15, 10, 5, 230));
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);

        g2.setFont(cachedFont(Font.BOLD, 32F));
        g2.setColor(WOOD.gold());
        String title = "Memory Journal";
        g2.drawString(title, getXforCenteredText(title), 50);

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.dim());
        String counter = journal.getCount() + " / " + journal.getTotal() + " Memories";
        g2.drawString(counter, getXforCenteredText(counter), 78);

        java.util.List<data.MemoryJournal.MemoryFragment> allFragments = journal.getAllSorted();
        if (allFragments.isEmpty()) {
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.dim());
            String emptyMsg = "No memories collected yet...";
            g2.drawString(emptyMsg, getXforCenteredText(emptyMsg), gp.screenHeight / 2);
            return;
        }

        int panelX = gp.tileSize;
        int panelY = 100;
        int panelW = gp.screenWidth / 3;
        int panelH = gp.screenHeight - 140;
        drawSubWindow(panelX, panelY, panelW, panelH, THEME_JOURNAL);

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        int listX = panelX + 20;
        int listY = panelY + 30;
        int lineH = 28;

        int maxVisible = (panelH - 40) / lineH;
        if (journalSelectedIndex < journalScroll) journalScroll = journalSelectedIndex;
        if (journalSelectedIndex >= journalScroll + maxVisible) journalScroll = journalSelectedIndex - maxVisible + 1;

        for (int i = journalScroll; i < allFragments.size() && i < journalScroll + maxVisible; i++) {
            data.MemoryJournal.MemoryFragment f = allFragments.get(i);

            if (i == journalSelectedIndex) {
                g2.setColor(WOOD.gold());
                g2.fillTriangle(gfx.GdxRenderer.TriangleDir.RIGHT, listX - 14, listY - 10, 8, 12);
            }

            if (f.collected) {
                g2.setColor(i == journalSelectedIndex ? WOOD.gold() : WOOD.text());
                g2.drawString(f.name, listX, listY);
            } else {
                g2.setColor(WOOD.dim());
                g2.drawString("??? (" + f.source.replace('_', ' ') + ")", listX, listY);
            }
            listY += lineH;
        }

        int rightX = panelX + panelW + gp.tileSize / 2;
        int rightY = panelY;
        int rightW = gp.screenWidth - rightX - gp.tileSize;
        int rightH = panelH;
        drawSubWindow(rightX, rightY, rightW, rightH, THEME_JOURNAL);

        if (journalSelectedIndex >= 0 && journalSelectedIndex < allFragments.size()) {
            data.MemoryJournal.MemoryFragment selected = allFragments.get(journalSelectedIndex);

            if (selected.collected && selected.text != null) {
                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(WOOD.gold());
                g2.drawString(selected.name, rightX + 20, rightY + 35);

                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(WOOD.dim());
                g2.drawString("Source: " + selected.source, rightX + 20, rightY + 55);

                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(WOOD.text());
                int textY = rightY + 85;
                for (String line : selected.text) {
                    if (line == null) continue;
                    g2.drawString(line, rightX + 20, textY);
                    textY += 28;
                }
            } else {
                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(WOOD.dim());
                g2.drawString("This memory has not been found yet.", rightX + 20, rightY + 60);
            }
        }

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.dim());
        g2.drawString("W/S: Choose   J: Close", panelX + 20, gp.screenHeight - 20);
    }

    /**
 * The Game Over menu (Retry / Quit). Actions live here, the single source of truth, so
     * KeyHandler just calls {@code gameOverMenu().activate()} instead of an index switch, and the
     * draw code reads the labels from {@code items()}. Built once, then reused.
     */
    public Menu gameOverMenu() {
        if (gameOverMenu == null) {
            gameOverMenu = Menu.of(null, THEME_PAUSE)
                .onNavigate(() -> gp.playSE(audio.SFX.MENU_SELECT))
                .button("Retry", () -> {
                    // resetGame(false) repositions the player at retrySpawnCol/Row (see MapManager).
                    gp.resetGame(false);
                    gp.gameState = gp.playState;
                    gp.playMusic(audio.SFX.MAIN_THEME);
                })
                .button("Quit", () -> {
                    gp.ui.titleScreenState = 0;
                    gp.ui.commandNum = 0;
                    gp.stopMusic();
                    gp.resetGame(true);
                    gp.gameState = GamePanel.titleState;
                });
        }
        return gameOverMenu;
    }

    public void drawGameOverScreen() {

        if (gameOverAlpha < 1f) gameOverAlpha += 0.02f;
        if (gameOverAlpha > 1f) gameOverAlpha = 1f;

        float a = gameOverAlpha;

        g2.setColor(cachedColor(12, 10, 14, (int)(210 * a)));
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);

        int vigAlpha = (int)(120 * a);
        for (int i = 0; i < 5; i++) {
            int va = Math.max(0, vigAlpha - i * 22);
            g2.setColor(cachedColor(0, 0, 0, va));
            int band = gp.tileSize / 2 * (5 - i);
            g2.fillRect(0, 0, gp.screenWidth, band);
            g2.fillRect(0, gp.screenHeight - band, gp.screenWidth, band);
            g2.fillRect(0, 0, band, gp.screenHeight);
            g2.fillRect(gp.screenWidth - band, 0, band, gp.screenHeight);
        }

        float linePulse = fastPulse(animTick, 1);
        int lineAlpha = (int)((40 + 30 * linePulse) * a);
        int lineY = gp.screenHeight / 2 - gp.tileSize;
        int lineMargin = gp.tileSize * 3;
        g2.setColor(cachedColor(180, 120, 80, lineAlpha));
        g2.setStroke(STROKE_1);
        g2.drawLine(lineMargin, lineY, gp.screenWidth - lineMargin, lineY);

        int x;
        int y;
        String text;

        float titlePulse = fastPulse(animTick, 1);

        g2.setFont(cachedFont(Font.BOLD, 84f));
        text = "YOU DIED";
        x = getXforCenteredText(text);
        y = gp.screenHeight / 2 - gp.tileSize * 2;

        g2.setColor(cachedColor(20, 15, 10, (int)(180 * a)));
        g2.drawString(text, x + 3, y + 3);
        int glowR = (int)(160 + 40 * titlePulse);
        int glowG = (int)(110 + 25 * titlePulse);
        int glowB = (int)(60 + 15 * titlePulse);
        g2.setColor(cachedColor(glowR, glowG, glowB, (int)(80 * a)));
        g2.drawString(text, x + 1, y + 1);
        int mainR = (int)(200 + 30 * titlePulse);
        int mainG = (int)(170 + 20 * titlePulse);
        g2.setColor(cachedColor(Math.min(255, mainR), Math.min(255, mainG), 130, (int)(255 * a)));
        g2.drawString(text, x, y);

        g2.setFont(cachedFont(Font.PLAIN, 20f));
        g2.setColor(cachedColor(140, 125, 110, (int)(160 * a)));
        String sub = "The echoes fade into silence...";
        int subX = getXforCenteredText(sub);
        g2.drawString(sub, subX, y + 48);

        int line2Y = y + 70;
        g2.setColor(cachedColor(180, 120, 80, (int)(30 * a)));
        g2.drawLine(lineMargin, line2Y, gp.screenWidth - lineMargin, line2Y);

        g2.setFont(cachedFont(Font.PLAIN, 32f));
        java.util.List<MenuItem> opts = gameOverMenu().items();
        int buttonW = gp.tileSize * 5;
        int buttonH = (int)(gp.tileSize * 0.9);
        int buttonX = gp.screenWidth / 2 - buttonW / 2;
        y = line2Y + gp.tileSize;

        gameOverMenu().beginRects();

        for (int i = 0; i < opts.size(); i++) {
            text = opts.get(i).label;
            int btnY = y + i * (buttonH + 20);
            int rectY = btnY - buttonH + 16;
            gameOverMenu().recordRect(buttonX, rectY, buttonW, buttonH);
            boolean sel = (commandNum == i);

            g2.setAlpha(a);
            drawButton(buttonX, rectY, buttonW, buttonH, sel);
            g2.setAlpha(1f);
            Color label = sel ? WOOD.gold() : WOOD.dim();
            g2.setColor(cachedColor(label.getRed(), label.getGreen(), label.getBlue(), (int) (255 * a)));

            int txtX = getXforCenteredText(text);
            g2.drawString(text, txtX, btnY);
        }
    }
    public void drawOptionsScreen() {

        g2.setColor(Color.white);
        g2.setFont(cachedFont(Font.PLAIN, 32F));

        // SUB WINDOW, centered at any resolution
        int frameWidth  = Math.min(520, (int)(gp.screenWidth * 0.42f));
        int frameHeight = Math.min(660, (int)(gp.screenHeight * 0.92f));
        int frameX = (gp.screenWidth  - frameWidth)  / 2;
        int frameY = (gp.screenHeight - frameHeight) / 2;
        drawSubWindow(frameX, frameY, frameWidth, frameHeight, THEME_OPTIONS);

        switch (subState) {
            case 0: options_top ( frameX, frameY ); break;
            case 1: options_fullScreenNotification ( frameX, frameY ); break;
            case 2: options_control ( frameX, frameY ); break;
            case 3: options_endGameConfirmation ( frameX, frameY ); break;
        }

        gp.keyH.enterPressed = false;
    }
    public void drawInventory() {

        int frameWidth  = Math.min(384, (int)(gp.screenWidth * 0.30f));
        int frameHeight = gp.tileSize * 5;
        int frameX = gp.screenWidth - frameWidth - 16;  // right-aligned: works at any tileSize/resolution
        int frameY = gp.tileSize;
        drawSubWindow(frameX, frameY, frameWidth, frameHeight, THEME_INVENTORY);

        int plaqueH = gp.tileSize - 8;
        drawButton(frameX, frameY - plaqueH - 6, frameWidth, plaqueH, false);
        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.gold());
        g2.drawString("Inventory", frameX + 20, frameY - 6 - plaqueH / 2 + 6);
        g2.setColor(WOOD.dim());
        String space = gp.player.inventory.size() + " / " + gp.player.maxInventorySize;
        g2.drawString(space, getXforAlignToRightText(space, frameX + frameWidth - 20), frameY - 6 - plaqueH / 2 + 6);

        final int slotXstart = frameX + 30;
        final int slotYstart = frameY + 30;
        int slotSize = gp.tileSize + 3;
        int maxCol = 5;
        int maxRow = 4;

        g2.setColor(cachedColor(50, 50, 50, 150));
        for (int row = 0; row < maxRow; row++) {
            for (int col = 0; col < maxCol; col++) {
                int x = slotXstart + col * slotSize;
                int y = slotYstart + row * slotSize;
                if (inventorySlotIcon != null) {
                    g2.drawImage(inventorySlotIcon, x, y, gp.tileSize, gp.tileSize);
                } else {
                    g2.fillRoundRect(x, y, gp.tileSize, gp.tileSize, 10, 10);
                }
            }
        }

        for (int i = 0; i < gp.player.inventory.size(); i++) {
            int row = i / maxCol;
            int col = i % maxCol;
            int slotX = slotXstart + col * slotSize;
            int slotY = slotYstart + row * slotSize;

            if (gp.player.inventory.get(i) == gp.player.currentShield ||
                    gp.player.inventory.get(i) == gp.player.currentWeapon) {
                g2.setColor(cachedColor(240, 190, 90));
                g2.fillRoundRect(slotX, slotY, gp.tileSize, gp.tileSize, 10, 10);
            }

            g2.drawImage(gp.player.inventory.get(i).down1, slotX, slotY);

            if (gp.player.inventory.get(i).amount > 1) {
                g2.setFont(cachedFont(Font.PLAIN, 32f));
                String s = "" + gp.player.inventory.get(i).amount;
                int amountX = getXforAlignToRightText(s, slotX + 70);
                int amountY = slotY + gp.tileSize;

                g2.setColor(cachedColor(60, 60, 60));
                g2.drawString(s, amountX, amountY);
                g2.setColor(Color.white);
                g2.drawString(s, amountX - 3, amountY - 3);
            }
        }

        if (selectionVisible) {
            int cursorX = slotXstart + (slotSize * slotCol);
            int cursorY = slotYstart + (slotSize * slotRow);
            int cursorWidth = gp.tileSize;
            int cursorHeight = gp.tileSize;
            if (selectedSlotIcon != null) {
                g2.drawImage(selectedSlotIcon, cursorX, cursorY, cursorWidth, cursorHeight);
            } else {
                g2.setColor(cachedColor(255, 255, 255, 40));
                g2.fillRoundRect(cursorX, cursorY, cursorWidth, cursorHeight, 10, 10);
                float rawStroke = 2f + 2f * fastPulse(counter, 2);
                int strokeKey = Math.round(rawStroke * 2); // quantize to 0.5 steps
                g2.setColor(Color.white);
                g2.setStroke(cachedStroke(strokeKey * 0.5f));
                g2.drawRoundRect(cursorX, cursorY, cursorWidth, cursorHeight, 10, 10);
            }
        }

        // Action hint + item detail/description panel only make sense while a slot is actually
        // selected (mouse over it, or keyboard/controller nav), otherwise they'd show stale info
        // for whatever slotCol/slotRow last pointed at (see selectionVisible).
        if (selectionVisible) {
            int itemIndex = getItemIndexOnSlot();
            String actionHint = "";
            if (itemIndex < gp.player.inventory.size()) {
                Entity itemForHint = gp.player.inventory.get(itemIndex);
                if (itemForHint != null) {
                    if (itemForHint.type == Entity.TYPE_CONSUMABLE) actionHint = "Enter: Use";
                    else if (itemForHint.type == Entity.TYPE_SWORD || itemForHint.type == Entity.TYPE_SHIELD || itemForHint.type == Entity.TYPE_BOOK) actionHint = "Enter: Equip";
                }
            }

            int hintAreaY = frameY + frameHeight; // directly below inventory frame
            int hintAreaH = gp.tileSize - 8;
            drawButton(frameX, hintAreaY + 6, frameWidth, hintAreaH, false);
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.dim());
            int hintTextY = hintAreaY + 6 + hintAreaH/2 + 6;
            g2.drawString("Backspace: Drop", frameX + 20, hintTextY);
            if (!actionHint.isEmpty()) {
                int tailX = frameX + frameWidth - 20;
                int ax = getXforAlignToRightText(actionHint, tailX);
                g2.drawString(actionHint, ax, hintTextY);
            }

            int dFrameX = frameX;
            int dFrameY = frameY + frameHeight + hintAreaH + 12; // shift down to make room for hint strip
            int dFrameWidth = frameWidth;
            int dFrameHeight = gp.tileSize * 3;

            if (itemIndex < gp.player.inventory.size()) {
                Entity item = gp.player.inventory.get(itemIndex);
                if (item != null) {
                    drawSubWindow(dFrameX, dFrameY, dFrameWidth, dFrameHeight, THEME_INVENTORY);
                    int iconX = dFrameX + 20;
                    int iconY = dFrameY + 20;
                    g2.drawImage(item.down1, iconX, iconY, gp.tileSize, gp.tileSize);
                    g2.setFont(cachedFont(Font.PLAIN, 28F));
                    g2.setColor(Color.white);
                    g2.drawString(item.name, iconX + gp.tileSize + 10, iconY + gp.tileSize / 2 + 5);

                    int statY = iconY + gp.tileSize / 2 + 24;
                    g2.setFont(cachedFont(Font.PLAIN, 18F));
                    if (item.type == Entity.TYPE_SWORD && item.attackValue != 0) {
                        int diff = item.attackValue - (gp.player.currentWeapon != null ? gp.player.currentWeapon.attackValue : 0);
                        drawStatComparison(iconX + gp.tileSize + 10, statY, "ATK " + item.attackValue, diff, item == gp.player.currentWeapon);
                    } else if (item.type == Entity.TYPE_SHIELD && item.defenseValue != 0) {
                        int diff = item.defenseValue - (gp.player.currentShield != null ? gp.player.currentShield.defenseValue : 0);
                        drawStatComparison(iconX + gp.tileSize + 10, statY, "DEF " + item.defenseValue, diff, item == gp.player.currentShield);
                    }

                    int textX = dFrameX + 30;
                    int textY = iconY + gp.tileSize + 20;
                    Font descFont = cachedFont(Font.PLAIN, 22F);
                    g2.setFont(descFont);
                    g2.setColor(cachedColor(200, 200, 200));
                    if (!item.description.isEmpty()) {
                        int descMaxWidth = dFrameWidth - 60;
                        for (String rawLine : item.description.split("\n")) {
                            for (String line : wrapText(rawLine, descFont, descMaxWidth)) {
                                g2.drawString(line, textX, textY);
                                textY += 26;
                            }
                        }
                    }
                }
            }
        }
    }
    public int getItemIndexOnSlot() {
        int itemIndex = slotCol + ( slotRow * 5 );
        return itemIndex;
    }
    private static final Color OPT_BORDER_IN  = new Color(100, 75, 30, 160);
    private static final Color OPT_GOLD       = WOOD.gold();
    private static final Color OPT_GOLD_DIM   = new Color(160, 130, 50);
    private static final Color OPT_TEXT       = WOOD.text();
    private static final Color OPT_TEXT_DIM   = WOOD.dim();
    private static final Color OPT_CHECK_BG   = new Color(30, 25, 18);
    private static final Color OPT_CHECK_ON   = new Color(200, 160, 50);
    private static final Color OPT_BAR_BG     = new Color(30, 25, 18);
    private static final Color OPT_BAR_FILL   = new Color(180, 140, 50);
    private static final Color OPT_BAR_GLOW   = new Color(220, 190, 80, 120);
    private static final Color OPT_SEPARATOR  = new Color(100, 75, 30, 80);
    private static final Color OPT_BACK_TEXT  = WOOD.dim();
    private static final Stroke OPT_STROKE_THIN   = STROKE_1;

    private static final String[] GRAPHICS_QUALITY_NAMES = { "Low", "Medium", "High" };

    /**
 * The Settings menu (subState 0) as one declarative list, toggles, a selector and sliders with
     * their get/set lambdas. This replaces the old split where labels + Enter-actions lived in
     * options_top() and the ◀▶ handling lived in KeyHandler.adjustOptionsVolume(). Add a setting by
     * adding one row here.
     */
    public Menu optionsMenu() {
        if (optionsMenu == null) {
            optionsMenu = Menu.of("Settings", THEME_OPTIONS)
                .onNavigate(() -> gp.playSE(audio.SFX.MENU_SELECT))
                .toggle("Full Screen", () -> gp.fullScreenOn, () -> {
                    gp.applyFullScreenSetting(!gp.fullScreenOn);
                    gp.playSE(audio.SFX.MENU_SELECT);
                    gp.config.saveConfig();
                })
                .toggle("V-Sync", () -> gp.vSyncOn, () -> {
                    gp.setVSync(!gp.vSyncOn);
                    gp.config.saveConfig();
                })
                .toggle("Perf Mode", () -> gp.config.fpsTarget == 30, () -> {
                    gp.applyFpsTarget(gp.config.fpsTarget == 30 ? 60 : 30);
                    gp.playSE(audio.SFX.MENU_SELECT);
                    gp.config.saveConfig();
                })
                .selector("Graphics",
                    () -> GRAPHICS_QUALITY_NAMES[gp.config.graphicsQuality],
                    () -> cycleGraphicsQuality(-1),
                    () -> cycleGraphicsQuality(+1))
                .slider("Music", () -> gp.audio.getMusicVolume(), 5,
                    () -> { gp.audio.setMusicVolume(gp.audio.getMusicVolume() - 1); gp.playSE(audio.SFX.MENU_SELECT); },
                    () -> { gp.audio.setMusicVolume(gp.audio.getMusicVolume() + 1); gp.playSE(audio.SFX.MENU_SELECT); })
                .slider("Sound FX", () -> gp.audio.getSEVolume(), 5,
                    () -> { gp.audio.setSEVolume(gp.audio.getSEVolume() - 1); gp.playSE(audio.SFX.MENU_SELECT); },
                    () -> { gp.audio.setSEVolume(gp.audio.getSEVolume() + 1); gp.playSE(audio.SFX.MENU_SELECT); })
                .button("Controls", () -> { subState = 2; commandNum = 0; })
                .button("End Game", () -> { subState = 3; commandNum = 0; })
                .button("Save Game", () -> {
                    gp.saveLoad.save();
                    addMessage("Game saved.", Color.WHITE);
                    gp.playSE(audio.SFX.MENU_SELECT);
                })
                .item(MenuItem.button("Back", () -> {
                    gp.gameState = GamePanel.playState; commandNum = 0; gp.config.saveConfig();
                }).separator().centered());
        }
        return optionsMenu;
    }

    private void cycleGraphicsQuality(int change) {
        int q = (gp.config.graphicsQuality + change) % 3;
        if (q < 0) q += 3;
        gp.config.graphicsQuality = q;
        if (gp.eManager.lightning != null) gp.eManager.lightning.clearShadowCaches();
        gp.playSE(audio.SFX.MENU_SELECT);
        gp.config.saveConfig();
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  SHOP SYSTEM
    // ═══════════════════════════════════════════════════════════════════════

    /** The vendor NPC whose shop is currently open (null unless prompting or gameState == shopState). */
    public entity.NPC_Generic shopNpc = null;
    /** false = buy tab (vendor's stock), true = sell tab (player's inventory). */
    public boolean shopSellTab = false;
    /** true while showing the attached "Enter Shop" prompt, before the full shop screen opens. */
    private boolean shopPromptActive = false;
    private Menu shopMenu;
    private String shopStatusMessage = "";
    private int shopStatusTimer = 0;
    private int shopSelectedRow = 0;
    /** One row per grid cell (buy: shopItems order; sell: inventory order), rebuilt with the grid. */
    private final java.util.List<Runnable> shopRowActions = new java.util.ArrayList<>();
    /** Icon cache so buy rows don't call ItemFactory.create() every frame. */
    private final java.util.Map<String, gfx.Sprite> shopIconCache = new java.util.HashMap<>();
    /** Buy/Sell tab geometry, recorded by drawShopScreen() each frame for click hit-testing. */
    private int shopBuyTabX, shopSellTabX, shopTabY, shopTabW, shopTabH;
    /** The NPC's greeting line, held on screen (dialogue box style) behind the Enter Shop button. */
    private String shopGreeting = "";
    /** Frames since the prompt opened, drives the button's fade-in (see FADE_IN_FRAMES). */
    private int shopPromptFadeTimer = 0;
    private static final int FADE_IN_FRAMES = 20; // ~0.33s at 60 UPS

    /** Called from UI.updateDialogueState() once the NPC's greeting line finishes. */
    public void openShopPrompt(entity.NPC_Generic npc, String greeting) {
        shopNpc = npc;
        shopGreeting = greeting != null ? greeting : "";
        shopPromptActive = true;
        shopPromptFadeTimer = 0;
        gp.gameState = GamePanel.shopState;
    }

    private void enterShop() {
        shopPromptActive = false;
        shopSellTab = false;
        shopSelectedRow = 0;
        shopStatusMessage = "";
        selectionVisible = false;
        rebuildShopRows();
    }

    public void closeShop() {
        // Ease the dialogue camera back to neutral now, this is the real "leaving the
        // conversation" moment (see updateDialogueState's isShopNpc branch, which skips this
        // on entry so the box doesn't visibly snap while the prompt/shop is still showing it).
        gp.dlgZoomTarget = 1f;
        gp.dlgPanTargetX = 0f;
        gp.dlgPanTargetY = 0f;
        gp.dlgBarsTarget = 0f;

        // Server-hosted shop: drop the server's active-NPC binding too, so a later buy/sell
        // can't be aimed at a vendor we've already walked away from.
        if (serverShop()) gp.mpClient.sendNpcLeave();

        gp.gameState = GamePanel.playState;
        shopNpc = null;
        shopPromptActive = false;
        shopMenu = null;
        commandNum = 0;
    }

    private gfx.Sprite iconFor(String itemId) {
        return shopIconCache.computeIfAbsent(itemId, id -> {
            entity.Entity item = data.ItemFactory.create(gp, id);
            return item != null ? item.down1 : null;
        });
    }

    /** Rebuilt every time the shop opens, the tab switches, or a transaction changes
 * gold/stock/inventory. shopMenu only tracks selection/enabled state here, the grid is
     *  custom-drawn (see drawShopGrid) so item icons can be shown, Menu's own row layout can't. */
    private void rebuildShopRows() {
        shopMenu = Menu.of(shopSellTab ? "Sell" : "Buy", THEME_SHOP);
        shopRowActions.clear();

        if (!shopSellTab) {
            for (ShopListing listing : shopNpc.shopItems) {
                boolean enabled = gp.player.coin >= listing.price && listing.inStock();
                shopMenu.item(MenuItem.button("", () -> buyItem(listing)).enabled(enabled));
                shopRowActions.add(() -> buyItem(listing));
            }
        } else {
            for (entity.Entity item : gp.player.inventory) {
                if (item.itemId == null) continue; // items without a stable id can't be re-sold
                int sellPrice = Math.round(listingPriceFor(item.itemId) * shopNpc.shopSellMultiplier);
                if (sellPrice <= 0) continue; // vendor doesn't buy items it doesn't sell
                shopMenu.item(MenuItem.button("", () -> sellItem(item)));
                shopRowActions.add(() -> sellItem(item));
            }
        }
        if (shopSelectedRow >= shopRowActions.size()) shopSelectedRow = Math.max(0, shopRowActions.size() - 1);
    }

    /** The price this vendor lists an item at, or 0 if it's not in their buy stock (nothing to
 * base a sell offer on, a vendor won't buy what they don't deal in). */
    private int listingPriceFor(String itemId) {
        for (ShopListing listing : shopNpc.shopItems) {
            if (listing.itemId.equals(itemId)) return listing.price;
        }
        return 0;
    }

    /** True when this shop is hosted by the multiplayer server: gold, price and stock all live
     *  there, so a transaction is a request, not something we perform locally. */
    private boolean serverShop() {
        return shopNpc != null && shopNpc.serverDriven
                && gp.mpClient != null && gp.mpClient.isConnected();
    }

    private void buyItem(ShopListing listing) {
        if (serverShop()) {
            // Ask; don't act. The server checks price, stock and our real coin balance, then
            // sends back shop_result (→ applyServerShopResult, which grants the item), a fresh
            // player_stats with the true gold, and a refreshed npc_shop with the true stock.
            gp.mpClient.sendShopBuy(listing.itemId, 1);
            return;
        }
        if (gp.player.coin < listing.price || !listing.inStock()) return;
        entity.Entity item = data.ItemFactory.create(gp, listing.itemId);
        if (item == null) return;
        if (!gp.player.canObtainItem(item)) {
            setShopStatus("Inventory full.");
            return;
        }
        gp.player.coin -= listing.price;
        if (!listing.infinite()) {
            listing.stock--;
            gp.shopStock.put(shopNpc.shopId + ":" + listing.itemId, listing.stock);
        }
        gp.playSE(audio.SFX.MENU_SELECT);
        setShopStatus("Bought " + item.name + ".");
        rebuildShopRows();
    }

    private void sellItem(entity.Entity item) {
        if (serverShop()) {
            // The payout is the server's to decide. We hand over the item only once it
            // confirms (applyServerShopResult), so a failed sale doesn't cost us the item.
            gp.mpClient.sendShopSell(item.itemId, 1);
            return;
        }
        int sellPrice = Math.round(listingPriceFor(item.itemId) * shopNpc.shopSellMultiplier);
        if (sellPrice <= 0) return;
        if (item.stackable && item.amount > 1) {
            item.amount--;
        } else {
            gp.player.unequipIfCurrent(item);
            gp.player.inventory.remove(item);
        }
        gp.player.coin += sellPrice;
        gp.playSE(audio.SFX.MENU_SELECT);
        setShopStatus("Sold " + item.name + ".");
        rebuildShopRows();
    }

    /** Rebuild the shop grid from outside (MultiplayerClient, when the server pushes new stock). */
    public void refreshShopRows() {
        if (shopNpc != null) rebuildShopRows();
    }

    /**
     * Outcome of a buy/sell the multiplayer server processed. Gold was already applied by the
     * player_stats packet that follows; what's left is the inventory half, which still lives on
 * the client, so we add the bought item / remove the sold one only now, on confirmation.
     */
    public void applyServerShopResult(boolean ok, String msg, String action,
                                      String itemId, int qty) {
        if (!ok) {
            setShopStatus(msg != null && !msg.isBlank() ? msg : "Transaction failed.");
            return;
        }

        if ("buy".equals(action)) {
            for (int i = 0; i < Math.max(1, qty); i++) {
                entity.Entity item = data.ItemFactory.create(gp, itemId);
                if (item == null) break;
                if (!gp.player.canObtainItem(item)) {
                    // Paid for, but nowhere to put it. Say so plainly rather than silently
                    // vanishing the purchase.
                    setShopStatus("Inventory full — item not received!");
                    break;
                }
            }
        } else if ("sell".equals(action)) {
            for (int i = 0; i < Math.max(1, qty); i++) {
                entity.Entity held = null;
                for (entity.Entity inv : gp.player.inventory) {
                    if (itemId.equals(inv.itemId)) { held = inv; break; }
                }
                if (held == null) break;
                if (held.stackable && held.amount > 1) {
                    held.amount--;
                } else {
                    gp.player.unequipIfCurrent(held);
                    gp.player.inventory.remove(held);
                }
            }
        }

        gp.playSE(audio.SFX.MENU_SELECT);
        setShopStatus(msg != null && !msg.isBlank() ? msg : "Done.");
        rebuildShopRows();
    }

    private void setShopStatus(String msg) {
        shopStatusMessage = msg;
        shopStatusTimer = 90; // ~1.5s at 60 UPS
    }

    public Menu shopMenu() { return shopMenu; }
    public boolean isShopPromptActive() { return shopPromptActive; }
    public void setShopSelectedRow(int i) { if (i >= 0 && i < shopRowActions.size()) shopSelectedRow = i; }

    // ── "Enter Shop" prompt, attached to the dialogue box ───────────────────
    // Single button, always selected: MENU_CONFIRM/click it opens the shop, anything else
    // (Escape, walking away, talking ends) just leaves, no separate "Leave" button needed.
    public void confirmShopPrompt() {
        enterShop();
    }

    public boolean shopPromptButtonUnderMouse(int px, int py) {
        return dialogueBox.shopButtonAt(px, py);
    }

    /** Redraws the same dialogue box drawDialogueScreen() drew (with the just-finished greeting
     *  line held on screen, since dialogueState's own draw stops once gameState leaves it), then
 * fades in a single "Enter Shop" button in its bottom-left corner, inside the box itself,
     *  not a separate window or a panel stacked below it. */
    private void drawShopPrompt() {
        if (shopPromptFadeTimer < FADE_IN_FRAMES) shopPromptFadeTimer++;

        dialogueBox.draw(g2, shopNpc != null ? shopNpc.name : null, shopNpc != null ? portraitOf(shopNpc) : null,
                shopGreeting, shopGreeting.length(), null, 0, shopPromptFadeTimer / (float) FADE_IN_FRAMES, animTick);

        gp.keyH.enterPressed = false;
    }

    private void drawCenteredLabel(String label, int x, int y, int w, int h, boolean selected) {
        g2.setFont(cachedFont(selected ? Font.BOLD : Font.PLAIN, 20F));
        FontMetrics fm = g2.getFontMetrics();
        int lx = x + w / 2 - fm.stringWidth(label) / 2;
        int ly = y + h / 2 + fm.getAscent() / 2 - 2;
        g2.setColor(cachedColor(0, 0, 0, 120));
        g2.drawString(label, lx + 1, ly + 1);
        g2.setColor(selected ? THEME_SHOP.highlight2() : cachedColor(210, 200, 180, 235));
        g2.drawString(label, lx, ly);
    }

    // ── Full shop screen (icon grid) ────────────────────────────────────────
    private static final int SHOP_COLS = 4;
    private static final int SHOP_CELL = 92, SHOP_CELL_W = 130;
    private static final int SHOP_ICON = 52;

    public void drawShopScreen() {
        if (shopPromptActive) { drawShopPrompt(); return; }

        int frameWidth  = Math.min(600, (int)(gp.screenWidth * 0.5f));
        int frameHeight = Math.min(560, (int)(gp.screenHeight * 0.8f));
        int frameX = (gp.screenWidth  - frameWidth)  / 2;
        int frameY = (gp.screenHeight - frameHeight) / 2;
        drawSubWindow(frameX, frameY, frameWidth, frameHeight, THEME_SHOP);

        if (shopMenu == null) rebuildShopRows();

        // Title + tabs
        g2.setFont(cachedFont(Font.BOLD, 30F));
        String title = shopNpc != null ? shopNpc.name : "Shop";
        FontMetrics tfm = g2.getFontMetrics();
        g2.setColor(cachedColor(0, 0, 0, 150));
        g2.drawString(title, frameX + frameWidth / 2 - tfm.stringWidth(title) / 2 + 2, frameY + 40 + 2);
        g2.setColor(cachedColor(255, 220, 100, 235));
        g2.drawString(title, frameX + frameWidth / 2 - tfm.stringWidth(title) / 2, frameY + 40);

        int tabY = frameY + 56;
        int tabW = 120, tabH = 32;
        int tabsTotalW = tabW * 2 + 10;
        int tabX = frameX + frameWidth / 2 - tabsTotalW / 2;
        shopBuyTabX = tabX; shopSellTabX = tabX + tabW + 10; shopTabY = tabY; shopTabW = tabW; shopTabH = tabH;
        drawButton(tabX, tabY, tabW, tabH, THEME_SHOP, !shopSellTab);
        drawButton(tabX + tabW + 10, tabY, tabW, tabH, THEME_SHOP, shopSellTab);
        drawCenteredLabel("Buy", tabX, tabY, tabW, tabH, !shopSellTab);
        drawCenteredLabel("Sell", tabX + tabW + 10, tabY, tabW, tabH, shopSellTab);

        int gridTop = tabY + tabH + 16;
        int footerH = 60;
        drawShopGrid(frameX, gridTop, frameWidth, frameY + frameHeight - footerH - gridTop);
        drawShopTooltip(frameX, frameY, frameWidth, frameY + frameHeight - footerH);

        // Footer: current gold + last transaction status + Leave hint.
        g2.setFont(cachedFont(Font.BOLD, 22F));
        String goldLine = "Gold: " + gp.player.coin + "g";
        FontMetrics gfm = g2.getFontMetrics();
        int gx = frameX + 24;
        int gy = frameY + frameHeight - footerH + gfm.getAscent();
        g2.setColor(cachedColor(0, 0, 0, 150));
        g2.drawString(goldLine, gx + 1, gy + 1);
        g2.setColor(cachedColor(255, 220, 100, 235));
        g2.drawString(goldLine, gx, gy);

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        String hint = "Esc: Leave";
        FontMetrics hfm = g2.getFontMetrics();
        g2.setColor(cachedColor(180, 175, 160, 200));
        g2.drawString(hint, frameX + frameWidth - 24 - hfm.stringWidth(hint), gy);

        if (shopStatusTimer > 0) {
            shopStatusTimer--;
            g2.setFont(cachedFont(Font.PLAIN, 18F));
            FontMetrics sfm = g2.getFontMetrics();
            int sx = frameX + frameWidth / 2 - sfm.stringWidth(shopStatusMessage) / 2;
            int sy = gy;
            g2.setColor(cachedColor(220, 220, 220, Math.min(235, shopStatusTimer * 6)));
            g2.drawString(shopStatusMessage, sx, sy);
        }

        gp.keyH.enterPressed = false;
    }

    /** Icon-grid inventory-style layout, each cell shows the item icon, a gold price/stock tag,
 * and (buy tab) a greyed overlay when unaffordable/out of stock. Menu.beginRects/recordRect
 * keep mouse hit-testing in sync with this custom layout (see Menu's own doc for the idiom). */
    // Selected cell's geometry + item id, captured by drawShopGrid() each frame so
    // drawShopTooltip() can position itself without a second pass over the grid layout.
    private int shopTooltipCellX, shopTooltipCellY, shopTooltipCellSize;
    private String shopTooltipItemId;

    private void drawShopGrid(int x, int y, int w, int h) {
        int n = shopRowActions.size();
        shopTooltipItemId = null;
        shopMenu.beginRects();
        if (n == 0) {
            g2.setFont(cachedFont(Font.PLAIN, 18F));
            String empty = shopSellTab ? "You have nothing this shop will buy." : "Sold out.";
            FontMetrics efm = g2.getFontMetrics();
            g2.setColor(cachedColor(190, 185, 170, 200));
            g2.drawString(empty, x + w / 2 - efm.stringWidth(empty) / 2, y + 40);
            return;
        }

        int gridW = SHOP_COLS * SHOP_CELL_W;
        int startX = x + (w - gridW) / 2;
        int startY = y;

        for (int i = 0; i < n; i++) {
            int col = i % SHOP_COLS, row = i / SHOP_COLS;
            int cx = startX + col * SHOP_CELL_W;
            int cy = startY + row * SHOP_CELL;
            if (cy + SHOP_CELL > y + h) break; // overflow: rare with a handful of items per shop
            shopMenu.recordRect(cx, cy, SHOP_CELL_W - 6, SHOP_CELL - 6);

            String itemId, name;
            int price; boolean enabled; String tag;
            if (!shopSellTab) {
                ShopListing listing = shopNpc.shopItems.get(i);
                entity.Entity item = data.ItemFactory.create(gp, listing.itemId);
                itemId = listing.itemId;
                name = item != null ? item.name : listing.itemId;
                price = listing.price;
                enabled = gp.player.coin >= listing.price && listing.inStock();
                tag = listing.infinite() ? (price + "g") : (price + "g x" + Math.max(0, listing.stock));
            } else {
                entity.Entity item = sellableInventoryItem(i);
                itemId = item != null ? item.itemId : null;
                name = item != null ? item.name : "";
                price = itemId != null ? Math.round(listingPriceFor(itemId) * shopNpc.shopSellMultiplier) : 0;
                enabled = true;
                tag = price + "g";
            }

            boolean selected = selectionVisible && i == shopSelectedRow;
            drawShopCell(cx, cy, SHOP_CELL_W - 6, itemId, name, tag, enabled, selected);
            if (selected && itemId != null) {
                shopTooltipCellX = cx; shopTooltipCellY = cy; shopTooltipCellSize = SHOP_CELL_W - 6;
                shopTooltipItemId = itemId;
            }
        }
    }

    /** Name + description popup for the selected grid cell (see shopTooltipItemId, captured by
 * drawShopGrid). Only shows while selectionVisible, same rule as the inventory detail panel. */
    private void drawShopTooltip(int panelX, int panelY, int panelRight, int panelBottom) {
        if (!selectionVisible || shopTooltipItemId == null) return;
        entity.Entity item = data.ItemFactory.create(gp, shopTooltipItemId);
        if (item == null) return;

        Font nameFont = cachedFont(Font.BOLD, 18F);
        Font descFont = cachedFont(Font.PLAIN, 15F);
        g2.setFont(descFont);
        int maxTextW = 220;
        java.util.List<String> descLines = item.description.isEmpty()
                ? java.util.List.of() : wrapTextCached(item.description, descFont, maxTextW);

        g2.setFont(nameFont);
        int nameW = g2.getFontMetrics().stringWidth(item.name);
        int boxW = Math.max(nameW, maxTextW) + 24;
        int boxH = 30 + descLines.size() * 20 + 12;

        // Prefer to the right of the cell; flip to the left if it would overflow the panel.
        int bx = shopTooltipCellX + shopTooltipCellSize + 10;
        if (bx + boxW > panelRight - 8) bx = shopTooltipCellX - boxW - 10;
        int by = Math.max(panelY + 8, Math.min(shopTooltipCellY, panelBottom - boxH - 8));

        drawSubWindow(bx, by, boxW, boxH, THEME_SHOP);

        g2.setFont(nameFont);
        g2.setColor(cachedColor(255, 220, 100, 235));
        g2.drawString(item.name, bx + 12, by + 26);

        g2.setFont(descFont);
        g2.setColor(cachedColor(215, 210, 195, 230));
        int ty = by + 48;
        for (String line : descLines) {
            g2.drawString(line, bx + 12, ty);
            ty += 20;
        }
    }

    /** i-th item in gp.player.inventory that this vendor buys (mirrors the filtering in
     *  rebuildShopRows' sell branch, so grid index i lines up with shopRowActions[i]). */
    private entity.Entity sellableInventoryItem(int i) {
        int seen = 0;
        for (entity.Entity item : gp.player.inventory) {
            if (item.itemId == null) continue;
            if (listingPriceFor(item.itemId) <= 0) continue;
            if (seen == i) return item;
            seen++;
        }
        return null;
    }

    private void drawShopCell(int x, int y, int size, String itemId, String name, String tag,
                               boolean enabled, boolean selected) {
        // Slot background: reuse the same Slots1.png the inventory screen uses, drawn at its own
        // native size (not stretched to the cell) so it looks identical to the inventory screen
        // stretching a small pixel-art tile to an arbitrary cell size warped it visibly.
        int slotSize = Math.min(size, gp.tileSize);
        int slotX = x + (size - slotSize) / 2;
        int slotY = y;
        if (inventorySlotIcon != null) {
            g2.drawImage(inventorySlotIcon, slotX, slotY, slotSize, slotSize);
        } else {
            g2.setColor(cachedColor(40, 34, 18, 160));
            g2.fillRect(slotX, slotY, slotSize, slotSize);
        }

        gfx.Sprite icon = itemId != null ? iconFor(itemId) : null;
        int iconX = x + (size - SHOP_ICON) / 2;
        int iconY = y + (slotSize - SHOP_ICON) / 2;
        if (icon != null) {
            g2.drawImage(icon, iconX, iconY, SHOP_ICON, SHOP_ICON);
        }
        if (!enabled) {
            // Flat overlay, no rounded corners, a rounded shape over square pixel-art slot edges
            // is what was reading as stray "circles in the corners."
            g2.setColor(cachedColor(0, 0, 0, 150));
            g2.fillRect(slotX, slotY, slotSize, slotSize);
        }

        // Selection cursor: same selected.png overlay the inventory screen uses, at its native size.
        if (selected && selectedSlotIcon != null) {
            g2.drawImage(selectedSlotIcon, slotX, slotY, slotSize, slotSize);
        }

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        FontMetrics nfm = g2.getFontMetrics();
        String shownName = nfm.stringWidth(name) > size - 6 ? truncateToWidth(name, size - 6, nfm) : name;
        g2.setColor(cachedColor(0, 0, 0, 140));
        g2.drawString(shownName, x + size / 2 - nfm.stringWidth(shownName) / 2 + 1, y + slotSize + 12 + 1);
        g2.setColor(enabled ? cachedColor(225, 218, 200, 235) : cachedColor(140, 135, 120, 200));
        g2.drawString(shownName, x + size / 2 - nfm.stringWidth(shownName) / 2, y + slotSize + 12);

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        FontMetrics pfm = g2.getFontMetrics();
        g2.setColor(cachedColor(0, 0, 0, 140));
        g2.drawString(tag, x + size / 2 - pfm.stringWidth(tag) / 2 + 1, y + slotSize + 27 + 1);
        g2.setColor(enabled ? cachedColor(255, 220, 100, 235) : cachedColor(150, 130, 80, 200));
        g2.drawString(tag, x + size / 2 - pfm.stringWidth(tag) / 2, y + slotSize + 27);
    }

    private String truncateToWidth(String s, int maxW, FontMetrics fm) {
        if (fm.stringWidth(s) <= maxW) return s;
        String ell = "..";
        int lo = 0, hi = s.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (fm.stringWidth(s.substring(0, mid) + ell) <= maxW) lo = mid; else hi = mid - 1;
        }
        return s.substring(0, lo) + ell;
    }

    // ── Shop grid navigation (called by KeyHandler/MouseHandler) ────────────
    public void moveShopSelection(int dCol, int dRow) {
        int n = shopRowActions.size();
        if (n == 0) return;
        int col = shopSelectedRow % SHOP_COLS, row = shopSelectedRow / SHOP_COLS;
        int maxRow = (n - 1) / SHOP_COLS;
        col = Math.max(0, Math.min(SHOP_COLS - 1, col + dCol));
        row = Math.max(0, Math.min(maxRow, row + dRow));
        int idx = row * SHOP_COLS + col;
        if (idx >= n) idx = n - 1;
        shopSelectedRow = idx;
        gp.playSE(audio.SFX.MENU_CURSOR);
    }
    public void activateShopSelection() {
        if (shopSelectedRow >= 0 && shopSelectedRow < shopRowActions.size()) {
            shopRowActions.get(shopSelectedRow).run();
        }
    }
    public void switchShopTab() {
        shopSellTab = !shopSellTab;
        shopSelectedRow = 0;
        rebuildShopRows();
        gp.playSE(audio.SFX.MENU_SELECT);
    }
    public int shopGridItemUnderMouse(int px, int py) {
        if (shopMenu == null) return -1;
        return shopMenu.itemAt(px, py);
    }

    /** -1 = neither tab, 0 = Buy tab, 1 = Sell tab (see drawShopScreen, which records the rects). */
    public int shopTabUnderMouse(int px, int py) {
        if (py < shopTabY || py >= shopTabY + shopTabH) return -1;
        if (px >= shopBuyTabX && px < shopBuyTabX + shopTabW) return 0;
        if (px >= shopSellTabX && px < shopSellTabX + shopTabW) return 1;
        return -1;
    }

    public void options_top( int frameX, int frameY ) {

        int fw = Math.min(520, (int)(gp.screenWidth * 0.42f));
        int fh = Math.min(660, (int)(gp.screenHeight * 0.92f));

        // Declarative Settings menu \u2014 one list of rows (see optionsMenu()). Draw the rows into the
        // frame the caller already drew (drawItems, not draw, so we don't double-draw the panel).
        // Reserve space at the bottom for the server-status line.
        Menu menu = optionsMenu();
        menu.setSelected(commandNum);
        int rowsH = fh - 40; // leave room for the status footer
        menu.itemHeight(46).gap(6).padding(20).titleSize(36).itemSize(26)
            .drawItems(this, g2, frameX, frameY, fw, rowsH);

        int statusY = frameY + fh - 14;
        boolean online = gp.saveLoad.isServerOnline();
        g2.setFont(cachedFont(Font.PLAIN, 18F));
        String statusText = "Server: " + (online ? "Online" : "Offline");
        int sw = cachedFM().stringWidth(statusText);
        int dotSize = 8;
        int totalStatusW = dotSize + 6 + sw;
        int cx = frameX + fw / 2 - totalStatusW / 2;
        Color dotColor = online ? cachedColor(60, 200, 60) : cachedColor(200, 60, 60);
        g2.setColor(dotColor);
        g2.fillRect(cx, statusY - dotSize, dotSize, dotSize);
        g2.setColor(OPT_TEXT_DIM);
        g2.drawString(statusText, cx + dotSize + 6, statusY);
        g2.setFont(cachedFont(Font.PLAIN, 26F));

    }

    /** Draw a medieval-style on/off toggle (small ornate checkbox). */
    void drawMedievalToggle(int x, int y, boolean on) {
        int size = 22;
        // outer box
        g2.setColor(OPT_CHECK_BG);
        g2.fillRoundRect(x, y, size, size, 5, 5);
        g2.setColor(OPT_BORDER_IN);
        g2.setStroke(OPT_STROKE_THIN);
        g2.drawRoundRect(x, y, size, size, 5, 5);
        if (on) {
            // filled golden square
            g2.setColor(OPT_CHECK_ON);
            g2.fillRoundRect(x + 3, y + 3, size - 6, size - 6, 3, 3);
            // bright center pip
            g2.setColor(OPT_GOLD);
            g2.fillRect(x + 7, y + 7, size - 14, size - 14);
        }
    }

    /** Draw a medieval-style volume slider bar. */
    void drawMedievalSlider(int x, int y, int value, int max) {
        int barW = 150;
        int barH = 18;
        int cy = y + 2;
        // background track
        g2.setColor(OPT_BAR_BG);
        g2.fillRoundRect(x, cy, barW, barH, 6, 6);
        g2.setColor(OPT_BORDER_IN);
        g2.setStroke(OPT_STROKE_THIN);
        g2.drawRoundRect(x, cy, barW, barH, 6, 6);
        // filled portion
        int fillW = (int) ((barW - 4) * ((float) value / max));
        if (fillW > 0) {
            g2.setColor(OPT_BAR_FILL);
            g2.fillRoundRect(x + 2, cy + 2, fillW, barH - 4, 4, 4);
            // subtle highlight on top half
            g2.setColor(OPT_BAR_GLOW);
            g2.fillRoundRect(x + 2, cy + 2, fillW, (barH - 4) / 2, 4, 4);
        }
        // notch marks
        g2.setColor(OPT_SEPARATOR);
        for (int i = 1; i < max; i++) {
            int nx = x + (barW * i / max);
            g2.drawLine(nx, cy + 2, nx, cy + barH - 2);
        }
    }

    /** Small right-pointing arrow hint for sub-menu items. Real triangle, not a font glyph -
     *  Pixeloid Sans has no arrow characters at all. */
    private void drawArrowHint(int x, int y) {
        g2.setColor(OPT_GOLD_DIM);
        g2.fillTriangle(gfx.GdxRenderer.TriangleDir.RIGHT, x, y - 12, 10, 14);
    }
    public void options_fullScreenNotification ( int frameX, int frameY ) {

        int fw = Math.min(520, (int)(gp.screenWidth * 0.42f));
        g2.setFont(cachedFont(Font.BOLD, 30F));
        g2.setColor(OPT_GOLD);
        String noteTitle = "Notice";
        int ntw = cachedFM().stringWidth(noteTitle);
        g2.drawString(noteTitle, frameX + fw / 2 - ntw / 2, frameY + 50);

        g2.setFont(cachedFont(Font.PLAIN, 24F));
        g2.setColor(OPT_TEXT);
        int textX = frameX + 30;
        int textY = frameY + gp.tileSize * 3;

        currentDialogue = "The change will take effect\nafter restarting the game.";

        for ( String line: currentDialogue.split("\n")) {
            g2.drawString(line, textX, textY);
            textY += 36;
        }

        // BACK button centered
        g2.setFont(cachedFont(Font.PLAIN, 26F));
        String back = "Back";
        int bw = cachedFM().stringWidth(back);
        int backX = frameX + fw / 2 - bw / 2;
        int backY = frameY + gp.tileSize * 9 - 20;
        boolean sel = (commandNum == 0);
        drawButton(frameX + fw / 2 - 90, backY - 28, 180, 36, sel);
        g2.setColor(sel ? OPT_GOLD : OPT_BACK_TEXT);
        g2.drawString(back, backX, backY);
        if ( sel && gp.keyH.enterPressed ) {
            subState = 0;
        }
    }
    public void options_control ( int frameX, int frameY ) {

        int fw  = Math.min(520, (int)(gp.screenWidth  * 0.42f));
        int fh  = Math.min(660, (int)(gp.screenHeight * 0.92f));
        int pad = 30;

        g2.setFont(cachedFont(Font.BOLD, 34F));
        g2.setColor(OPT_GOLD);
        String ctrlTitle = "Controls";
        int ctw = cachedFM().stringWidth(ctrlTitle);
        g2.drawString(ctrlTitle, frameX + fw / 2 - ctw / 2, frameY + 48);
        g2.setColor(OPT_SEPARATOR);
        g2.fillRect(frameX + pad, frameY + 58, fw - pad * 2, 2);

        // Key bindings table
        g2.setFont(cachedFont(Font.PLAIN, 19F));
        String[] actions = {
            "Move", "Attack / Confirm", "Spin Attack", "Dash Attack", "Shoot", "Dodge Roll", "Blink",
            "Shockwave", "Void Snare", "Frost Nova", "Overdrive",
            "Inventory", "Skill Tree", "Quest Log", "Pause", "Options", "Debug Tools"
        };
        String[] keys = {
            "W A S D", "ENTER / Click", "Hold Attack", "Attack in a Roll", "F", "SHIFT + Move", "SPACE",
            "Z", "X", "C", "V", "E", "K", "Q", "P", "ESC", "Ctrl+D / F9"
        };

        int textX   = frameX + pad;
        int keyX    = frameX + fw - pad;
        int rowH    = 34;
        // reserve space at the bottom for the Back button (36px button + 16px margin each side)
        int backAreaH = 68;
        int listTop   = frameY + 70;
        int listH     = fh - (listTop - frameY) - backAreaH;
        int maxVis    = listH / rowH;

        // clamp scroll
        int maxScroll = Math.max(0, actions.length - maxVis);
        controlScroll = Math.max(0, Math.min(controlScroll, maxScroll));

        // clip to list area so rows don't bleed into the Back button
        g2.setClip(frameX, listTop, fw, listH);

        for (int i = controlScroll; i < actions.length && i < controlScroll + maxVis; i++) {
            int ry = listTop + (i - controlScroll) * rowH + rowH - 6;
            if (i % 2 == 0) {
                g2.setColor(cachedColor(40, 35, 25, 60));
                g2.fillRoundRect(frameX + 12, ry - 26, fw - 24, rowH - 4, 8, 8);
            }
            g2.setColor(OPT_TEXT);
            g2.drawString(actions[i], textX + 5, ry);
            g2.setColor(OPT_GOLD_DIM);
            int kw = cachedFM().stringWidth(keys[i]);
            g2.drawString(keys[i], keyX - kw - 5, ry);
        }

        g2.clearClip();

        // scroll hint if there are more rows above or below
        if (maxScroll > 0) {
            g2.setFont(cachedFont(Font.PLAIN, 13F));
            g2.setColor(cachedColor(120, 115, 105));
            String hint = "Scroll";
            int hw = cachedFM().stringWidth(hint);
            int hintX = frameX + fw / 2 - hw / 2;
            int hintY = frameY + fh - backAreaH + 2;
            g2.drawString(hint, hintX, hintY);
            // Real triangles, not font glyphs, Pixeloid Sans has no arrow characters at all.
            if (controlScroll > 0) g2.fillTriangle(gfx.GdxRenderer.TriangleDir.UP, hintX - 14, hintY - 10, 8, 10);
            if (controlScroll < maxScroll) g2.fillTriangle(gfx.GdxRenderer.TriangleDir.DOWN, hintX + hw + 6, hintY - 10, 8, 10);
        }

        // separator above Back button
        g2.setColor(OPT_SEPARATOR);
        g2.fillRect(frameX + pad, frameY + fh - backAreaH + 6, fw - pad * 2, 1);

        // BACK button, always at fixed position inside the reserved area
        g2.setFont(cachedFont(Font.PLAIN, 26F));
        String back = "Back";
        int bw   = cachedFM().stringWidth(back);
        int backX = frameX + fw / 2 - bw / 2;
        int backY = frameY + fh - backAreaH + 46;
        boolean sel = (commandNum == 0);
        drawButton(frameX + fw / 2 - 90, backY - 28, 180, 36, sel);
        g2.setColor(sel ? OPT_GOLD : OPT_BACK_TEXT);
        g2.drawString(back, backX, backY);
        if (sel && gp.keyH.enterPressed) {
            subState = 0;
            commandNum = 4;
        }
    }
    public void options_endGameConfirmation( int frameX, int frameY  ) {

        int fw = Math.min(520, (int)(gp.screenWidth * 0.42f));

        // Warning title
        g2.setFont(cachedFont(Font.BOLD, 30F));
        g2.setColor(cachedColor(200, 80, 60));
        String warn = "Quit Game?";
        int ww = cachedFM().stringWidth(warn);
        g2.drawString(warn, frameX + fw / 2 - ww / 2, frameY + 50);

        g2.setFont(cachedFont(Font.PLAIN, 24F));
        g2.setColor(OPT_TEXT);
        int textX = frameX + 30;
        int textY = frameY + gp.tileSize * 3;

        currentDialogue = "Quit the game and return\nto the title screen?";

        for ( String line: currentDialogue.split("\n")) {
            g2.drawString(line, textX, textY);
            textY += 36;
        }

        // SAVE & QUIT / QUIT / NO buttons
        g2.setFont(cachedFont(Font.PLAIN, 26F));
        String[] opts = { "Save & Quit", "Quit", "No" };
        int btnY = frameY + gp.tileSize * 5 + 20;
        for (int i = 0; i < opts.length; i++) {
            int bw = cachedFM().stringWidth(opts[i]);
            int bx = frameX + fw / 2 - bw / 2;
            int by = btnY + i * 48;
            boolean sel = (commandNum == i);
            drawButton(frameX + fw / 2 - 90, by - 28, 180, 36, sel);
            g2.setColor(sel ? OPT_GOLD : OPT_TEXT_DIM);
            g2.drawString(opts[i], bx, by);
        }

        if (gp.keyH.enterPressed) {
            if (commandNum == 0) {
                // Save & Quit: persist game then return to title
                gp.saveLoad.save();
                addMessage("Game saved.", Color.WHITE);
                subState = 0;
                titleScreenState = 0;
                gp.stopMusic();
                gp.resetGame(true);
                gp.gameState = GamePanel.titleState;
            } else if (commandNum == 1) {
                // Quit without saving
                subState = 0;
                commandNum = 0;
                titleScreenState = 0;
                gp.stopMusic();
                gp.resetGame(true);
                gp.gameState = GamePanel.titleState;
            } else if (commandNum == 2) {
                // Cancel, back to options menu
                subState = 0;
                commandNum = 7; // End Game row
            }
        }
    }
    private int transitionHoldCounter = 0;
    private static final int TRANSITION_HOLD_FRAMES = 10; // frames to stay fully black after map loads

    public void drawTransition(GdxRenderer g2) {
        // Phase 0: Fade to black
        if (subState == 0) {
            transitionAlpha += 0.033f; // ~30 frames
            if (transitionAlpha >= 1.0f) {
                transitionAlpha = 1.0f;
                gp.changeMap();
                transitionHoldCounter = 0;
                subState = 1;
            }
        }
        // Phase 1: Hold fully black, wait for player + camera to settle
        else if (subState == 1) {
            transitionAlpha = 1.0f;
            transitionHoldCounter++;
            if (transitionHoldCounter >= TRANSITION_HOLD_FRAMES) {
                subState = 2;
            }
        }
        // Phase 2: Fade from black, slow cinematic reveal
        else if (subState == 2) {
            transitionAlpha -= 0.02f; // ~50 frames (~0.83s)
            if (transitionAlpha <= 0f) {
                transitionAlpha = 0f;
                subState = 0;
                gp.gameState = GamePanel.playState;
            }
        }

        g2.setColor(cachedColor(0, 0, 0, (int)(transitionAlpha * 255)));
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);
    }

    public void drawLevelUpScreen() {
        int w = 420, h = 340;
        int x = (gp.screenWidth - w) / 2;
        int y = (gp.screenHeight - h) / 2;

        g2.setColor(cachedColor(0, 0, 0, 170));
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);

        // Level-up panel.
        drawPanel(x, y, w, h, THEME_LEVELUP);

        g2.setFont(cachedFont(Font.PLAIN, 32f));
        g2.setColor(WOOD.gold());
        String title = "LEVEL UP";
        g2.drawString(title, x + (w - cachedFM().stringWidth(title)) / 2, y + 44);

        g2.setFont(cachedFont(Font.PLAIN, 16f));
        g2.setColor(WOOD.text());
        String lvl = "You are now level " + gp.player.level;
        g2.drawString(lvl, x + (w - cachedFM().stringWidth(lvl)) / 2, y + 72);

        drawRule(x + 30, y + 84, w - 60);

        g2.setColor(WOOD.dim());
        String sub = "Choose a stat to upgrade";
        g2.drawString(sub, x + (w - cachedFM().stringWidth(sub)) / 2, y + 106);

        String[] options = gp.player.levelUpOptions;
        if (options == null) return;

        for (int i = 0; i < 3; i++) {
            int oy = y + 118 + i * 58;
            boolean selected = (gp.player.levelUpChoice == i);
            int optW = w - 50;
            int optX = x + 25;
            int optH = 46;

            drawButton(optX, oy, optW, optH, selected);

            String icon = switch (gp.player.levelUpStatKeys[i]) {
                case "maxLife" -> "hud/heart";
                case "maxMana" -> "hud/mana";
                default -> "hud/xp";
            };
            PixelUi ui = PixelUi.at(g2, gp.screenHeight, optX + 14, oy + optH / 2);
            ui.icon(icon, 0, -PixelUi.iconSprite(icon).getHeight() / 2);

            g2.setFont(cachedFont(Font.PLAIN, 16f));
            g2.setColor(selected ? WOOD.gold() : WOOD.text());
            g2.drawString(options[i], optX + 56, oy + 29);
        }

        g2.setFont(cachedFont(Font.PLAIN, 16f));
        g2.setColor(WOOD.dim());
        String hint = "W/S: Choose   Enter: Confirm";
        int hw = cachedFM().stringWidth(hint);
        g2.drawString(hint, x + (w - hw) / 2, y + h - 16);
    }

    public void drawLevelUpBanner() {
        if (gp.player.levelUpBannerTimer <= 0 || gp.player.levelUpBannerText == null || gp.player.levelUpBannerText.isEmpty()) {
            return;
        }

        int t = gp.player.levelUpBannerTimer;
        float in = Math.min(1f, (180 - t) / 24f);
        float out = Math.min(1f, t / 24f);
        float alphaScale = Math.min(in, out);
        if (t > 156) alphaScale = in;
        if (t < 24) alphaScale = out;

        int y = gp.screenHeight / 2 - gp.tileSize * 2;
        int panelW = 420;
        int panelH = 56;
        int x = gp.screenWidth / 2 - panelW / 2;

        g2.setAlpha(alphaScale);
        drawSubWindow(x, y, panelW, panelH);
        g2.setAlpha(1f);

        g2.setFont(cachedFont(Font.BOLD, 28f));
        String txt = gp.player.levelUpBannerText;
        int tw = cachedFM().stringWidth(txt);
        int tx = gp.screenWidth / 2 - tw / 2;

        g2.setColor(cachedColor(0, 0, 0, (int)(160 * alphaScale)));
        g2.drawString(txt, tx + 2, y + 37);
        g2.setColor(cachedColor(255, 230, 130, (int)(255 * alphaScale)));
        g2.drawString(txt, tx, y + 35);
    }

    public void drawSkillTreeScreen() {
        // node.col = depth tier (0-5) -> Y (scrolls top-to-bottom, W/S)
        // node.row = branch    (0-3)  -> X (4 fixed columns,        A/D)
        final int NUM_BRANCHES = SKILL_TREE_BRANCH_NAMES.length;
        final int NUM_TIERS    = 6;
        final int NODE_R       = 26;
        final int TIER_STEP    = 110;
        final int HEADER_H     = 56;
        final int INFO_H       = 108;

        final int PW = 700, PH = 640;
        final int PX = (gp.screenWidth - PW) / 2;
        final int PY = (gp.screenHeight - PH) / 2;
        final int GRAPH_X  = PX + 10;
        final int GRAPH_Y  = PY + HEADER_H + 50;
        final int GRAPH_W  = PW - 20;
        final int GRAPH_H  = PH - (GRAPH_Y - PY) - INFO_H - 44;
        final int COL_STEP = GRAPH_W / NUM_BRANCHES;
        final int TREE_H   = NUM_TIERS * TIER_STEP;
        final int MAX_SCR  = Math.max(0, TREE_H - GRAPH_H);

        SkillTree.SkillNode[] nodes = gp.player.skillTree.getNodes();
        if (nodes.length == 0) return;
        ensureSkillTreeCacheCapacity(nodes.length);
        int selected = Math.max(0, Math.min(gp.player.skillTree.selectedIndex, nodes.length - 1));

        // smooth scroll: fixed-point *10 stored in scrollOffset
        SkillTree.SkillNode selNode = nodes[selected];
        int targetScroll = Math.max(0, Math.min(
            selNode.col * TIER_STEP + TIER_STEP / 2 - GRAPH_H / 2, MAX_SCR));
        int sf = gp.player.skillTree.scrollOffset;
        int tf = targetScroll * 10;
        if (sf < tf) sf = Math.min(sf + Math.max(1, (tf - sf) / 5), tf);
        else if (sf > tf) sf = Math.max(sf - Math.max(1, (sf - tf) / 5), tf);
        gp.player.skillTree.scrollOffset = sf;
        int scrollPx = sf / 10;

        // virtual Y for each node (before scroll)
        int revealMaxCol = gp.player.skillTree.getRevealMaxCol();
        for (int i = 0; i < nodes.length; i++) {
            SkillTree.SkillNode node = nodes[i];
            skillTreeNodeX[i] = GRAPH_X + node.row * COL_STEP + COL_STEP / 2;
            skillTreeNodeY[i] = node.col * TIER_STEP + TIER_STEP / 2;
            int reqIndex = node.requires != null ? gp.player.skillTree.findIndexById(node.requires) : -1;
            skillTreeReqIndex[i] = reqIndex;
            boolean revealed = node.col <= revealMaxCol;
            skillTreeRevealed[i] = revealed;
            skillTreeCanUnlock[i] = revealed && !node.unlocked && gp.player.skillPoints >= node.cost
                && (node.requires == null || (reqIndex >= 0 && nodes[reqIndex].unlocked));
        }

        // full-screen dim
        g2.setColor(cachedColor(3, 4, 8, 215));
        g2.fillRect(0, 0, gp.screenWidth, gp.screenHeight);

        // panel background.
        drawPanel(PX, PY, PW, PH, THEME_SKILLTREE);

        g2.setFont(cachedFont(Font.PLAIN, 32f));
        g2.setColor(WOOD.gold());
        g2.drawString("Skill Tree", PX + 24, PY + 40);
        g2.setFont(cachedFont(Font.PLAIN, 16f));
        String pts = "Skill points: " + gp.player.skillPoints;
        g2.setColor(gp.player.skillPoints > 0 ? WOOD.gold() : WOOD.dim());
        g2.drawString(pts, PX + PW - 24 - cachedFM().stringWidth(pts), PY + 36);

        // branch headers
        int headerY = PY + 54;
        for (int b = 0; b < NUM_BRANCHES; b++) {
            int hx = GRAPH_X + b * COL_STEP;
            drawButton(hx + 6, headerY, COL_STEP - 12, 36, false);
            g2.setColor(SKILL_TREE_BRANCH_COLORS[b]);
            String bn = SKILL_TREE_BRANCH_NAMES[b];
            g2.drawString(bn, hx + (COL_STEP - cachedFM().stringWidth(bn)) / 2, headerY + 24);
        }

        // clip viewport
        g2.setClip(GRAPH_X, GRAPH_Y, GRAPH_W, GRAPH_H);
        int p = PixelUi.scaleFor(gp.screenHeight);

        // every skill needs the one above it in its own column
        for (int i = 0; i < nodes.length; i++) {
            int parent = skillTreeReqIndex[i];
            if (parent < 0) continue;
            int top = GRAPH_Y + skillTreeNodeY[parent] - scrollPx + NODE_R;
            int bottom = GRAPH_Y + skillTreeNodeY[i] - scrollPx - NODE_R;
            g2.setColor(nodes[i].unlocked ? SKILL_TREE_BRANCH_COLORS[nodes[i].row] : nodes[parent].unlocked ? WOOD.edge() : WOOD.button());
            g2.fillRect(skillTreeNodeX[i] - p, top, 2 * p, bottom - top);
        }

        for (int i = 0; i < nodes.length; i++) {
            SkillTree.SkillNode n = nodes[i];
            boolean revealed = skillTreeRevealed[i], canUnlock = skillTreeCanUnlock[i], isSel = i == selected;
            Color bc = SKILL_TREE_BRANCH_COLORS[n.row];
            int cx = skillTreeNodeX[i];
            int cy = GRAPH_Y + skillTreeNodeY[i] - scrollPx;
            if (cy + NODE_R + 24 < GRAPH_Y || cy - NODE_R > GRAPH_Y + GRAPH_H) continue;

            int size = 2 * NODE_R / p, left = cx - size * p / 2, top = cy - size * p / 2;
            PixelUi ui = PixelUi.at(g2, gp.screenHeight, left, top);
            if (isSel) ui.box(-2, -2, size + 4, size + 4, WOOD.gold(), WOOD.gold());
            ui.box(0, 0, size, size, n.unlocked ? WOOD.buttonHi() : WOOD.button(),
                    n.unlocked ? bc : canUnlock ? WOOD.gold() : WOOD.edgeLo());

            int mid = size / 2;
            if (n.unlocked) {
                for (int k = 0; k < 3; k++) ui.rect(mid - 4 + k, mid + k - 1, 1, 3, WOOD.text()); // a tick
                for (int k = 0; k < 5; k++) ui.rect(mid - 1 + k, mid + 1 - k, 1, 3, WOOD.text());
            } else {
                String mark = revealed ? String.valueOf(n.cost) : "?";
                g2.setFont(cachedFont(Font.PLAIN, 32f));
                g2.setColor(canUnlock ? WOOD.gold() : WOOD.dim());
                g2.drawString(mark, cx - cachedFM().stringWidth(mark) / 2, cy + 12);
            }

            if (revealed) {
                g2.setFont(cachedFont(Font.PLAIN, 16f));
                int nameX = cx - cachedFM().stringWidth(n.name) / 2, nameY = cy + NODE_R + 20;
                g2.setColor(WOOD.panel()); // keeps the line behind it out of the letters
                g2.fillRect(nameX - 4, nameY - 14, cachedFM().stringWidth(n.name) + 8, 18);
                g2.setColor(isSel ? WOOD.gold() : n.unlocked ? WOOD.text() : WOOD.dim());
                g2.drawString(n.name, nameX, nameY);
            }
        }
        g2.clearClip();

        // scroll indicator
        if (MAX_SCR > 0) {
            int barX = PX + PW - 8 * p, barH = GRAPH_H - 8;
            int tH = Math.max(20, barH * GRAPH_H / TREE_H);
            g2.setColor(WOOD.button());
            g2.fillRect(barX, GRAPH_Y + 4, 2 * p, barH);
            g2.setColor(WOOD.edge());
            g2.fillRect(barX, GRAPH_Y + 4 + (int) ((float) scrollPx / MAX_SCR * (barH - tH)), 2 * p, tH);
        }

        // info panel
        int infoX = PX + 18, infoY = PY + PH - INFO_H - 36, infoW = PW - 36;
        drawButton(infoX, infoY, infoW, INFO_H, false);
        SkillTree.SkillNode sel = nodes[selected];
        boolean selRev = skillTreeRevealed[selected];
        int textX = infoX + 18, lineY = infoY + 28;
        g2.setFont(cachedFont(Font.PLAIN, 16f));

        String tier = SKILL_TREE_BRANCH_NAMES[sel.row] + ", tier " + (sel.col + 1);
        g2.setColor(SKILL_TREE_BRANCH_COLORS[sel.row]);
        g2.drawString(tier, infoX + infoW - 18 - cachedFM().stringWidth(tier), lineY);
        g2.setColor(WOOD.gold());
        g2.drawString(selRev ? sel.name : "Unknown skill", textX, lineY);
        g2.setColor(WOOD.text());
        g2.drawString(selRev ? sel.description : getHiddenSkillTeaser(sel), textX, lineY + 24);

        int reqIndex = skillTreeReqIndex[selected];
        String status;
        Color statusColor = WOOD.dim();
        if (!selRev) status = "Unlock earlier skills to reveal this.";
        else if (sel.unlocked) { status = "Unlocked"; statusColor = SKILL_TREE_BRANCH_COLORS[3]; }
        else if (skillTreeCanUnlock[selected]) { status = "Enter: Unlock for " + sel.cost + " SP"; statusColor = WOOD.gold(); }
        else if (reqIndex >= 0 && !nodes[reqIndex].unlocked) status = "Needs " + nodes[reqIndex].name + " first, then " + sel.cost + " SP";
        else status = "Needs " + sel.cost + " SP";
        g2.setColor(statusColor);
        g2.drawString(status, textX, lineY + 52);

        g2.setColor(WOOD.dim());
        String hint = "W/S: Scroll   A/D: Branch   Enter: Unlock   Esc: Close";
        g2.drawString(hint, PX + (PW - cachedFM().stringWidth(hint)) / 2, PY + PH - 16);
    }

    private String getHiddenSkillTeaser(SkillTree.SkillNode node) {
        return switch (node.id) {
            case "SHOCKWAVE" -> "A close-range burst is waiting in this path.";
            case "VOID_SNARE" -> "A force that drags nearby enemies inward.";
            case "FROST_NOVA" -> "A cold eruption that can freeze enemies.";
            case "OVERDRIVE" -> "A brief surge that boosts speed and damage.";
            case "IRON_WILL" -> "A defensive trait that hardens you in battle.";
            case "WINDSTEP" -> "A mobility art linked to rapid evasive movement.";
            case "PHASE_TUNING" -> "A refinement that improves blink flow.";
            case "QUICK_RECOVERY" -> "Mastery of evasion: faster recovery and movement.";
            case "ARCANE_MASTERY" -> "Deep mana reserves drawn from arcane study.";
            default -> "A hidden skill tied to this branch's next power.";
        };
    }

    /** Draw a window background with a specific per-window theme. */
    public void drawSubWindow(int x, int y, int width, int height, PanelTheme theme) {
        drawPanel(x, y, width, height, theme);
    }

    /** Draw a window background with the default gold-on-dark theme. */
    public void drawSubWindow(int x, int y, int width, int height) {
        drawPanel(x, y, width, height, THEME_DEFAULT);
    }

    /** Window background, the same wood and copper frame as the HUD. */
    public void drawPanel(int x, int y, int width, int height, PanelTheme theme) {
        PixelUi.windowAt(g2, gp.screenHeight, x, y, width, height);
    }

    void drawButton(int x, int y, int w, int h, boolean selected) {
        PixelUi.buttonAt(g2, gp.screenHeight, x, y, w, h, selected);
    }

    /** A thin copper line under a window's title. */
    private void drawRule(int x, int y, int w) {
        g2.setColor(WOOD.edgeLo());
        g2.fillRect(x, y, w, PixelUi.scaleFor(gp.screenHeight));
    }

    /** Menu button background. Used by {@link Menu}, the declarative menu layer. */
    public void drawButton(int x, int y, int w, int h, PanelTheme theme, boolean selected) {
        PixelUi.buttonAt(g2, gp.screenHeight, x, y, w, h, selected);
    }

    // ── Package-private accessors used by Menu (keeps UI's caches/animation internal) ─────────
    /** Cached font lookup for the declarative {@link Menu} layer. */
    Font cachedFontFor(int style, float size) { return cachedFont(style, size); }
    /** Cached color lookup for the declarative {@link Menu} layer. */
    Color cachedColorFor(int r, int g, int b, int a) { return cachedColor(r, g, b, a); }
    /** Shared slow UI pulse (0..1) so Menu animations stay in sync with the rest of the UI. */
    float uiPulse() { return fastPulse(animTick, 1); }

    /** How far the selection arrow's size swings from neutral each pulse: 1±AMPLITUDE. */
    private static final float ARROW_PULSE_AMPLITUDE = 0.18f;

    /** Whether the selection-arrow asset loaded (see {@link #drawSelectionArrow}); callers that
     *  reserve extra layout space for the icon should skip that reservation if this is false. */
    boolean hasSelectionArrow() { return backArrowIcon != null; }

    /** Neutral (un-pulsed) width/height an arrow drawn by {@link #drawSelectionArrow} will use for
     *  a given font ascent. */
    int selectionArrowSize(int ascent) { return Math.round(ascent * 0.8f); }

    /** Widest the arrow ever gets, at the top of its pulse. Callers that center an icon+label unit
     *  (e.g. a "Back" row) must reserve this much room, not the neutral size, so the breathing
     *  animation never grows into the text. */
    int selectionArrowPeakSize(int ascent) {
        return Math.round(selectionArrowSize(ascent) * (1f + ARROW_PULSE_AMPLITUDE));
    }

    /**
     * Shared selection-arrow indicator: every menu (declarative {@link Menu} rows and the handful
     * of bespoke-drawn title screens) marks its selected/Back row with this image (arrow_back.png)
     * instead of a "←"/"→" character, Pixeloid Sans has no arrow glyphs at all, so drawString
     * silently rendered them as tofu boxes. Pulses by growing/shrinking around a fixed center point
     * (not opacity) so it reads as an animated icon without ever drifting into neighboring text.
     * {@code centerX}/{@code labelBaseline}+{@code ascent} anchor it the same way in every caller,
     * so it lines up identically across every window.
     */
    void drawSelectionArrow(GdxRenderer g2, int centerX, int labelBaseline, int ascent, Color tint) {
        drawPulsingArrow(g2, centerX, labelBaseline - ascent / 2, selectionArrowSize(ascent), tint);
    }

    /**
     * Compact variant for the small fixed-width nudge next to a non-centered menu row's label: a
     * fixed base size instead of one scaled off font ascent, since that nudge slot is a fixed few
     * pixels wide regardless of the menu's font size (mirrors the vector triangle it replaced).
     */
    void drawCompactSelectionArrow(GdxRenderer g2, int centerX, int centerY, Color tint) {
        drawPulsingArrow(g2, centerX, centerY, 11, tint);
    }

    private void drawPulsingArrow(GdxRenderer g2, int centerX, int centerY, int baseSize, Color tint) {
        if (backArrowIcon == null) return;
        float scale = 1f + ARROW_PULSE_AMPLITUDE * (2f * uiPulse() - 1f); // uiPulse() is 0..1 → sin is (2p-1)
        int size = Math.round(baseSize * scale);
        g2.drawImageTinted(backArrowIcon, centerX - size / 2, centerY - size / 2, size, size, tint, 1f);
    }

    /** Draw a stat value with colored delta indicator for inventory tooltips. Delta arrows are
     *  real triangles, not font glyphs -- Pixeloid Sans has no arrow characters at all. */
    private void drawStatComparison(int x, int y, String label, int diff, boolean equipped) {
        g2.setColor(cachedColor(180, 180, 180));
        g2.drawString(label, x, y);
        int textX = x + cachedFM().stringWidth(label);
        if (equipped) {
            g2.setColor(cachedColor(240, 190, 90));
            g2.drawString(" (equipped)", textX, y);
        } else if (diff > 0) {
            g2.setColor(cachedColor(80, 220, 80));
            g2.fillTriangle(gfx.GdxRenderer.TriangleDir.UP, textX + 4, y - 10, 8, 10);
            g2.drawString("+" + diff, textX + 16, y);
        } else if (diff < 0) {
            g2.setColor(cachedColor(220, 80, 80));
            g2.fillTriangle(gfx.GdxRenderer.TriangleDir.DOWN, textX + 4, y - 10, 8, 10);
            g2.drawString("" + diff, textX + 16, y);
        }
    }

    public int getXforCenteredText(String text) {

        int length = cachedFM().stringWidth(text);
        int x = gp.screenWidth/2 - length/2;
        return x;
    }
    public int getXforAlignToRightText(String text, int tailX) {

        int length = cachedFM().stringWidth(text);
        int x = tailX - length;
        return x;

    }

    public String getTitleScreenBackgroundImage() {
        if((int)(Math.random() * 100) % 2 == 0)
            return "/res/background_royal.png";
        else
            return "/res/background.png";
    }

    /** Total row count for the friends screen: friend + syncing + pending-request entries + menu options. */
    public int friendsTotalRows() {
        return gp.friendsListManager.getFriends().size()
                + gp.friendsListManager.getPendingLocalAdds().size()
                + gp.friendsListManager.getPendingRequests().size()
                + friendsMenuOptions().length;
    }

    /** Bottom menu options, CLAIM USERNAME only shows up before a username has been claimed. */
    private String[] friendsMenuOptions() {
        boolean hasUsername = gp.friendsListManager.getClaimedUsername() != null;
        if (friendsClaimMode) {
            return new String[]{ "TYPE USERNAME: " + friendsNewName + (((animTick / 20) % 2 == 0) ? "_" : ""), "BACK" };
        }
        if (friendsAddMode) {
            return new String[]{ "TYPE USERNAME: " + friendsNewName + (((animTick / 20) % 2 == 0) ? "_" : ""), "BACK" };
        }
        if (friendsNfcWaiting) {
            String dots = ".".repeat(((animTick / 20) % 3) + 1);
            return new String[]{ "WAITING FOR TAP" + dots, "BACK" };
        }
        String addLabel = platform.NfcFriend.isSupported() ? "TAP TO ADD FRIEND" : "ADD FRIEND";
        return hasUsername
            ? new String[]{ addLabel, "BACK" }
            : new String[]{ addLabel, "CLAIM USERNAME", "BACK" };
    }

    // FRIENDS LIST (titleScreenState 5)
    public void drawFriendsList() {
        int panelW = 560, panelH = 520;
        int px = (gp.screenWidth - panelW) / 2;
        int py = (gp.screenHeight - panelH) / 2;

        drawSubWindow(px, py, panelW, panelH);

        g2.setFont(cachedFont(Font.PLAIN, 32F));
        g2.setColor(WOOD.gold());
        String text = "FRIENDS";
        int tw = cachedFM().stringWidth(text);
        g2.drawString(text, px + (panelW - tw) / 2, py + 38);

        String claimedUsername = gp.friendsListManager.getClaimedUsername();
        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.dim());
        String uLine = claimedUsername != null ? "Your username: " + claimedUsername : "No username claimed yet";
        int uw = cachedFM().stringWidth(uLine);
        g2.drawString(uLine, px + (panelW - uw) / 2, py + 63);

        drawRule(px + 30, py + 74, panelW - 60);

        ArrayList<String> friends = gp.friendsListManager.getFriends();
        List<String> syncing = gp.friendsListManager.getPendingLocalAdds();
        ArrayList<String> requests = gp.friendsListManager.getPendingRequests();
        int listStartY = py + 94;
        int entryH = 44;
        int entryW = panelW - 60;
        int entryX = px + 30;
        int maxVisible = 5;
        int rowCount = friends.size() + syncing.size() + requests.size();
        int scrollOffset = Math.max(0, Math.min(friendsSelection, rowCount - 1) - maxVisible + 1);
        if (friendsSelection >= rowCount) scrollOffset = Math.max(0, rowCount - maxVisible); // cursor on menu items

        if (rowCount == 0) {
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.dim());
            String empty = "No friends yet. Add one below!";
            int ew = cachedFM().stringWidth(empty);
            g2.drawString(empty, px + (panelW - ew) / 2, listStartY + 30);
        } else {
            for (int i = scrollOffset; i < Math.min(rowCount, scrollOffset + maxVisible); i++) {
                boolean isSyncing = i >= friends.size() && i < friends.size() + syncing.size();
                boolean isRequest = i >= friends.size() + syncing.size();
                String name = isRequest ? requests.get(i - friends.size() - syncing.size())
                        : isSyncing ? syncing.get(i - friends.size())
                        : friends.get(i);
                int ey = listStartY + (i - scrollOffset) * (entryH + 6);
                boolean sel = (friendsSelection == i);

                drawButton(entryX, ey, entryW, entryH, sel);

                g2.setFont(cachedFont(Font.PLAIN, 16F));
                g2.setColor(isSyncing ? cachedColor(180, 175, 160, 160) : (sel ? Color.WHITE : WOOD.dim()));
                g2.drawString(name, entryX + 16, ey + entryH / 2 + 5);

                if (isRequest) {
                    g2.setFont(cachedFont(Font.PLAIN, 16F));
                    g2.setColor(sel ? WOOD.gold() : WOOD.dim());
                    String tag = sel ? "Enter: Yes  Delete: No" : "REQUEST";
                    int tagW = cachedFM().stringWidth(tag);
                    g2.drawString(tag, entryX + entryW - tagW - 14, ey + entryH / 2 + 5);
                } else if (isSyncing) {
                    g2.setFont(cachedFont(Font.PLAIN, 16F));
                    g2.setColor(WOOD.dim());
                    String tag = "SYNCING";
                    int tagW = cachedFM().stringWidth(tag);
                    g2.drawString(tag, entryX + entryW - tagW - 14, ey + entryH / 2 + 5);
                } else {
                    g2.setColor(cachedColor(80, 200, 100, sel ? 200 : 100));
                    g2.fillRect(entryX + entryW - 20, ey + entryH / 2 - 4, 8, 8);
                }
            }
        }

        int menuStartY = listStartY + Math.min(rowCount, maxVisible) * (entryH + 6) + 20;
        if (rowCount == 0) menuStartY = listStartY + 60;

        String[] options = friendsMenuOptions();
        int optH = 36;
        int optW = panelW - 100;
        int optX = px + 50;

        for (int i = 0; i < options.length; i++) {
            int idx = rowCount + i;
            int oy = menuStartY + i * (optH + 8);
            boolean typing = friendsAddMode || friendsClaimMode;
            boolean sel = (friendsSelection == idx) || (typing && i == 0);

            drawButton(optX, oy, optW, optH, sel);

            g2.setFont(cachedFont(Font.PLAIN, 16F));
            text = options[i];
            tw = cachedFM().stringWidth(text);
            g2.setColor(sel ? WOOD.gold() : WOOD.dim());
            g2.drawString(text, optX + (optW - tw) / 2, oy + optH / 2 + 6);
        }

        if (!friendsStatusMessage.isEmpty()) {
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.gold());
            int sw = cachedFM().stringWidth(friendsStatusMessage);
            g2.drawString(friendsStatusMessage, px + (panelW - sw) / 2, py + panelH - 34);
        }

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.dim());
        String hint = (friendsAddMode || friendsClaimMode)
            ? (onAndroid() ? "Type the name in the dialog" : "Enter: Confirm   Esc: Cancel")
            : friendsNfcWaiting
                ? "Hold your phone against a friend's phone   [Esc] Cancel"
                : onAndroid()
                    ? "Tap a request twice to accept it"
                    : "Enter: Select   Delete: Remove   Esc: Back";
        int hw = cachedFM().stringWidth(hint);
        g2.drawString(hint, px + (panelW - hw) / 2, py + panelH - 16);
     }

    // JOIN GAME (titleScreenState 6), guest side of local BLE multiplayer, see
    // main.BleMultiplayerSession's class doc. Tap the host's phone to connect directly over BLE.
    public void drawJoinGameScreen() {
        int panelW = 480, panelH = 260;
        int px = (gp.screenWidth - panelW) / 2;
        int py = (gp.screenHeight - panelH) / 2;

        drawSubWindow(px, py, panelW, panelH);

        g2.setFont(cachedFont(Font.PLAIN, 32F));
        g2.setColor(WOOD.gold());
        String title = "JOIN GAME";
        int tw = cachedFM().stringWidth(title);
        g2.drawString(title, px + (panelW - tw) / 2, py + 46);

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.dim());
        String body = joinGameNfcWaiting
            ? "Waiting for tap" + ".".repeat(((animTick / 20) % 3) + 1)
            : "Tap your phone against a host's phone\nthat has INVITE PLAYER open.";
        int by = py + 100;
        for (String line : body.split("\n")) {
            int lw = cachedFM().stringWidth(line);
            g2.drawString(line, px + (panelW - lw) / 2, by);
            by += 22;
        }

        if (!joinGameStatusMessage.isEmpty()) {
            g2.setFont(cachedFont(Font.PLAIN, 16F));
            g2.setColor(WOOD.gold());
            int sw = cachedFM().stringWidth(joinGameStatusMessage);
            g2.drawString(joinGameStatusMessage, px + (panelW - sw) / 2, py + panelH - 46);
        }

        g2.setFont(cachedFont(Font.PLAIN, 16F));
        g2.setColor(WOOD.dim());
        String hint = "Esc: Back";
        int hw2 = cachedFM().stringWidth(hint);
        g2.drawString(hint, px + (panelW - hw2) / 2, py + panelH - 16);
    }
}
