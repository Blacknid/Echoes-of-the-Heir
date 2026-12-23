package audio;

/**
 * Centralized audio manager. Wraps the two Sound instances (music + SE)
 * and provides a clean API with named sound constants from SFX.
 *
 * Usage:
 *   gp.audio.playSE(SFX.MONSTER_HIT);
 *   gp.audio.playMusic(SFX.MUSIC_THEME);
 *   gp.audio.stopMusic();
 */
public class AudioManager {

    private final Sound music = new Sound();
    private final Sound se = new Sound();
    private final Sound ambient = new Sound(); // weather, places and steps, with a volume of their own
    // Separate channel from music/se: needs independent loop()/stop() while dialogue is
    // typing out, without interrupting background music or one-shot SFX.
    private final Sound dialogueTyping = new Sound();
    private boolean dialogueTypingActive = false;

    private int playing = -1;

    /** Play it, but let it go on if it is the one that plays already. */
    public void keepMusic(int index) {
        if (index != playing) playMusic(index);
    }

    public void playMusic(int index) {
        playing = index;
        music.stop();
        music.setFile(index);
        music.play();
        music.loop();
    }

    /** The song that plays, or -1. */
    public int playing() { return playing; }

    public void stopMusic() {
        playing = -1;
        music.stop();
    }

    public void playSE(int index) {
        se.setFile(index);
        se.play();
    }

    /** A short sound with its own volume (1 = full) and pitch (1 = as it is). */
    public void playSE(int index, float gain, float pitch) { se.playEffect(index, gain, pitch); }

    /** The same, from a side: -1 = left, 1 = right. */
    public void playSE(int index, float gain, float pitch, float side) { se.playEffect(index, gain, pitch, side); }

    /** A note at an exact pitch; gain 0 only gets it ready. */
    public void playNote(int index, float gain, float pitch) { se.playNote(index, gain, pitch); }

    /** Turn the music of the map down (0 = silent) and up again (1). It changes no setting. */
    public void hushMusic(float to) { music.hush(to); }

    /** Call often: keep a sound going round at this volume (1 = full) and pitch, and stop it at 0. */
    public void ambience(int index, float gain, float pitch) { ambient.ambience(index, gain, pitch); }

    /** A single sound of the surroundings. side: -1 = left, 1 = right. */
    public void playAmbient(int index, float gain, float pitch, float side) { ambient.playEffect(index, gain, pitch, side); }

    /** Start looping the dialogue typing sound. No-op if it's already playing. */
    public void startDialogueTyping() {
        if (dialogueTypingActive) return;
        dialogueTypingActive = true;
        dialogueTyping.setFile(SFX.DIALOGUE_TYPE);
        dialogueTyping.loop();
    }

    /** Stop the dialogue typing sound immediately (skip/advance/end of dialogue). */
    public void stopDialogueTyping() {
        if (!dialogueTypingActive) return;
        dialogueTypingActive = false;
        dialogueTyping.stop();
    }

    public int getMusicVolume() { return music.volumeScale; }
    public int getSEVolume()    { return se.volumeScale; }
    public int getAmbienceVolume() { return ambient.volumeScale; }

    public void setMusicVolume(int scale) {
        music.volumeScale = Math.max(0, Math.min(5, scale));
        music.checkVolume();
    }

    public void setSEVolume(int scale) {
        se.volumeScale = Math.max(0, Math.min(5, scale));
    }

    public void setAmbienceVolume(int scale) {
        ambient.volumeScale = Math.max(0, Math.min(5, scale));
    }

    /** Apply volume from loaded config. */
    public void applyConfig(int musicVol, int seVol, int ambienceVol) {
        setAmbienceVolume(ambienceVol);
        music.volumeScale = musicVol;
        se.volumeScale = seVol;
    }

    /** Convenience for Config save. */
    public Sound getMusicSound() { return music; }
    public Sound getSESound()    { return se; }
}
