package app.smtgpm.doctolibalerts;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** The last 30 checks, a line each in the preferences (about 1 KB). */
final class History {
    private static final int MAX = 30;
    private static final String PREFS = "history";
    private static final String KEY = "checks";

    static final class Entry {
        long time;
        boolean manual;
        int practitioners;
        int slots;
        int failures;
        /** Doctolib could not be reached at all. */
        boolean unreachable;
        /** Doctolib had no network (airplane mode, no signal). */
        boolean offline;

        private String encode() {
            return time + "," + (manual ? 1 : 0) + "," + practitioners
                    + "," + slots + "," + failures + "," + (unreachable ? 1 : offline ? 2 : 0);
        }

        private static Entry decode(String line) {
            String[] f = line.split(",");
            if (f.length != 6) return null;
            try {
                Entry e = new Entry();
                e.time = Long.parseLong(f[0]);
                e.manual = "1".equals(f[1]);
                e.practitioners = Integer.parseInt(f[2]);
                e.slots = Integer.parseInt(f[3]);
                e.failures = Integer.parseInt(f[4]);
                e.unreachable = "1".equals(f[5]);
                e.offline = "2".equals(f[5]);
                return e;
            } catch (NumberFormatException ex) {
                return null;
            }
        }
    }

    private History() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized void add(Context context, Entry entry) {
        List<String> lines = new ArrayList<>();
        lines.add(entry.encode());
        String old = prefs(context).getString(KEY, "");
        for (String line : old.split("\n")) {
            if (lines.size() >= MAX) break;
            if (!line.isEmpty()) lines.add(line);
        }
        prefs(context).edit().putString(KEY, String.join("\n", lines)).apply();
    }

    /** Newest first. */
    static List<Entry> load(Context context) {
        List<Entry> list = new ArrayList<>();
        for (String line : prefs(context).getString(KEY, "").split("\n")) {
            Entry e = line.isEmpty() ? null : Entry.decode(line);
            if (e != null) list.add(e);
        }
        return list;
    }
}
