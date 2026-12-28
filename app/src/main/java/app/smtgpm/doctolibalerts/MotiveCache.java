package app.smtgpm.doctolibalerts;

import java.util.LinkedHashMap;
import java.util.List;

import app.smtgpm.doctolibalerts.DoctolibApi.Motive;

/** Main thread only. Reuse successful profile reads across searches, never appointment times. */
final class MotiveCache {
    private static final long TTL_MS = 120_000;
    private static final int LIMIT = 80;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();

    private static final class Entry {
        final long time;
        final List<Motive> motives;

        Entry(long time, List<Motive> motives) {
            this.time = time;
            this.motives = motives;
        }
    }

    List<Motive> get(String key, long now) {
        Entry entry = entries.get(key);
        if (entry == null) return null;
        if (now - entry.time < TTL_MS) return entry.motives;
        entries.remove(key);
        return null;
    }

    void put(String key, List<Motive> motives, long now) {
        entries.remove(key);
        entries.put(key, new Entry(now, motives));
        if (entries.size() > LIMIT) entries.remove(entries.keySet().iterator().next());
    }
}
