package entity;

import gfx.geom.IntPolygon;
import gfx.geom.Rect;
import main.GamePanel;

/** Walks the hero into and out of a pond, in a game without a window. Run: {@code ./gradlew :core:runSwimSelfTest} */
public final class SwimSelfTest {

    private static final int[][] WAYS = { { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 } };
    private static final String[] NAMES = { "up", "down", "left", "right" };

    private static GamePanel gp;
    private static Player hero;
    private static int failures, left, top, size;                 // of the pond, in world pixels

    public static void main(String[] args) {
        gp = main.HeadlessGame.boot(1);
        gp.changeMap("harvest_road", 22, 80);
        gp.gameState = GamePanel.playState;
        hero = gp.player;
        for (Entity[] all : new Entity[][] { gp.iTile, gp.monster, gp.npc, gp.obj }) java.util.Arrays.fill(all, null);
        if (!findRoom()) {
            System.out.println("no open ground for the test");
            System.exit(1);
        }
        hero.dashUnlocked = true;
        for (int w = 0; w < 4; w++) {
            int dx = WAYS[w][0], dy = WAYS[w][1];
            String name = NAMES[w];
            pond(false, -1, false);
            edge(dx, dy, -30);
            wait(60);
            check(name + ": dry on the grass", !hero.isSwimming && !hero.swim.isBusy());

            edge(dx, dy, share(dx, dy, 0.45f));
            int x = hero.worldX, y = hero.worldY;
            wait(10);
            check(name + ": stands for a moment", !hero.isSwimming && !hero.swim.isBusy() && hero.worldX == x && hero.worldY == y);
            wait(50);
            check(name + ": then slips in", hero.isSwimming && under() > 0.9f);

            edge(dx, dy, share(dx, dy, 0.45f));
            wait(10);
            walk(-dx, -dy, 30);
            check(name + ": walks away dry", !hero.isSwimming && under() < 0.1f);

            pond(true, -1, false);
            edge(dx, dy, share(dx, dy, 0.45f));
            wait(120);
            check(name + ": a firm bank holds", !hero.isSwimming && !hero.swim.isBusy());
            walk(dx, dy, 40);
            check(name + ": but one can walk in", hero.isSwimming);

            // Over to the other side, and out there.
            pond(false, -1, false);
            edge(dx, dy, 60);
            wait(2);
            check(name + ": swims", hero.isSwimming);
            boolean climbed = false;
            int flips = 0;
            boolean was = true;
            for (int i = 0; i < 400 && !(climbed && !hero.swim.isBusy()); i++) {
                walk(dx, dy, 1);
                climbed |= hero.swim.isBusy();
                if (hero.isSwimming != was) flips++;
                was = hero.isSwimming;
            }
            check(name + ": climbs out", climbed && !hero.isSwimming && under() < 0.05f);
            check(name + ": at once, not back and forth (" + flips + ")", flips == 1);
            check(name + ": not into a wall", !gp.cChecker.hitsWall(hero, body(), true));

            edge(dx, dy, -90);
            hero.direction = w == 0 ? Entity.DIR_UP : w == 1 ? Entity.DIR_DOWN : w == 2 ? Entity.DIR_LEFT : Entity.DIR_RIGHT;
            wait(120);                                            // until one can dash again
            boolean flew = false;
            for (int i = 0; i < 60 && !hero.isSwimming; i++) {
                if (i == 0) gp.keyH.dashPressed = true;
                walk(dx, dy, 1);
                flew |= hero.isHopping();
            }
            check(name + ": dives in", flew && hero.isSwimming && under() > 0.9f && !hero.isDashing());
            float before = far(dx, dy);
            wait(40);
            check(name + ": glides on after it", (far(dx, dy) - before) > 20 && hero.isSwimming);

            // No room behind the bank: they stay in the water.
            pond(false, -1, false);
            edge(-dx, -dy, 50);
            wait(2);
            for (int i = 0; i < 6; i++) {
                tile.interactiveTile crate = new tile.interactiveTile(gp, 0, 0);
                crate.collision = true;
                crate.solidArea.setBounds(0, 0, 64, 64);
                crate.worldX = left + (dx > 0 ? size + 2 : dx < 0 ? -66 : i * 64);
                crate.worldY = top + (dy > 0 ? size + 2 : dy < 0 ? -66 : i * 64);
                gp.iTile[i] = crate;
            }
            boolean inside = false;
            for (int i = 0; i < 300; i++) {
                walk(dx, dy, 1);
                for (int k = 0; k < 6; k++) inside |= new Rect(gp.iTile[k].worldX, gp.iTile[k].worldY, 64, 64).intersects(hero.ground()); // things block the feet
            }
            check(name + ": does not climb into things", !inside);
            java.util.Arrays.fill(gp.iTile, null);

            // Water that runs carries them to the bank, and leaves them there.
            pond(false, w, false);
            edge(-dx, -dy, size - 60);
            hero.worldX = left + size / 2 - 32;
            hero.worldY = top + size / 2 - 53;
            wait(2);
            before = far(dx, dy);
            wait(60);
            check(name + ": is carried along", hero.isSwimming && far(dx, dy) - before > 30);
            wait(400);
            check(name + ": but not onto the bank", hero.isSwimming && under() >= 0.7f);
        }

        // Along a slanted shore, back and forth: no flicker.
        pond(true, -1, true);
        for (int s = -40; s <= 40; s += 4) {
            hero.worldX = left + size / 4 - 32 + s;
            hero.worldY = top + size / 4 - 53 + s / 2;
            hero.swim.stop();
            hero.isSwimming = false;
            int flips = 0;
            boolean was = false;
            for (int i = 0; i < 120; i++) {
                walk(i / 20 % 2 == 0 ? 1 : -1, i / 20 % 2 == 0 ? -1 : 1, 1);
                if (hero.isSwimming != was) flips++;
                was = hero.isSwimming;
            }
            check("slanted shore at " + s + ": does not flicker (" + flips + ")", flips <= 2);
        }

        // A river as wide as one tile.
        gp.eHandler.reset();
        gp.eHandler.registerWaterZone(new Rect(left + size / 2, top, 64, size), false, -1);
        hero.isSwimming = false;
        hero.worldX = left + size / 2 - 32 - 40;
        hero.worldY = top + size / 2;
        boolean swam = false;
        for (int i = 0; i < 260; i++) {
            walk(1, 0, 1);
            swam |= hero.isSwimming;
        }
        check("a narrow river: in and out on the other side", swam && !hero.isSwimming && hero.getCenterX() > left + size / 2 + 64);

        bridges();
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILURES");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** A flat bridge over the middle of the pond, from bank to bank, once this way and once that. */
    private static void bridges() {
        for (int w = 0; w < 4; w++) {
            int dx = WAYS[w][0], dy = WAYS[w][1];
            boolean upright = dx != 0;                            // it lies across the way one swims
            String name = "bridge, " + NAMES[w];
            Rect planks = upright ? new Rect(left + size / 2 - 64, top - 64, 128, size + 128) : new Rect(left - 64, top + size / 2 - 64, size + 128, 128);

            pond(false, -1, false);
            gp.eHandler.secrets.testWays(java.util.List.of(planks), java.util.List.of());
            edge(dx, dy, 50);
            wait(2);
            check(name + ": swims", hero.isSwimming);
            boolean dry = false, below = false;
            for (int i = 0; i < 400 && far(dx, dy) < far(dx, dy, planks) + 40; i++) {
                walk(dx, dy, 1);
                dry |= !hero.isSwimming || hero.swim.isBusy();
                below |= planks.intersects(hero.ground());
            }
            check(name + ": goes below it, and never up", below && !dry && far(dx, dy) >= far(dx, dy, planks) + 40);

            // Below it towards the bank where it ends: not up through the planks.
            hero.worldX = planks.x + planks.width / 2 - 32;
            hero.worldY = planks.y + planks.height / 2 - 53;
            hero.isSwimming = true;
            boolean up = false;
            for (int i = 0; i < 300; i++) {
                walk(upright ? 0 : 1, upright ? 1 : 0, 1);
                up |= !hero.isSwimming || hero.swim.isBusy();
            }
            check(name + ": not up through the planks", !up);

            // Over it on foot, from bank to bank.
            hero.isSwimming = false;
            hero.worldX = upright ? planks.x + planks.width / 2 - 32 : left - 60;
            hero.worldY = upright ? top - 90 : planks.y + planks.height / 2 - 53;
            boolean wet = false;
            for (int i = 0; i < 170; i++) {
                walk(upright ? 0 : 1, upright ? 1 : 0, 1);
                wet |= hero.isSwimming;
            }
            check(name + ": is walked over dry", !wet && (upright ? hero.worldY > top + size - 20 : hero.worldX > left + size - 20));

            // Standing at its side, then off it.
            hero.worldX = planks.x + planks.width / 2 - 32;
            hero.worldY = planks.y + planks.height / 2 - 53;
            hero.glide(0, 0, 0);
            for (int i = 0; i < 60 && gp.shoreline.under(hero.ground()).share() < 0.4f; i++) {
                hero.worldX += dx * 2;
                hero.worldY += dy * 2;
            }
            wait(90);
            check(name + ": one does not slip off it", !hero.isSwimming && !hero.swim.isBusy());
            walk(dx, dy, 40);
            check(name + ": but one can step off", hero.isSwimming);

            // A crate that has sunk is no bridge: one gets up on it.
            pond(false, -1, false);
            Rect crate = new Rect(left + size / 2 - 64, top + size / 2 - 64, 128, 128);
            gp.eHandler.secrets.testWays(java.util.List.of(), java.util.List.of(crate));
            edge(dx, dy, 50);
            wait(2);
            boolean on = false;
            for (int i = 0; i < 300 && !on; i++) {
                walk(dx, dy, 1);
                on = !hero.isSwimming && !hero.swim.isBusy();
            }
            check(name + ": up on a sunken crate", on && crate.intersects(hero.ground()));
        }
    }

    /** Where the far side of this is, for the corner of the hero. */
    private static float far(int dx, int dy, Rect r) {
        return dx > 0 ? r.x + r.width - 32 : dx < 0 ? -(r.x - 32) : dy > 0 ? r.y + r.height - 53 : -(r.y - 53);
    }

    /** 14 by 14 tiles with no wall in them; the pond is in the middle. */
    private static boolean findRoom() {
        size = 6 * 64;
        for (int r = 1; r < gp.tileM.currentMapRows - 15; r++) for (int c = 1; c < gp.tileM.currentMapCols - 15; c++) {
            if (gp.cChecker.hitsWall(new Rect(c * 64, r * 64, 14 * 64, 14 * 64))) continue;
            left = (c + 4) * 64;
            top = (r + 4) * 64;
            return true;
        }
        return false;
    }

    private static void pond(boolean firm, int flowsTo, boolean slanted) {
        gp.eHandler.reset();
        int way = flowsTo < 0 ? -1 : new int[] { Entity.DIR_UP, Entity.DIR_DOWN, Entity.DIR_LEFT, Entity.DIR_RIGHT }[flowsTo];
        gp.eHandler.registerWaterZone(slanted ? new IntPolygon(new int[] { left + size / 2, left + size, left + size, left }, new int[] { top, top, top + size, top + size / 2 }, 4)
            : new Rect(left, top, size, size), firm, way);
    }

    /** Put them by the bank from which one gets into the pond this way, with the middle of the feet so many pixels over the water. */
    private static void edge(int dx, int dy, int over) {
        hero.swim.stop();
        hero.isSwimming = false;
        int x = dx == 0 ? left + size / 2 : dx > 0 ? left + over : left + size - over, y = dy == 0 ? top + size / 2 : dy > 0 ? top + over : top + size - over;
        hero.worldX = x - hero.feetArea.x - hero.feetArea.width / 2;
        hero.worldY = y - hero.feetArea.y - hero.feetArea.height / 2;
        hero.glide(0, 0, 0);
    }

    /** How far over the water the feet must be for this part of them to be wet. */
    private static int share(int dx, int dy, float want) {
        for (int over = -20; over < 20; over++) {
            edge(dx, dy, over);
            if (under() >= want) return over;
        }
        return 0;
    }

    private static float far(int dx, int dy) { return hero.worldX * dx + hero.worldY * dy; }
    private static float under() { return gp.shoreline.under(hero.ground()).share(); }
    private static Rect body() { return new Rect(hero.worldX + hero.solidArea.x, hero.worldY + hero.solidArea.y, hero.solidArea.width, hero.solidArea.height); }
    private static void wait(int ticks) { walk(0, 0, ticks); }

    private static void walk(int dx, int dy, int ticks) {
        gp.keyH.leftPressed = dx < 0;
        gp.keyH.rightPressed = dx > 0;
        gp.keyH.upPressed = dy < 0;
        gp.keyH.downPressed = dy > 0;
        for (int i = 0; i < ticks; i++) hero.update();
    }

    private static void check(String what, boolean ok) {
        if (ok) return;
        failures++;
        System.out.println("FAILED " + what + "   at " + hero.worldX + "," + hero.worldY + " wet " + under() + " swims " + hero.isSwimming);
    }
}
