package editor;

import java.util.Set;

/**
 * The map editor's tools. The first nine have the keys 1 to 9, the others a letter. Each one does a single job with the left
 * button; the right button undoes that same job (a flower tool only pulls out plants, a wall tool only removes walls).
 *
 * <p>The icon is {@code res/ui/editor/<icon>.png}, 16x16: repaint the file to change it.
 */
enum Tool {
    BRUSH  ('1', "brush",   "Brush",    "Paint",           "Erase",    "Paints the tiles you choose in the sheet."),
    BUCKET ('2', "bucket",  "Bucket",   "Fill",            "Erase",    "Fills everything that has the same tile and touches."),
    FLOWER ('3', "flower",  "Seeds",    "Plant",           "Pull out", "Grass and flowers."),
    TREE   ('4', "tree",    "Sapling",  "Place",           "Remove",   "Trees and statues."),
    CRATE  ('5', "crate",   "Crate",    "Place",           "Remove",   "Crates, vases and all that can be broken or pushed."),
    WALL   ('6', "wall",    "Stop sign", "Drag a wall",    "Remove",   "Drag a box where nobody may walk."),
    HAND   ('7', "hand",    "Glove",    "Grab & drag",     "Remove",   "Moves one thing to another place."),
    BROOM  ('8', "broom",   "Broom",    "Sweep",           null,       "Sweeps away things, tiles or walls."),
    DROPPER('9', "dropper", "Dropper",  "Copy",            null,       "Takes what you click, and the tool that places it. The middle button does the same."),
    PATH   ('P', "path",    "Path",     "Paint",           "Erase",    "Roads and ground with the right edges."),
    WATER  ('U', "water",   "Water",    "Paint",           "Erase",    "Ponds and rivers with their shore, to swim in or not."),
    CLIFF  ('H', "cliff",   "Cliffs",   "Paint a hill",    "Cut off",  "Hills, rooms and long walls. Choose the height, and it finds the tiles."),
    PERSON ('N', "person",  "People",   "Place or choose", "Remove",   "Villagers and others to talk to."),
    MONSTER('M', "monster", "Monsters", "Place or choose", "Remove",   "Monsters, alone or in a group."),
    CHEST  ('C', "chest",   "Treasure", "Place or choose", "Remove",   "Chests, items on the ground and the wish board."),
    DOOR   ('E', "door",    "Ways",     "Place or choose", "Remove",   "Doors, exits and the spots where they arrive."),
    SECRET ('Q', "secret",  "Secrets",  "Place or choose", "Remove",   "Levers, plates, gates and all for puzzles."),
    NATURE ('R', "nature",  "Nature",   "Drag a box",      "Throw away", "Fills a box with plants, trees and rocks by itself."),
    SELECT ('B', "select",  "Select",   "Drag a box",      "Let go",   "Copies, moves or turns a part of the map. Keeps it as a stamp.");

    /** How they stand in the menu, and what each row is called. */
    static final Tool[][] ROWS = { { BRUSH, BUCKET, PATH, WATER, CLIFF, FLOWER, TREE }, { CRATE, PERSON, MONSTER, CHEST, DOOR, SECRET, NATURE },
        { SELECT, HAND, WALL, BROOM, DROPPER } };
    static final String[] ROW_NAMES = { "Draw", "Put", "Edit" };

    final char key;
    final String icon, title, about;
    /** What each mouse button does, for the on-screen hint. Null if it does nothing. */
    final String left, right;

    Tool(char key, String icon, String title, String left, String right, String about) {
        this.key = key;
        this.icon = icon;
        this.title = title;
        this.left = left;
        this.right = right;
        this.about = about;
    }

    static Tool byKey(int code) {
        String name = com.badlogic.gdx.Input.Keys.toString(code);
        for (Tool t : values()) if (name != null && name.length() == 1 && name.charAt(0) == t.key) return t;
        return null;
    }

    boolean paintsTiles() { return this == BRUSH || this == BUCKET; }

    /** Scatters objects under a brush. */
    boolean placesObjects() { return this == FLOWER || this == TREE || this == CRATE; }

    /** Places one thing at a time, which can be chosen again later to change it. */
    boolean placesSingles() { return this == PERSON || this == MONSTER || this == CHEST || this == DOOR || this == SECRET; }

    /** Object types this tool places and removes; null for the tools that handle all of them. */
    Set<String> types() {
        return switch (this) {
            case FLOWER -> Set.of("IT_GrassPatch", "IT_Grass");
            case TREE -> Set.of("IT_Prop");
            case CRATE -> Set.of("Breakable");
            case PERSON -> Set.of("NPC_Generic");
            case MONSTER -> Set.of("Monster");
            case CHEST -> Set.of("Chest", "Item", "Board");
            case DOOR -> Set.of("Door", "MapTransition", "SpawnPoint");
            case SECRET -> Things.SECRETS;
            default -> null;
        };
    }
}
