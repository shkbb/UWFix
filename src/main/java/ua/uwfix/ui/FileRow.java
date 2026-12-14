package ua.uwfix.ui;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import ua.uwfix.analysis.BinaryCandidate;
import ua.uwfix.patch.PatchRecord;
import ua.uwfix.patch.Patcher.FileState;

/** Рядок таблиці файлів: файл гри, його стан і позначка «патчити». */
public final class FileRow {

    private final BinaryCandidate candidate;
    private final FileState state;
    private final PatchRecord record;
    private final BooleanProperty selected;
    private boolean excess;

    public FileRow(BinaryCandidate candidate, FileState state, PatchRecord record) {
        this.candidate = candidate;
        this.state = state;
        this.record = record;
        this.selected = new SimpleBooleanProperty(candidate.recommended());
    }

    public BinaryCandidate candidate() {
        return candidate;
    }

    public FileState state() {
        return state;
    }

    /** Запис про патч або {@code null}, якщо файл не змінювався. */
    public PatchRecord record() {
        return record;
    }

    public BooleanProperty selectedProperty() {
        return selected;
    }

    public boolean isSelected() {
        return selected.get();
    }

    /**
     * Файл змінено в більшій кількості місць, ніж програма вибрала б зараз (патч зроблено версією
     * до 1.9, яка змінювала всі знайдені місця, — у The Witcher 3 через це виїжджав інтерфейс).
     */
    public boolean excess() {
        return excess;
    }

    void setExcess(boolean value) {
        excess = value;
    }
}
