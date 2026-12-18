package ua.uwfix.ui;

import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import ua.uwfix.i18n.I18n;

import java.util.List;

/**
 * Власна рамка вікна в стилі програми замість білого системного заголовка.
 * <ul>
 *   <li>кнопки «згорнути», «на весь екран», «закрити» — у правому верхньому куті поверх шапки;</li>
 *   <li>вікно перетягується за шапку (порожні місця й написи), подвійний клік — на весь екран;</li>
 *   <li>розмір змінюється за краї та кути вікна.</li>
 * </ul>
 * Вікно без системної рамки ({@link StageStyle#UNDECORATED}) усе це втрачає, тож тут воно
 * реалізоване вручну. «На весь екран» — це робоча область монітора, тобто без панелі задач.
 */
public final class WindowChrome {

    /** Ширина зони біля краю, де можна тягнути розмір. */
    private static final double EDGE = 6;
    /** Висота зони перетягування згори, якщо шапку не знайдено. */
    private static final double DEFAULT_DRAG_HEIGHT = 40;

    private final Stage stage;
    private final StackPane frame = new StackPane();
    private final Button maximizeButton = new Button();
    private Parent content;

    private boolean maximized;
    private Rectangle2D restoreBounds;

    // перетягування й зміна розміру
    private double pressScreenX;
    private double pressScreenY;
    private double startX;
    private double startY;
    private double startWidth;
    private double startHeight;
    private Cursor resizeCursor = Cursor.DEFAULT;
    private boolean dragging;

    private WindowChrome(Stage stage) {
        this.stage = stage;
    }

    /** Вимикає системну рамку. Викликати до першого показу вікна. */
    public static WindowChrome install(Stage stage) {
        stage.initStyle(StageStyle.UNDECORATED);
        WindowChrome chrome = new WindowChrome(stage);
        chrome.build();
        return chrome;
    }

    /** Корінь сцени: вміст вікна і кнопки заголовка над ним. */
    public Parent frame() {
        return frame;
    }

    /** Замінює вміст (після зміни мови вікно перебудовується, а рамка лишається). */
    public void setContent(Parent root) {
        if (content != null) {
            frame.getChildren().remove(content);
        }
        content = root;
        frame.getChildren().add(0, root);
    }

    /** Під'єднує обробники миші до сцени (зміна розміру за краї). */
    public void attach(Scene scene) {
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, e -> updateCursor(scene, e));
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, this::onPressed);
        scene.addEventFilter(MouseEvent.MOUSE_DRAGGED, this::onDragged);
        scene.addEventFilter(MouseEvent.MOUSE_RELEASED, e -> {
            dragging = false;
            if (resizeCursor != Cursor.DEFAULT) {
                e.consume();
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_EXITED_TARGET, e -> {
            if (!e.isPrimaryButtonDown()) {
                scene.setCursor(null);
            }
        });
        scene.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && inDragArea(e)) {
                toggleMaximize();
            }
        });
    }

    private void build() {
        frame.getStyleClass().add("window-frame");

        Button minimize = windowButton(Icons.minimize(), I18n.t("window.minimize"));
        minimize.setOnAction(e -> stage.setIconified(true));
        maximizeButton.setGraphic(Icons.maximize());
        maximizeButton.getStyleClass().add("window-button");
        maximizeButton.setTooltip(new Tooltip(I18n.t("window.maximize")));
        maximizeButton.setFocusTraversable(false);
        maximizeButton.setOnAction(e -> toggleMaximize());
        Button close = windowButton(Icons.close(), I18n.t("window.close"));
        close.getStyleClass().add("window-close");
        close.setOnAction(e -> stage.close());

        HBox buttons = new HBox(minimize, maximizeButton, close);
        buttons.getStyleClass().add("window-buttons");
        buttons.setMaxSize(HBox.USE_PREF_SIZE, HBox.USE_PREF_SIZE);
        StackPane.setAlignment(buttons, Pos.TOP_RIGHT);
        frame.getChildren().add(buttons);
    }

    private static Button windowButton(Node icon, String tooltip) {
        Button button = new Button();
        button.setGraphic(icon);
        button.getStyleClass().add("window-button");
        button.setTooltip(new Tooltip(tooltip));
        button.setFocusTraversable(false);
        return button;
    }

    // ------------------------------------------------------------------ на весь екран

    void toggleMaximize() {
        if (maximized) {
            stage.setX(restoreBounds.getMinX());
            stage.setY(restoreBounds.getMinY());
            stage.setWidth(restoreBounds.getWidth());
            stage.setHeight(restoreBounds.getHeight());
            setMaximized(false);
        } else {
            restoreBounds = new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
            Rectangle2D area = currentScreen().getVisualBounds();
            stage.setX(area.getMinX());
            stage.setY(area.getMinY());
            stage.setWidth(area.getWidth());
            stage.setHeight(area.getHeight());
            setMaximized(true);
        }
    }

    private void setMaximized(boolean value) {
        maximized = value;
        maximizeButton.setGraphic(value ? Icons.restore() : Icons.maximize());
        maximizeButton.setTooltip(new Tooltip(I18n.t(value ? "window.restore" : "window.maximize")));
        frame.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("maximized"), value);
    }

    /** Монітор, на якому центр вікна (їх може бути кілька). */
    private Screen currentScreen() {
        double cx = stage.getX() + stage.getWidth() / 2;
        double cy = stage.getY() + stage.getHeight() / 2;
        List<Screen> screens = Screen.getScreensForRectangle(cx, cy, 1, 1);
        return screens.isEmpty() ? Screen.getPrimary() : screens.get(0);
    }

    // ------------------------------------------------------------------ миша

    private void updateCursor(Scene scene, MouseEvent e) {
        if (dragging) {
            return;
        }
        resizeCursor = maximized ? Cursor.DEFAULT : edgeCursor(e.getSceneX(), e.getSceneY(), scene);
        scene.setCursor(resizeCursor == Cursor.DEFAULT ? null : resizeCursor);
    }

    private static Cursor edgeCursor(double x, double y, Scene scene) {
        boolean left = x < EDGE;
        boolean right = x > scene.getWidth() - EDGE;
        boolean top = y < EDGE;
        boolean bottom = y > scene.getHeight() - EDGE;
        if (top && left) {
            return Cursor.NW_RESIZE;
        }
        if (top && right) {
            return Cursor.NE_RESIZE;
        }
        if (bottom && left) {
            return Cursor.SW_RESIZE;
        }
        if (bottom && right) {
            return Cursor.SE_RESIZE;
        }
        if (left) {
            return Cursor.W_RESIZE;
        }
        if (right) {
            return Cursor.E_RESIZE;
        }
        if (top) {
            return Cursor.N_RESIZE;
        }
        return bottom ? Cursor.S_RESIZE : Cursor.DEFAULT;
    }

    private void onPressed(MouseEvent e) {
        if (e.getButton() != MouseButton.PRIMARY) {
            return;
        }
        pressScreenX = e.getScreenX();
        pressScreenY = e.getScreenY();
        startX = stage.getX();
        startY = stage.getY();
        startWidth = stage.getWidth();
        startHeight = stage.getHeight();
        if (resizeCursor != Cursor.DEFAULT) {
            dragging = true;
            e.consume(); // край вікна — не передаємо натискання елементам під ним
        } else {
            dragging = inDragArea(e);
        }
    }

    private void onDragged(MouseEvent e) {
        if (!dragging) {
            return;
        }
        double dx = e.getScreenX() - pressScreenX;
        double dy = e.getScreenY() - pressScreenY;
        if (resizeCursor != Cursor.DEFAULT) {
            resize(dx, dy);
            e.consume();
            return;
        }
        if (maximized) {
            // тягнемо розгорнуте вікно — воно повертає звичайний розмір під курсором
            double ratio = (pressScreenX - startX) / startWidth;
            toggleMaximize();
            startWidth = stage.getWidth();
            startHeight = stage.getHeight();
            startX = e.getScreenX() - startWidth * ratio;
            startY = e.getScreenY() - 20;
            pressScreenX = e.getScreenX();
            pressScreenY = e.getScreenY();
            dx = 0;
            dy = 0;
        }
        stage.setX(startX + dx);
        stage.setY(startY + dy);
    }

    private void resize(double dx, double dy) {
        double minW = stage.getMinWidth();
        double minH = stage.getMinHeight();
        Cursor c = resizeCursor;
        if (c == Cursor.E_RESIZE || c == Cursor.NE_RESIZE || c == Cursor.SE_RESIZE) {
            stage.setWidth(Math.max(minW, startWidth + dx));
        }
        if (c == Cursor.S_RESIZE || c == Cursor.SE_RESIZE || c == Cursor.SW_RESIZE) {
            stage.setHeight(Math.max(minH, startHeight + dy));
        }
        if (c == Cursor.W_RESIZE || c == Cursor.NW_RESIZE || c == Cursor.SW_RESIZE) {
            double width = Math.max(minW, startWidth - dx);
            stage.setX(startX + startWidth - width);
            stage.setWidth(width);
        }
        if (c == Cursor.N_RESIZE || c == Cursor.NW_RESIZE || c == Cursor.NE_RESIZE) {
            double height = Math.max(minH, startHeight - dy);
            stage.setY(startY + startHeight - height);
            stage.setHeight(height);
        }
    }

    /**
     * Шапка вікна, крім елементів керування (списки, кнопки, поля введення): за неї вікно
     * перетягується. Шапка — вузол зі стилем {@code header}.
     */
    private boolean inDragArea(MouseEvent e) {
        Node header = content == null ? null : content.lookup(".header");
        double height = header == null ? DEFAULT_DRAG_HEIGHT : header.getBoundsInParent().getMaxY();
        if (e.getSceneY() > height) {
            return false;
        }
        for (Node n = e.getPickResult().getIntersectedNode(); n != null; n = n.getParent()) {
            if (n instanceof ButtonBase || n instanceof ComboBoxBase || n instanceof TextInputControl) {
                return false;
            }
        }
        return true;
    }
}
