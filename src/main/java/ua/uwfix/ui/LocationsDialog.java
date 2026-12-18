package ua.uwfix.ui;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.CheckBoxTableCell;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import ua.uwfix.analysis.MatchKind;
import ua.uwfix.analysis.MatchLocation;
import ua.uwfix.i18n.I18n;
import ua.uwfix.patch.Selection;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Consumer;

/**
 * Усі місця з 16:9 в одному файлі з перемикачами. Вибраний варіант одразу застосовується до файлу
 * (з оригіналу), тож різні варіанти можна швидко перевірити в грі; «Відновити оригінал» усе скасовує.
 */
final class LocationsDialog {

    /** Рядок таблиці: місце і чи змінювати його. */
    private static final class Row {
        final MatchLocation location;
        final BooleanProperty selected;

        Row(MatchLocation location, boolean selected) {
            this.location = location;
            this.selected = new SimpleBooleanProperty(selected);
        }
    }

    private LocationsDialog() {
    }

    /**
     * @param chosen місця, позначені на початку: уже змінені або ті, що програма вибрала б сама
     * @return вибір користувача або порожньо, якщо діалог закрито
     */
    static Optional<Selection> show(Window owner, String fileName, List<MatchLocation> locations, Set<Long> chosen) {
        return show(owner, fileName, locations, chosen, null);
    }

    /** @param onShown якщо задано — діалог не показується, а передається сюди (демо-режим: знімок для документації) */
    static Optional<Selection> show(Window owner, String fileName, List<MatchLocation> locations, Set<Long> chosen,
                                    Consumer<Dialog<Selection>> onShown) {
        Dialog<Selection> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("UWFix");
        dialog.setHeaderText(I18n.t("locations.header", fileName));
        Dialogs.style(dialog);
        dialog.setResizable(true);

        TableView<Row> table = new TableView<>();
        table.setEditable(true);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.setItems(FXCollections.observableArrayList(
                locations.stream().map(l -> new Row(l, chosen.contains(l.offset()))).toList()));
        table.setFixedCellSize(34);
        table.setPrefHeight(Math.min(420, 38 + 34 * locations.size()));

        TableColumn<Row, Boolean> use = new TableColumn<>("");
        use.setCellValueFactory(c -> c.getValue().selected);
        use.setCellFactory(CheckBoxTableCell.forTableColumn(use));
        use.setEditable(true);
        use.setSortable(false);
        fixed(use, 40);

        TableColumn<Row, MatchKind> kind = new TableColumn<>(I18n.t("locations.kind"));
        kind.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().location.kind()));
        kind.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(MatchKind item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.displayName());
                setTooltip(empty || item == null ? null : new Tooltip(item.hint()));
            }
        });
        kind.setPrefWidth(170);

        TableColumn<Row, String> where = new TableColumn<>(I18n.t("locations.where"));
        where.setCellValueFactory(c -> new SimpleStringProperty(where(c.getValue().location)));
        where.setPrefWidth(230);

        TableColumn<Row, String> around = new TableColumn<>(I18n.t("locations.around"));
        around.setCellValueFactory(c -> new SimpleStringProperty(around(c.getValue().location)));
        around.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
            }
        });
        around.getStyleClass().add("mono-column");
        around.setPrefWidth(360);

        table.getColumns().setAll(List.of(use, kind, where, around));

        Label explanation = new Label(I18n.t("locations.text"));
        explanation.setWrapText(true);
        explanation.setMaxWidth(720);
        VBox content = new VBox(12, explanation, table);
        content.setPrefWidth(760);
        dialog.getDialogPane().setContent(content);

        ButtonType apply = new ButtonType(I18n.t("locations.apply"), ButtonBar.ButtonData.OK_DONE);
        ButtonType auto = new ButtonType(I18n.t("locations.auto"), ButtonBar.ButtonData.LEFT);
        ButtonType cancel = new ButtonType(I18n.t("dialog.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().setAll(auto, apply, cancel);
        dialog.setResultConverter(button -> {
            if (button == apply) {
                Set<Long> offsets = new LinkedHashSet<>();
                for (Row r : table.getItems()) {
                    if (r.selected.get()) {
                        offsets.add(r.location.offset());
                    }
                }
                return Selection.custom(offsets);
            }
            return button == auto ? Selection.reset() : null;
        });
        if (onShown != null) {
            onShown.accept(dialog); // демо-режим: знімок без показу на екрані
            return Optional.empty();
        }
        return dialog.showAndWait();
    }

    /** «.text · 0x24BC091» — секція й адреса, як у дизасемблері; без секцій — зміщення у файлі. */
    static String where(MatchLocation l) {
        String format = l.format().size() == 8 ? " · double" : "";
        String refs = l.references() > 0 ? " · " + I18n.t("locations.refs", l.references()) : "";
        if (l.rva() != null) {
            return l.section() + " · 0x" + Long.toHexString(l.rva()).toUpperCase(Locale.ROOT) + format + refs;
        }
        return "@ 0x" + Long.toHexString(l.offset()).toUpperCase(Locale.ROOT) + format;
    }

    /**
     * Що навколо числа. У коді — байти інструкції: «C7 83 38 01 00 00 [39 8E E3 3F] C6 83 3C»;
     * у даних — сусідні числа: «1.803  1.790  [1.778]  1.766  1.753» (видно, чи це таблиця).
     */
    static String around(MatchLocation l) {
        if (l.kind() == MatchKind.CODE_STORE || l.kind() == MatchKind.CODE_OTHER) {
            String before = spaced(l.before());
            String after = spaced(l.after());
            String value = spaced(ua.uwfix.search.Hex.compact(l.format().encode(ua.uwfix.model.AspectRatio.STANDARD)));
            return tail(before, 6) + " [" + value + "] " + head(after, 3);
        }
        return neighbors(l);
    }

    private static String spaced(String hex) {
        return hex.isEmpty() ? "" : ua.uwfix.search.Hex.spaced(ua.uwfix.search.Hex.parse(hex));
    }

    private static String tail(String spaced, int bytes) {
        String[] parts = spaced.isEmpty() ? new String[0] : spaced.split(" ");
        return String.join(" ", java.util.Arrays.copyOfRange(parts, Math.max(0, parts.length - bytes), parts.length));
    }

    private static String head(String spaced, int bytes) {
        String[] parts = spaced.isEmpty() ? new String[0] : spaced.split(" ");
        return String.join(" ", java.util.Arrays.copyOfRange(parts, 0, Math.min(parts.length, bytes))) + " …";
    }

    /** «1.803  1.790  [1.778]  1.766  1.753» — чи стоїть число серед схожих (таблиця) чи окремо. */
    static String neighbors(MatchLocation l) {
        StringJoiner joiner = new StringJoiner("  ");
        List<Double> values = l.neighbors();
        for (int i = 0; i < values.size(); i++) {
            Double v = values.get(i);
            String text = v == null || v.isNaN() || Math.abs(v) < 0.001 || Math.abs(v) > 9999
                    ? "·"
                    : String.format(Locale.ROOT, "%.3f", v);
            joiner.add(i == values.size() / 2 ? "[" + text + "]" : text);
        }
        return joiner.toString();
    }

    private static void fixed(TableColumn<?, ?> col, double width) {
        col.setPrefWidth(width);
        col.setMinWidth(width);
        col.setMaxWidth(width);
    }
}
