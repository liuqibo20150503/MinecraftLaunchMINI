package mini.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Creates a self-contained game directory under versions/&lt;version&gt;. */
public final class VersionIsolation {

    public static final List<String> DIRECTORIES = List.of(
            "mods", "saves", "config", "resourcepacks", "shaderpacks", "logs", "screenshots"
    );

    private VersionIsolation() {
    }

    public static Path prepare(Path versionDir, boolean enabled) throws IOException {
        if (!enabled) return null;
        Files.createDirectories(versionDir);
        for (String dir : DIRECTORIES) {
            Files.createDirectories(versionDir.resolve(dir));
        }
        return versionDir;
    }

    public static Path gameDir(Path rootGameDir, Path versionDir, boolean isolation) {
        return isolation ? versionDir : rootGameDir;
    }
}
