package mini.launcher;

/** Minimal main class used by the LaunchCore integration test. */
public final class FakeGame {
    public static void main(String[] args) {
        System.out.println("FAKE_GAME_STARTED");
        for (String arg : args) System.out.println("ARG=" + arg);
        System.out.println("FAKE_GAME_EXIT");
    }
}
