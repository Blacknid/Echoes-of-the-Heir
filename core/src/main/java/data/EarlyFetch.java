package data;

import main.GamePanel;
import main.Main;
import platform.LicenseActivation;

/**
 * Asks the save server for the cloud save before anybody needs it: as soon as the title screen is up.
 * Nothing is applied or thrown away by that, so it does no harm if the player does something else.
 */
public final class EarlyFetch {

    private static final long FRESH = 2 * 60_000L; // after that somebody may have played on another device

    private final GamePanel gp;
    private Request last;

    public EarlyFetch(GamePanel gp) { this.gp = gp; }

    /** One question to the server. */
    public static final class Request {
        private volatile SaveLoad.Fetched result;
        private volatile long answered;
        private volatile boolean asks;

        /** Null while there is no answer yet. A server that cannot be reached is an answer too. */
        public SaveLoad.Fetched result() { return result; }
        /** True once the license is settled and the save itself is asked for. */
        public boolean asksServer() { return asks; }
    }

    /** The question that is under way or has just been answered, or a new one. */
    public synchronized Request ask() {
        if (last != null && (last.result == null || System.currentTimeMillis() - last.answered < FRESH)) return last;
        Request request = last = new Request();
        Thread thread = new Thread(() -> {
            SaveLoad.Fetched found = SaveLoad.LOCAL;
            try {
                // Without a settled license the server is not asked at all. The very first start signs in with a
                // browser and may take minutes; the loading screen lets nobody wait that long.
                LicenseActivation.awaitSettled(200_000);
                for (int i = 0; i < 20 && Main.LICENSE_KEY == null && platform.License.verifyCurrent(); i++) Thread.sleep(10); // set a moment later
                request.asks = true;
                found = gp.saveLoad.fetch();
            } catch (InterruptedException | RuntimeException e) {
                System.out.println("[Load] Cloud fetch failed, using local save: " + e);
            }
            request.answered = System.currentTimeMillis();
            request.result = found;
        }, "EarlyFetch");
        thread.setDaemon(true);
        thread.start();
        return request;
    }
}
