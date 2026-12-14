package ua.uwfix.patch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import ua.uwfix.model.Game;
import ua.uwfix.system.Os;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Зберігає стан програми у файлі {@code %APPDATA%\UWFix\state.json}.
 * <p>
 * Запис атомарний: спершу пишемо тимчасовий файл, потім перейменовуємо його,
 * тож при збої живлення старий стан не пошкодиться.
 */
public final class PatchStore {

    private final Path file;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private AppState state;

    public PatchStore(Path file) {
        this.file = file;
        this.state = load();
    }

    /**
     * Папка даних програми. Можна перевизначити властивістю {@code -Duwfix.home=...}
     * або змінною оточення {@code UWFIX_HOME} (для тестів, щоб не чіпати справжній стан).
     */
    public static Path defaultHome() {
        String override = System.getProperty("uwfix.home");
        if (override == null || override.isBlank()) {
            override = System.getenv("UWFIX_HOME");
        }
        if (override != null && !override.isBlank()) {
            return Path.of(override);
        }
        if (Os.isWindows()) {
            String appData = System.getenv("APPDATA");
            Path base = appData != null ? Path.of(appData) : Path.of(System.getProperty("user.home"));
            return base.resolve("UWFix");
        }
        // Linux: стандарт XDG — ~/.config/uwfix
        return Os.configHome().resolve("uwfix");
    }

    public static PatchStore openDefault() {
        return new PatchStore(defaultHome().resolve("state.json"));
    }

    public synchronized AppState state() {
        return state;
    }

    // ---------- записи про патчі ----------

    public synchronized Optional<PatchRecord> find(Path target) {
        String key = key(target);
        return state.patches.stream().filter(r -> key(Path.of(r.file())).equals(key)).findFirst();
    }

    public synchronized List<PatchRecord> forGame(String gameId) {
        return state.patches.stream().filter(r -> r.gameId().equals(gameId)).toList();
    }

    public synchronized List<PatchRecord> all() {
        return List.copyOf(state.patches);
    }

    /** Додає запис або замінює наявний для того самого файлу. */
    public synchronized void put(PatchRecord record) {
        String key = key(Path.of(record.file()));
        state.patches.removeIf(r -> key(Path.of(r.file())).equals(key));
        state.patches.add(record);
    }

    public synchronized void remove(Path target) {
        String key = key(target);
        state.patches.removeIf(r -> key(Path.of(r.file())).equals(key));
    }

    // ---------- перенесення ігор ----------

    /**
     * Знаходить файли, які гра має вже в іншому місці: наприклад, бібліотеку Steam перенесли з диска C
     * на диск F. Запис шукається за грою ({@link Game#id()}, для Steam — AppID), а файл усередині
     * нової папки гри — за найдовшою спільною частиною старого шляху
     * (див. {@link #relocatedPath(Path, Path)}).
     *
     * @param games ігри, знайдені в лаунчерах зараз
     * @return записи, шлях яких оновлено (новий вигляд)
     */
    public synchronized List<PatchRecord> relocate(List<Game> games) {
        List<PatchRecord> moved = new ArrayList<>();
        for (int i = 0; i < state.patches.size(); i++) {
            PatchRecord record = state.patches.get(i);
            Path oldFile = Path.of(record.file());
            if (Files.exists(oldFile)) {
                continue;
            }
            for (Game game : games) {
                if (!game.id().equals(record.gameId())) {
                    continue;
                }
                Optional<Path> found = relocatedPath(oldFile, game.installDir());
                if (found.isPresent() && find(found.get()).isEmpty()) {
                    Path newFile = found.get().toAbsolutePath().normalize();
                    Path backup = Patcher.backupPath(newFile);
                    String backupFile = Files.isRegularFile(backup) ? backup.toString() : record.backupFile();
                    PatchRecord updated = record.relocated(newFile.toString(), backupFile);
                    state.patches.set(i, updated);
                    moved.add(updated);
                }
                break;
            }
        }
        return moved;
    }

    /**
     * Той самий файл у новій папці гри. Беремо «хвости» старого шляху від найдовшого до найкоротшого:
     * {@code program files (x86)\steam\steamapps\common\The Witcher 3\bin\x64_dx12\witcher3.exe},
     * …, {@code bin\x64_dx12\witcher3.exe} — і перший, що існує всередині нової папки, і є файлом.
     * Найдовший — щоб не сплутати з однойменним файлом в іншій підпапці (bin\x64\witcher3.exe).
     */
    static Optional<Path> relocatedPath(Path oldFile, Path newInstallDir) {
        Path old = oldFile.normalize();
        int count = old.getNameCount();
        for (int i = 0; i < count; i++) {
            Path candidate = newInstallDir.resolve(old.subpath(i, count).toString());
            if (Files.isRegularFile(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    // ---------- профілі ігор ----------

    /** Збережений вибір місць для файлу гри або {@code null}. */
    public synchronized List<String> profile(String key) {
        List<String> value = state.profiles.get(key);
        return value == null ? null : List.copyOf(value);
    }

    public synchronized void setProfile(String key, List<String> signatures) {
        state.profiles.put(key, new ArrayList<>(signatures));
    }

    public synchronized void removeProfile(String key) {
        state.profiles.remove(key);
    }

    // ---------- налаштування ----------

    public synchronized void setTarget(Integer width, Integer height) {
        state.targetWidth = width;
        state.targetHeight = height;
    }

    public synchronized void setIncludeDouble(boolean value) {
        state.includeDouble = value;
    }

    public synchronized void setLanguage(String code) {
        state.language = code;
    }

    public synchronized void setListView(String filter, String sort) {
        state.listFilter = filter;
        state.listSort = sort;
    }

    public synchronized void addManualGame(ManualGameEntry entry) {
        state.manualGames.removeIf(g -> key(Path.of(g.path())).equals(key(Path.of(entry.path()))));
        state.manualGames.add(entry);
    }

    public synchronized void removeManualGame(Path path) {
        state.manualGames.removeIf(g -> key(Path.of(g.path())).equals(key(path)));
    }

    // ---------- читання / запис ----------

    public synchronized void save() throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, gson.toJson(state), StandardCharsets.UTF_8);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private AppState load() {
        if (!Files.isRegularFile(file)) {
            return new AppState();
        }
        try {
            AppState loaded = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), AppState.class);
            if (loaded == null) {
                return new AppState();
            }
            loaded.fixNulls();
            loaded.patches = new ArrayList<>(loaded.patches);
            return loaded;
        } catch (IOException | JsonParseException e) {
            // Пошкоджений файл не видаляємо, а відкладаємо — раптом знадобиться
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".broken"),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // нічого страшного — просто почнемо з чистого стану
            }
            return new AppState();
        }
    }

    /** Шляхи у Windows нечутливі до регістру — там порівнюємо в нижньому регістрі; у Linux — як є. */
    private static String key(Path path) {
        String normalized = path.toAbsolutePath().normalize().toString();
        return Os.isWindows() ? normalized.toLowerCase(Locale.ROOT) : normalized;
    }
}
