package io.github.brunocorreiadev.docgen.cli.doctor;

import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.ai.ModelService;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseCopies;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyException;
import io.github.brunocorreiadev.docgen.backend.persistence.SchemaService;
import io.github.brunocorreiadev.docgen.backend.persistence.SchemaStatus;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.VersionProvider;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import io.github.brunocorreiadev.docgen.cli.doctor.Capability.Availability;
import io.github.brunocorreiadev.docgen.cli.doctor.Check.Group;
import io.github.brunocorreiadev.docgen.cli.doctor.Check.State;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport.Graphics;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport.Machine;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport.Model;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport.Versions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Properties;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Examines everything DocGen depends on and says what works, what does not and what to do.
 *
 * <p>The rules are the ones of {@code docgen status}: the Core's status report says how the
 * database, the key, the engine, the model provider and the memory are. This adds what the report
 * cannot say, because it needs a Core that started: the installation, the data directory, and why
 * the Core does not start.
 *
 * <p>It sets nothing up and repairs nothing. A data directory that DocGen does not use yet is left
 * as it is, no model is downloaded or run, and Ollama is neither started nor stopped. The engine is
 * started to ask it about Ollama and stops with the command, as in {@code docgen status}; and as
 * with any command, opening the database of an earlier version brings it up to date, after a copy.
 *
 * <p>One instance makes one examination.
 */
public final class EnvironmentDoctor {

  /** With less, DocGen may fail to write its database. */
  static final long DISK_MINIMUM = 100L * 1024 * 1024;

  /** Room for DocGen's log files (100 MB) and the copies it keeps of the database. */
  static final long DISK_COMFORTABLE = 1024L * 1024 * 1024;

  private static final int MODELS_LISTED = 5;

  private static final String LOG =
      "Look for the reason at the end of logs/docgen.log, in the data directory, and run 'docgen"
          + " doctor' again.";

  private static final Logger log = LoggerFactory.getLogger(EnvironmentDoctor.class);

  private final CliContext context;
  private final Function<CliContext, EngineStatus> engineStart;
  private final Surroundings surroundings;
  private final Programs programs;
  private final Optional<Installation> installation;

  /**
   * What the examination found, twice.
   *
   * @param report for the screen of the user, with the paths of this machine
   * @param shareable the same, without names of files, folders, projects or people, for a file that
   *     may be sent to someone
   */
  public record Examination(EnvironmentReport report, EnvironmentReport shareable) {}

  private final List<Check> checks = new ArrayList<>();
  private final List<Check> shareableChecks = new ArrayList<>();
  private final List<Capability> capabilities = new ArrayList<>();
  private String engineVersion;
  private List<Model> models;
  private Long projects;

  /**
   * @param engineStart starts the engine of a Core in this process and says how it ended
   */
  public EnvironmentDoctor(
      CliContext context,
      Function<CliContext, EngineStatus> engineStart,
      Surroundings surroundings) {
    this.context = context;
    this.engineStart = engineStart;
    this.surroundings = surroundings;
    this.programs =
        new Programs(
            surroundings.system(),
            Programs.variables(context.environment(), surroundings.system()),
            context.userHome());
    this.installation = Installation.find(surroundings.properties(), surroundings.system());
  }

  public Examination examine() {
    Path data = context.dataDirectory();
    Optional<HardwareInfo> hardware = hardware(data);
    application();
    State folder = dataDirectory(data);
    diskSpace(hardware);
    switch (folder) {
      case OK -> core(data);
      case WARNING ->
          notOpened(
              "Not checked: DocGen was not set up here yet.",
              Availability.UNKNOWN,
              "DocGen was not set up here yet.");
      default ->
          notOpened(
              "Not checked: the data directory cannot be used.",
              Availability.UNAVAILABLE,
              "The data directory cannot be used.");
    }
    machine(hardware);
    EnvironmentReport report = report(hardware);
    return new Examination(report, shareable(report));
  }

  // The application

  private void application() {
    Properties build = installation.map(Installation::build).orElseGet(Properties::new);
    String commit = build.getProperty("commit");
    add(
        "docgen",
        Group.APPLICATION,
        "DocGen",
        State.OK,
        VersionProvider.applicationVersion() + (commit == null ? "" : ", build " + brief(commit)),
        null);
    installed();
    command();
    platform();
  }

  private void installed() {
    if (installation.isEmpty()) {
      add(
          "installation",
          Group.APPLICATION,
          "Installation",
          State.UNKNOWN,
          "DocGen runs from a build, not from an installed package: there is nothing to compare.",
          null);
      return;
    }
    Path root = installation.get().root();
    Optional<Installation.Integrity> result;
    try {
      result = installation.get().verify();
    } catch (IOException e) {
      add(
          "installation",
          Group.APPLICATION,
          "Installation",
          State.WARNING,
          local(
              "The files in " + root + " could not be checked: " + e.getMessage() + ".",
              "Its files could not be checked (" + e.getClass().getSimpleName() + ")."),
          "Check that you can read the installation folder, or install DocGen again.");
      return;
    }
    if (result.isEmpty()) {
      add(
          "installation",
          Group.APPLICATION,
          "Installation",
          State.UNKNOWN,
          local(
              root + " has no list of its files to compare with.",
              "The package has no list of its files to compare with."),
          null);
      return;
    }
    Installation.Integrity integrity = result.get();
    if (integrity.intact()) {
      add(
          "installation",
          Group.APPLICATION,
          "Installation",
          State.OK,
          local(
              root + " (" + integrity.files() + " files checked)",
              "As it was packaged (" + integrity.files() + " files checked)."),
          null);
      return;
    }
    List<String> damaged = new ArrayList<>(integrity.missing());
    damaged.addAll(integrity.changed());
    String count =
        integrity.missing().size()
            + " missing and "
            + integrity.changed().size()
            + " changed files";
    add(
        "installation",
        Group.APPLICATION,
        "Installation",
        State.ERROR,
        local(count + " in " + root + ": " + listed(damaged, 3), count + ": " + listed(damaged, 3)),
        "Install DocGen again; your data stays. If a file goes missing again, look at the"
            + " quarantine of your antivirus.");
  }

  /** What a terminal runs when the user types {@code docgen}. */
  private void command() {
    Optional<Path> found = programs.onPath("docgen");
    String full =
        installation
            .map(package_ -> "\"" + package_.launcher() + "\"")
            .orElse("java -jar docgen-cli-<version>.jar");
    if (found.isEmpty()) {
      add(
          "command",
          Group.APPLICATION,
          "Command",
          State.OK,
          local(
              "'docgen' is not on the PATH, which is optional; this one runs as " + full + ".",
              "'docgen' is not on the PATH, which is optional."),
          null);
      return;
    }
    Path program = found.get();
    if (opensTheDesktop(program)) {
      add(
          "command",
          Group.APPLICATION,
          "Command",
          State.WARNING,
          local(
              "'docgen' opens the desktop application: " + program.getParent() + " is on the PATH.",
              "'docgen' opens the desktop application: its folder is on the PATH."),
          "Put its 'bin' folder on the PATH instead; there, 'docgen' is the command line.");
      return;
    }
    add(
        "command",
        Group.APPLICATION,
        "Command",
        State.OK,
        local("'docgen' runs " + program + ".", "'docgen' runs a program on the PATH."),
        null);
  }

  /** Windows ignores case, so there {@code docgen} finds {@code DocGen.exe} in its folder. */
  private boolean opensTheDesktop(Path program) {
    return surroundings.system() == OperatingSystem.WINDOWS
        && program.getFileName().toString().equalsIgnoreCase("DocGen.exe")
        && Files.isRegularFile(program.resolveSibling("docgen-cli.exe"));
  }

  private void platform() {
    String architecture = surroundings.architecture();
    boolean packaged =
        surroundings.system() == OperatingSystem.MACOS
            ? "aarch64".equals(architecture)
            : List.of("amd64", "x86_64").contains(architecture);
    add(
        "platform",
        Group.APPLICATION,
        "Platform",
        packaged ? State.OK : State.WARNING,
        surroundings.systemName() + ", " + architecture,
        packaged
            ? null
            : "DocGen is built and tested for Windows and Linux on x86-64 and for macOS on Apple"
                + " Silicon; it may not work here.");
  }

  // The data directory

  /**
   * @return OK when the Core can be opened in it, WARNING when it was not set up yet, ERROR when it
   *     cannot be used
   */
  private State dataDirectory(Path data) {
    String choose = "Check its permissions, or choose another one with --data-dir.";
    String setUp = "Run 'docgen init --guided' to set DocGen up.";
    if (!Files.exists(data, LinkOption.NOFOLLOW_LINKS)) {
      Path above = existing(data);
      return Files.isDirectory(above) && Files.isWritable(above)
          ? folder(State.WARNING, data, " does not exist: DocGen was not set up here yet.", setUp)
          : folder(State.ERROR, data, " does not exist and cannot be created.", choose);
    }
    if (Files.isSymbolicLink(data) || !Files.isDirectory(data, LinkOption.NOFOLLOW_LINKS)) {
      return folder(
          State.ERROR, data, " is not a folder of its own.", "Choose another one with --data-dir.");
    }
    try {
      // Permissions alone do not tell on every system; a file does.
      Files.delete(Files.createTempFile(data, ".doctor-", null));
    } catch (IOException e) {
      return folder(
          State.ERROR,
          data,
          " does not let DocGen write in it (" + e.getClass().getSimpleName() + ").",
          choose);
    }
    // Opening the Core there would set it up, and that is what 'docgen init' is for.
    return DataDirectory.isSetUp(data)
        ? folder(State.OK, data, "", null)
        : folder(State.WARNING, data, " has no DocGen data yet.", setUp);
  }

  private State folder(State state, Path data, String finding, String action) {
    add(
        "dataDirectory",
        Group.APPLICATION,
        "Data directory",
        state,
        local(
            data + finding,
            finding.isEmpty() ? "It exists and DocGen can write in it." : "It" + finding),
        action);
    return state;
  }

  private void diskSpace(Optional<HardwareInfo> hardware) {
    OptionalLong free = hardware.map(HardwareInfo::freeDiskBytes).orElse(OptionalLong.empty());
    if (free.isEmpty()) {
      add(
          "diskSpace",
          Group.APPLICATION,
          "Free disk space",
          State.UNKNOWN,
          "The system did not say.",
          null);
      return;
    }
    long bytes = free.getAsLong();
    State state =
        bytes < DISK_MINIMUM ? State.ERROR : bytes < DISK_COMFORTABLE ? State.WARNING : State.OK;
    add(
        "diskSpace",
        Group.APPLICATION,
        "Free disk space",
        state,
        size(bytes) + " where DocGen keeps its data",
        state == State.OK
            ? null
            : "Free some space: DocGen needs room for its database, its copies and its log. Models"
                + " need several gigabytes more.");
  }

  // The Core

  private void core(Path data) {
    boolean open = context.coreOpened();
    long start = System.nanoTime();
    Gateway gateway;
    try {
      gateway = context.gateway();
    } catch (CliException e) {
      if (e.exitCode() == ExitCodes.INTERRUPTED) {
        throw e;
      }
      if (e.exitCode() == ExitCodes.CONFLICT) {
        inUse(e);
      } else {
        doesNotStart(local(e.getMessage(), "DocGen could not start (" + e.code() + ")."), e.hint());
      }
      return;
    } catch (DatabaseKeyException e) {
      doesNotStart(
          local(
              "The database could not be opened: " + e.getMessage(),
              "The database could not be opened with its key."),
          copies(data)
              ? "DocGen deleted nothing. Run 'docgen backup verify': if the newest copy opens, the"
                  + " database is damaged, and 'docgen backup restore' puts the copy in a new"
                  + " folder. If it does not open, this is the data of another account or computer."
              : "Leave the folder as it is; DocGen deleted nothing. A data directory only opens in"
                  + " the account and on the computer where it was made.");
      return;
    } catch (RuntimeException e) {
      log.error("The Core did not start", e);
      doesNotStart(
          open("DocGen could not start (" + e.getClass().getSimpleName() + ")."),
          copies(data)
              ? LOG
                  + " If the database is damaged, 'docgen backup verify' says whether the newest"
                  + " copy is good, and 'docgen backup restore' puts it in a new folder."
              : LOG);
      return;
    }
    double seconds = (System.nanoTime() - start) / 1e9;
    opened(gateway, open ? "Started." : String.format(Locale.ROOT, "Started in %.1f s.", seconds));
  }

  /** Whether there is a copy of the database to go back to; it opens none. */
  private static boolean copies(Path data) {
    try {
      return !DatabaseCopies.list(DataDirectory.ensureCreated(data).backupsDirectory()).isEmpty();
    } catch (IOException | RuntimeException e) {
      return false;
    }
  }

  private void doesNotStart(Detail detail, String action) {
    add("core", Group.CORE, "Core", State.ERROR, detail, action);
    nothingBehindTheCore("Not checked: DocGen did not start.");
    capabilities(
        Availability.UNAVAILABLE,
        "DocGen does not start.",
        Availability.UNAVAILABLE,
        "DocGen does not start.");
  }

  private void notOpened(String notChecked, Availability capabilities, String reason) {
    addCore(notChecked);
    nothingBehindTheCore(notChecked);
    capabilities(capabilities, reason, capabilities, reason);
  }

  private void nothingBehindTheCore(String why) {
    add("instance", Group.CORE, "Instance", State.UNKNOWN, why, null);
    add("server", Group.CORE, "Local server", State.UNKNOWN, why, null);
    componentsNotChecked(why);
  }

  /** The desktop application, another command or a server of another version has the data. */
  private void inUse(CliException refusal) {
    String notChecked = "Not checked: another DocGen process is using the data directory.";
    boolean server = "SERVER_RUNNING".equals(refusal.code());
    addCore(notChecked);
    add(
        "instance",
        Group.CORE,
        "Instance",
        State.WARNING,
        local(
            refusal.getMessage(),
            "Another DocGen process is using the data directory (" + refusal.code() + ")."),
        refusal.hint());
    add(
        "server",
        Group.CORE,
        "Local server",
        State.UNKNOWN,
        server ? "It runs, but did not answer this command." : notChecked,
        null);
    componentsNotChecked(notChecked);
    capabilities(Availability.UNKNOWN, notChecked, Availability.UNKNOWN, notChecked);
  }

  private void componentsNotChecked(String why) {
    for (String[] check :
        new String[][] {
          {"database", "Database"}, {"keyVault", "Key vault"}, {"memory", "Memory"}
        }) {
      add(check[0], Group.CORE, check[1], State.UNKNOWN, why, null);
    }
    add("engine", Group.AI, "Python engine", State.UNKNOWN, why, null);
    ollamaNotChecked(why);
    modelsNotChecked(why);
  }

  private void addCore(String notChecked) {
    add("core", Group.CORE, "Core", State.UNKNOWN, notChecked, null);
  }

  private void opened(Gateway gateway, String started) {
    Optional<String> server = gateway.server();
    if (server.isPresent()) {
      add("core", Group.CORE, "Core", State.OK, "Runs in the local server.", null);
      add(
          "instance",
          Group.CORE,
          "Instance",
          State.OK,
          "The local server has the data directory; commands send their work to it.",
          null);
      add(
          "server",
          Group.CORE,
          "Local server",
          State.OK,
          "Running at " + server.get() + ", contract " + ApiVersion.CONTRACT + ".",
          null);
    } else {
      add("core", Group.CORE, "Core", State.OK, started, null);
      add(
          "instance",
          Group.CORE,
          "Instance",
          State.OK,
          "No other DocGen process is using the data directory.",
          null);
      add(
          "server",
          Group.CORE,
          "Local server",
          State.OK,
          "Not running; 'docgen serve' starts it.",
          null);
    }
    EngineStatus engine = server.isEmpty() ? engineStart.apply(context) : null;
    StatusView status = gateway.status();
    projects = status.projects();
    boolean database = database(component(status, "database"), server.isEmpty());
    keyVault(component(status, "keyVault"));
    memory(component(status, "memory"));
    boolean modelsReady =
        server.isEmpty()
            ? localEngine(engine, component(status, "modelProvider"))
            : serverEngine(component(status, "engine"), component(status, "modelProvider"));
    capabilities(
        database ? Availability.AVAILABLE : Availability.UNAVAILABLE,
        database ? null : "The database does not answer.",
        availabilityOfAi(modelsReady),
        whyNoAi(modelsReady));
  }

  private boolean database(StatusView.Component component, boolean here) {
    if (!isUp(component)) {
      add("database", Group.CORE, "Database", State.ERROR, component.detail(), LOG);
      return false;
    }
    if (!here) {
      add("database", Group.CORE, "Database", State.OK, "Answers.", null);
      return true;
    }
    SchemaStatus schema = context.core().service(SchemaService.class).status();
    add(
        "database",
        Group.CORE,
        "Database",
        schema.newer() ? State.WARNING : State.OK,
        schema.newer()
            ? "A newer DocGen wrote it: this one does not know its version "
                + schema.version()
                + "."
            : "Encrypted, with every migration applied (version " + schema.version() + ").",
        schema.newer()
            ? "Install that newer DocGen again before you work on your projects."
            : null);
    return true;
  }

  private void keyVault(StatusView.Component component) {
    if (isUp(component)) {
      add(
          "keyVault",
          Group.CORE,
          "Key vault",
          State.OK,
          "The system protects the database key (" + component.detail() + ").",
          null);
      return;
    }
    // Nothing to do about it: DocGen works, and looks for a keychain each time it starts.
    add(
        "keyVault",
        Group.CORE,
        "Key vault",
        component.state().equals("DOWN") ? State.ERROR : State.WARNING,
        component.detail() + " It moves to the keychain by itself once there is one.",
        null);
  }

  private void memory(StatusView.Component component) {
    boolean fine = isUp(component) || component.state().equals("DISABLED");
    add(
        "memory",
        Group.CORE,
        "Memory",
        fine ? State.OK : State.WARNING,
        component.detail() == null ? "A vault is connected." : component.detail(),
        fine
            ? null
            : "Put the vault back where it was, or let go of it with 'docgen memory disconnect'.");
  }

  // The engine, Ollama and the models

  /**
   * @return whether there is a model to work with
   */
  private boolean localEngine(EngineStatus engine, StatusView.Component provider) {
    if (engine.available()) {
      engineVersion = engine.engineVersion();
      boolean same = VersionProvider.applicationVersion().equals(engineVersion);
      add(
          "engine",
          Group.AI,
          "Python engine",
          same ? State.OK : State.WARNING,
          "Version " + engineVersion + ", contract v" + EngineContract.SUPPORTED_MAJOR + ".",
          same
              ? null
              : "The engine and DocGen have different versions; use the engine of this DocGen.");
      return ollama(provider);
    }
    boolean missing = engine.state() == EngineStatus.State.NOT_CONFIGURED;
    add(
        "engine",
        Group.AI,
        "Python engine",
        State.WARNING,
        missing
            ? open("Not found.")
            : local("It did not start: " + engine.detail(), "It did not start."),
        installation.isPresent()
            ? "Install DocGen again: the engine is part of the package. If it goes missing again,"
                + " look at the quarantine of your antivirus."
            : "Point DOCGEN_ENGINE_COMMAND at a docgen-ai build (docs/cli/README.md, section 4).");
    String why = "Not checked: DocGen asks Ollama through the engine, which is not running.";
    ollamaNotChecked(why);
    modelsNotChecked(why);
    return false;
  }

  private boolean serverEngine(StatusView.Component engine, StatusView.Component provider) {
    boolean up = isUp(engine);
    add(
        "engine",
        Group.AI,
        "Python engine",
        up ? State.OK : State.UNKNOWN,
        up
            ? "Running in the local server, " + engine.detail() + "."
            : "Not running in the local server now; it starts when a command needs it.",
        null);
    if (!up) {
      ollamaNotChecked("Not checked: stop the local server and run 'docgen doctor' again.");
    } else if (isUp(provider)) {
      add("ollama", Group.AI, "Ollama", State.OK, "Answers: " + provider.detail() + ".", null);
    } else {
      ollamaDown(provider.detail());
    }
    modelsNotChecked("Not checked: stop the local server and run 'docgen doctor' again.");
    return false;
  }

  private boolean ollama(StatusView.Component provider) {
    if (!isUp(provider)) {
      ollamaDown(provider.detail());
      modelsNotChecked("Not checked: Ollama does not answer.");
      return false;
    }
    add("ollama", Group.AI, "Ollama", State.OK, "Answers: " + provider.detail() + ".", null);
    try {
      models =
          context.core().service(ModelService.class).installed().stream()
              .map(model ->
                  new Model(
                      model.name(), model.sizeBytes(), model.parameterSize(), model.quantization()))
              .toList();
    } catch (EngineException | EngineUnavailableException e) {
      modelsNotChecked("Ollama did not list its models: " + e.getMessage());
      return false;
    }
    if (models.isEmpty()) {
      add(
          "models",
          Group.AI,
          "Local models",
          State.WARNING,
          "Ollama has no model yet.",
          "Choose a model and download it with 'ollama pull <model>'; DocGen downloads none by"
              + " itself.");
    } else {
      add(
          "models",
          Group.AI,
          "Local models",
          State.OK,
          models.size()
              + " installed: "
              + listed(models.stream().map(Model::name).toList(), MODELS_LISTED),
          null);
    }
    defaultModel(context.core().service(SettingsService.class).get(Settings.AI_MODEL));
    return !models.isEmpty();
  }

  private void defaultModel(String name) {
    boolean chosen = !name.isBlank();
    boolean installed = chosen && models.stream().anyMatch(model -> isSame(model.name(), name));
    add(
        "defaultModel",
        Group.AI,
        "Default model",
        chosen && !installed ? State.WARNING : State.OK,
        !chosen
            ? "None chosen; the commands that use AI take one with --model."
            : installed ? name : name + " is chosen, but Ollama does not have it.",
        chosen && !installed
            ? "Choose an installed one with 'docgen init --guided', or download it with 'ollama"
                + " pull "
                + name
                + "'."
            : null);
  }

  /** Ollama lists {@code llama3.2} as {@code llama3.2:latest}. */
  static boolean isSame(String installed, String chosen) {
    return tagged(installed).equals(tagged(chosen));
  }

  private static String tagged(String name) {
    return name.indexOf(':', name.lastIndexOf('/') + 1) < 0 ? name + ":latest" : name;
  }

  private void ollamaDown(String detail) {
    boolean installed = programs.ollama().isPresent();
    String found =
        installed ? "Installed, but it does not answer" : "Not found, and it does not answer";
    add(
        "ollama",
        Group.AI,
        "Ollama",
        State.WARNING,
        detail == null ? open(found + ".") : local(found + " (" + detail + ").", found + "."),
        installed
            ? "Start Ollama and run 'docgen doctor' again."
            : "Install Ollama from https://ollama.com and start it; everything that needs no AI"
                + " works without it.");
  }

  private void ollamaNotChecked(String why) {
    add(
        "ollama",
        Group.AI,
        "Ollama",
        State.UNKNOWN,
        why + (programs.ollama().isPresent() ? " Its program is installed." : ""),
        null);
  }

  private void modelsNotChecked(String why) {
    add("models", Group.AI, "Local models", State.UNKNOWN, why, null);
    add("defaultModel", Group.AI, "Default model", State.UNKNOWN, why, null);
  }

  // What the user can do

  private Availability availabilityOfAi(boolean modelsReady) {
    if (modelsReady) {
      return Availability.AVAILABLE;
    }
    boolean known =
        checks.stream()
            .anyMatch(check -> check.group() == Group.AI && check.state() == State.WARNING);
    return known ? Availability.UNAVAILABLE : Availability.UNKNOWN;
  }

  private String whyNoAi(boolean modelsReady) {
    if (modelsReady) {
      return null;
    }
    if (state("engine") != State.OK) {
      return state("engine") == State.WARNING ? "Needs the Python engine." : "Not checked.";
    }
    if (state("ollama") != State.OK) {
      return state("ollama") == State.WARNING ? "Needs Ollama running." : "Not checked.";
    }
    return state("models") == State.WARNING ? "Needs a model in Ollama." : "Not checked.";
  }

  private State state(String id) {
    return checks.stream()
        .filter(check -> check.id().equals(id))
        .map(Check::state)
        .findFirst()
        .orElse(State.UNKNOWN);
  }

  private void capabilities(Availability local, String whyNot, Availability ai, String whyNoAi) {
    capability("projects", "Projects and file inspection", local, whyNot);
    capability("architecture", "Architecture map and code search", local, whyNot);
    capability("memory", "Memory", local, whyNot);
    capability("server", "Local server", local, whyNot);
    capability("analysis", "AI analysis", ai, whyNoAi);
    capability(
        "agents",
        "AI planning and execution",
        ai,
        ai == Availability.AVAILABLE
            ? "Experimental: not measured with real models yet. Use a copy of your project."
            : whyNoAi);
  }

  private void capability(String id, String label, Availability state, String reason) {
    capabilities.add(new Capability(id, label, state, reason));
  }

  // The machine

  private Optional<HardwareInfo> hardware(Path data) {
    try {
      return Optional.of(surroundings.hardware().apply(existing(data)));
    } catch (RuntimeException | LinkageError e) {
      // Reading it goes through native libraries; without them the rest is still worth reporting.
      return Optional.empty();
    }
  }

  private void machine(Optional<HardwareInfo> hardware) {
    boolean processor = hardware.isPresent() && !hardware.get().processor().isBlank();
    add(
        "processor",
        Group.MACHINE,
        "Processor",
        processor ? State.OK : State.UNKNOWN,
        processor
            ? hardware.get().processor()
                + ", "
                + hardware.get().physicalCores()
                + " cores, "
                + hardware.get().logicalCores()
                + " logical processors"
            : "The system did not say.",
        null);
    boolean ram = hardware.isPresent() && hardware.get().totalMemoryBytes() > 0;
    add(
        "ram",
        Group.MACHINE,
        "Memory (RAM)",
        ram ? State.OK : State.UNKNOWN,
        ram
            ? size(hardware.get().totalMemoryBytes())
                + ", "
                + size(hardware.get().availableMemoryBytes())
                + " available now"
            : "The system did not say.",
        null);
    List<HardwareInfo.Gpu> cards = hardware.map(HardwareInfo::gpus).orElse(List.of());
    add(
        "graphics",
        Group.MACHINE,
        "Graphics",
        cards.isEmpty() ? State.UNKNOWN : State.OK,
        cards.isEmpty()
            ? "The system reports no graphics card."
            : cards.stream().map(EnvironmentDoctor::describe).collect(Collectors.joining("; ")),
        null);
  }

  private static String describe(HardwareInfo.Gpu card) {
    return card.name()
        + (card.vramBytes().isPresent()
            ? " (" + size(card.vramBytes().getAsLong()) + ", as the system reports it)"
            : " (memory unknown)");
  }

  // The report

  private EnvironmentReport report(Optional<HardwareInfo> hardware) {
    Properties build = installation.map(Installation::build).orElseGet(Properties::new);
    State overall = has(State.ERROR) ? State.ERROR : has(State.WARNING) ? State.WARNING : State.OK;
    return new EnvironmentReport(
        Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
        overall,
        new Versions(
            VersionProvider.applicationVersion(),
            build.getProperty("commit"),
            build.getProperty("built-at"),
            engineVersion,
            "v" + EngineContract.SUPPORTED_MAJOR,
            ApiVersion.CONTRACT,
            System.getProperty("java.version")),
        machineView(hardware),
        List.copyOf(checks),
        List.copyOf(capabilities),
        models,
        projects,
        nextAction());
  }

  /** The report as it may leave this machine; {@link Shareable} looks at every text once more. */
  private EnvironmentReport shareable(EnvironmentReport report) {
    Shareable shareable =
        new Shareable(
            List.of(context.userHome(), context.dataDirectory(), context.workingDirectory()),
            surroundings.properties().apply("user.name"));
    List<Check> reviewed =
        shareableChecks.stream()
            .map(check ->
                new Check(
                    check.id(),
                    check.group(),
                    check.label(),
                    check.state(),
                    shareable.of(check.detail()),
                    shareable.of(check.action())))
            .toList();
    return new EnvironmentReport(
        report.generatedAt(),
        report.overall(),
        report.versions(),
        report.machine(),
        reviewed,
        report.capabilities(),
        report.models() == null
            ? null
            : report.models().stream()
                .map(model ->
                    new Model(
                        shareable.of(model.name()),
                        model.sizeBytes(),
                        model.parameterSize(),
                        model.quantization()))
                .toList(),
        report.projects(),
        shareable.of(report.nextAction()));
  }

  private Machine machineView(Optional<HardwareInfo> found) {
    HardwareInfo hardware = found.orElse(null);
    boolean known = hardware != null;
    return new Machine(
        surroundings.systemName(),
        surroundings.architecture(),
        known && !hardware.processor().isBlank() ? hardware.processor() : null,
        known ? hardware.physicalCores() : null,
        known ? hardware.logicalCores() : null,
        known ? hardware.totalMemoryBytes() : null,
        known ? hardware.availableMemoryBytes() : null,
        known && hardware.freeDiskBytes().isPresent() ? hardware.freeDiskBytes().getAsLong() : null,
        known
            ? hardware.gpus().stream()
                .map(card ->
                    new Graphics(
                        card.name(),
                        card.vendor(),
                        card.vramBytes().isPresent() ? card.vramBytes().getAsLong() : null))
                .toList()
            : null);
  }

  /** What stops DocGen comes before what only limits it. */
  private String nextAction() {
    return actions(checks).stream().findFirst().orElse(null);
  }

  /** Everything the user can do, the most urgent first. */
  public static List<String> actions(List<Check> checks) {
    List<String> actions = new ArrayList<>();
    for (State state : List.of(State.ERROR, State.WARNING)) {
      checks.stream()
          .filter(check -> check.state() == state && check.action() != null)
          .map(Check::action)
          .filter(action -> !actions.contains(action))
          .forEach(actions::add);
    }
    return List.copyOf(actions);
  }

  private boolean has(State state) {
    return checks.stream().anyMatch(check -> check.state() == state);
  }

  private void add(
      String id, Group group, String label, State state, String detail, String action) {
    add(id, group, label, state, open(detail), action);
  }

  private void add(
      String id, Group group, String label, State state, Detail detail, String action) {
    checks.add(new Check(id, group, label, state, detail.here(), action));
    shareableChecks.add(new Check(id, group, label, state, detail.shareable(), action));
  }

  /**
   * @param here what the user reads on this machine
   * @param shareable the same finding without names of files, folders or people
   */
  private record Detail(String here, String shareable) {}

  /** A finding that says nothing private. */
  private static Detail open(String detail) {
    return new Detail(detail, detail);
  }

  /** A finding that names something of this machine, and what to say about it elsewhere. */
  private static Detail local(String here, String shareable) {
    return new Detail(here, shareable);
  }

  private static StatusView.Component component(StatusView status, String name) {
    return status.components().stream()
        .filter(component -> component.name().equals(name))
        .findFirst()
        .orElseGet(() -> new StatusView.Component(name, "DOWN", "Not reported."));
  }

  private static boolean isUp(StatusView.Component component) {
    return component.state().equals("UP");
  }

  /** The path itself, or the closest one above it that exists. */
  private static Path existing(Path path) {
    Path found = path;
    while (found.getParent() != null && !Files.exists(found)) {
      found = found.getParent();
    }
    return found;
  }

  private static String listed(List<String> names, int limit) {
    String first = String.join(", ", names.subList(0, Math.min(names.size(), limit)));
    return names.size() > limit ? first + " and " + (names.size() - limit) + " more" : first;
  }

  private static String brief(String commit) {
    return commit.length() > 7 ? commit.substring(0, 7) : commit;
  }

  /** Gigabytes with one decimal, or megabytes below one. */
  static String size(long bytes) {
    double gigabytes = bytes / (1024.0 * 1024 * 1024);
    return gigabytes >= 1
        ? String.format(Locale.ROOT, "%.1f GiB", gigabytes)
        : bytes / (1024 * 1024) + " MiB";
  }
}
