package ua.uwfix.patch;

import java.util.Set;

/**
 * Які місця з 16:9 змінювати у файлі.
 *
 * @param mode    спосіб вибору
 * @param offsets зміщення в оригінальному файлі — лише для {@link Mode#CUSTOM}
 */
public record Selection(Mode mode, Set<Long> offsets) {

    public enum Mode {
        /** Збережений профіль гри, якщо є; інакше — автоматичний вибір за типом місця. */
        AUTO,
        /** Автоматичний вибір, а профіль гри забути. */
        RESET,
        /** Місця, вибрані вручну; вибір зберігається як профіль гри. */
        CUSTOM
    }

    public Selection {
        offsets = offsets == null ? Set.of() : Set.copyOf(offsets);
    }

    public static Selection auto() {
        return new Selection(Mode.AUTO, Set.of());
    }

    public static Selection reset() {
        return new Selection(Mode.RESET, Set.of());
    }

    public static Selection custom(Set<Long> offsets) {
        return new Selection(Mode.CUSTOM, offsets);
    }
}
