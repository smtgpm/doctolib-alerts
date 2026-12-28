package app.smtgpm.doctolibalerts;

import android.content.Context;
import android.util.Log;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;

/** Checks every enabled alert through Doctolib and notifies new slots. */
final class Checker {
    private static final String TAG = "DoctolibAlerts";
    /**
     * Pause between two availability requests. Doctolib's own search page asks for the
     * availabilities of its 20 results at once; one at a time with a pause is gentler.
     */
    private static final long PAUSE_MS = 300;
    /**
     * A practitioner checked this recently keeps its result: pressing "Check" twice in a row
     * asks Doctolib only once.
     */
    private static final long RECENT_MS = 60_000;

    /** Day and time of a slot, in the phone's language. */
    static DateTimeFormatter day() {
        return DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.getDefault());
    }

    /** A practitioner with a free slot in the alert's period. */
    static final class Found {
        final Alert.Practitioner practitioner;
        final OffsetDateTime slot;

        Found(Alert.Practitioner practitioner, OffsetDateTime slot) {
            this.practitioner = practitioner;
            this.slot = slot;
        }
    }

    private final Context context;
    private final Alert.Store store;
    private volatile boolean stopped;
    /** Counts of the last checkAll(), for the history. */
    int checked;
    int slots;
    int failures;
    /**
     * Doctolib has no network (airplane mode, no signal): the check stopped at the first
     * practitioner and changed nothing, as every other request would fail the same way.
     */
    boolean offline;
    /** Why Doctolib cannot be used at all (not installed, not patched, refusing), or null. */
    private String setupProblem;

    Checker(Context context) {
        this.context = context.getApplicationContext();
        this.store = Alert.Store.getInstance(context);
    }

    void stop() {
        stopped = true;
    }

    boolean isStopped() {
        return stopped;
    }

    /** Runs all enabled alerts; returns false if Doctolib could not be reached. */
    boolean checkAll() {
        List<Alert> alerts = new ArrayList<>();
        for (Alert a : store.load()) {
            if (a.enabled && !a.isExpired() && !a.practitioners.isEmpty()) alerts.add(a);
        }
        if (alerts.isEmpty()) return true;
        checked = slots = failures = 0;
        offline = false;
        setupProblem = null;
        if (!DoctolibClient.isDoctolibInstalled(context)) {
            Notifier.setupProblem(context, context.getString(R.string.problem_not_installed));
            return false;
        }
        if (!DoctolibClient.hasService(context)) {
            Notifier.setupProblem(context, context.getString(R.string.problem_not_patched));
            return false;
        }
        // A client per Doctolib site, as practitioners of France and Germany can be mixed.
        Map<String, DoctolibClient> clients = new HashMap<>();
        try {
            for (Alert alert : alerts) {
                if (stopped) break;
                check(clients, alert);
                if (offline || stopped) break;
                store.saveResults(alert);
                // The home screen shows each alert as soon as it is checked.
                CheckJobService.broadcast(context);
            }
            // Solved (or never there) once a check gets past the setup errors.
            if (checked > failures || setupProblem != null) Notifier.setupProblem(context, setupProblem);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Check failed: " + e.getClass().getSimpleName());
            return false;
        } finally {
            for (DoctolibClient client : clients.values()) client.close();
        }
    }

    void check(Map<String, DoctolibClient> clients, Alert alert) throws InterruptedException {
        OffsetDateTime start = alert.start();
        OffsetDateTime end = alert.end();
        List<Found> found = new ArrayList<>();
        int failures = 0;
        CheckJobService.currentAlert = alert.id;
        CheckJobService.currentTotal = alert.practitioners.size();
        CheckJobService.currentDone = 0;
        CheckJobService.broadcast(context);
        for (Alert.Practitioner p : alert.practitioners) {
            if (stopped) return;
            if (p.lastError == null && System.currentTimeMillis() - p.lastCheck < RECENT_MS) {
                OffsetDateTime slot = AlertActivity.slot(p);
                if (slot != null && !slot.isBefore(start) && slot.isBefore(end)) found.add(new Found(p, slot));
                CheckJobService.currentDone++;
                continue;
            }
            p.lastCheck = System.currentTimeMillis();
            checked++;
            DoctolibClient client = clients.get(p.site);
            if (client == null) {
                client = new DoctolibClient(context, p.site);
                clients.put(p.site, client);
            }
            try {
                OffsetDateTime slot;
                try {
                    slot = DoctolibApi.firstSlot(client, p, start);
                } catch (Exception e) {
                    // "Failed to fetch": the network was not ready yet (device waking up); try once more.
                    if (e.getMessage() == null || !e.getMessage().contains("Failed to fetch")) throw e;
                    Thread.sleep(5000);
                    slot = DoctolibApi.firstSlot(client, p, start);
                }
                p.lastSlot = slot == null ? null : slot.toString();
                p.lastError = null;
                if (slot != null && slot.isBefore(end)) found.add(new Found(p, slot));
            } catch (Exception e) {
                if (isOffline(e)) {
                    Log.i(TAG, "No network, check stopped");
                    offline = true;
                    checked = 0;
                    return;
                }
                // One practitioner failing must not hide the others.
                Log.w(TAG, "Availability check failed: " + e.getClass().getSimpleName());
                p.lastError = DoctolibClient.explain(context, e);
                if (DoctolibClient.isSetupError(e)) setupProblem = p.lastError;
                failures++;
                this.failures++;
            }
            if (stopped) return;
            CheckJobService.currentDone++;
            CheckJobService.broadcast(context);
            Thread.sleep(PAUSE_MS);
        }
        if (stopped) return;
        slots += found.size();
        found.sort(Comparator.comparing(f -> f.slot));
        alert.lastCheck = System.currentTimeMillis();

        if (failures == alert.practitioners.size()) {
            alert.lastResult = context.getString(R.string.result_error_all);
            return;
        }
        if (found.isEmpty()) {
            alert.lastResult = context.getString(R.string.result_none);
        } else {
            Found first = found.get(0);
            alert.lastResult = context.getResources().getQuantityString(R.plurals.result_found, found.size(),
                    found.size(), first.slot.format(day()), first.practitioner.name);
        }
        if (failures > 0) alert.lastResult = context.getString(R.string.result_with_failures, alert.lastResult, failures);

        if (found.isEmpty()) {
            alert.lastNotified = null;
        } else {
            String signature = signature(found);
            if (!signature.equals(alert.lastNotified)) {
                Notifier.notifySlots(context, alert, found);
                alert.lastNotified = signature;
            }
        }
    }

    /**
     * No network for Doctolib: the patch's service gave up loading its page, or (older patches)
     * fetch() still fails once retried.
     */
    private static boolean isOffline(Exception e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        return m.startsWith("Doctolib did not answer: no network") || m.contains("Failed to fetch");
    }

    /** Practitioners with a slot and the day of their first one: a new or earlier slot changes it. */
    private static String signature(List<Found> found) {
        StringBuilder sb = new StringBuilder();
        for (Found f : found) sb.append(f.practitioner.id).append('@').append(f.slot.toLocalDate()).append(';');
        return sb.toString();
    }
}
