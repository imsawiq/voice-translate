package org.sawiq.voicetranslate.engine;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.sawiq.voicetranslate.VoiceTranslate;

/**
 * One part of the local engine on disk: whether it is installed and for which
 * version, installing it after the player agreed, and removing it again.
 *
 * <p>The downloading itself lives in {@link EngineDownloader}, which the
 * CurseForge build leaves out. There the player installs the engine with the
 * setup from GitHub, which writes the same files, and this class only reads
 * what is on disk.</p>
 */
public final class EngineInstaller {
    public enum State {
        UNSUPPORTED,
        NOT_INSTALLED,
        INSTALLING,
        INSTALLED,
        FAILED
    }

    /** The install steps in order, as translation key suffixes. */
    public static final List<String> STEPS = List.of("download_uv", "python", "packages");

    /**
     * @param step    translation key suffix of the current step, empty when idle
     * @param percent 0..100 for downloads with a known size, -1 otherwise
     * @param detail  the last line uv printed, or why the install failed; never translated
     */
    public record Progress(State state, String step, int percent, String detail) {
        public int stepNumber() {
            return STEPS.indexOf(this.step) + 1;
        }
    }

    /** The part of the install that downloads. */
    interface Downloader {
        void install(EngineComponent component, PackageSet packages, Consumer<Progress> progress)
                throws IOException, InterruptedException;

        void copyScripts() throws IOException;

        void stop();
    }

    private final EngineComponent component;
    /** Null in the CurseForge build. */
    private final Downloader downloader;
    private volatile Progress progress;
    private volatile Progress outcome;
    /** What this computer could use, once nvidia-smi has been asked. */
    private volatile PackageSet hardware;
    private volatile PackageSet requested;
    private volatile boolean isCancelled;

    public EngineInstaller(EngineComponent component) {
        this.component = component;
        this.downloader = newDownloader();
        this.progress = idle();
        if (EnginePaths.isSupported()) {
            Thread detection = new Thread(() -> this.hardware = PackageSet.detect(), "Voice Translate GPU detection");
            detection.setDaemon(true);
            detection.start();
        }
    }

    public EngineComponent component() {
        return this.component;
    }

    /** False in the CurseForge build, where the player installs the engine with the setup from GitHub. */
    public boolean canInstall() {
        return this.downloader != null;
    }

    public Progress progress() {
        return this.progress;
    }

    /** Looks at the disk again; the folder may have been deleted by hand, or filled by the setup. */
    public void refresh() {
        if (this.progress.state() != State.INSTALLING) {
            this.progress = idle();
        }
    }

    public boolean isInstalled() {
        return this.progress.state() == State.INSTALLED;
    }

    /** The package set installed, or the processor set a new install starts with. */
    public PackageSet packageSet() {
        return installedPackageSet().orElse(PackageSet.CPU);
    }

    /** Whether there is an NVIDIA card that could run Whisper but its libraries are not installed. */
    public boolean canAddGpuLibraries() {
        return this.component == EngineComponent.SPEECH && isInstalled()
                && this.hardware == PackageSet.CUDA && packageSet() == PackageSet.CPU;
    }

    /** The install that just ended, once. */
    public Progress takeOutcome() {
        Progress ended = this.outcome;
        this.outcome = null;
        return ended;
    }

    /** Installs, or brings an older install up to date, keeping the package set it had. */
    public void install() {
        install(null);
    }

    /** Adds NVIDIA's libraries to the speech engine, for Whisper on the graphics card. */
    public void addGpuLibraries() {
        install(PackageSet.CUDA);
    }

    private synchronized void install(PackageSet requested) {
        if (!canInstall() || this.progress.state() == State.INSTALLING || !EnginePaths.isSupported()) {
            return;
        }
        this.requested = requested;
        try {
            Files.createDirectories(EnginePaths.root());
            Files.writeString(this.component.pendingInstallMarker(), this.component.version(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            VoiceTranslate.LOGGER.warn("Could not note the engine install for the next start", exception);
        }
        this.isCancelled = false;
        this.progress = new Progress(State.INSTALLING, "download_uv", -1, "");
        Thread worker = new Thread(this::runInstall, "Voice Translate " + this.component.id() + " install");
        worker.setDaemon(true);
        worker.start();
    }

    /** Carries on with an install that the game was closed during. */
    public void resumeInterruptedInstall() {
        if (canInstall() && EnginePaths.isSupported() && Files.isRegularFile(this.component.pendingInstallMarker())
                && !isInstalled()) {
            VoiceTranslate.LOGGER.info("Carrying on with the {} engine install from the last session", this.component);
            install();
        }
    }

    /** An install made for an older mod version, whose packages no longer match the pins. */
    public boolean needsUpdate() {
        return isInstalled() && !this.component.version().equals(installedProperty("version").orElse(""));
    }

    /**
     * Puts the mod's own engine scripts in place before a start. In the
     * CurseForge build the setup brought them, and they stay as they are.
     */
    void copyScripts() throws IOException {
        if (this.downloader != null) {
            this.downloader.copyScripts();
        }
    }

    public void cancel() {
        this.isCancelled = true;
        forgetPendingInstall();
        stopDownloader();
    }

    /** For the game closing: the note stays, so the next start carries on. */
    public void interrupt() {
        this.isCancelled = true;
        stopDownloader();
    }

    /**
     * Removes this part. Speech recognition is the base: removing it deletes
     * the whole engine folder, voice included. The caller stops the engine first.
     */
    public synchronized void uninstall() throws IOException {
        cancel();
        if (this.component == EngineComponent.SPEECH) {
            deleteTree(EnginePaths.root());
        } else {
            deleteTree(this.component.environmentDirectory());
            deleteTree(this.component.modelsDirectory());
            Files.deleteIfExists(this.component.marker());
        }
        this.progress = idle();
    }

    private void runInstall() {
        try {
            dropReplacedVoiceEngine();
            PackageSet packages = this.requested != null ? this.requested : packageSet();
            this.downloader.install(this.component, packages, update -> this.progress = update);
            writeMarker(packages);
            finish(new Progress(State.INSTALLED, "", 100, ""));
        } catch (IOException | RuntimeException exception) {
            String reason = this.isCancelled ? "cancelled" : describe(exception);
            if (!this.isCancelled) {
                VoiceTranslate.LOGGER.warn("{} engine install failed: {}", this.component, reason);
            }
            finish(new Progress(State.FAILED, "", -1, reason));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            finish(new Progress(State.FAILED, "", -1, "cancelled"));
        }
    }

    /**
     * Voice copying used to be Chatterbox, about 6 GB of CUDA PyTorch and
     * models that the new engine does not use; an update clears them out
     * rather than installing next to them.
     */
    private void dropReplacedVoiceEngine() throws IOException {
        if (this.component != EngineComponent.VOICE) {
            return;
        }
        Optional<String> installed = installedProperty("version");
        if (installed.isPresent() && installed.get().startsWith("1.")) {
            VoiceTranslate.LOGGER.info("Removing the old Chatterbox voice engine before installing voice copying");
            deleteTree(this.component.environmentDirectory());
            deleteTree(this.component.modelsDirectory());
        }
    }

    private void finish(Progress ended) {
        this.progress = ended;
        if (!this.isCancelled) {
            forgetPendingInstall();
            this.outcome = ended;
        }
    }

    private void stopDownloader() {
        if (this.downloader != null) {
            this.downloader.stop();
        }
    }

    private Progress idle() {
        if (!EnginePaths.isSupported()) {
            return new Progress(State.UNSUPPORTED, "", -1, "");
        }
        boolean isInstalled = installedProperty("version").isPresent() && Files.isRegularFile(this.component.python());
        return new Progress(isInstalled ? State.INSTALLED : State.NOT_INSTALLED, "", -1, "");
    }

    private Optional<PackageSet> installedPackageSet() {
        return installedProperty("packages").flatMap(name -> {
            try {
                return Optional.of(PackageSet.valueOf(name));
            } catch (IllegalArgumentException exception) {
                return Optional.empty();
            }
        });
    }

    private Optional<String> installedProperty(String key) {
        Path marker = this.component.marker();
        if (!Files.isRegularFile(marker)) {
            return Optional.empty();
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(marker)) {
            properties.load(input);
            return Optional.ofNullable(properties.getProperty(key));
        } catch (IOException exception) {
            return Optional.empty();
        }
    }

    private void writeMarker(PackageSet packages) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("version", this.component.version());
        properties.setProperty("packages", packages.name());
        try (OutputStream output = Files.newOutputStream(this.component.marker())) {
            properties.store(output, "Voice Translate " + this.component.id() + " engine");
        }
    }

    private void forgetPendingInstall() {
        try {
            Files.deleteIfExists(this.component.pendingInstallMarker());
        } catch (IOException exception) {
            VoiceTranslate.LOGGER.warn("Could not clear the engine install note", exception);
        }
    }

    /** The CurseForge build has no {@link EngineDownloader}; looking it up by name keeps this class compiling there. */
    private static Downloader newDownloader() {
        try {
            Class<?> type = Class.forName(EngineInstaller.class.getPackageName() + ".EngineDownloader");
            return (Downloader) type.getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException exception) {
            return null;
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not create the engine downloader", exception);
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static String describe(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }
}
