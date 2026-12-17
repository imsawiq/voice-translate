package org.sawiq.voicetranslate.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.sawiq.voicetranslate.net.Http;

/**
 * Downloads uv and lets it fetch Python and the engine's packages into the
 * engine folder, nothing system-wide. uv is checked against a hash built into
 * the mod, and the engine scripts ship inside the mod jar, so nothing runs
 * that the mod did not bring or verify.
 *
 * <p>The CurseForge build leaves this class and the engine scripts out:
 * CurseForge does not let a mod download programs, so there the player runs
 * the engine setup from GitHub, which does the same steps. The setup's pinned
 * versions are read from this file when it is packed.</p>
 */
final class EngineDownloader implements EngineInstaller.Downloader {
    /** Packages newer than this are never installed, so every install resolves to the same versions. */
    private static final String PACKAGES_PUBLISHED_BEFORE = "2026-11-01T00:00:00Z";
    private static final String PYTHON_VERSION = "3.12";
    private static final String UV_VERSION = "0.13.8";
    private static final String UV_BASE = "https://github.com/astral-sh/uv/releases/download/" + UV_VERSION + "/uv-";

    private static final int MAX_DETAIL_LENGTH = 140;
    private static final String RESOURCE_FOLDER = "/voice-translate-engine/";
    private static final List<String> BUNDLED_FILES = List.of(
            "vt_engine.py", "requirements-cuda.txt", "requirements-cpu.txt",
            "vt_voice.py", "requirements-voice.txt",
            "openvoice/__init__.py", "openvoice/attentions.py", "openvoice/commons.py", "openvoice/models.py",
            "openvoice/modules.py", "openvoice/transforms.py", "openvoice/LICENSE", "openvoice/NOTICE");

    /** A uv download: its archive, the hash it must match, and the program's name inside. */
    private record UvBuild(String url, String sha256, String executableName, boolean isZip) {
    }

    private volatile Process child;
    private volatile boolean isStopped;

    @Override
    public void install(EngineComponent component, PackageSet packages, Consumer<EngineInstaller.Progress> progress)
            throws IOException, InterruptedException {
        this.isStopped = false;
        UvBuild uv = uvBuild().orElseThrow(() -> new IOException("unsupported system"));
        Files.createDirectories(EnginePaths.root());
        if (!Files.isRegularFile(uvExecutable())) {
            Path archive = download("download_uv", uv.url(), uv.sha256(), progress);
            Archives.extractFile(archive, uv.isZip(), uv.executableName(), uvExecutable());
            Files.deleteIfExists(archive);
        }
        copyScripts();

        String environment = EnginePaths.engineDirectory().relativize(component.environmentDirectory()).toString();
        runUv(component, "python", List.of("venv", "--python", PYTHON_VERSION, "--allow-existing", environment), progress);
        List<String> arguments = new ArrayList<>(List.of("pip", "install", "--python", pythonForInstall(component).toString()));
        arguments.addAll(installArguments(component));
        arguments.addAll(List.of("-r", requirementsFile(component, packages)));
        runUv(component, "packages", arguments, progress);
    }

    /** Copies the bundled scripts over the installed ones, so an engine always runs the mod's own version. */
    @Override
    public void copyScripts() throws IOException {
        Files.createDirectories(EnginePaths.engineDirectory());
        for (String name : BUNDLED_FILES) {
            try (InputStream input = EngineDownloader.class.getResourceAsStream(RESOURCE_FOLDER + name)) {
                if (input == null) {
                    throw new IOException(name + " is missing from the mod jar");
                }
                Path target = EnginePaths.engineDirectory().resolve(name);
                Files.createDirectories(target.getParent());
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    @Override
    public void stop() {
        this.isStopped = true;
        Process process = this.child;
        if (process != null) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
    }

    /** Streams to a temporary file, hashing as it goes, and refuses a file that does not match. */
    private Path download(String step, String url, String expectedSha256, Consumer<EngineInstaller.Progress> progress)
            throws IOException, InterruptedException {
        progress.accept(installing(step, 0, ""));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10)).GET().build();
        HttpResponse<InputStream> response = Http.CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException("Download failed, HTTP " + response.statusCode() + ": " + url);
        }

        long total = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
        Path target = Files.createTempFile(EnginePaths.root(), "download", ".part");
        MessageDigest digest = sha256();
        try (InputStream input = response.body(); OutputStream output = Files.newOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            long done = 0;
            int read;
            while ((read = input.read(buffer)) > 0) {
                if (this.isStopped) {
                    throw new IOException("cancelled");
                }
                output.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                done += read;
                int percent = total > 0 ? (int) (done * 100 / total) : -1;
                progress.accept(installing(step, percent, done / (1024 * 1024) + " MB"));
            }
        } catch (IOException exception) {
            Files.deleteIfExists(target);
            throw exception;
        }

        if (!HexFormat.of().formatHex(digest.digest()).equalsIgnoreCase(expectedSha256)) {
            Files.deleteIfExists(target);
            throw new IOException("The download does not match the expected hash: " + url);
        }
        return target;
    }

    /** Runs uv in the engine folder with its cache and Python kept inside the engine root. */
    private void runUv(EngineComponent component, String step, List<String> arguments,
                       Consumer<EngineInstaller.Progress> progress) throws IOException, InterruptedException {
        progress.accept(installing(step, -1, ""));
        List<String> command = Stream.concat(Stream.of(uvExecutable().toString()), arguments.stream()).toList();
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(EnginePaths.engineDirectory().toFile())
                .redirectErrorStream(true);
        Map<String, String> environment = builder.environment();
        environment.put("UV_CACHE_DIR", EnginePaths.root().resolve("cache").toString());
        environment.put("UV_PYTHON_INSTALL_DIR", EnginePaths.root().resolve("python").toString());
        // Never a Python the player installed: the engine would break the
        // day they update or remove it.
        environment.put("UV_MANAGED_PYTHON", "1");
        environment.put("UV_NO_PROGRESS", "1");
        // PyTorch's wheels are over two gigabytes; uv's default 30 s read timeout is too short on slow links.
        environment.put("UV_HTTP_TIMEOUT", "300");

        Files.createDirectories(EnginePaths.logDirectory());
        Path log = EnginePaths.logDirectory().resolve(installLogName(component));
        Process process = builder.start();
        this.child = process;
        try (BufferedReader output = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = output.readLine()) != null) {
                Files.writeString(log, line + System.lineSeparator(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                if (!line.isBlank()) {
                    progress.accept(installing(step, -1, shorten(line.strip())));
                }
            }
        } finally {
            this.child = null;
        }
        int exit = process.waitFor();
        if (this.isStopped) {
            throw new IOException("cancelled");
        }
        if (exit != 0) {
            throw new IOException("uv " + arguments.getFirst() + " failed (exit " + exit + "), see " + log);
        }
    }

    /** The pinned package list for this computer, one of the files bundled in the mod jar. */
    private static String requirementsFile(EngineComponent component, PackageSet packages) {
        return switch (component) {
            case SPEECH -> packages.requirementsFile();
            case VOICE -> "requirements-voice.txt";
        };
    }

    /**
     * The voice copying packages come partly from PyTorch's own index, which
     * carries no upload dates, so they are pinned to exact versions instead of
     * being cut off by date.
     */
    private static List<String> installArguments(EngineComponent component) {
        return switch (component) {
            case SPEECH -> List.of("--exclude-newer", PACKAGES_PUBLISHED_BEFORE);
            case VOICE -> List.of("--index-strategy", "unsafe-best-match");
        };
    }

    /** The console Python uv installs packages for; the engine itself runs windowless. */
    private static Path pythonForInstall(EngineComponent component) {
        return EnginePaths.isWindows()
                ? component.environmentDirectory().resolve("Scripts").resolve("python.exe")
                : component.environmentDirectory().resolve("bin").resolve("python");
    }

    private static String installLogName(EngineComponent component) {
        return component == EngineComponent.SPEECH ? "install.log" : "install-" + component.id() + ".log";
    }

    private static Optional<UvBuild> uvBuild() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean isX64 = arch.equals("amd64") || arch.equals("x86_64");
        boolean isArm64 = arch.equals("aarch64") || arch.equals("arm64");
        if (os.contains("win") && isX64) {
            return Optional.of(new UvBuild(UV_BASE + "x86_64-pc-windows-msvc.zip",
                    "529e78a9cec6cd7e3e014f7ecd8bda0c113969d4ed0f2efeedb85c30943325b8", "uv.exe", true));
        }
        if (os.contains("linux") && isX64) {
            return Optional.of(new UvBuild(UV_BASE + "x86_64-unknown-linux-gnu.tar.gz",
                    "5acfd9177cfecf0bf87578f059728215ccc884388988f55f7a65041b57387d91", "uv", false));
        }
        if (os.contains("linux") && isArm64) {
            return Optional.of(new UvBuild(UV_BASE + "aarch64-unknown-linux-gnu.tar.gz",
                    "74f2f5c6024d397481db228db8fc25eed420db192243f88438c118e7e013e585", "uv", false));
        }
        if (os.contains("mac") && isArm64) {
            return Optional.of(new UvBuild(UV_BASE + "aarch64-apple-darwin.tar.gz",
                    "6b71028a6b904f2ae3340ef52e595512de807d06c0a20eaef2f692581b246558", "uv", false));
        }
        if (os.contains("mac") && isX64) {
            return Optional.of(new UvBuild(UV_BASE + "x86_64-apple-darwin.tar.gz",
                    "a04c2ffeac28b2003a2c13caf538ab425fcd7def3e4a41571f4a8fb370a66af3", "uv", false));
        }
        return Optional.empty();
    }

    private static Path uvExecutable() {
        return EnginePaths.root().resolve("uv").resolve(EnginePaths.isWindows() ? "uv.exe" : "uv");
    }

    private static EngineInstaller.Progress installing(String step, int percent, String detail) {
        return new EngineInstaller.Progress(EngineInstaller.State.INSTALLING, step, percent, detail);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is missing from this Java", exception);
        }
    }

    private static String shorten(String line) {
        return line.length() <= MAX_DETAIL_LENGTH ? line : line.substring(0, MAX_DETAIL_LENGTH) + "...";
    }
}
