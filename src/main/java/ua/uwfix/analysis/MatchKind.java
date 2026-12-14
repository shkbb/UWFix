package ua.uwfix.analysis;

import ua.uwfix.i18n.I18n;

import java.util.Locale;

/**
 * Що за місце у файлі, де знайдено 16:9. Від цього залежить, чи безпечно його змінювати.
 * <p>
 * Приклад — The Witcher 3: число 16:9 знайдено тричі. У коді — інструкція
 * {@code mov dword [rbx+0x138], 1.7777778}: камера катсцени отримує співвідношення 16:9; саме її
 * треба змінити. Ще двічі — у таблицях даних серед схожих чисел (1.75, 1.771, 1.8): ними
 * користується й інтерфейс, і після заміни він виїжджає за край екрана.
 */
public enum MatchKind {

    /** Код: інструкція записує число в об'єкт або регістр ({@code mov …, imm}). Найнадійніше місце. */
    CODE_STORE(1),
    /** Код, але інструкцію не розпізнано. */
    CODE_OTHER(2),
    /** Окрема константа в даних — її може читати будь-яка частина гри. */
    DATA_CONSTANT(2),
    /** Будову файлу не розпізнано (не PE і не ELF). */
    UNKNOWN(2),
    /** Таблиця схожих чисел у даних — найчастіше спільна з інтерфейсом. */
    DATA_TABLE(3);

    /**
     * Пріоритет при автоматичному виборі: 1 — найбезпечніше. Автоматично обираються всі місця
     * з найкращим наявним пріоритетом (див. {@link MatchInspector#autoSelect}).
     */
    private final int priority;

    MatchKind(int priority) {
        this.priority = priority;
    }

    public int priority() {
        return priority;
    }

    public String displayName() {
        return I18n.t("match." + name().toLowerCase(Locale.ROOT));
    }

    public String hint() {
        return I18n.t("match." + name().toLowerCase(Locale.ROOT) + ".hint");
    }
}
