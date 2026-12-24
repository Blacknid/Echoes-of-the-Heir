package audio;

/**
 * Sound effect indices as named constants.
 * Eliminates magic numbers when calling playSE() / playMusic().
 */
public final class SFX {
    private SFX() {}

    public static final int MAIN_THEME    = 0;
    public static final int CANVAS_VILLAGE = 1;
    public static final int AWAKENING_CAVE = 2;
    public static final int DOOR           = 3;
    public static final int EQUIP          = 4;
    public static final int MENU_SELECT    = 5;
    public static final int GAME_OVER      = 6;
    public static final int GOT_GEM        = 7;
    public static final int VICTORY        = 8;
    public static final int MENU_CURSOR    = 9;
    public static final int PLAYER_HIT     = 10;
    public static final int MONSTER_HIT    = 11;
    public static final int WEAPON_SWING   = 12;
    public static final int LEVEL_UP       = 13;
    public static final int ARROW          = 14;
    public static final int MUSIC_BOX_1    = 15;
    public static final int DIALOGUE_TYPE  = 16;

    // The sounds of a fight, res/sound/combat. A hit is the blow itself plus what it lands on.
    public static final int HIT_LIGHT      = 17;
    public static final int HIT_HEAVY      = 18;
    public static final int KILL           = 19;
    public static final int SPLAT          = 20;
    public static final int METAL          = 21;
    public static final int WOOD           = 22;
    public static final int ICE            = 23;
    public static final int GHOST          = 24;
    public static final int SWING_HEAVY    = 25;
    public static final int DASH           = 26;
    public static final int SPIN           = 27;
    public static final int CUT            = 28;
    public static final int CHARGED        = 29;
    public static final int DODGE          = 30;
    public static final int WARN           = 31;

    // The weather, res/sound/weather. The two rains go round and round, see AudioManager.ambience.
    public static final int RAIN           = 32;
    public static final int RAIN_INSIDE    = 33;
    public static final int THUNDER        = 34;
    public static final int WIND           = 35;

    // What a place sounds like, res/sound/ambience; see environment.Ambience. The first six go round and round.
    public static final int BREEZE         = 36;
    public static final int CRICKETS       = 37;
    public static final int CAVE           = 38;
    public static final int COLD_WIND      = 39;
    public static final int WAVES          = 40;
    public static final int RUMBLE         = 41;
    public static final int BIRD           = 42; // and the next two
    public static final int OWL            = 45;
    public static final int DROP           = 46; // and the next two
    public static final int CRACK          = 49; // and the next one
    public static final int LOON           = 51;
    public static final int CREAK          = 52;
    public static final int CHAINS         = 53;
    public static final int THUD           = 54;

    // Steps, res/sound/steps: three of each.
    public static final int STEP_GRASS     = 55;
    public static final int STEP_DIRT      = 58;
    public static final int STEP_STONE     = 61;
    public static final int STEP_WOOD      = 64;
    public static final int STEP_WATER     = 67;

    public static final int SCRAPE         = 70; // a crate that is pushed
    public static final int BREAK_WOOD     = 71;
    public static final int BREAK_CLAY     = 72;
    public static final int MEMORY         = 73; // a memory returns

    // Somebody walks through plants, res/sound/plants: three of each, and one for a dash.
    public static final int RUSTLE_GRASS   = 74;
    public static final int RUSTLE_BUSH    = 77;
    public static final int RUSTLE_REEDS   = 80;
    public static final int RUSTLE_LEAVES  = 83;
    public static final int RUSTLE_DASH    = 86;
    public static final int HIT_PLANT      = 87; // a blade goes into one; and the next two

    // Notes for the music game: played at an exact pitch, see AudioManager.playNote
    public static final int FLUTE          = 90; // a short G5
    public static final int FLUTE_LONG     = 91;
    public static final int LUTE           = 92; // a G3
    public static final int SQUEAK         = 93;

    public static final int BRUSH          = 94; // a wide brush over canvas

    // The bosses, res/sound/bosses
    public static final int TREE_WAKES     = 95;
    public static final int TREE_SPLITS    = 96;
    public static final int TREE_FALLS     = 97;
    public static final int WAIL           = 98;
    public static final int MASK_BREAKS    = 99;
    public static final int BITE           = 100;

    public static final int WATERFALL      = 101; // goes round
    public static final int BOING          = 102;

    /** What a monster sounds like when hit (monsters.json: hitSound), or -1. */
    public static int material(String name) {
        return switch (name == null ? "" : name.trim().toLowerCase()) {
            case "splat" -> SPLAT;
            case "metal" -> METAL;
            case "wood"  -> WOOD;
            case "ice"   -> ICE;
            case "ghost" -> GHOST;
            default      -> -1;
        };
    }
}
