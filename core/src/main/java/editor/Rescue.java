package editor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Edits that were not saved when the game broke. They lie in the folder {@code rescue}: the whole map with them in it, its cliffs, and the
 * map file as it was then, to see whether it has changed since. The map itself is only touched when they are taken back.
 */
final class Rescue {

    static final File FOLDER = new File("rescue");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d.M. HH:mm");

    private final File file, cliffs;                     // of the map
    private final Path saved, savedCliffs, base;

    private Rescue(File file, File cliffs) {
        this.file = file;
        this.cliffs = cliffs;
        String name = file.getName().replaceFirst("\\.tmx$", "");
        saved = new File(FOLDER, name + ".tmx").toPath();
        savedCliffs = new File(FOLDER, name + ".cliffs").toPath();
        base = new File(FOLDER, name + ".base").toPath();
    }

    /** What was rescued of this map, or null. */
    static Rescue of(File file, File cliffs) {
        Rescue r = new Rescue(file, cliffs);
        return Files.isRegularFile(r.saved) && Files.isRegularFile(r.base) ? r : null;
    }

    /** @param cliffText empty if there are none */
    static void keep(File file, File cliffs, String text, String cliffText, String before) throws IOException {
        Rescue r = new Rescue(file, cliffs);
        Files.createDirectories(FOLDER.toPath());
        Files.writeString(r.savedCliffs, cliffText);
        Files.writeString(r.base, before);
        TmxPatcher.write(r.saved.toFile(), text);        // the last one: only with it the rescue counts
    }

    String when() { return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(saved.toFile().lastModified()), java.time.ZoneId.systemDefault()).format(WHEN); }

    /** The map is no longer the one that was being edited. */
    boolean isOutdated() {
        try {
            return !TmxPatcher.read(file).equals(Files.readString(base));
        } catch (IOException e) {
            return true;
        }
    }

    /** Write them into the map. The old one is kept beside the rescue. */
    String takeBack() throws IOException {
        String text = TmxPatcher.read(saved.toFile()), old = file.getName().replaceFirst("\\.tmx$", "") + "_before";
        Files.copy(file.toPath(), new File(FOLDER, old + ".tmx").toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (cliffs.isFile()) Files.copy(cliffs.toPath(), new File(FOLDER, old + ".cliffs").toPath(), StandardCopyOption.REPLACE_EXISTING);
        else Files.deleteIfExists(new File(FOLDER, old + ".cliffs").toPath());
        String rocks = Files.isRegularFile(savedCliffs) ? Files.readString(savedCliffs) : "";
        TmxPatcher.write(file, text);
        if (rocks.isEmpty()) Files.deleteIfExists(cliffs.toPath());
        else Files.writeString(cliffs.toPath(), rocks);
        throwAway();
        return FOLDER.getName() + "/" + old + ".tmx";
    }

    void throwAway() throws IOException {
        Files.deleteIfExists(saved);
        Files.deleteIfExists(savedCliffs);
        Files.deleteIfExists(base);
    }
}
