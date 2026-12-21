package data;

import java.io.Serializable;
import java.util.ArrayList;

public class GameState implements Serializable {

    private static final long serialVersionUID = 2L;

    public int playerX;
    public int playerY;
    public int playerZ;
    public int direction;
    public String mapID;

    /** Which rules the numbers below belong to, see SaveLoad.BALANCE; 0 in older saves. */
    public int balance;
    public int level;
    public int maxHealth;
    public int health;
    public int maxMana;
    public int mana;
    public int strength;
    public int dexterity;
    public int exp;
    public int nextLevelExp;
    public int coin;

    public int skillPoints;
    public boolean dashUnlocked;
    public boolean shockwaveUnlocked;
    public boolean voidSnareUnlocked;
    public boolean frostNovaUnlocked;
    public boolean overdriveUnlocked;

    public ArrayList<String> itemNames = new ArrayList<>();
    public ArrayList<Integer> itemAmounts = new ArrayList<>();
    public int currentWeaponSlot;
    public int currentShieldSlot;

    public String[] mapObjectNames;
    public int[] mapObjectWorldX;
    public int[] mapObjectWorldY;
    public String[] mapObjectLootName;
    public boolean[] mapObjectOpened;
    /** Each object's id in the map file, 0 if it was dropped there by something. */
    public int[] mapObjectIds;
    /**
     * Every object the map file had when this was saved, after a leading 0. One that is in here but not in
     * mapObjectIds was picked up; one that is missing here was added to the map later. Null in older saves.
     */
    public int[] mapObjectsKnown;

    public ArrayList<String> collectedFragmentIds = new ArrayList<>();
    public int totalFragmentsCollected;

    public boolean boss1Defeated;
    public boolean boss2Defeated;
    public boolean boss3Defeated;
    public boolean boss4Defeated;

    public int storyAct;           // 0=tutorial, 1=shatterLake, 2=ashenWoods, 3=citadel, 4=gallery, 5=frame
    public int endingChosen;       // 0=none, 1=confront, 2=sacrifice, 3=forgive

    public ArrayList<String> openedGates = new ArrayList<>();

    public ArrayList<String> claimedNPCFragments = new ArrayList<>();
    public ArrayList<String> metNPCs = new ArrayList<>();
    public ArrayList<String> completedSideQuests = new ArrayList<>();

    /** Remaining shop stock, encoded as "shopId:itemId=count" (only finite-stock listings appear). */
    public ArrayList<String> shopStock = new ArrayList<>();

    /** Explored parts of each map and the map pin, the way {@link map.Travels} writes them. */
    public ArrayList<String> exploredMaps = new ArrayList<>();
    public String mapPin = "";

    /** What the player put down on any map, see {@link map.MapManager#saveLeft}. Null in older saves. */
    public ArrayList<String> itemsLeft = new ArrayList<>();

    /** Unlocked skill tree node IDs, supersedes the individual boolean fields. */
    public ArrayList<String> unlockedSkillNodes = new ArrayList<>();
    public ArrayList<String> questIds = new ArrayList<>();
    public ArrayList<String> questNames = new ArrayList<>();
    public ArrayList<String> questDescriptions = new ArrayList<>();
    public ArrayList<Integer> questProgress = new ArrayList<>();
    public ArrayList<Integer> questTargets = new ArrayList<>();
    public ArrayList<Integer> questCurrentSteps = new ArrayList<>();
    public ArrayList<Integer> questStepProgress = new ArrayList<>();
    public ArrayList<String> dialogueChoicesMade = new ArrayList<>(); // key=value pairs

    public long timestamp;
}
