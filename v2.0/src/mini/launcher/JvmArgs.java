package mini.launcher;

import java.util.ArrayList;
import java.util.List;

/** Builds a safe, modern default JVM command line. */
public final class JvmArgs {

    private JvmArgs() {
    }

    public static List<String> build(LaunchOptions options) {
        List<String> args = new ArrayList<>();
        int memory = Math.max(1024, Math.min(32768, options.memoryMb));
        int initial = Math.max(512, Math.min(memory / 2, 8192));

        args.add("-Xms" + initial + "M");
        args.add("-Xmx" + memory + "M");

        if (options.aikarFlags) {
            args.addAll(aikarFlags(memory));
        } else {
            args.add("-XX:+UseG1GC");
        }

        args.addAll(tokenize(options.extraJvmArgs));
        return args;
    }

    /**
     * Aikar's flags, with the 12 GiB+ variant recommended by the original guide.
     *
     * @see <a href="https://mcflags.emc.gs">mcflags.emc.gs</a>
     */
    public static List<String> aikarFlags(int memoryMb) {
        List<String> args = new ArrayList<>(List.of(
                "-XX:+UseG1GC",
                "-XX:+ParallelRefProcEnabled",
                "-XX:MaxGCPauseMillis=200",
                "-XX:+UnlockExperimentalVMOptions",
                "-XX:+DisableExplicitGC",
                "-XX:+AlwaysPreTouch",
                "-XX:G1HeapWastePercent=5",
                "-XX:G1MixedGCCountTarget=4",
                "-XX:G1MixedGCLiveThresholdPercent=90",
                "-XX:G1RSetUpdatingPauseTimePercent=5",
                "-XX:SurvivorRatio=32",
                "-XX:+PerfDisableSharedMem",
                "-XX:MaxTenuringThreshold=1",
                "-Dusing.aikars.flags=https://mcflags.emc.gs",
                "-Daikars.new.flags=true"
        ));

        if (memoryMb >= 12 * 1024) {
            args.add("-XX:G1NewSizePercent=40");
            args.add("-XX:G1MaxNewSizePercent=50");
            args.add("-XX:G1HeapRegionSize=16M");
            args.add("-XX:G1ReservePercent=15");
            args.add("-XX:InitiatingHeapOccupancyPercent=20");
        } else {
            args.add("-XX:G1NewSizePercent=30");
            args.add("-XX:G1MaxNewSizePercent=40");
            args.add("-XX:G1HeapRegionSize=8M");
            args.add("-XX:G1ReservePercent=20");
            args.add("-XX:InitiatingHeapOccupancyPercent=15");
        }
        return args;
    }

    /** Quote-aware splitter for the advanced JVM argument field. */
    public static List<String> tokenize(String text) {
        List<String> result = new ArrayList<>();
        if (text == null || text.isBlank()) return result;

        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        char quoteChar = 0;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '\\' && i + 1 < text.length()
                        && (text.charAt(i + 1) == quoteChar || text.charAt(i + 1) == '\\')) {
                    current.append(text.charAt(++i));
                } else if (c == quoteChar) {
                    quoted = false;
                } else {
                    current.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quoted = true;
                quoteChar = c;
            } else if (Character.isWhitespace(c)) {
                if (current.length() > 0) {
                    result.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) result.add(current.toString());
        return result;
    }
}
