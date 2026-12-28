package app.smtgpm.doctolibalerts;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** An alert: a group of practitioners and the period in which a free slot is wanted. */
final class Alert {
    static final String MODE_DAYS = "days";
    static final String MODE_BEFORE = "before";
    static final String MODE_BETWEEN = "between";

    /** Dates of the period, in the phone's language. */
    static DateTimeFormatter date() {
        return DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.getDefault());
    }

    String id = UUID.randomUUID().toString();
    String name;
    boolean enabled = true;
    String mode = MODE_DAYS;
    int days = 14;
    /** Inclusive dates, for {@link #MODE_BEFORE} (to) and {@link #MODE_BETWEEN} (from, to). */
    LocalDate from;
    LocalDate to;
    final List<Practitioner> practitioners = new ArrayList<>();

    long lastCheck;
    String lastResult;
    /** What was last notified, so the same slots are not notified again. */
    String lastNotified;

    /** A visit motive (type of appointment) of a practitioner, with where it can be booked. */
    static final class Motive {
        long id;
        String name;
        List<Long> agendaIds = new ArrayList<>();
        List<Long> practiceIds = new ArrayList<>();
        boolean telehealth;

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", id).put("name", name)
                    .put("agendaIds", new JSONArray(agendaIds)).put("practiceIds", new JSONArray(practiceIds))
                    .put("telehealth", telehealth);
        }

        static Motive fromJson(JSONObject o) {
            Motive m = new Motive();
            m.id = o.optLong("id");
            m.name = string(o, "name");
            m.agendaIds = longs(o.optJSONArray("agendaIds"));
            m.practiceIds = longs(o.optJSONArray("practiceIds"));
            m.telehealth = o.optBoolean("telehealth");
            return m;
        }
    }

    /**
     * A practitioner and the visit motives whose slots are watched: the first in the fields
     * below (as stored by older versions), the others in {@link #otherMotives}.
     */
    static final class Practitioner {
        String id = UUID.randomUUID().toString();
        /** Country code of its Doctolib site, see {@link Country}. */
        String site = Country.CODES[0];
        String name;
        /** Specialty and city. */
        String detail;
        String link;
        long visitMotiveId;
        String visitMotiveName;
        List<Long> agendaIds = new ArrayList<>();
        List<Long> practiceIds = new ArrayList<>();
        boolean telehealth;
        /** More motives watched besides the first; the earliest slot of all counts. */
        List<Motive> otherMotives = new ArrayList<>();

        long lastCheck;
        /** First free slot found in the alert's period, or null. */
        String lastSlot;
        /** Type of appointment of lastSlot, among the motives watched. */
        String lastSlotMotive;
        String lastError;

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", id).put("site", site).put("name", name).put("detail", detail).put("link", link)
                    .put("visitMotiveId", visitMotiveId).put("visitMotiveName", visitMotiveName)
                    .put("agendaIds", new JSONArray(agendaIds)).put("practiceIds", new JSONArray(practiceIds))
                    .put("telehealth", telehealth).put("otherMotives", others())
                    .put("lastCheck", lastCheck)
                    .put("lastSlot", lastSlot).put("lastSlotMotive", lastSlotMotive).put("lastError", lastError);
        }

        static Practitioner fromJson(JSONObject o) {
            Practitioner p = new Practitioner();
            p.id = o.optString("id", p.id);
            p.site = Country.valid(string(o, "site"));
            p.name = o.optString("name");
            p.detail = string(o, "detail");
            p.link = string(o, "link");
            p.visitMotiveId = o.optLong("visitMotiveId");
            p.visitMotiveName = string(o, "visitMotiveName");
            p.agendaIds = longs(o.optJSONArray("agendaIds"));
            p.practiceIds = longs(o.optJSONArray("practiceIds"));
            p.telehealth = o.optBoolean("telehealth");
            JSONArray others = o.optJSONArray("otherMotives");
            for (int i = 0; others != null && i < others.length(); i++) {
                JSONObject m = others.optJSONObject(i);
                if (m != null) p.otherMotives.add(Motive.fromJson(m));
            }
            p.lastCheck = o.optLong("lastCheck");
            p.lastSlot = string(o, "lastSlot");
            p.lastSlotMotive = string(o, "lastSlotMotive");
            p.lastError = string(o, "lastError");
            return p;
        }

        private JSONArray others() throws JSONException {
            JSONArray array = new JSONArray();
            for (Motive m : otherMotives) array.put(m.toJson());
            return array;
        }

        /** Every motive watched, the first one first. */
        List<Motive> motives() {
            List<Motive> list = new ArrayList<>();
            Motive first = new Motive();
            first.id = visitMotiveId;
            first.name = visitMotiveName;
            first.agendaIds = agendaIds;
            first.practiceIds = practiceIds;
            first.telehealth = telehealth;
            list.add(first);
            list.addAll(otherMotives);
            return list;
        }

        /** Same profile and visit motive. */
        boolean sameAs(Practitioner other) {
            return site.equals(other.site) && visitMotiveId == other.visitMotiveId && practiceIds.equals(other.practiceIds)
                    && agendaIds.equals(other.agendaIds);
        }
    }

    // region Period

    /** Start of the period: now, or its first day if that is later. */
    OffsetDateTime start() {
        OffsetDateTime now = OffsetDateTime.now();
        if (MODE_BETWEEN.equals(mode) && from != null) {
            OffsetDateTime first = from.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime();
            if (first.isAfter(now)) return first;
        }
        return now;
    }

    /** End of the period (exclusive). */
    OffsetDateTime end() {
        if (MODE_DAYS.equals(mode) || to == null) return OffsetDateTime.now().plusDays(days);
        return to.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime();
    }

    boolean isExpired() {
        return !MODE_DAYS.equals(mode) && to != null && to.isBefore(LocalDate.now());
    }

    String periodText(Context context) {
        switch (mode) {
            case MODE_BEFORE:
                return context.getString(R.string.period_before, to == null ? "?" : to.format(date()));
            case MODE_BETWEEN:
                return context.getString(R.string.period_between, from == null ? "?" : from.format(date()),
                        to == null ? "?" : to.format(date()));
            default:
                return context.getResources().getQuantityString(R.plurals.period_days, days, days);
        }
    }

    // endregion

    // region JSON

    JSONObject toJson() throws JSONException {
        JSONArray list = new JSONArray();
        for (Practitioner p : practitioners) list.put(p.toJson());
        return new JSONObject().put("id", id).put("name", name).put("enabled", enabled)
                .put("mode", mode).put("days", days)
                .put("from", from == null ? null : from.toString()).put("to", to == null ? null : to.toString())
                .put("practitioners", list)
                .put("lastCheck", lastCheck).put("lastResult", lastResult).put("lastNotified", lastNotified);
    }

    static Alert fromJson(JSONObject o) throws JSONException {
        Alert a = new Alert();
        a.id = o.optString("id", a.id);
        a.name = o.optString("name");
        a.enabled = o.optBoolean("enabled", true);
        a.mode = o.optString("mode", MODE_DAYS);
        a.days = o.optInt("days", 14);
        a.from = date(string(o, "from"));
        a.to = date(string(o, "to"));
        JSONArray list = o.optJSONArray("practitioners");
        for (int i = 0; list != null && i < list.length(); i++) {
            a.practitioners.add(Practitioner.fromJson(list.getJSONObject(i)));
        }
        a.lastCheck = o.optLong("lastCheck");
        a.lastResult = string(o, "lastResult");
        a.lastNotified = string(o, "lastNotified");
        return a;
    }

    private static LocalDate date(String text) {
        try {
            return text == null ? null : LocalDate.parse(text);
        } catch (Exception e) {
            return null;
        }
    }

    static String string(JSONObject o, String key) {
        return o.isNull(key) ? null : o.optString(key, null);
    }

    static List<Long> longs(JSONArray array) {
        List<Long> list = new ArrayList<>();
        if (array != null) for (int i = 0; i < array.length(); i++) list.add(array.optLong(i));
        return list;
    }

    // endregion

    /** Alerts and settings, in SharedPreferences. */
    static final class Store {
        private static final String PREFS = "watches";
        private static final String KEY = "alerts";
        private final SharedPreferences prefs;

        // The job and all activities must lock the same store for read-modify-write operations.
        private static Store instance;

        static synchronized Store getInstance(Context context) {
            if (instance == null) instance = new Store(context.getApplicationContext());
            return instance;
        }

        private Store(Context context) {
            prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            // Watches of the first version (searches by specialty and place) are not kept.
            if (prefs.contains("watches")) prefs.edit().remove("watches").apply();
        }

        synchronized List<Alert> load() {
            List<Alert> list = new ArrayList<>();
            try {
                JSONArray array = new JSONArray(prefs.getString(KEY, "[]"));
                for (int i = 0; i < array.length(); i++) list.add(fromJson(array.getJSONObject(i)));
            } catch (JSONException ignored) {
            }
            return list;
        }

        synchronized Alert get(String id) {
            for (Alert a : load()) if (a.id.equals(id)) return a;
            return null;
        }

        private void save(List<Alert> alerts) {
            JSONArray array = new JSONArray();
            try {
                for (Alert a : alerts) array.put(a.toJson());
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            prefs.edit().putString(KEY, array.toString()).apply();
        }

        /** Adds the alert, or replaces the stored one with the same id. */
        synchronized void put(Alert alert) {
            List<Alert> list = load();
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).id.equals(alert.id)) {
                    list.set(i, alert);
                    save(list);
                    return;
                }
            }
            list.add(alert);
            save(list);
        }

        synchronized void remove(String id) {
            List<Alert> list = load();
            list.removeIf(a -> a.id.equals(id));
            save(list);
        }

        /**
         * Stores the results of a check, keeping what the user changed meanwhile (name, period,
         * practitioners added or removed).
         */
        synchronized void saveResults(Alert checked) {
            List<Alert> list = load();
            for (Alert stored : list) {
                if (!stored.id.equals(checked.id)) continue;
                stored.lastCheck = checked.lastCheck;
                stored.lastResult = checked.lastResult;
                stored.lastNotified = checked.lastNotified;
                for (Practitioner p : stored.practitioners) {
                    for (Practitioner c : checked.practitioners) {
                        if (c.id.equals(p.id) && c.visitMotiveId == p.visitMotiveId) {
                            p.lastCheck = c.lastCheck;
                            p.lastSlot = c.lastSlot;
                            p.lastSlotMotive = c.lastSlotMotive;
                            p.lastError = c.lastError;
                        }
                    }
                }
                save(list);
                return;
            }
        }

        int intervalMinutes() {
            return prefs.getInt("intervalMinutes", 30);
        }

        void setIntervalMinutes(int minutes) {
            prefs.edit().putInt("intervalMinutes", minutes).apply();
        }
    }
}
