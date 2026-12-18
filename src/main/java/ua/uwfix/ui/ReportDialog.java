package ua.uwfix.ui;

import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import ua.uwfix.App;
import ua.uwfix.i18n.I18n;
import ua.uwfix.model.Game;
import ua.uwfix.report.GameReport;
import ua.uwfix.report.ReportExporter;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Результат «Перевірити всі ігри»: таблиця з усіма іграми, збереження звіту в HTML і CSV.
 * Подвійний клік по рядку відкриває гру в головному вікні.
 */
final class ReportDialog {

    private ReportDialog() {
    }

    static void show(Window owner, List<GameReport> reports, Consumer<Game> openGame) {
        show(owner, reports, openGame, null);
    }

    /** @param onShown якщо задано — діалог не показується, а передається сюди (демо-режим: знімок для документації) */
    static void show(Window owner, List<GameReport> reports, Consumer<Game> openGame,
                     Consumer<Dialog<Void>> onShown) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("UWFix");
        dialog.setHeaderText(I18n.t("check.header", reports.size()));
        Dialogs.style(dialog);
        dialog.setResizable(true);

        long fixed = reports.stream().filter(r -> r.status() == GameReport.Status.FIXED).count();
        long updated = reports.stream().filter(r -> r.status() == GameReport.Status.UPDATED).count();
        long notFixed = reports.stream().filter(r -> r.status() == GameReport.Status.NOT_FIXED).count();
        long notFound = reports.stream().filter(r -> r.status() == GameReport.Status.NOT_FOUND).count();
        Label summary = new Label(I18n.t("report.html.summary", reports.size(), fixed, updated, notFixed, notFound));
        summary.setWrapText(true);

        TableView<GameReport> table = new TableView<>(FXCollections.observableArrayList(reports));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.setPrefSize(980, Math.min(520, 40 + 36 * Math.max(3, reports.size())));
        table.getColumns().setAll(List.of(
                text(I18n.t("check.col.game"), r -> r.game().name(), 230),
                text(I18n.t("check.col.source"), r -> r.game().source().displayName(), 110),
                text(I18n.t("check.col.engine"), r -> r.engine() == null ? "" : r.engine().displayName(), 150),
                text(I18n.t("check.col.antiCheat"), GameReport::antiCheat, 120),
                text(I18n.t("check.col.changes"), ReportDialog::changes, 110),
                statusColumn()));
        table.setRowFactory(tv -> {
            TableRow<GameReport> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    dialog.close();
                    openGame.accept(row.getItem().game());
                }
            });
            return row;
        });

        Label hint = new Label(I18n.t("check.hint"));
        hint.getStyleClass().add("hint");
        VBox content = new VBox(12, summary, table, hint);
        dialog.getDialogPane().setContent(content);

        ButtonType html = new ButtonType(I18n.t("check.saveHtml"), ButtonBar.ButtonData.LEFT);
        ButtonType csv = new ButtonType(I18n.t("check.saveCsv"), ButtonBar.ButtonData.LEFT);
        ButtonType close = new ButtonType(I18n.t("check.close"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(html, csv, close);
        // «Зберегти» не закриває діалог: можна зберегти обидва формати
        keepOpen(dialog, html, () -> save(dialog, reports, "html"));
        keepOpen(dialog, csv, () -> save(dialog, reports, "csv"));
        if (onShown != null) {
            onShown.accept(dialog); // демо-режим: знімок без показу на екрані
            return;
        }
        dialog.showAndWait();
    }

    /** «1 з 3» — скільки місць буде змінено з усіх знайдених. */
    static String changes(GameReport r) {
        if (r.places() == 0) {
            return "—";
        }
        return I18n.t("check.changesOf", r.toChange(), r.places());
    }

    private static void keepOpen(Dialog<?> dialog, ButtonType type, Runnable action) {
        Node button = dialog.getDialogPane().lookupButton(type);
        button.addEventFilter(ActionEvent.ACTION, e -> {
            e.consume();
            action.run();
        });
    }

    private static void save(Dialog<?> dialog, List<GameReport> reports, String extension) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(I18n.t("check.saveTitle"));
        chooser.setInitialFileName("uwfix-report-" + LocalDate.now() + "." + extension);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                extension.toUpperCase(Locale.ROOT), "*." + extension));
        File file = chooser.showSaveDialog(dialog.getDialogPane().getScene().getWindow());
        if (file == null) {
            return;
        }
        try {
            ReportExporter.save(reports, file.toPath(), App.VERSION);
            Dialogs.info(dialog.getDialogPane().getScene().getWindow(), I18n.t("check.saved"), file.toString());
        } catch (IOException e) {
            Dialogs.error(dialog.getDialogPane().getScene().getWindow(), I18n.t("dialog.io.header"),
                    String.valueOf(e.getMessage()));
        }
    }

    private static TableColumn<GameReport, String> text(String title,
                                                        java.util.function.Function<GameReport, String> value,
                                                        double width) {
        TableColumn<GameReport, String> col = new TableColumn<>(title);
        col.setCellValueFactory(c -> new SimpleStringProperty(value.apply(c.getValue())));
        col.setPrefWidth(width);
        return col;
    }

    /** Стан кольоровою позначкою, як у таблиці файлів головного вікна. */
    private static TableColumn<GameReport, GameReport> statusColumn() {
        TableColumn<GameReport, GameReport> col = new TableColumn<>(I18n.t("check.col.status"));
        col.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue()));
        col.setCellFactory(c -> new TableCell<>() {
            private final Label badge = new Label();

            @Override
            protected void updateItem(GameReport r, boolean empty) {
                super.updateItem(r, empty);
                if (empty || r == null) {
                    setGraphic(null);
                    return;
                }
                badge.setText(ReportExporter.status(r));
                badge.getStyleClass().setAll("badge", switch (r.status()) {
                    case FIXED -> "badge-ok";
                    case UPDATED, NOT_FIXED -> "badge-warn";
                    case ERROR -> "badge-error";
                    case NOT_FOUND -> "badge-muted";
                });
                setGraphic(badge);
            }
        });
        col.setPrefWidth(200);
        return col;
    }
}
