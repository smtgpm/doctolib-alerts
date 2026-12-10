package app.smtgpm.doctolibalerts;

import android.content.Context;
import android.net.Uri;

/**
 * The Doctolib site searched: www.doctolib.fr or www.doctolib.de. Each has its own practitioners,
 * so a practitioner keeps the site it was found on.
 */
final class Country {
    /** Sites the "Allow Doctolib assistant" patch can open; the first is the default. */
    static final String[] CODES = {"fr", "de"};
    private static final int[] NAMES = {R.string.country_fr, R.string.country_de};

    private static final String PREFS = "settings";
    private static final String KEY = "country";

    private Country() {
    }

    static String current(Context context) {
        return valid(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null));
    }

    static void set(Context context, String code) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, valid(code)).apply();
    }

    /** The code itself if known, otherwise the default. */
    static String valid(String code) {
        for (String c : CODES) if (c.equals(code)) return c;
        return CODES[0];
    }

    static String name(Context context, String code) {
        String valid = valid(code);
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(valid)) return context.getString(NAMES[i]);
        return valid;
    }

    static String origin(String code) {
        return "https://www.doctolib." + valid(code);
    }

    /** The site of a Doctolib link (doctolib.fr or doctolib.de), or null for another host. */
    static String ofHost(Uri uri) {
        String host = uri.getHost();
        if (host == null) return null;
        for (String c : CODES) {
            if (host.equals("doctolib." + c) || host.equals("www.doctolib." + c)) return c;
        }
        return null;
    }
}
