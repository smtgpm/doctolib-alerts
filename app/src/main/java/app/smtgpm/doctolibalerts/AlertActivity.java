package app.smtgpm.doctolibalerts;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** One alert: its period and its practitioners. */
public final class AlertActivity extends Activity {
    static final String EXTRA_ID = "alert";

    private Alert.Store store;
    private String alertId;
    private LinearLayout content;

    private final BroadcastReceiver checked = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    /** Adds the practitioner unless the alert already watches the same profile and motive. */
    static boolean add(Alert alert, Alert.Practitioner practitioner) {
        for (Alert.Practitioner p : alert.practitioners) if (p.sameAs(practitioner)) return false;
        alert.practitioners.add(practitioner);
        alert.lastNotified = null;
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Alert.Store(this);
        alertId = getIntent().getStringExtra(EXTRA_ID);
        Ui.backButton(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        content = Ui.column(this);
        int pad = Ui.dp(this, 16);
        content.setPadding(pad, pad, pad, pad);
        scroll.addView(content);
        setContentView(scroll);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            back();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onBackPressed() {
        back();
    }

    /** Back to the list of alerts, also when opened from a notification. */
    private void back() {
        if (isTaskRoot()) startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        MainActivity.registerChecked(this, checked);
        refresh();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(checked);
        super.onPause();
    }

    private void refresh() {
        Alert alert = store.get(alertId);
        if (alert == null) {
            back();
            return;
        }
        setTitle(alert.name);
        content.removeAllViews();

        LinearLayout summary = Ui.card(this);
        LinearLayout period = Ui.row(this);
        TextView periodText = Ui.title(this, alert.periodText());
        period.addView(periodText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        period.addView(Ui.small(this, "Modifier", v -> Ui.editAlert(this, alert, false, () -> {
            store.put(alert);
            refresh();
            CheckJobService.runNow(this);
        })));
        summary.addView(period);
        if (alert.isExpired()) summary.addView(Ui.hint(this, "Période passée : plus vérifiée. Modifiez-la pour reprendre."));

        Switch enabled = Ui.toggle(this);
        enabled.setText("Alerte active");
        enabled.setTextColor(Ui.TEXT);
        enabled.setTextSize(15);
        enabled.setChecked(alert.enabled);
        enabled.setOnCheckedChangeListener((b, on) -> {
            Alert stored = store.get(alertId);
            if (stored == null) return;
            stored.enabled = on;
            store.put(stored);
        });
        enabled.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        summary.addView(enabled);
        summary.addView(Ui.divider(this));

        LinearLayout check = Ui.row(this);
        check.setPadding(0, Ui.dp(this, 4), 0, 0);
        String status;
        if (CheckJobService.running) status = "Vérification en cours…";
        else if (alert.lastCheck > 0) status = alert.lastResult + " ("
                + DateUtils.getRelativeTimeSpanString(alert.lastCheck) + ")";
        else status = "Pas encore vérifiée";
        check.addView(Ui.hint(this, status), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        check.addView(Ui.small(this, "Vérifier", v -> {
            CheckJobService.runNow(this);
            Ui.toast(this, "Vérification lancée");
        }));
        summary.addView(check);
        content.addView(summary);

        content.addView(Ui.section(this, alert.practitioners.isEmpty() ? "Aucun praticien"
                : alert.practitioners.size() + (alert.practitioners.size() > 1 ? " praticiens surveillés" : " praticien surveillé")));

        // Those with a slot in the period first, earliest first.
        OffsetDateTime end = alert.end();
        List<Alert.Practitioner> sorted = new ArrayList<>(alert.practitioners);
        sorted.sort(Comparator.comparing((Alert.Practitioner p) -> {
            OffsetDateTime slot = slot(p);
            return slot != null && slot.isBefore(end) ? slot : OffsetDateTime.MAX;
        }));
        for (Alert.Practitioner p : sorted) content.addView(row(p, end));

        content.addView(Ui.button(this, "+ Rechercher des praticiens", v -> startActivity(
                new Intent(this, SearchActivity.class).putExtra(EXTRA_ID, alert.id))));
        content.addView(Ui.secondary(this, "+ Ajouter par lien Doctolib", v -> addByLink()));
        TextView tip = Ui.hint(this, "Astuce : dans Doctolib, « Partager » sur la fiche d'un praticien "
                + "puis « Alertes Doctolib » l'ajoute aussi.");
        tip.setPadding(Ui.dp(this, 2), Ui.dp(this, 12), 0, Ui.dp(this, 12));
        content.addView(tip);
        Button delete = Ui.danger(this, "Supprimer l'alerte", v -> new AlertDialog.Builder(this)
                .setMessage("Supprimer l'alerte « " + alert.name + " » ?")
                .setPositiveButton("Supprimer", (d, w) -> {
                    store.remove(alert.id);
                    back();
                })
                .setNegativeButton("Annuler", null)
                .show());
        LinearLayout.LayoutParams center = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        center.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(delete, center);
    }

    static OffsetDateTime slot(Alert.Practitioner p) {
        try {
            return p.lastSlot == null ? null : OffsetDateTime.parse(p.lastSlot);
        } catch (Exception e) {
            return null;
        }
    }

    private LinearLayout row(Alert.Practitioner p, OffsetDateTime end) {
        LinearLayout card = Ui.card(this);
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 4));
        LinearLayout top = Ui.row(this);
        top.setGravity(android.view.Gravity.TOP);
        top.addView(Ui.avatar(this, p.name));
        LinearLayout info = Ui.column(this);
        TextView name = Ui.title(this, p.name);
        name.setTextColor(Ui.BLUE);
        info.addView(name);
        if (p.detail != null && !p.detail.isEmpty()) info.addView(Ui.hint(this, p.detail));
        info.addView(Ui.hint(this, "Motif : " + p.visitMotiveName + (p.telehealth ? " (vidéo)" : "")));

        OffsetDateTime slot = slot(p);
        if (p.lastError == null && slot != null && slot.isBefore(end)) {
            info.addView(Ui.slot(this, "Créneau le " + slot.format(Checker.DAY)));
        } else {
            String state;
            if (p.lastCheck == 0) state = "Pas encore vérifié";
            else if (p.lastError != null) state = "⚠ " + p.lastError;
            else if (slot != null) state = "Premier créneau hors période : " + slot.format(Checker.DAY);
            else state = "Aucun créneau ouvert sur la période";
            TextView stateView = Ui.hint(this, state);
            stateView.setPadding(0, Ui.dp(this, 6), 0, 0);
            if (p.lastError != null) stateView.setTextColor(Ui.DANGER);
            info.addView(stateView);
        }
        top.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(top);

        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actions.setPadding(0, Ui.dp(this, 4), 0, 0);
        if (p.link != null) {
            actions.addView(Ui.small(this, "Voir dans Doctolib", v -> startActivity(Notifier.openInDoctolib(this, p.link))));
        }
        actions.addView(Ui.danger(this, "Retirer", v -> new AlertDialog.Builder(this)
                .setMessage("Ne plus surveiller " + p.name + " ?")
                .setPositiveButton("Retirer", (d, w) -> {
                    Alert stored = store.get(alertId);
                    if (stored == null) return;
                    stored.practitioners.removeIf(x -> x.id.equals(p.id));
                    store.put(stored);
                    refresh();
                })
                .setNegativeButton("Annuler", null)
                .show()));
        card.addView(actions);
        return card;
    }

    private void addByLink() {
        LinearLayout layout = Ui.dialogLayout(this);
        layout.addView(Ui.hint(this, "Collez le lien de la fiche (www.doctolib.fr/…)."));
        EditText link = Ui.field(this, layout, "https://www.doctolib.fr/…", null, InputType.TYPE_TEXT_VARIATION_URI);
        new AlertDialog.Builder(this)
                .setTitle("Ajouter par lien")
                .setView(layout)
                .setPositiveButton("Suivant", (d, w) -> Ui.practitionerFromLink(this, link.getText().toString(), p -> {
                    Alert stored = store.get(alertId);
                    if (stored == null) return;
                    if (!add(stored, p)) {
                        Ui.toast(this, "Déjà dans cette alerte");
                        return;
                    }
                    store.put(stored);
                    refresh();
                    CheckJobService.runNow(this);
                }))
                .setNegativeButton("Annuler", null)
                .show();
    }
}
