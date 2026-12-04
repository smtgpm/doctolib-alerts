package app.smtgpm.doctolibalerts;

import android.content.Context;
import android.util.Log;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Checks every enabled alert through Doctolib and notifies new slots. */
final class Checker {
    private static final String TAG = "DoctolibAlerts";
    /** Pause between two availability requests, to stay at the pace of someone browsing. */
    private static final long PAUSE_MS = 1500;

    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.FRANCE);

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

    Checker(Context context) {
        this.context = context.getApplicationContext();
        this.store = new Alert.Store(context);
    }

    void stop() {
        stopped = true;
    }

    /** Runs all enabled alerts; returns false if Doctolib could not be reached. */
    boolean checkAll() {
        List<Alert> alerts = new ArrayList<>();
        for (Alert a : store.load()) {
            if (a.enabled && !a.isExpired() && !a.practitioners.isEmpty()) alerts.add(a);
        }
        if (alerts.isEmpty()) return true;
        try (DoctolibClient client = new DoctolibClient(context)) {
            for (Alert alert : alerts) {
                if (stopped) break;
                check(client, alert);
                store.saveResults(alert);
            }
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Check failed", e);
            return false;
        }
    }

    void check(DoctolibClient client, Alert alert) throws InterruptedException {
        OffsetDateTime start = alert.start();
        OffsetDateTime end = alert.end();
        List<Found> found = new ArrayList<>();
        int failures = 0;
        for (Alert.Practitioner p : alert.practitioners) {
            if (stopped) return;
            p.lastCheck = System.currentTimeMillis();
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
                // One practitioner failing must not hide the others.
                Log.w(TAG, "Availabilities of " + p.name + " failed: " + e.getMessage());
                p.lastError = e.getMessage();
                failures++;
            }
            Thread.sleep(PAUSE_MS);
        }
        found.sort(Comparator.comparing(f -> f.slot));
        alert.lastCheck = System.currentTimeMillis();

        if (failures == alert.practitioners.size()) {
            alert.lastResult = "Erreur : aucune disponibilité n'a pu être lue";
            return;
        }
        if (found.isEmpty()) {
            alert.lastResult = "Aucun créneau dans la période";
        } else {
            Found first = found.get(0);
            alert.lastResult = found.size() + (found.size() > 1 ? " praticiens ont" : " praticien a")
                    + " un créneau, le premier " + first.slot.format(DAY) + " (" + first.practitioner.name + ")";
        }
        if (failures > 0) alert.lastResult += " — " + failures + " en erreur";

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

    /** Practitioners with a slot and the day of their first one: a new or earlier slot changes it. */
    private static String signature(List<Found> found) {
        StringBuilder sb = new StringBuilder();
        for (Found f : found) sb.append(f.practitioner.id).append('@').append(f.slot.toLocalDate()).append(';');
        return sb.toString();
    }
}
