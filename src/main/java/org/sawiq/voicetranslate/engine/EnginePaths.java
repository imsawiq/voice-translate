package org.sawiq.voicetranslate.engine;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Where the local speech engine lives.
 *
 * <p>One install per computer, outside every Minecraft instance: Python, the
 * CUDA libraries and a model take a few gigabytes, and a player with five
 * modpacks should not have them five times. Deleting the folder removes
 * every trace.</p>
 */
public final class EnginePaths {
    private EnginePaths() {
    }

    /** The systems uv and the engine's packages have builds for: Windows on x64, Linux and macOS on x64 and ARM. */
    public static boolean isSupported() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean isX64 = arch.equals("amd64") || arch.equals("x86_64");
        boolean isArm64 = arch.equals("aarch64") || arch.equals("arm64");
        return isWindows() ? isX64 : (isMac() || isLinux()) && (isX64 || isArm64);
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    public static Path root() {
        String home = System.getProperty("user.home");
        if (isWindows()) {
            String localAppData = System.getenv("LOCALAPPDATA");
            Path base = localAppData != null && !localAppData.isBlank()
                    ? Path.of(localAppData)
                    : Path.of(home, "AppData", "Local");
            return base.resolve("VoiceTranslateEngine");
        }
        if (isMac()) {
            return Path.of(home, "Library", "Application Support", "VoiceTranslateEngine");
        }
        String dataHome = System.getenv("XDG_DATA_HOME");
        Path base = dataHome != null && !dataHome.isBlank() ? Path.of(dataHome) : Path.of(home, ".local", "share");
        return base.resolve("voice-translate-engine");
    }

    static Path engineDirectory() {
        return root().resolve("engine");
    }

    public static Path modelsDirectory() {
        return root().resolve("models");
    }

    static Path logDirectory() {
        return root().resolve("logs");
    }

}
