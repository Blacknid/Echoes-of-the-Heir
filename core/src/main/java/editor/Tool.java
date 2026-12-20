package editor;

import java.util.Set;

/**
 * The map editor's tools, in menu order. Each one does a single job with the left button; the right
 * button undoes that same job (a flower tool only pulls out plants, a wall tool only removes walls).
 *
 * <p>The icon is {@code res/ui/editor/<icon>.png}, 16x16: repaint the file to change it.
 */
enum Tool {
    BRUSH  ("brush",   "Brush",   "Paint tiles",       "Paint",       "Erase"),
    BUCKET ("bucket",  "Bucket",  "Fill an area",      "Fill",        "Erase"),
    FLOWER ("flower",  "Seeds",   "Grass & flowers",   "Plant",       "Pull out"),
    TREE   ("tree",    "Sapling", "Trees & statues",   "Place",       "Remove"),
    CRATE  ("crate",   "Crate",   "Crates & vases",    "Place",       "Remove"),
    WALL   ("wall",    "Stop sign", "Block the way",   "Drag a wall", "Remove"),
    HAND   ("hand",    "Glove",   "Move things",       "Grab & drag", "Remove"),
    BROOM  ("broom",   "Broom",   "Clean up",          "Sweep",       null),
    DROPPER("dropper", "Dropper", "Copy from map",     "Copy",        null),
    PATH   ("path",    "Path",    "Roads & ground",    "Paint",       "Erase"),
    PERSON ("person",  "People",  "Characters",        "Place or choose", "Remove"),
    MONSTER("monster", "Monsters", "Monsters",         "Place or choose", "Remove"),
    CHEST  ("chest",   "Treasure", "Chests & items",   "Place or choose", "Remove"),
    DOOR   ("door",    "Ways",    "Doors & exits",     "Place or choose", "Remove"),
    SECRET ("secret",  "Secrets", "Puzzles & secrets", "Place or choose", "Remove");

    final String icon, title, job;
    /** What each mouse button does, for the on-screen hint. Null if it does nothing. */
    final String left, right;

    Tool(String icon, String title, String job, String left, String right) {
        this.icon = icon;
        this.title = title;
        this.job = job;
        this.left = left;
        this.right = right;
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
