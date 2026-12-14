package ua.uwfix.cli;

import ua.uwfix.i18n.I18n;
import ua.uwfix.i18n.Language;
import ua.uwfix.model.Game;
import ua.uwfix.patch.PatchException;
import ua.uwfix.patch.PatchRecord;
import ua.uwfix.patch.PatchStore;
import ua.uwfix.patch.Patcher;
import ua.uwfix.scan.GameLibrary;
import ua.uwfix.util.ProgressListener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Режим без вікна ({@code UWFix.exe --reapply}): знаходить файли, які змінились
 * після патчу (оновлення гри), і застосовує фікс знову з тими самими налаштуваннями.
 * Результат пишеться у {@code %APPDATA%\UWFix\reapply.log}.
 * <p>
 * Якщо файлу за збереженим шляхом немає (бібліотеку перенесли на інший диск), гра шукається
 * в лаунчерах заново, і шлях у записі оновлюється.
 */
public final class ReapplyCommand {

    /** Підсумок перевірки. */
    public record Result(int checked, int reapplied, int failed) {
        public boolean needsAttention() {
            return failed > 0;
        }
    }

    private final Patcher patcher;
    private final Path logFile;
    private final Supplier<List<Game>> games;

    public ReapplyCommand(Patcher patcher, Path logFile) {
        this(patcher, logFile, List::of);
    }

    /** @param games ігри з лаунчерів — потрібні, лише якщо якийсь файл переїхав */
    public ReapplyCommand(Patcher patcher, Path logFile, Supplier<List<Game>> games) {
        this.patcher = patcher;
        this.logFile = logFile;
        this.games = games;
    }

    public static ReapplyCommand createDefault() {
        PatchStore store = PatchStore.openDefault();
        I18n.setLanguage(Language.detect(store.state().language()));
        return new ReapplyCommand(new Patcher(store), PatchStore.defaultHome().resolve("reapply.log"),
                () -> GameLibrary.withDefaultScanners().scanAll(List.of(), message -> { }));
    }

    public Result run() {
        List<String> log = new ArrayList<>();
        relocateMovedGames(log);
        int checked = 0;
        int reapplied = 0;
        int failed = 0;
        for (PatchRecord record : patcher.store().all()) {
            Path file = Path.of(record.file());
            if (!Files.isRegularFile(file)) {
                continue; // гру видалено або диск відключено
            }
            checked++;
            if (patcher.quickState(file) != Patcher.FileState.CHANGED_AFTER_PATCH) {
                continue;
            }
            try {
                Patcher.PatchOutcome outcome = patcher.reapply(record, ProgressListener.NONE);
                reapplied++;
                log.add(I18n.t("reapply.done", record.gameName(), file.getFileName().toString(), outcome.replaced()));
            } catch (PatchException | IOException | RuntimeException e) {
                failed++;
                log.add(I18n.t("reapply.failed", record.gameName(), file.getFileName().toString(), e.getMessage()));
            }
        }
        log.add(I18n.t("reapply.summary", checked, reapplied, failed));
        writeLog(log);
        return new Result(checked, reapplied, failed);
    }

    /** Файли, яких немає за старим шляхом, шукаються в теці гри на новому місці. */
    private void relocateMovedGames(List<String> log) {
        PatchStore store = patcher.store();
        boolean missing = store.all().stream().anyMatch(r -> !Files.exists(Path.of(r.file())));
        if (!missing) {
            return;
        }
        List<PatchRecord> moved = store.relocate(games.get());
        for (PatchRecord r : moved) {
            log.add(I18n.t("reapply.relocated", r.gameName(), r.file()));
        }
        if (!moved.isEmpty()) {
            try {
                store.save();
            } catch (IOException e) {
                log.add(I18n.t("reapply.failed", "state.json", "", e.getMessage()));
            }
        }
    }

    private void writeLog(List<String> lines) {
        try {
            Files.createDirectories(logFile.getParent());
            StringBuilder sb = new StringBuilder();
            String time = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString();
            for (String line : lines) {
                sb.append(time).append("  ").append(line).append(System.lineSeparator());
            }
            Files.writeString(logFile, sb, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // журнал не критичний
        }
    }
}
