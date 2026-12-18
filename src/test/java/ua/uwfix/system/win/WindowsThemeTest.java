package ua.uwfix.system.win;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WindowsThemeTest {

    /** COLORREF у Windows — 0x00BBGGRR, тобто байти кольору у зворотному порядку порівняно з #RRGGBB. */
    @Test
    void colorsAreInWindowsByteOrder() {
        assertEquals(0x00261E1A, WindowsTheme.CAPTION, "#1A1E26");
        assertEquals(0x00EEE9E7, WindowsTheme.TEXT, "#E7E9EE");
        assertEquals(0x000000FF, WindowsTheme.rgb(0xFF, 0, 0), "червоний — у молодшому байті");
    }

    /** На Linux і без вікна виклик нічого не ламає. */
    @Test
    void safeWithoutWindow() {
        WindowsTheme.applyToActiveWindow();
    }
}
