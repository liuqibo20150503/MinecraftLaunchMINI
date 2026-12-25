package mini.launcher;

import java.nio.file.Path;

public final class LaunchOptions {

    public int memoryMb = 4096;
    public boolean aikarFlags = true;
    public String extraJvmArgs = "";
    public boolean versionIsolation = true;
    public Path authlibInjector;
    public String skinSite = "";

    public LaunchOptions() {
    }

    public LaunchOptions(int memoryMb, boolean aikarFlags, String extraJvmArgs,
                         boolean versionIsolation, Path authlibInjector, String skinSite) {
        this.memoryMb = memoryMb;
        this.aikarFlags = aikarFlags;
        this.extraJvmArgs = extraJvmArgs == null ? "" : extraJvmArgs;
        this.versionIsolation = versionIsolation;
        this.authlibInjector = authlibInjector;
        this.skinSite = skinSite == null ? "" : skinSite;
    }
}
