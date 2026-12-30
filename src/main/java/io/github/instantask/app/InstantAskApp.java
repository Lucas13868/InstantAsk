package io.github.instantask.app;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.infrastructure.i18n.I18nService;
import io.github.instantask.ui.theme.ThemePalette;
import java.net.URL;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class InstantAskApp extends Application {

    private static final Logger LOGGER = LoggerFactory.getLogger(InstantAskApp.class);

    private AppContext appContext;
    private AutoCloseable localeSubscription;

    public static void launchApp(String[] args) {
        launch(InstantAskApp.class, args);
    }

    @Override
    public void init() {
        this.appContext = AppContext.createDefault();
    }

    @Override
    public void start(Stage primaryStage) {
        I18nService i18n = appContext.i18n();

        Label titleLabel = new Label();
        titleLabel.getStyleClass().add("section-title");

        Label statusPill = new Label();
        statusPill.getStyleClass().add("status-pill");

        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);

        HBox headerRow = new HBox(12, titleLabel, headerSpacer, statusPill);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        Label taglineLabel = new Label();
        taglineLabel.getStyleClass().add("body-text");
        taglineLabel.setWrapText(true);

        Label subtitleLabel = new Label();
        subtitleLabel.getStyleClass().add("secondary-text");
        subtitleLabel.setWrapText(true);

        Label languageLabel = new Label();
        languageLabel.getStyleClass().add("secondary-text");

        ToggleGroup languageGroup = new ToggleGroup();
        ToggleButton ptButton = new ToggleButton();
        ptButton.setToggleGroup(languageGroup);
        ptButton.setOnAction(event -> {
            ptButton.setSelected(true);
            changeLocale(AppLocale.PT_BR);
        });

        ToggleButton enButton = new ToggleButton();
        enButton.setToggleGroup(languageGroup);
        enButton.setOnAction(event -> {
            enButton.setSelected(true);
            changeLocale(AppLocale.EN);
        });

        HBox languageRow = new HBox(8, languageLabel, ptButton, enButton);
        languageRow.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(12, headerRow, taglineLabel, subtitleLabel, new Separator(), languageRow);
        card.getStyleClass().add("surface-card");
        card.setPadding(new Insets(20));
        card.setMaxWidth(460);

        StackPane root = new StackPane(card);
        root.getStyleClass().add("app-canvas");
        root.setPadding(new Insets(24));

        Runnable refreshTexts = () -> {
            primaryStage.setTitle(i18n.get("app.shell.title"));
            titleLabel.setText(i18n.get("app.name"));
            statusPill.setText(i18n.get("app.shell.status.ready"));
            taglineLabel.setText(i18n.get("app.tagline"));
            subtitleLabel.setText(i18n.get("app.shell.subtitle"));
            languageLabel.setText(i18n.get("app.shell.language.label"));
            ptButton.setText(i18n.get("language.pt_BR"));
            enButton.setText(i18n.get("language.en"));
            ptButton.setSelected(i18n.currentLocale() == AppLocale.PT_BR);
            enButton.setSelected(i18n.currentLocale() == AppLocale.EN);
        };

        refreshTexts.run();
        this.localeSubscription = i18n.addLocaleChangeListener(
                locale -> appContext.uiDispatcher().dispatch(refreshTexts));

        Scene scene = new Scene(root, 560, 260);
        URL stylesheetUrl = getClass().getResource(ThemePalette.STYLESHEET_PATH);
        if (stylesheetUrl == null) {
            throw new IllegalStateException("Missing stylesheet resource: " + ThemePalette.STYLESHEET_PATH);
        }
        scene.getStylesheets().add(stylesheetUrl.toExternalForm());

        primaryStage.setMinWidth(480);
        primaryStage.setMinHeight(240);
        primaryStage.setScene(scene);
        primaryStage.show();

        LOGGER.info("InstantAsk shell started (locale={})", i18n.currentLocale().tag());
    }

    private void changeLocale(AppLocale locale) {
        appContext.i18n().setLocale(locale);
        Thread.startVirtualThread(() -> {
            try {
                var current = appContext.settingsRepository().load(locale);
                appContext.settingsRepository().save(current.withLocale(locale));
            } catch (RuntimeException e) {
                LOGGER.warn("Failed to persist locale change to {}", locale.tag(), e);
            }
        });
    }

    @Override
    public void stop() {
        if (localeSubscription != null) {
            try {
                localeSubscription.close();
            } catch (Exception e) {
                LOGGER.warn("Failed to close locale subscription cleanly", e);
            }
        }
        if (appContext != null) {
            appContext.close();
        }
        LOGGER.info("InstantAsk stopped");
    }
}
