package app.smtgpm.doctolibalerts;

import android.app.Activity;
import android.app.LocaleManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

import java.util.Locale;

/**
 * The app's language: the phone's, or one chosen in the settings. Android 13+ keeps the choice
 * itself (it also shows in the system's app language settings); older versions apply the one
 * saved here to each activity and to the background checks.
 */
final class Language {
    /** "" is the phone's language. Same list as res/xml/locales_config.xml. */
    static final String[] TAGS = {"", "en", "fr", "de", "it", "nl"};
    /** Each language in its own name. */
    private static final String[] NAMES = {null, "English", "Français", "Deutsch", "Italiano", "Nederlands"};

    private static final String PREFS = "settings";
    private static final String KEY = "language";

    private Language() {
    }

    static String current(Context context) {
        if (Build.VERSION.SDK_INT >= 33) {
            LocaleList locales = context.getSystemService(LocaleManager.class).getApplicationLocales();
            return locales.isEmpty() ? "" : locales.get(0).getLanguage();
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
    }

    static String name(Context context, String tag) {
        for (int i = 0; i < TAGS.length; i++) {
            if (TAGS[i].equals(tag)) return NAMES[i] == null ? context.getString(R.string.language_system) : NAMES[i];
        }
        return tag;
    }

    /** Switches the language; the activity is shown again in it. */
    static void set(Activity activity, String tag) {
        if (Build.VERSION.SDK_INT >= 33) {
            // The system restarts the app's activities in the new language.
            activity.getSystemService(LocaleManager.class).setApplicationLocales(
                    tag.isEmpty() ? LocaleList.getEmptyLocaleList() : LocaleList.forLanguageTags(tag));
            return;
        }
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).commit();
        activity.recreate();
    }

    /** Before Android 13: the context in the chosen language, for attachBaseContext. */
    static Context wrap(Context base) {
        if (Build.VERSION.SDK_INT >= 33) return base;
        String tag = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
        if (tag.isEmpty()) {
            Locale.setDefault(Resources.getSystem().getConfiguration().getLocales().get(0));
            return base;
        }
        Locale locale = Locale.forLanguageTag(tag);
        Locale.setDefault(locale);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        return base.createConfigurationContext(config);
    }
}
