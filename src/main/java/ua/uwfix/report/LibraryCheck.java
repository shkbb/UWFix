package ua.uwfix.report;

import ua.uwfix.analysis.BinaryCandidate;
import ua.uwfix.analysis.GameAnalysis;
import ua.uwfix.analysis.GameAnalyzer;
import ua.uwfix.analysis.MatchLocation;
import ua.uwfix.i18n.I18n;
import ua.uwfix.model.Game;
import ua.uwfix.model.ValueFormat;
import ua.uwfix.patch.PatchRecord;
import ua.uwfix.patch.Patcher;
import ua.uwfix.util.ProgressListener;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * «Перевірити всі ігри»: аналіз усієї бібліотеки за один раз. Для кожної гри — рушій, античит,
 * скільки місць з 16:9 знайдено і скільки програма змінила б, чи гру вже виправлено.
 * Файли ігор лише читаються.
 */
public final class LibraryCheck {

    private final GameAnalyzer analyzer;
    private final Patcher patcher;

    public LibraryCheck(GameAnalyzer analyzer, Patcher patcher) {
        this.analyzer = analyzer;
        this.patcher = patcher;
    }

    /**
     * @param games    ігри для перевірки
     * @param formats  які формати 16:9 шукати
     * @param progress прогрес (частка всіх ігор) і скасування
     */
    public List<GameReport> run(List<Game> games, Set<ValueFormat> formats, ProgressListener progress) {
        List<GameReport> reports = new ArrayList<>();
        for (int i = 0; i < games.size(); i++) {
            progress.checkCancelled();
            Game game = games.get(i);
            int index = i;
            String label = I18n.t("check.progress", index + 1, games.size(), game.name());
            ProgressListener part = new ProgressListener() {
                @Override
                public void update(double fraction, String message) {
                    progress.update((index + Math.max(0, fraction)) / games.size(), label);
                }

                @Override
                public boolean isCancelled() {
                    return progress.isCancelled();
                }
            };
            part.update(0, label);
            reports.add(check(game, formats, part));
        }
        progress.update(1, I18n.t("progress.done"));
        return reports;
    }

    /** Одна гра. Помилка читання однієї гри не зупиняє перевірку інших. */
    GameReport check(Game game, Set<ValueFormat> formats, ProgressListener progress) {
        List<PatchRecord> records = patcher.store().forGame(game.id());
        Set<Path> tracked = new HashSet<>();
        for (PatchRecord r : records) {
            tracked.add(Path.of(r.file()));
        }
        GameAnalysis analysis;
        try {
            analysis = analyzer.analyze(game, tracked, progress);
        } catch (IOException | RuntimeException e) {
            if (e instanceof RuntimeException re && progress.isCancelled()) {
                throw re;
            }
            return new GameReport(game, null, "", 0, 0, 0, GameReport.Status.ERROR, "", String.valueOf(e.getMessage()));
        }

        int places = 0;
        int toChange = 0;
        for (BinaryCandidate c : analysis.recommended()) {
            try {
                List<MatchLocation> locations = patcher.locations(c.file(), formats.isEmpty()
                        ? EnumSet.of(ValueFormat.FLOAT32) : formats);
                places += locations.size();
                toChange += patcher.defaultSelection(game.id(), c.file(), locations).size();
            } catch (IOException e) {
                // файл зайнятий — рахуємо лише те, що знайшов аналіз
                places += c.totalMatches();
            }
        }

        GameReport.Status status;
        String fixedFor = "";
        if (!records.isEmpty()) {
            boolean updated = records.stream().anyMatch(r ->
                    patcher.quickState(Path.of(r.file())) == Patcher.FileState.CHANGED_AFTER_PATCH);
            status = updated ? GameReport.Status.UPDATED : GameReport.Status.FIXED;
            fixedFor = records.get(0).ratio().resolutionText();
        } else if (toChange == 0) {
            // 16:9 немає або воно лише в іншому форматі (double), який зараз не змінюється
            status = GameReport.Status.NOT_FOUND;
        } else {
            status = GameReport.Status.NOT_FIXED;
        }
        return new GameReport(game, analysis.engine(), analysis.antiCheat().orElse(""),
                analysis.candidates().size(), places, toChange, status, fixedFor, "");
    }
}
