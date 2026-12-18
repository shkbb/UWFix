package ua.uwfix.report;

import ua.uwfix.analysis.Engine;
import ua.uwfix.model.Game;

/**
 * Один рядок звіту «Перевірити всі ігри».
 *
 * @param game      гра
 * @param engine    рушій ({@code null}, якщо аналіз не вдався)
 * @param antiCheat назва античиту або порожній рядок
 * @param files     скільки файлів гри містять 16:9
 * @param places    скільки всього місць з 16:9 у рекомендованих файлах
 * @param toChange  скільки з них програма змінила б (автоматичний вибір або профіль гри)
 * @param status    стан гри
 * @param fixedFor  роздільна здатність, для якої гру виправлено (наприклад «3440×1440»), або порожньо
 * @param error     текст помилки, якщо аналіз не вдався, або порожньо
 */
public record GameReport(Game game, Engine engine, String antiCheat, int files, int places, int toChange,
                         Status status, String fixedFor, String error) {

    public enum Status {
        /** Виправлено, файли з того часу не змінювались. */
        FIXED,
        /** Було виправлено, але оновлення гри замінило файл — треба застосувати знову. */
        UPDATED,
        /** 16:9 знайдено, гру ще не виправляли. */
        NOT_FIXED,
        /** Змінювати нічого: 16:9 не знайдено (або лише у форматі, який зараз не змінюється). */
        NOT_FOUND,
        /** Папку гри не вдалося прочитати. */
        ERROR
    }

    public boolean hasAntiCheat() {
        return !antiCheat.isEmpty();
    }
}
