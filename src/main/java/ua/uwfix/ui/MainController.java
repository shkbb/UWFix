package ua.uwfix.ui;

import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.FlowPane;
import javafx.geometry.Side;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundImage;
import javafx.scene.layout.BackgroundPosition;
import javafx.scene.layout.BackgroundRepeat;
import javafx.scene.layout.BackgroundSize;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.transform.Transform;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import ua.uwfix.App;
import ua.uwfix.analysis.BinaryCandidate;
import ua.uwfix.analysis.BinaryFormat;
import ua.uwfix.analysis.MatchLocation;
import ua.uwfix.analysis.GameAnalysis;
import ua.uwfix.model.AspectRatio;
import ua.uwfix.model.Game;
import ua.uwfix.model.GameSource;
import ua.uwfix.model.ValueFormat;
import ua.uwfix.patch.ManualGameEntry;
import ua.uwfix.patch.PatchException;
import ua.uwfix.patch.PatchRecord;
import ua.uwfix.patch.Selection;
import ua.uwfix.patch.PatchStore;
import ua.uwfix.patch.Patcher;
import ua.uwfix.patch.Patcher.FileState;
import ua.uwfix.settings.GameSettings;
import ua.uwfix.settings.ResolutionUnlocker;
import ua.uwfix.system.Autostart;
import ua.uwfix.system.Displays;
import ua.uwfix.system.SystemShell;
import ua.uwfix.system.GameLauncher;
import ua.uwfix.system.Os;
import ua.uwfix.system.WindowsShell;
import ua.uwfix.update.ReleaseInfo;
import ua.uwfix.update.UpdateException;
import ua.uwfix.update.UpdateInstaller;
import ua.uwfix.update.Version;
import ua.uwfix.i18n.I18n;
import ua.uwfix.i18n.Language;
import ua.uwfix.util.ProgressListener;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Контролер головного вікна (MVC: розмітка — main.fxml, дані та логіка — сервіси з {@link AppContext}).
 * <p>
 * Усі довгі операції (пошук ігор, аналіз, патчинг) виконуються у фоновому потоці
 * через {@link Task}, щоб вікно не зависало; результати повертаються в потік JavaFX.
 */
public final class MainController {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final AppContext context;
    private final Stage stage;
    private final PatchStore store;
    private final Patcher patcher;
    /** Перебудовує вікно після зміни мови; параметр — id гри, яку треба знову обрати. */
    private final Consumer<String> reloadUi;

    // ---- шапка
    @FXML private ComboBox<Language> languageCombo;
    @FXML private ComboBox<RatioOption> ratioCombo;
    // ---- список ігор
    @FXML private TextField searchField;
    @FXML private ComboBox<GameListOptions.Filter> filterCombo;
    @FXML private ComboBox<GameListOptions.Sort> sortCombo;
    @FXML private ListView<Game> gameList;
    @FXML private Button addGameButton;
    @FXML private Button refreshButton;
    @FXML private Button checkAllButton;
    @FXML private CheckBox autostartCheck;
    // ---- банер «вийшла нова версія UWFix»
    @FXML private HBox updateBanner;
    @FXML private Label updateLabel;
    @FXML private Hyperlink updateNotesLink;
    @FXML private Button updateButton;
    // ---- банер «ігри оновились»
    @FXML private HBox outdatedBanner;
    @FXML private Label outdatedLabel;
    @FXML private Button reapplyAllButton;
    // ---- заглушка, коли гру не обрано
    @FXML private VBox placeholder;
    @FXML private Label placeholderTitle;
    @FXML private Label placeholderText;
    // ---- деталі гри
    @FXML private VBox detailsPane;
    @FXML private StackPane heroPane;
    @FXML private Region heroShade;
    @FXML private ImageView gameLogo;
    @FXML private StackPane gameIconBox;
    @FXML private Label gameTitle;
    @FXML private Hyperlink gamePath;
    @FXML private Button playButton;
    @FXML private FlowPane chips;
    @FXML private HBox statusCard;
    @FXML private Label statusIcon;
    @FXML private Label statusTitle;
    @FXML private Label statusText;
    @FXML private Label engineHint;
    @FXML private HBox resolutionRow;
    @FXML private Label resolutionText;
    @FXML private Button resolutionButton;
    @FXML private TableView<FileRow> fileTable;
    @FXML private CheckBox doubleCheck;
    @FXML private Button fixButton;
    @FXML private Button restoreButton;
    @FXML private VBox progressBox;
    @FXML private Label progressLabel;
    @FXML private ProgressBar progressBar;
    // ---- журнал і рядок стану
    @FXML private TitledPane logPane;
    @FXML private TextArea logArea;
    @FXML private Label gamesCountLabel;
    @FXML private Label monitorLabel;
    @FXML private Label adminLabel;
    @FXML private Label versionLabel;

    private final ObservableList<Game> games = FXCollections.observableArrayList();
    private final FilteredList<Game> filteredGames = new FilteredList<>(games, g -> true);
    private final SortedList<Game> sortedGames = new SortedList<>(filteredGames);
    /** Поки змінюється вміст списку, JavaFX скидає вибір — ці події ігноруємо. */
    private boolean refiltering;
    private final ObservableList<FileRow> rows = FXCollections.observableArrayList();
    private final Map<String, GameCell.Badge> badges = new HashMap<>();

    private Game currentGame;
    private GameAnalysis currentAnalysis;
    private Task<?> analysisTask;
    private boolean busy;
    private boolean loadingGames;
    private boolean updatingCombo;
    private boolean updatingAutostart;
    private boolean updatedNoticeShown;
    /** Де обрана гра зберігає роздільну здатність (null — ще не з'ясовано). */
    private ResolutionUnlocker.Lookup settingsLookup;
    private final PauseTransition iconRefresh = new PauseTransition(Duration.millis(120));
    private RatioOption lastRatioOption;

    public MainController(AppContext context, Stage stage, Consumer<String> reloadUi) {
        this.context = context;
        this.stage = stage;
        this.store = context.store();
        this.patcher = context.patcher();
        this.reloadUi = reloadUi;
    }

    // ================================================================== ініціалізація

    @FXML
    private void initialize() {
        setupGameList();
        setupFileTable();
        // Іконки довантажуються у фоні; щоб не перемальовувати список на кожну, збираємо їх пачкою
        iconRefresh.setOnFinished(e -> {
            gameList.refresh();
            updateDetailsIcon();
        });
        context.icons().setOnLoaded(iconRefresh::playFromStart);

        ratioCombo.getSelectionModel().selectedItemProperty().addListener((o, old, now) -> onRatioChanged(old, now));
        languageCombo.getItems().setAll(Language.values());
        languageCombo.getSelectionModel().select(I18n.language());
        languageCombo.getSelectionModel().selectedItemProperty().addListener((o, old, now) -> onLanguageChanged(now));
        doubleCheck.setSelected(store.state().includeDouble());
        doubleCheck.selectedProperty().addListener((o, a, value) -> {
            store.setIncludeDouble(value);
            saveQuietly();
        });
        searchField.textProperty().addListener((o, a, text) -> applyListView());
        filterCombo.getItems().setAll(GameListOptions.Filter.values());
        sortCombo.getItems().setAll(GameListOptions.Sort.values());
        filterCombo.getSelectionModel().select(GameListOptions.Filter.parse(store.state().listFilter()));
        sortCombo.getSelectionModel().select(GameListOptions.Sort.parse(store.state().listSort()));
        filterCombo.setTooltip(new Tooltip(I18n.t("tooltip.filter")));
        sortCombo.setTooltip(new Tooltip(I18n.t("tooltip.sort")));
        filterCombo.valueProperty().addListener((o, a, b) -> onListOptionsChanged());
        sortCombo.valueProperty().addListener((o, a, b) -> onListOptionsChanged());
        applyListView();

        autostartCheck.setTooltip(new Tooltip(I18n.t("tooltip.autostart")));
        autostartCheck.selectedProperty().addListener((o, was, now) -> onAutostartToggled(now));
        refreshButton.setGraphic(Icons.refresh());
        refreshButton.setTooltip(new Tooltip(I18n.t("tooltip.refresh")));
        checkAllButton.setTooltip(new Tooltip(I18n.t("tooltip.checkAll")));
        doubleCheck.setTooltip(new Tooltip(I18n.t("tooltip.double")));
        versionLabel.setText(App.NAME + " " + App.VERSION);
        outdatedBanner.managedProperty().bind(outdatedBanner.visibleProperty());
        updateBanner.managedProperty().bind(updateBanner.visibleProperty());
        updateButton.managedProperty().bind(updateButton.visibleProperty());
        playButton.managedProperty().bind(playButton.visibleProperty());
        updateNotesLink.managedProperty().bind(updateNotesLink.visibleProperty());
        updateBanner.setVisible(false);
        resolutionRow.managedProperty().bind(resolutionRow.visibleProperty());
        gameLogo.managedProperty().bind(gameLogo.visibleProperty());
        gameTitle.managedProperty().bind(gameTitle.visibleProperty());
        Rectangle heroClip = new Rectangle();
        heroClip.setArcWidth(28);
        heroClip.setArcHeight(28);
        heroClip.widthProperty().bind(heroPane.widthProperty());
        heroClip.heightProperty().bind(heroPane.heightProperty());
        heroPane.setClip(heroClip);
        resolutionRow.setVisible(false);
        resolutionButton.setTooltip(new Tooltip(I18n.t("settings.tooltip")));
        progressBox.setVisible(false);
        showPlaceholder(I18n.t("placeholder.searching.title"), I18n.t("placeholder.searching.text"));
    }

    /** Викликається після першого показу вікна. */
    public void onShown() {
        if (context.options().updatedTo() != null) {
            log(I18n.t("log.updated", context.options().updatedTo()));
            showUpdatedNotice(context.options().updatedTo());
        }
        start(context.options().select(), null);
    }

    /** Викликається після перебудови вікна (зміна мови): знову обирає ту саму гру. */
    public void onReloaded(String gameId) {
        start(null, gameId);
    }

    private void start(String selectName, String selectId) {
        List<AspectRatio> monitors = Displays.monitors();
        fillRatioCombo(monitors);
        monitorLabel.setText(monitors.isEmpty() ? I18n.t("status.monitor.none")
                : monitors.size() == 1 ? I18n.t("status.monitor", monitors.get(0).toString())
                : I18n.t("status.monitor.more", monitors.get(0).toString(), monitors.size() - 1));
        checkAdminAsync();
        checkUpdatesAsync();
        loadGames(selectName, selectId);
        if (context.options().snapshot() != null) {
            scheduleSnapshot(context.options().snapshot());
        }
    }

    // ================================================================== оновлення програми

    /** Питає GitHub про нову версію у фоні; без інтернету просто нічого не показує. */
    private void checkUpdatesAsync() {
        if (context.updateChecked()) {
            showUpdate(context.availableUpdate());
            return;
        }
        Version current = Version.parse(App.VERSION);
        if (current == null || !context.options().shouldCheckUpdates()) {
            context.setUpdateResult(null);
            return;
        }
        Thread thread = new Thread(() -> {
            ReleaseInfo release = null;
            try {
                release = context.updateChecker().check(current).orElse(null);
            } catch (IOException | RuntimeException e) {
                // немає інтернету або GitHub недоступний — перевіримо наступного разу
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ReleaseInfo result = release;
            Platform.runLater(() -> {
                context.setUpdateResult(result);
                showUpdate(result);
                if (result != null) {
                    log(I18n.t("log.updateAvailable", result.version().toString(), App.VERSION));
                }
            });
        }, "uwfix-update-check");
        thread.setDaemon(true);
        thread.start();
    }

    private void showUpdate(ReleaseInfo release) {
        if (release == null) {
            if (!updatedNoticeShown) {
                updateBanner.setVisible(false);
            }
            return;
        }
        updatedNoticeShown = false;
        updateBanner.setVisible(true);
        updateNotesLink.setVisible(true);
        updateButton.setVisible(true);
        updateLabel.setText(I18n.t("update.available", release.version().toString()));
    }

    /** Після оновлення банер коротко підтверджує, що все пройшло успішно. */
    private void showUpdatedNotice(String version) {
        updatedNoticeShown = true;
        updateBanner.setVisible(true);
        updateNotesLink.setVisible(false);
        updateButton.setVisible(false);
        updateLabel.setText("✓ " + I18n.t("log.updated", version));
    }

    @FXML
    private void onUpdateNotes() {
        ReleaseInfo release = context.availableUpdate();
        if (release != null) {
            SystemShell.openUri(release.pageUrl());
        }
    }

    /**
     * Завантажує нову версію і перезапускає програму. Якщо програма запущена не зі зібраного
     * UWFix.exe (наприклад, під час розробки), відкриває сторінку релізу для ручного завантаження.
     */
    @FXML
    private void onUpdate() {
        ReleaseInfo release = context.availableUpdate();
        if (release == null || busy) {
            return;
        }
        Optional<Path> appDir = UpdateInstaller.currentAppDir();
        // Linux: підвищити права для скрипту оновлення ми не можемо — тоді оновлення вручну
        if (appDir.isEmpty() || (!SystemShell.canElevate() && !UpdateInstaller.canWrite(appDir.get()))) {
            SystemShell.openUri(release.pageUrl());
            return;
        }
        Path workDir = Path.of(System.getProperty("java.io.tmpdir"), "UWFix-update-" + release.version());
        UpdateInstaller installer = new UpdateInstaller();
        log(I18n.t("log.updateStarted", release.version().toString()));

        Task<Path> task = backgroundTask(listener -> installer.prepare(release, workDir, listener));
        setBusy(true);
        updateLabel.textProperty().bind(task.messageProperty());
        task.setOnSucceeded(e -> {
            updateLabel.textProperty().unbind();
            updateLabel.setText(I18n.t("update.restarting"));
            List<String> restartArgs = new ArrayList<>();
            for (String arg : context.rawArgs()) {
                if (!arg.startsWith("--action=") && !arg.startsWith("--updated=")) {
                    restartArgs.add(arg);
                }
            }
            restartArgs.add("--updated=" + release.version());
            String script = UpdateInstaller.updaterScript(ProcessHandle.current().pid(), task.getValue(),
                    appDir.get(), workDir, PatchStore.defaultHome().resolve("update.log"), restartArgs);
            try {
                installer.launch(script, !UpdateInstaller.canWrite(appDir.get()));
            } catch (UpdateException ex) {
                setBusy(false);
                showUpdate(release);
                handleError(ex);
                return;
            }
            // Програма закривається, щоб скрипт міг замінити її файли
            Platform.exit();
            System.exit(0);
        });
        task.setOnFailed(e -> {
            updateLabel.textProperty().unbind();
            setBusy(false);
            showUpdate(release);
            handleError(task.getException());
        });
        Thread thread = new Thread(task, "uwfix-update");
        thread.setDaemon(true);
        thread.start();
    }

    private void setupGameList() {
        gameList.setItems(sortedGames);
        gameList.setCellFactory(list -> new GameCell(
                g -> badges.getOrDefault(g.id(), GameCell.Badge.NONE),
                context.icons()::get,
                g -> SystemShell.reveal(g.installDir()),
                this::removeManualGame));
        gameList.getSelectionModel().selectedItemProperty().addListener((o, old, game) -> {
            if (!refiltering) {
                onGameSelected(game);
            }
        });
    }

    private void setupFileTable() {
        fileTable.setItems(rows);
        fileTable.setEditable(true);
        fileTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        fileTable.setPlaceholder(new Label(I18n.t("table.empty")));

        TableColumn<FileRow, Boolean> selectCol = new TableColumn<>("");
        selectCol.setCellValueFactory(c -> c.getValue().selectedProperty());
        selectCol.setCellFactory(CheckBoxTableCell.forTableColumn(selectCol));
        selectCol.setEditable(true);
        selectCol.setSortable(false);
        fixedWidth(selectCol, 40);

        TableColumn<FileRow, String> fileCol = new TableColumn<>(I18n.t("table.file"));
        fileCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().candidate().relative().toString()));
        fileCol.setPrefWidth(380);
        fileCol.setMinWidth(180);

        TableColumn<FileRow, String> sizeCol = new TableColumn<>(I18n.t("table.size"));
        sizeCol.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                formatSize(c.getValue().candidate().size())));
        fixedWidth(sizeCol, 92);
        sizeCol.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<FileRow, FileRow> matchesCol = new TableColumn<>(I18n.t("table.found"));
        matchesCol.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(c.getValue()));
        matchesCol.setCellFactory(col -> new MatchesCell());
        fixedWidth(matchesCol, 150);
        matchesCol.setStyle("-fx-alignment: CENTER;");

        TableColumn<FileRow, FileRow> stateCol = new TableColumn<>(I18n.t("table.state"));
        stateCol.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(c.getValue()));
        stateCol.setCellFactory(col -> new StateCell());
        stateCol.setPrefWidth(200);
        stateCol.setMinWidth(170);

        fileTable.getColumns().setAll(List.of(selectCol, fileCol, sizeCol, matchesCol, stateCol));
    }

    private static void fixedWidth(TableColumn<?, ?> col, double width) {
        col.setPrefWidth(width);
        col.setMinWidth(width);
        col.setMaxWidth(width);
    }

    // ================================================================== співвідношення сторін

    private void fillRatioCombo(List<AspectRatio> monitors) {
        List<RatioOption> items = new ArrayList<>();
        // Монітори з однаковою роздільною здатністю — один пункт «Монітори 2, 3», щоб не було дублікатів
        Map<AspectRatio, List<Integer>> numbersByRatio = new LinkedHashMap<>();
        for (int i = 0; i < monitors.size(); i++) {
            numbersByRatio.computeIfAbsent(monitors.get(i), r -> new ArrayList<>()).add(i + 1);
        }
        numbersByRatio.forEach((ratio, numbers) -> items.add(RatioOption.monitors(numbers, ratio)));
        Set<AspectRatio> seen = new HashSet<>(numbersByRatio.keySet());
        for (AspectRatio preset : AspectRatio.PRESETS) {
            if (seen.add(preset)) {
                items.add(RatioOption.preset(preset));
            }
        }

        RatioOption selected = null;
        Integer w = store.state().targetWidth();
        Integer h = store.state().targetHeight();
        if (w != null && h != null && w > 0 && h > 0) {
            AspectRatio saved = new AspectRatio(w, h);
            selected = items.stream().filter(o -> saved.equals(o.ratio())).findFirst().orElse(null);
            if (selected == null) {
                selected = RatioOption.own(saved);
                items.add(selected);
            }
        }
        items.add(RatioOption.other());
        if (selected == null) {
            selected = items.get(0);
        }

        updatingCombo = true;
        ratioCombo.getItems().setAll(items);
        ratioCombo.getSelectionModel().select(selected);
        lastRatioOption = selected;
        updatingCombo = false;
    }

    private void onRatioChanged(RatioOption old, RatioOption now) {
        if (updatingCombo || now == null) {
            return;
        }
        if (now.custom()) {
            AspectRatio initial = lastRatioOption != null ? lastRatioOption.ratio() : null;
            Platform.runLater(() -> {
                Optional<AspectRatio> chosen = Dialogs.askResolution(stage, initial);
                updatingCombo = true;
                if (chosen.isPresent()) {
                    AspectRatio r = chosen.get();
                    RatioOption existing = ratioCombo.getItems().stream()
                            .filter(o -> r.equals(o.ratio())).findFirst().orElse(null);
                    if (existing == null) {
                        existing = RatioOption.own(r);
                        ratioCombo.getItems().add(ratioCombo.getItems().size() - 1, existing);
                    }
                    ratioCombo.getSelectionModel().select(existing);
                    lastRatioOption = existing;
                    persistRatio(r);
                } else {
                    ratioCombo.getSelectionModel().select(lastRatioOption);
                }
                updatingCombo = false;
                updateStatus();
            });
            return;
        }
        lastRatioOption = now;
        persistRatio(now.ratio());
        updateStatus();
    }

    private void persistRatio(AspectRatio ratio) {
        store.setTarget(ratio.width(), ratio.height());
        saveQuietly();
        log(I18n.t("log.target", ratio.toString(), ratio.valueText()));
    }

    private AspectRatio targetRatio() {
        RatioOption option = ratioCombo.getSelectionModel().getSelectedItem();
        return option == null ? null : option.ratio();
    }

    // ================================================================== список ігор

    private void loadGames(String selectName, String selectId) {
        loadingGames = true;
        gamesCountLabel.setText(I18n.t("games.searching"));
        List<Game> manual = manualGames();
        Task<List<Game>> task = new Task<>() {
            @Override
            protected List<Game> call() {
                return context.library().scanAll(manual, MainController.this::log);
            }
        };
        task.setOnSucceeded(e -> {
            loadingGames = false;
            String keepId = selectId != null ? selectId : currentGame != null ? currentGame.id() : null;
            keepingSelection(() -> games.setAll(task.getValue()));
            relocateMovedGames(task.getValue());
            refreshBadges();
            log(I18n.t("log.gamesUpdated", games.size()));

            Game toSelect = null;
            for (Game g : games) {
                if ((selectName != null && g.name().toLowerCase(Locale.ROOT).contains(selectName.toLowerCase(Locale.ROOT)))
                        || (selectName == null && g.id().equals(keepId))) {
                    toSelect = g;
                    break;
                }
            }
            boolean alreadyShown = toSelect != null && currentGame != null && toSelect.id().equals(currentGame.id());
            if (toSelect != null && !alreadyShown) {
                gameList.getSelectionModel().select(toSelect);
                gameList.scrollTo(toSelect);
            } else if (alreadyShown) {
                currentGame = toSelect;
            } else if (games.isEmpty()) {
                showPlaceholder(I18n.t("placeholder.noGames.title"), I18n.t("placeholder.noGames.text"));
            } else {
                showPlaceholder(I18n.t("placeholder.choose.title"), I18n.t("placeholder.choose.text"));
            }
        });
        task.setOnFailed(e -> {
            loadingGames = false;
            gamesCountLabel.setText(I18n.t("games.error"));
            log(I18n.t("log.gamesError", String.valueOf(task.getException())));
        });
        context.executor().submit(task);
    }

    /** Бібліотеку гри перенесли (наприклад, Steam з диска C на F) — оновлюємо шляхи в записах про патчі. */
    private void relocateMovedGames(List<Game> found) {
        List<PatchRecord> moved = store.relocate(found);
        if (moved.isEmpty()) {
            return;
        }
        for (PatchRecord r : moved) {
            log(I18n.t("log.relocated", r.gameName(), r.file()));
        }
        try {
            store.save();
        } catch (IOException e) {
            log(I18n.t("log.error", String.valueOf(e.getMessage())));
        }
    }

    private List<Game> manualGames() {
        List<Game> list = new ArrayList<>();
        for (ManualGameEntry entry : store.state().manualGames()) {
            Path dir = Path.of(entry.path());
            if (Files.isDirectory(dir)) {
                list.add(new Game(GameSource.MANUAL, dir.toString().toLowerCase(Locale.ROOT), entry.name(), dir));
            }
        }
        return list;
    }

    /**
     * «Перевірити всі ігри»: аналіз усієї бібліотеки (файли лише читаються) і звіт,
     * який можна зберегти в HTML або CSV.
     */
    @FXML
    private void onCheckAll() {
        if (busy || loadingGames || games.isEmpty()) {
            return;
        }
        List<Game> all = List.copyOf(games);
        Set<ValueFormat> formats = doubleCheck.isSelected()
                ? EnumSet.allOf(ValueFormat.class) : EnumSet.of(ValueFormat.FLOAT32);
        log(I18n.t("log.checkAll", all.size()));
        runBusy(listener -> new ua.uwfix.report.LibraryCheck(context.analyzer(), patcher).run(all, formats, listener),
                reports -> {
                    log(I18n.t("log.checkAllDone", reports.size()));
                    Path snapshot = dialogSnapshot;
                    ReportDialog.show(stage, reports, game -> {
                        gameList.getSelectionModel().select(game);
                        gameList.scrollTo(game);
                    }, snapshot == null ? null : dialog -> snapshotDialog(dialog, snapshot));
                    if (currentGame != null) {
                        analyze(currentGame);
                    }
                }, null);
    }

    @FXML
    private void onRefresh() {
        if (!busy) {
            loadGames(null, null);
        }
    }

    @FXML
    private void onAddGame() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(I18n.t("addGame.chooser"));
        File dir = chooser.showDialog(stage);
        if (dir == null) {
            return;
        }
        TextInputDialog nameDialog = new TextInputDialog(dir.getName());
        nameDialog.initOwner(stage);
        nameDialog.setTitle(I18n.t("addGame.title"));
        nameDialog.setHeaderText(I18n.t("addGame.header"));
        nameDialog.setContentText(I18n.t("addGame.name"));
        Dialogs.style(nameDialog);
        Optional<String> name = nameDialog.showAndWait().map(String::strip).filter(s -> !s.isEmpty());
        if (name.isEmpty()) {
            return;
        }
        store.addManualGame(new ManualGameEntry(name.get(), dir.getAbsolutePath()));
        saveQuietly();
        log(I18n.t("log.added", name.get(), dir.toString()));
        loadGames(name.get(), null);
    }

    private void removeManualGame(Game game) {
        store.removeManualGame(game.installDir());
        saveQuietly();
        log(I18n.t("log.removed", game.name()));
        if (currentGame != null && currentGame.id().equals(game.id())) {
            currentGame = null;
        }
        loadGames(null, null);
    }

    /** Позначки біля ігор у списку і банер «гра оновилась». */
    private void refreshBadges() {
        badges.clear();
        Map<String, List<PatchRecord>> byGame = new LinkedHashMap<>();
        for (PatchRecord r : store.all()) {
            byGame.computeIfAbsent(r.gameId(), k -> new ArrayList<>()).add(r);
        }
        int outdated = 0;
        for (Map.Entry<String, List<PatchRecord>> e : byGame.entrySet()) {
            boolean changed = e.getValue().stream().anyMatch(this::isOutdated);
            badges.put(e.getKey(), changed ? GameCell.Badge.OUTDATED : GameCell.Badge.PATCHED);
            if (changed) {
                outdated++;
            }
        }
        outdatedBanner.setVisible(outdated > 0);
        outdatedLabel.setText(I18n.plural("banner.outdated", outdated));
        applyListView();
        gameList.refresh();
    }

    private void onListOptionsChanged() {
        GameListOptions.Filter filter = filterCombo.getValue();
        GameListOptions.Sort sort = sortCombo.getValue();
        store.setListView(filter == null ? null : filter.name(), sort == null ? null : sort.name());
        saveQuietly();
        applyListView();
    }

    /** Застосовує пошук, фільтр і сортування, не скидаючи обрану гру. */
    private void applyListView() {
        String query = searchField.getText();
        GameListOptions.Filter filter = filterCombo.getValue() == null ? GameListOptions.Filter.ALL : filterCombo.getValue();
        GameListOptions.Sort sort = sortCombo.getValue() == null ? GameListOptions.Sort.NAME : sortCombo.getValue();
        keepingSelection(() -> {
            filteredGames.setPredicate(g -> GameListOptions.matchesSearch(g, query) && filter.accepts(badge(g)));
            sortedGames.setComparator(sort.comparator(this::badge));
        });
        // щоб після очищення пошуку обрану гру було видно в списку
        Game selected = gameList.getSelectionModel().getSelectedItem();
        if (selected != null) {
            gameList.scrollTo(selected);
        }
        if (!loadingGames) {
            gamesCountLabel.setText(sortedGames.size() == games.size()
                    ? I18n.t("games.count", games.size())
                    : I18n.t("games.shown", sortedGames.size(), games.size()));
        }
    }

    /**
     * Виконує зміну списку і знову позначає обрану гру. Якщо гра тимчасово не підходить
     * під пошук чи фільтр, її деталі лишаються на екрані — гра не «скидається».
     */
    private void keepingSelection(Runnable change) {
        Game keep = currentGame;
        refiltering = true;
        try {
            change.run();
            if (keep != null) {
                sortedGames.stream().filter(g -> g.id().equals(keep.id())).findFirst()
                        .ifPresentOrElse(g -> gameList.getSelectionModel().select(g),
                                () -> gameList.getSelectionModel().clearSelection());
            }
        } finally {
            refiltering = false;
        }
    }

    private GameCell.Badge badge(Game game) {
        return badges.getOrDefault(game.id(), GameCell.Badge.NONE);
    }

    private boolean isOutdated(PatchRecord r) {
        Path file = Path.of(r.file());
        return Files.isRegularFile(file) && patcher.quickState(file) == FileState.CHANGED_AFTER_PATCH;
    }

    // ================================================================== обрана гра

    private void onGameSelected(Game game) {
        if (game == null) {
            if (!busy) {
                currentGame = null;
                showPlaceholder(I18n.t("placeholder.choose.title"), "");
            }
            return;
        }
        currentGame = game;
        currentAnalysis = null;
        rows.clear();
        placeholder.setVisible(false);
        detailsPane.setVisible(true);
        gameTitle.setText(game.name());
        // У Linux, щоб дізнатися, чи є нативна версія, треба переглянути файли — це у фоні
        boolean launchKnown = GameLauncher.usesLauncher(game) || Os.isWindows();
        playButton.setVisible(launchKnown);
        if (!launchKnown) {
            checkLaunchableAsync(game);
        }
        playButton.setTooltip(new Tooltip(GameLauncher.usesLauncher(game)
                ? I18n.t("action.play.launcher", game.source().displayName())
                : I18n.t("action.play.direct")));
        updateDetailsIcon();
        gamePath.setText(game.installDir().toString());
        chips.getChildren().setAll(chip(game.source().displayName(), "chip"));
        engineHint.setText("");
        settingsLookup = null;
        resolutionRow.setVisible(false);
        setStatus("…", "status-idle", I18n.t("status.analyzing.title"), I18n.t("status.analyzing.text"));
        analyze(game);
    }

    private void analyze(Game game) {
        if (analysisTask != null && analysisTask.isRunning()) {
            analysisTask.cancel();
        }
        Set<Path> tracked = new HashSet<>();
        for (PatchRecord r : store.forGame(game.id())) {
            tracked.add(Path.of(r.file()));
        }
        Task<AnalysisResult> task = backgroundTask(listener -> {
            GameAnalysis analysis = context.analyzer().analyze(game, tracked, listener);
            return new AnalysisResult(analysis, excessFiles(game, analysis));
        });
        analysisTask = task;
        showProgress(task);
        task.setOnSucceeded(e -> {
            hideProgress();
            if (game.equals(currentGame)) {
                excessFiles = task.getValue().excess();
                showAnalysis(task.getValue().analysis());
            }
        });
        task.setOnFailed(e -> {
            hideProgress();
            if (game.equals(currentGame)) {
                Throwable ex = task.getException();
                setStatus("!", "status-error", I18n.t("status.analysisFailed"), String.valueOf(ex.getMessage()));
                log(I18n.t("log.analysisFailed", game.name(), String.valueOf(ex)));
            }
        });
        task.setOnCancelled(e -> hideProgress());
        context.executor().submit(task);
    }

    /** Результат аналізу і файли, змінені в «зайвих» місцях. */
    private record AnalysisResult(GameAnalysis analysis, Set<Path> excess) {
    }

    /** Файли поточної гри, змінені в більшій кількості місць, ніж треба (див. {@link FileRow#excess()}). */
    private Set<Path> excessFiles = Set.of();

    /**
     * Пропатчені файли, у яких змінено інші місця, ніж програма вибрала б зараз. Порівнюємо зі
     * збереженим записом; місця шукаються в резервній копії (оригіналі). Викликається у фоні.
     */
    private Set<Path> excessFiles(Game game, GameAnalysis analysis) {
        Set<Path> result = new HashSet<>();
        for (BinaryCandidate c : analysis.candidates()) {
            PatchRecord record = store.find(c.file()).orElse(null);
            if (record == null || !record.patchedSha256().equalsIgnoreCase(c.sha256())) {
                continue;
            }
            try {
                Set<ValueFormat> formats = EnumSet.noneOf(ValueFormat.class);
                record.formats().forEach(f -> formats.add(ValueFormat.valueOf(f)));
                List<MatchLocation> locations = patcher.locations(c.file(), formats);
                Set<Long> patched = new HashSet<>();
                record.changes().forEach(ch -> patched.add(ch.offset()));
                if (!patched.equals(patcher.defaultSelection(game.id(), c.file(), locations))) {
                    result.add(c.file());
                }
            } catch (IOException | RuntimeException ex) {
                // не вдалося перевірити — показуємо файл як звичайно
            }
        }
        return result;
    }

    private void showAnalysis(GameAnalysis analysis) {
        currentAnalysis = analysis;
        chips.getChildren().setAll(
                chip(analysis.game().source().displayName(), "chip"),
                chip(I18n.t("chip.engine", analysis.engine().displayName()), "chip"));
        analysis.antiCheat().ifPresent(ac -> chips.getChildren().add(chip(I18n.t("chip.antiCheat", ac), "chip-danger")));
        engineHint.setText(analysis.engine().hint());

        List<FileRow> newRows = new ArrayList<>();
        for (BinaryCandidate c : analysis.candidates()) {
            PatchRecord record = store.find(c.file()).orElse(null);
            FileState state = record == null ? FileState.ORIGINAL : patcher.state(c.file(), c.sha256());
            FileRow row = new FileRow(c, state, record);
            row.setExcess(state == FileState.PATCHED && excessFiles.contains(c.file()));
            row.selectedProperty().addListener((o, a, b) -> updateStatus());
            newRows.add(row);
        }
        rows.setAll(newRows);
        lookupSettings(analysis.game());

        int found = analysis.candidates().stream().mapToInt(BinaryCandidate::totalMatches).sum();
        log(I18n.t("log.analysis", analysis.game().name(), analysis.scannedFiles(), found,
                analysis.engine().displayName()));
        updateStatus();
    }

    /** Оновлює картку стану та доступність кнопок. */
    private void updateStatus() {
        updateResolutionRow();
        if (currentAnalysis == null) {
            fixButton.setDisable(true);
            restoreButton.setDisable(true);
            return;
        }
        AspectRatio target = targetRatio();
        List<FileRow> patched = rows.stream().filter(r -> r.state() == FileState.PATCHED).toList();
        List<FileRow> changed = rows.stream().filter(r -> r.state() == FileState.CHANGED_AFTER_PATCH).toList();
        int matches = rows.stream().filter(r -> r.state() == FileState.ORIGINAL)
                .mapToInt(r -> r.candidate().totalMatches()).sum();
        long selectedCount = rows.stream().filter(FileRow::isSelected).count();
        boolean excess = patched.stream().anyMatch(FileRow::excess);

        if (rows.isEmpty()) {
            setStatus("∅", "status-idle", I18n.t("status.notFound.title"), I18n.t("status.notFound.text"));
        } else if (!changed.isEmpty()) {
            setStatus("⬆", "status-warn", I18n.t("status.updated.title"), I18n.t("status.updated.text"));
        } else if (excess) {
            setStatus("!", "status-warn", I18n.t("status.excess.title"), I18n.t("status.excess.text"));
        } else if (!patched.isEmpty()) {
            PatchRecord r = patched.get(0).record();
            int count = patched.stream().mapToInt(p -> p.record().changes().size()).sum();
            setStatus("✓", "status-ok", I18n.t("status.fixed.title", r.ratio().resolutionText()),
                    I18n.t("status.fixed.text", I18n.plural("count.values", count),
                            I18n.plural("count.inFiles", patched.size()), Patcher.BACKUP_SUFFIX));
        } else {
            setStatus("○", "status-idle", I18n.t("status.notFixed.title"),
                    I18n.t("status.notFixed.text", I18n.plural("count.times", matches),
                            I18n.plural("count.inFiles", rows.size())));
        }
        if (target != null && target.isStandard()) {
            statusText.setText(statusText.getText() + "\n" + I18n.t("status.standardSelected"));
        }

        List<FileRow> selectedRows = rows.stream().filter(FileRow::isSelected).toList();
        boolean alreadyDone = !selectedRows.isEmpty() && selectedRows.stream().allMatch(r ->
                r.state() == FileState.PATCHED && r.record().ratio().equals(target) && !r.excess());
        boolean otherRatio = selectedRows.stream().anyMatch(r ->
                r.state() == FileState.PATCHED && !r.record().ratio().equals(target));
        if (!changed.isEmpty()) {
            fixButton.setText(I18n.t("action.reapply"));
        } else if (selectedRows.stream().anyMatch(FileRow::excess)) {
            fixButton.setText(I18n.t("action.safer"));
        } else if (alreadyDone) {
            fixButton.setText(I18n.t("action.alreadyFixed"));
        } else if (otherRatio && target != null) {
            fixButton.setText(I18n.t("action.refix", target.resolutionText()));
        } else {
            fixButton.setText(I18n.t("action.fix"));
        }
        fixButton.setDisable(busy || selectedCount == 0 || target == null || target.isStandard() || alreadyDone);
        restoreButton.setDisable(busy || rows.stream().noneMatch(r -> r.record() != null));
    }

    // ================================================================== дії

    @FXML
    private void onFix() {
        Game game = currentGame;
        AspectRatio target = targetRatio();
        if (game == null || currentAnalysis == null || target == null) {
            return;
        }
        List<FileRow> selected = rows.stream().filter(FileRow::isSelected).toList();
        if (selected.isEmpty()) {
            Dialogs.info(stage, I18n.t("dialog.noFiles.header"), I18n.t("dialog.noFiles.text"));
            return;
        }
        Optional<String> antiCheat = currentAnalysis.antiCheat();
        if (antiCheat.isPresent() && !Dialogs.confirm(stage, I18n.t("dialog.antiCheat.header", antiCheat.get()),
                I18n.t("dialog.antiCheat.text"), I18n.t("dialog.antiCheat.yes"))) {
            return;
        }
        for (FileRow row : selected) {
            if (row.candidate().isProgram() && SystemShell.isRunning(row.candidate().file())) {
                Dialogs.error(stage, I18n.t("dialog.running.header"), I18n.t("dialog.running.text", row.candidate().fileName()));
                return;
            }
        }

        Set<ValueFormat> formats = doubleCheck.isSelected()
                ? EnumSet.allOf(ValueFormat.class) : EnumSet.of(ValueFormat.FLOAT32);
        List<Path> files = selected.stream().map(r -> r.candidate().file()).toList();
        log(I18n.t("log.fixing", game.name(), target.toString(), target.valueText()));

        runBusy(listener -> {
            List<String> report = new ArrayList<>();
            for (int i = 0; i < files.size(); i++) {
                Path file = files.get(i);
                Patcher.PatchOutcome outcome = patcher.apply(game.id(), game.name(), file, target, formats,
                        part(listener, i, files.size()));
                report.add(reportLine(file, outcome));
            }
            return report;
        }, report -> {
            report.forEach(this::log);
            refreshBadges();
            analyze(game);
        }, game);
    }

    private static String reportLine(Path file, Patcher.PatchOutcome outcome) {
        String name = file.getFileName().toString();
        if (outcome.nothingFound()) {
            return I18n.t("report.notFound", name);
        }
        if (outcome.replaced() == 0) {
            return I18n.t("report.noneChosen", name, outcome.skipped());
        }
        return outcome.skipped() > 0
                ? I18n.t("report.replacedSkipped", name, outcome.replaced(), outcome.skipped())
                : I18n.t("report.replaced", name, outcome.replaced());
    }

    /** Місця, де знайдено 16:9, і що буде змінено. */
    private record LocationsData(List<MatchLocation> locations, Set<Long> chosen) {
    }

    /**
     * Діалог «Місця у файлі»: перемикачі для кожного місця. Вибраний варіант одразу застосовується
     * до файлу — так зручно порівнювати варіанти в грі; «Відновити оригінал» повертає все як було.
     */
    private void openLocations(FileRow row) {
        Game game = currentGame;
        AspectRatio target = targetRatio();
        if (game == null || busy) {
            return;
        }
        Path file = row.candidate().file();
        Set<ValueFormat> formats = doubleCheck.isSelected()
                ? EnumSet.allOf(ValueFormat.class) : EnumSet.of(ValueFormat.FLOAT32);
        Task<LocationsData> task = backgroundTask(listener -> {
            List<MatchLocation> locations = patcher.locations(file, formats);
            Set<Long> chosen = row.record() != null
                    ? row.record().changes().stream().map(c -> c.offset()).collect(java.util.stream.Collectors.toSet())
                    : patcher.defaultSelection(game.id(), file, locations);
            return new LocationsData(locations, chosen);
        });
        task.setOnSucceeded(e -> {
            if (!game.equals(currentGame) || busy) {
                return;
            }
            LocationsData data = task.getValue();
            if (data.locations().isEmpty()) {
                Dialogs.info(stage, I18n.t("dialog.noFiles.header"), I18n.t("report.notFound", file.getFileName().toString()));
                return;
            }
            Path snapshot = dialogSnapshot;
            Optional<Selection> choice = LocationsDialog.show(stage, row.candidate().fileName(), data.locations(),
                    data.chosen(), snapshot == null ? null : dialog -> snapshotDialog(dialog, snapshot));
            if (choice.isEmpty() || target == null || target.isStandard()) {
                return;
            }
            if (row.candidate().isProgram() && SystemShell.isRunning(file)) {
                Dialogs.error(stage, I18n.t("dialog.running.header"), I18n.t("dialog.running.text", row.candidate().fileName()));
                return;
            }
            log(I18n.t("log.variant", game.name(), file.getFileName().toString()));
            runBusy(listener -> patcher.apply(game.id(), game.name(), file, target, formats, choice.get(), listener),
                    outcome -> {
                        log(reportLine(file, outcome));
                        refreshBadges();
                        analyze(game);
                    }, game);
        });
        task.setOnFailed(e -> handleError(task.getException()));
        context.executor().submit(task);
    }

    /** Демо-режим: куди зберегти знімок діалогу місць ({@code --action=locations}). */
    private Path dialogSnapshot;

    private void snapshotDialog(javafx.scene.control.Dialog<?> dialog, Path target) {
        PauseTransition settle = new PauseTransition(Duration.millis(700));
        settle.setOnFinished(e -> {
            saveSnapshot(dialog.getDialogPane(), target);
            Platform.exit();
        });
        settle.play();
    }

    /**
     * Зберігає вигляд вузла в PNG. Вікно при цьому може бути не показане: тоді розмір береться
     * зі сцени (головне вікно) або з бажаного розміру вузла (діалог), а розкладка й CSS
     * застосовуються вручну.
     */
    private void saveSnapshot(javafx.scene.Parent root, Path target) {
        try {
            if (root.getScene() == null) {
                new javafx.scene.Scene(root);
            }
            double scale = stage.isShowing() ? stage.getOutputScaleX() : 1;
            SnapshotParameters params = new SnapshotParameters();
            params.setTransform(Transform.scale(scale, scale));
            root.applyCss();
            if (root.getScene().getWindow() == null || !root.getScene().getWindow().isShowing()) {
                boolean main = root == stage.getScene().getRoot();
                double width = main ? stage.getScene().getWidth() : root.prefWidth(-1);
                double height = main ? stage.getScene().getHeight() : root.prefHeight(width);
                root.resize(width, height);
                root.applyCss();
                root.layout();
                // Діалог поза екраном рахує текст з переносами як один рядок — дораховуємо висоту
                // вмісту за його справжньою шириною, доки все не вміститься
                if (root instanceof javafx.scene.control.DialogPane pane
                        && pane.getContent() instanceof javafx.scene.layout.Region content) {
                    for (int pass = 0; pass < 3; pass++) {
                        double missing = content.prefHeight(content.getWidth()) - content.getHeight();
                        if (missing <= 0.5) {
                            break;
                        }
                        height += missing;
                        root.resize(width, height);
                        root.layout();
                    }
                }
            }
            root.layout();
            WritableImage image = root.snapshot(params, null);
            PngWriter.write(image, target);
            System.out.println("Snapshot saved: " + target.toAbsolutePath());
        } catch (IOException ex) {
            System.err.println("Snapshot failed: " + ex);
        }
    }

    /** «замінено 1 з 3 ›» — посилання, що відкриває список місць у файлі. */
    private final class MatchesCell extends TableCell<FileRow, FileRow> {
        private final Hyperlink link = new Hyperlink();

        MatchesCell() {
            link.getStyleClass().add("matches-link");
            link.setOnAction(e -> {
                if (getItem() != null) {
                    openLocations(getItem());
                }
            });
            link.setTooltip(new Tooltip(I18n.t("locations.open")));
        }

        @Override
        protected void updateItem(FileRow row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            link.setText(matchesText(row) + " ›");
            setGraphic(link);
        }
    }

    @FXML
    private void onRestore() {
        Game game = currentGame;
        if (game == null) {
            return;
        }
        List<Path> files = rows.stream().filter(r -> r.record() != null).map(r -> r.candidate().file()).toList();
        if (files.isEmpty()) {
            return;
        }
        for (Path f : files) {
            if (!BinaryFormat.isLibraryName(f.getFileName().toString()) && SystemShell.isRunning(f)) {
                Dialogs.error(stage, I18n.t("dialog.running.header"), I18n.t("dialog.runningShort.text", f.getFileName().toString()));
                return;
            }
        }
        log(I18n.t("log.restoring", game.name()));
        runBusy(listener -> {
            List<String> report = new ArrayList<>();
            for (int i = 0; i < files.size(); i++) {
                Path file = files.get(i);
                Patcher.RestoreOutcome outcome = patcher.restore(file, part(listener, i, files.size()));
                report.add(I18n.t(switch (outcome) {
                    case RESTORED -> "report.restored";
                    case ALREADY_ORIGINAL -> "report.alreadyOriginal";
                    case REPLACED_BY_UPDATE -> "report.replacedByUpdate";
                }, file.getFileName().toString()));
            }
            return report;
        }, report -> {
            report.forEach(this::log);
            refreshBadges();
            analyze(game);
        }, game);
    }

    @FXML
    private void onReapplyAll() {
        List<PatchRecord> outdated = store.all().stream().filter(this::isOutdated).toList();
        if (outdated.isEmpty()) {
            refreshBadges();
            return;
        }
        for (PatchRecord r : outdated) {
            Path f = Path.of(r.file());
            if (!BinaryFormat.isLibraryName(f.getFileName().toString()) && SystemShell.isRunning(f)) {
                Dialogs.error(stage, I18n.t("dialog.running.header"), I18n.t("dialog.runningShort.text", r.gameName()));
                return;
            }
        }
        log(I18n.t("log.reapplying", outdated.size()));
        Game game = currentGame;
        runBusy(listener -> {
            List<String> report = new ArrayList<>();
            for (int i = 0; i < outdated.size(); i++) {
                PatchRecord r = outdated.get(i);
                Patcher.PatchOutcome outcome = patcher.reapply(r, part(listener, i, outdated.size()));
                String name = Path.of(r.file()).getFileName().toString();
                report.add(outcome.nothingFound()
                        ? I18n.t("report.reapplyNotFound", r.gameName(), name)
                        : I18n.t("report.reapplied", r.gameName(), name, outcome.replaced()));
            }
            return report;
        }, report -> {
            report.forEach(this::log);
            refreshBadges();
            if (game != null) {
                analyze(game);
            }
        }, game);
    }

    // ================================================================== роздільна здатність у налаштуваннях гри

    private void lookupSettings(Game game) {
        Task<ResolutionUnlocker.Lookup> task = backgroundTask(listener -> {
            ResolutionUnlocker unlocker = context.resolutionUnlocker(game);
            return unlocker == null
                    ? new ResolutionUnlocker.Lookup(false, null)
                    : unlocker.lookup(game.installDir(), game.name());
        });
        task.setOnSucceeded(e -> {
            if (game.equals(currentGame)) {
                settingsLookup = task.getValue();
                updateResolutionRow();
            }
        });
        context.executor().submit(task);
    }

    private void updateResolutionRow() {
        ResolutionUnlocker.Lookup lookup = settingsLookup;
        if (lookup == null || !lookup.supported()) {
            resolutionRow.setVisible(false);
            return;
        }
        resolutionRow.setVisible(true);
        AspectRatio target = targetRatio();
        String targetText = target == null ? "" : target.resolutionText();
        GameSettings settings = lookup.settings();
        if (settings == null) {
            resolutionText.setText(I18n.t("settings.notFound"));
            resolutionButton.setText(I18n.t("settings.set", targetText));
            resolutionButton.setDisable(true);
            return;
        }
        resolutionText.setText(settings.current() != null
                ? I18n.t("settings.current", settings.current().resolutionText(), settings.location())
                : I18n.t("settings.unknown", settings.location()));
        boolean already = target != null && target.equals(settings.current());
        resolutionButton.setText(I18n.t(already ? "settings.already" : "settings.set", targetText));
        resolutionButton.setDisable(busy || target == null || already);
    }

    @FXML
    private void onSetResolution() {
        Game game = currentGame;
        AspectRatio target = targetRatio();
        GameSettings settings = settingsLookup == null ? null : settingsLookup.settings();
        if (game == null || target == null || settings == null) {
            return;
        }
        runBusy(listener -> {
            ResolutionUnlocker unlocker = context.resolutionUnlocker(game);
            if (unlocker == null) {
                throw new IOException(I18n.t("settings.notFound"));
            }
            unlocker.apply(settings, target);
            return settings;
        }, applied -> {
            log(I18n.t("log.settingsApplied", target.resolutionText(),
                    applied.file() != null ? applied.file().toString() : applied.registryKey()));
            lookupSettings(game);
        }, null);
    }

    /** Запускає гру: через її лаунчер або напряму .exe. */
    @FXML
    private void onPlay() {
        Game game = currentGame;
        if (game == null || busy) {
            return;
        }
        try {
            GameLauncher.launch(game);
            log(I18n.t("log.launching", game.name()));
        } catch (IOException e) {
            log(I18n.t("log.error", String.valueOf(e.getMessage())));
            Dialogs.error(stage, I18n.t("dialog.launchFailed.header"), String.valueOf(e.getMessage()));
        }
    }

    @FXML
    private void onOpenFolder() {
        if (currentGame != null) {
            SystemShell.reveal(currentGame.installDir());
        }
    }

    // ================================================================== фонові операції

    @FunctionalInterface
    private interface Work<T> {
        T run(ProgressListener listener) throws Exception;
    }

    /**
     * Фонове завдання JavaFX, яке саме є {@link ProgressListener}: прогрес сервісів
     * потрапляє у властивості Task, а скасування Task видно сервісам.
     */
    private static final class WorkTask<T> extends Task<T> implements ProgressListener {
        private final Work<T> work;

        WorkTask(Work<T> work) {
            this.work = work;
        }

        @Override
        protected T call() throws Exception {
            return work.run(this);
        }

        @Override
        public void update(double fraction, String message) {
            updateProgress(fraction < 0 ? -1 : fraction, 1.0);
            if (message != null) {
                updateMessage(message);
            }
        }
    }

    private <T> Task<T> backgroundTask(Work<T> work) {
        return new WorkTask<>(work);
    }

    /** Виконує зміну файлів: блокує інтерфейс, показує прогрес, обробляє помилки. */
    private <T> void runBusy(Work<T> work, Consumer<T> onSuccess, Game gameToRefresh) {
        if (analysisTask != null && analysisTask.isRunning()) {
            analysisTask.cancel();
        }
        Task<T> task = backgroundTask(work);
        setBusy(true);
        showProgress(task);
        task.setOnSucceeded(e -> {
            hideProgress();
            setBusy(false);
            onSuccess.accept(task.getValue());
        });
        task.setOnFailed(e -> {
            hideProgress();
            setBusy(false);
            handleError(task.getException());
            refreshBadges();
            if (gameToRefresh != null) {
                analyze(gameToRefresh);
            }
        });
        context.executor().submit(task);
    }

    private void handleError(Throwable ex) {
        if (ex instanceof PatchException pe) {
            log(I18n.t("log.error", pe.getMessage()));
            switch (pe.kind()) {
                case NEED_ADMIN -> offerElevation(pe.getMessage());
                case FILE_IN_USE -> Dialogs.error(stage, I18n.t("dialog.inUse.header"), pe.getMessage());
                case NOTHING_TO_DO -> Dialogs.info(stage, I18n.t("dialog.nothing.header"), pe.getMessage());
                default -> Dialogs.error(stage, I18n.t("dialog.stopped.header"), pe.getMessage());
            }
        } else if (ex instanceof UpdateException ue) {
            log(I18n.t("log.error", ue.getMessage()));
            Dialogs.error(stage, I18n.t("update.failed.header"), ue.getMessage());
        } else if (ex instanceof IOException io) {
            log(I18n.t("log.ioError", String.valueOf(io)));
            Dialogs.error(stage, I18n.t("dialog.io.header"), String.valueOf(io.getMessage()));
        } else {
            log(I18n.t("log.unexpected", String.valueOf(ex)));
            Dialogs.error(stage, I18n.t("dialog.unexpected.header"), String.valueOf(ex));
        }
    }

    private void offerElevation(String message) {
        if (!SystemShell.canElevate()) {
            // UAC є лише у Windows; на Linux просто повідомляємо, що немає прав на запис
            Dialogs.error(stage, I18n.t("dialog.stopped.header"), message);
            return;
        }
        if (Dialogs.confirm(stage, I18n.t("dialog.admin.header"), I18n.t("dialog.admin.text", message),
                I18n.t("dialog.admin.yes"))) {
            if (WindowsShell.relaunchElevated()) {
                Platform.exit();
            } else {
                Dialogs.error(stage, I18n.t("dialog.relaunchFailed.header"), I18n.t("dialog.relaunchFailed.text"));
            }
        }
    }

    /** Прогрес i-ї з n однакових підзадач. */
    private static ProgressListener part(ProgressListener parent, int index, int count) {
        return new ProgressListener() {
            @Override
            public void update(double fraction, String message) {
                parent.update((index + Math.max(0, fraction)) / count, message);
            }

            @Override
            public boolean isCancelled() {
                return parent.isCancelled();
            }
        };
    }

    private void setBusy(boolean value) {
        busy = value;
        gameList.setDisable(value);
        searchField.setDisable(value);
        filterCombo.setDisable(value);
        sortCombo.setDisable(value);
        addGameButton.setDisable(value);
        refreshButton.setDisable(value);
        checkAllButton.setDisable(value);
        ratioCombo.setDisable(value);
        languageCombo.setDisable(value);
        updateButton.setDisable(value);
        playButton.setDisable(value);
        reapplyAllButton.setDisable(value);
        fileTable.setDisable(value);
        doubleCheck.setDisable(value);
        updateStatus();
    }

    private void showProgress(Task<?> task) {
        progressBox.setVisible(true);
        progressBar.progressProperty().bind(task.progressProperty());
        progressLabel.textProperty().bind(task.messageProperty());
    }

    private void hideProgress() {
        progressBar.progressProperty().unbind();
        progressLabel.textProperty().unbind();
        progressBox.setVisible(false);
    }

    private void onLanguageChanged(Language language) {
        if (language == null || language == I18n.language()) {
            return;
        }
        store.setLanguage(language.code());
        saveQuietly();
        if (analysisTask != null && analysisTask.isRunning()) {
            analysisTask.cancel();
        }
        I18n.setLanguage(language);
        // Вікно перебудовується з новим словником; Platform.runLater — щоб не міняти сцену
        // посеред обробки події самого списку
        String gameId = currentGame != null ? currentGame.id() : null;
        Platform.runLater(() -> reloadUi.accept(gameId));
    }

    /** Linux: чи можна запустити гру напряму (чи є нативна версія). */
    private void checkLaunchableAsync(Game game) {
        Task<Boolean> task = new Task<>() {
            @Override
            protected Boolean call() {
                return GameLauncher.canLaunch(game);
            }
        };
        task.setOnSucceeded(e -> {
            if (game.equals(currentGame)) {
                playButton.setVisible(task.getValue());
            }
        });
        Thread t = new Thread(task, "uwfix-launch-check");
        t.setDaemon(true);
        t.start();
    }

    /** Права адміністратора та стан автозапуску перевіряються у фоні — це виклики системних утиліт. */
    private void checkAdminAsync() {
        Task<boolean[]> task = new Task<>() {
            @Override
            protected boolean[] call() {
                return new boolean[]{SystemShell.isElevated(), Autostart.isEnabled()};
            }
        };
        task.setOnSucceeded(e -> {
            adminLabel.setText(I18n.t(task.getValue()[0] ? "status.admin.yes" : "status.admin.no"));
            adminLabel.setVisible(SystemShell.canElevate()); // права адміністратора мають сенс лише у Windows
            adminLabel.setManaged(SystemShell.canElevate());
            updatingAutostart = true;
            autostartCheck.setSelected(task.getValue()[1]);
            updatingAutostart = false;
        });
        Thread t = new Thread(task, "uwfix-admin-check");
        t.setDaemon(true);
        t.start();
    }

    private void onAutostartToggled(boolean enable) {
        if (updatingAutostart) {
            return;
        }
        boolean ok = enable ? Autostart.enable() : Autostart.disable();
        if (ok) {
            log(I18n.t(enable ? "log.autostart.on" : "log.autostart.off"));
        } else {
            log(I18n.t("log.autostart.failed"));
            updatingAutostart = true;
            autostartCheck.setSelected(!enable);
            updatingAutostart = false;
        }
    }

    // ================================================================== допоміжне для інтерфейсу

    private void showPlaceholder(String title, String text) {
        detailsPane.setVisible(false);
        placeholder.setVisible(true);
        placeholderTitle.setText(title);
        placeholderText.setText(text);
    }

    private void setStatus(String icon, String styleClass, String title, String text) {
        statusIcon.setText(icon);
        statusCard.getStyleClass().removeAll("status-ok", "status-warn", "status-idle", "status-error");
        statusCard.getStyleClass().add(styleClass);
        statusTitle.setText(title);
        statusText.setText(text);
    }

    private void updateDetailsIcon() {
        if (currentGame != null) {
            gameIconBox.getChildren().setAll(
                    GameCell.iconNode(context.icons().get(currentGame), currentGame.name(), 48));
        }
        updateHero();
    }

    /**
     * Шапка гри: обкладинка зі Steam на тлі (масштаб «cover» — заповнює всю шапку без розтягування)
     * і логотип гри замість текстової назви. Для ігор без обкладинки шапка звичайна.
     */
    private void updateHero() {
        GameIcons.Art art = currentGame == null ? null : context.icons().art(currentGame);
        Image hero = art == null ? null : art.hero();
        if (hero != null) {
            heroPane.setBackground(new Background(new BackgroundImage(hero,
                    BackgroundRepeat.NO_REPEAT, BackgroundRepeat.NO_REPEAT,
                    new BackgroundPosition(Side.LEFT, 0.5, true, Side.TOP, 0.35, true),
                    new BackgroundSize(BackgroundSize.AUTO, BackgroundSize.AUTO, false, false, false, true))));
            if (!heroPane.getStyleClass().contains("hero-art")) {
                heroPane.getStyleClass().add("hero-art");
            }
        } else {
            heroPane.setBackground(null);
            heroPane.getStyleClass().remove("hero-art");
        }
        heroShade.setVisible(hero != null);
        Image logo = art == null ? null : art.logo();
        gameLogo.setImage(logo);
        gameLogo.setVisible(logo != null && hero != null); // логотип розрахований на темне тло обкладинки
        gameTitle.setVisible(!gameLogo.isVisible());
    }

    private static Label chip(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static String matchesText(FileRow row) {
        if (row.state() == FileState.PATCHED && row.record() != null) {
            int replaced = row.record().changes().size();
            return row.record().skipped() > 0
                    ? I18n.t("table.replacedOf", replaced, replaced + row.record().skipped())
                    : I18n.t("table.replaced", replaced);
        }
        int f = row.candidate().matches(ValueFormat.FLOAT32);
        int d = row.candidate().matches(ValueFormat.FLOAT64);
        if (f == 0 && d == 0) {
            return "—";
        }
        return d == 0 ? String.valueOf(f) : f + " (+" + d + " double)";
    }

    static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024) {
            return I18n.t("size.mb", String.format(Locale.ROOT, "%.1f", bytes / (1024.0 * 1024)));
        }
        return I18n.t("size.kb", String.valueOf(Math.max(1, bytes / 1024)));
    }

    private void log(String message) {
        String line = LocalTime.now().format(TIME) + "  " + message + System.lineSeparator();
        if (Platform.isFxApplicationThread()) {
            logArea.appendText(line);
        } else {
            Platform.runLater(() -> logArea.appendText(line));
        }
    }

    private void saveQuietly() {
        try {
            store.save();
        } catch (IOException e) {
            log(I18n.t("log.saveFailed", e.getMessage()));
        }
    }

    /** Комірка «Стан» з кольоровою позначкою. */
    private final class StateCell extends TableCell<FileRow, FileRow> {
        private final Label label = new Label();

        StateCell() {
            label.getStyleClass().add("badge");
        }

        @Override
        protected void updateItem(FileRow row, boolean empty) {
            super.updateItem(row, empty);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            label.getStyleClass().removeAll("badge-ok", "badge-warn", "badge-accent", "badge-muted");
            switch (row.state()) {
                case PATCHED -> {
                    label.setText(I18n.t("state.fixed", row.record().ratio().resolutionText()));
                    label.getStyleClass().add("badge-ok");
                }
                case CHANGED_AFTER_PATCH -> {
                    label.setText(I18n.t("state.changed"));
                    label.getStyleClass().add("badge-warn");
                }
                default -> {
                    boolean recommended = row.candidate().recommended();
                    label.setText(I18n.t(recommended ? "state.recommended" : "state.original"));
                    label.getStyleClass().add(recommended ? "badge-accent" : "badge-muted");
                }
            }
            setGraphic(label);
        }
    }

    // ================================================================== знімки для документації

    private void scheduleSnapshot(Path target) {
        Timeline[] poll = new Timeline[1];
        Deque<String> actions = context.pendingActions();
        poll[0] = new Timeline(new KeyFrame(Duration.millis(400), e -> {
            boolean analysing = analysisTask != null && !analysisTask.isDone();
            if (!loadingGames && !busy && !analysing) {
                String action = actions.peek();
                if ("update".equals(action) && !context.updateChecked()) {
                    return; // чекаємо відповіді GitHub
                }
                if (action != null) {
                    actions.poll();
                    if (action.startsWith("lang:")) {
                        Language language = Language.fromCode(action.substring("lang:".length()));
                        if (language != null && language != I18n.language()) {
                            poll[0].stop(); // нове вікно продовжить чергу дій само
                            languageCombo.getSelectionModel().select(language);
                        }
                    } else if (currentAnalysis != null && action.equals("fix")) {
                        onFix();
                    } else if (currentAnalysis != null && action.equals("restore")) {
                        onRestore();
                    } else if (action.equals("update")) {
                        onUpdate();
                    } else if (action.startsWith("search:")) {
                        searchField.setText(action.substring("search:".length()));
                    } else if (action.equals("checkall")) {
                        poll[0].stop();
                        dialogSnapshot = target;
                        onCheckAll();
                    } else if (action.equals("locations") && !rows.isEmpty()) {
                        // знімок самого діалогу замість вікна; програму закриє знімок діалогу
                        poll[0].stop();
                        dialogSnapshot = target;
                        openLocations(rows.stream().filter(FileRow::isSelected).findFirst().orElse(rows.get(0)));
                    }
                    return; // чекаємо, доки дія завершиться
                }
                poll[0].stop();
                PauseTransition settle = new PauseTransition(Duration.millis(700));
                settle.setOnFinished(ev -> {
                    logPane.setAnimated(false);
                    logPane.setExpanded(context.options().action() != null);
                    saveSnapshot(stage.getScene().getRoot(), target);
                    Platform.exit();
                });
                settle.play();
            }
        }));
        poll[0].setCycleCount(Timeline.INDEFINITE);
        poll[0].play();
    }

}
