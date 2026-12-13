package com.metait.sharercalibrebooks.i18n;

import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Runtime localization helper supporting Finnish (default), English, German,
 * Swedish, French, and Spanish UI strings.
 */
public final class I18n {

    /**
     * Supported UI language metadata.
     */
    public record LanguageOption(String code, String displayName, Locale locale) {}

    public static final List<LanguageOption> SUPPORTED_LANGUAGES = List.of(
            new LanguageOption("fi", "Suomi", Locale.forLanguageTag("fi")),
            new LanguageOption("en", "English", Locale.ENGLISH),
            new LanguageOption("de", "Deutsch", Locale.GERMAN),
            new LanguageOption("sv", "Svenska", Locale.forLanguageTag("sv")),
            new LanguageOption("fr", "Français", Locale.FRENCH),
            new LanguageOption("es", "Español", Locale.forLanguageTag("es"))
    );

    private static final String BUNDLE_BASE = "com.metait.sharercalibrebooks.i18n.messages";
    private static final Map<String, LanguageOption> BY_CODE = Map.of(
            "fi", SUPPORTED_LANGUAGES.get(0),
            "en", SUPPORTED_LANGUAGES.get(1),
            "de", SUPPORTED_LANGUAGES.get(2),
            "sv", SUPPORTED_LANGUAGES.get(3),
            "fr", SUPPORTED_LANGUAGES.get(4),
            "es", SUPPORTED_LANGUAGES.get(5)
    );

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile LanguageOption currentLanguage;
    private volatile ResourceBundle bundle;

    public I18n(String languageCode) {
        setLanguage(languageCode);
    }

    public void setLanguage(String languageCode) {
        String normalized = languageCode == null ? "fi" : languageCode.trim().toLowerCase(Locale.ROOT);
        LanguageOption target = BY_CODE.getOrDefault(normalized, SUPPORTED_LANGUAGES.get(0));
        this.currentLanguage = target;
        this.bundle = ResourceBundle.getBundle(BUNDLE_BASE, target.locale());
        for (Runnable listener : listeners) {
            listener.run();
        }
    }

    public String getLanguageCode() {
        return currentLanguage.code();
    }

    public void addLanguageChangeListener(Runnable listener) {
        listeners.add(listener);
    }

    public String get(String key, Object... args) {
        try {
            String pattern = bundle.getString(key);
            if (args == null || args.length == 0) {
                return pattern;
            }
            return MessageFormat.format(pattern, args);
        } catch (MissingResourceException e) {
            return "!" + key + "!";
        }
    }

    /**
     * Loads the localized user guide text from bundled classpath resources.
     */
    public String loadHelpText() {
        String resourcePath = "/com/metait/sharercalibrebooks/help/help_" + getLanguageCode() + ".txt";
        try (java.io.InputStream in = I18n.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                return "";
            }
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return "";
        }
    }
}
