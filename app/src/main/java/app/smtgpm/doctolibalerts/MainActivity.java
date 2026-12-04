package app.smtgpm.doctolibalerts;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;

import java.time.OffsetDateTime;
import java.util.List;

/** The list of alerts, the setup checks, and the target of Doctolib's "Share" button. */
public final class MainActivity extends Activity {
    static final String ACTION_CHECKED = "app.smtgpm.doctolibalerts.CHECKED";
    private static final int[] INTERVALS = {30, 60, 360};
    /** JobScheduler does not run periodic jobs more often. */
    private static final int MIN_INTERVAL = 15;

    private Alert.Store store;
    private LinearLayout setup;
    private LinearLayout list;
    private TextView checking;
    private Button interval;

    private final BroadcastReceiver checked = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Alert.Store(this);
        Notifier.createChannel(this);
        CheckJobService.schedule(this);
        buildUi();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        handleShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShare(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        registerChecked(this, checked);
        refresh();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(checked);
        super.onPause();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        refresh();
    }

    static void registerChecked(Activity a, BroadcastReceiver receiver) {
        if (Build.VERSION.SDK_INT >= 33) {
            a.registerReceiver(receiver, new IntentFilter(ACTION_CHECKED), Context.RECEIVER_NOT_EXPORTED);
        } else {
            a.registerReceiver(receiver, new IntentFilter(ACTION_CHECKED));
        }
    }

    // region UI

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = Ui.column(this);
        scroll.addView(root);

        // Navy band with a search field, as on Doctolib's home screen.
        LinearLayout band = Ui.band(this);
        TextView headline = Ui.title(this, "Soyez prévenu dès qu'un créneau se libère");
        headline.setTextColor(0xFFFFFFFF);
        headline.setTextSize(20);
        headline.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        band.addView(headline);
        TextView search = Ui.text(this, "🔍  Spécialité, praticien…");
        search.setTextColor(0xFF7A8A9C);
        search.setTextSize(16);
        search.setBackground(Ui.ripple(this, Ui.rounded(this, 0xFFFFFFFF, 8), 8));
        search.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        search.setOnClickListener(v -> startActivity(new Intent(this, SearchActivity.class)));
        band.addView(search);
        root.addView(band);

        LinearLayout body = Ui.column(this);
        int pad = Ui.dp(this, 16);
        body.setPadding(pad, pad, pad, pad);
        root.addView(body);

        setup = Ui.column(this);
        body.addView(setup);

        LinearLayout header = Ui.row(this);
        header.addView(Ui.section(this, "Mes alertes"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        header.addView(Ui.small(this, "Tout vérifier", v -> {
            CheckJobService.runNow(this);
            checking.setText("Vérification demandée…");
            checking.setVisibility(View.VISIBLE);
        }));
        body.addView(header);
        checking = Ui.hint(this, "");
        body.addView(checking);

        list = Ui.column(this);
        body.addView(list);
        body.addView(Ui.button(this, "+ Nouvelle alerte", v -> startActivity(new Intent(this, SearchActivity.class))));

        body.addView(Ui.section(this, "Réglages"));
        LinearLayout settings = Ui.card(this);
        LinearLayout intervalRow = Ui.row(this);
        intervalRow.addView(Ui.text(this, "Vérifier toutes les"), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        interval = Ui.small(this, "", v -> chooseInterval());
        showInterval();
        intervalRow.addView(interval);
        settings.addView(intervalRow);
        settings.addView(Ui.hint(this, "Android peut retarder les vérifications quand le téléphone est en veille. "
                + "Les recherches passent par l'app Doctolib."));
        body.addView(settings);

        setContentView(scroll);
    }

    private void refresh() {
        refreshSetup();
        checking.setText(CheckJobService.running ? "Vérification en cours…" : "");
        checking.setVisibility(CheckJobService.running ? View.VISIBLE : View.GONE);
        list.removeAllViews();
        List<Alert> alerts = store.load();
        if (alerts.isEmpty()) {
            LinearLayout empty = Ui.card(this);
            empty.addView(Ui.title(this, "Aucune alerte"));
            empty.addView(Ui.hint(this, "Une alerte regroupe des praticiens et une période : "
                    + "vous êtes prévenu dès que l'un d'eux a un créneau libre dans cette période. "
                    + "Vous pouvez aussi utiliser « Partager » sur une fiche dans Doctolib."));
            list.addView(empty);
        }
        for (Alert alert : alerts) list.addView(row(alert));
    }

    /** What still prevents alerts from working, each with a way to fix it. */
    private void refreshSetup() {
        setup.removeAllViews();
        if (!DoctolibClient.isDoctolibInstalled(this)) {
            problem("Doctolib n'est pas installé. Installez la version patchée avec « Availability service ».", null, null);
        } else if (!DoctolibClient.hasService(this)) {
            problem("Le Doctolib installé n'est pas patché avec « Availability service » : repatchez-le.", null, null);
        }
        if (DoctolibClient.isDoctolibInstalled(this) && !getSystemService(PowerManager.class)
                .isIgnoringBatteryOptimizations(DoctolibClient.DOCTOLIB_PACKAGE)) {
            problem("Doctolib fait les recherches : en veille, Android lui coupe le réseau. "
                    + "Touchez le texte « Utilisation en arrière-plan » (pas l'interrupteur), "
                    + "puis choisissez « Sans restriction ».", "Ouvrir", v -> openDoctolibBattery());
        }
        if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            problem("Les notifications sont désactivées : vous ne serez pas prévenu.", "Autoriser", v ->
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        }
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) {
            problem("L'optimisation de batterie peut espacer les vérifications.", "Désactiver", v ->
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName()))));
        }
    }

    /** Doctolib's battery page if the system has one (Android 12+), else its app settings. */
    private void openDoctolibBattery() {
        Uri doctolib = Uri.parse("package:" + DoctolibClient.DOCTOLIB_PACKAGE);
        Intent battery = new Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL", doctolib);
        try {
            startActivity(battery);
        } catch (android.content.ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, doctolib));
        }
    }

    static String formatInterval(int minutes) {
        if (minutes < 60) return minutes + " min";
        if (minutes % 60 == 0) return minutes / 60 + " h";
        return minutes / 60 + " h " + String.format(java.util.Locale.FRANCE, "%02d", minutes % 60);
    }

    private void showInterval() {
        interval.setText(formatInterval(store.intervalMinutes()) + " ▾");
    }

    private void setInterval(int minutes) {
        store.setIntervalMinutes(minutes);
        CheckJobService.schedule(this);
        showInterval();
    }

    /** 30 min, 1 h, 6 h, or a custom interval. */
    private void chooseInterval() {
        int current = store.intervalMinutes();
        String[] labels = new String[INTERVALS.length + 1];
        int checked = INTERVALS.length;
        for (int i = 0; i < INTERVALS.length; i++) {
            labels[i] = formatInterval(INTERVALS[i]);
            if (INTERVALS[i] == current) checked = i;
        }
        labels[INTERVALS.length] = checked == INTERVALS.length
                ? "Personnalisé (" + formatInterval(current) + ")…" : "Personnalisé…";
        new AlertDialog.Builder(this)
                .setTitle("Vérifier toutes les")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    if (which < INTERVALS.length) setInterval(INTERVALS[which]);
                    else customInterval();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void customInterval() {
        int current = store.intervalMinutes();
        boolean inHours = current >= 60 && current % 60 == 0;
        LinearLayout layout = Ui.dialogLayout(this);
        LinearLayout row = Ui.row(this);
        EditText value = Ui.input(this, "", InputType.TYPE_CLASS_NUMBER);
        value.setText(String.valueOf(inHours ? current / 60 : current));
        value.setSelectAllOnFocus(true);
        value.setEms(4);
        row.addView(value);
        RadioGroup unit = new RadioGroup(this);
        unit.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton minutes = new RadioButton(this);
        minutes.setId(View.generateViewId());
        minutes.setText("minutes");
        RadioButton hours = new RadioButton(this);
        hours.setId(View.generateViewId());
        hours.setText("heures");
        unit.addView(minutes);
        unit.addView(hours);
        (inHours ? hours : minutes).setChecked(true);
        unit.setPadding(Ui.dp(this, 12), 0, 0, 0);
        row.addView(unit);
        layout.addView(row);
        layout.addView(Ui.hint(this, "Minimum " + MIN_INTERVAL + " min (limite d'Android). "
                + "Plus c'est fréquent, plus ça consomme de batterie."));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Intervalle personnalisé")
                .setView(layout)
                .setPositiveButton("OK", (d, w) -> {
                    int n;
                    try {
                        n = Integer.parseInt(value.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        return;
                    }
                    int total = hours.isChecked() ? n * 60 : n;
                    if (total < MIN_INTERVAL) {
                        Ui.toast(this, "Minimum " + MIN_INTERVAL + " min : intervalle mis à " + MIN_INTERVAL + " min");
                        total = MIN_INTERVAL;
                    }
                    setInterval(Math.min(total, 7 * 24 * 60));
                })
                .setNegativeButton("Annuler", null)
                .create();
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        value.requestFocus();
    }

    private void problem(String text, String action, View.OnClickListener fix) {
        LinearLayout banner = Ui.banner(this);
        TextView message = Ui.text(this, text);
        message.setTextSize(14);
        message.setTextColor(0xFF5C4200);
        banner.addView(message, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (action != null) banner.addView(Ui.small(this, action, fix));
        setup.addView(banner);
    }

    private View row(Alert alert) {
        LinearLayout card = Ui.card(this);
        card.setBackground(Ui.ripple(this, Ui.rounded(this, 0xFFFFFFFF, 12), 12));
        card.setClickable(true);
        card.setOnClickListener(v -> open(alert.id));

        LinearLayout top = Ui.row(this);
        top.addView(Ui.title(this, alert.name), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch enabled = Ui.toggle(this);
        enabled.setChecked(alert.enabled);
        enabled.setOnCheckedChangeListener((b, on) -> {
            Alert stored = store.get(alert.id);
            if (stored == null) return;
            stored.enabled = on;
            store.put(stored);
            refresh();
        });
        top.addView(enabled);
        card.addView(top);

        card.addView(Ui.hint(this, alert.practitioners.size()
                + (alert.practitioners.size() > 1 ? " praticiens · " : " praticien · ") + alert.periodText()));

        OffsetDateTime first = null;
        if (alert.enabled && !alert.isExpired()) {
            OffsetDateTime end = alert.end();
            for (Alert.Practitioner p : alert.practitioners) {
                OffsetDateTime slot = AlertActivity.slot(p);
                if (p.lastError == null && slot != null && slot.isBefore(end) && (first == null || slot.isBefore(first))) {
                    first = slot;
                }
            }
        }
        if (first != null) {
            card.addView(Ui.slot(this, "Créneau dès le " + first.format(Checker.DAY)));
        }
        String status = null;
        if (!alert.enabled) status = "En pause";
        else if (alert.isExpired()) status = "Période passée : plus vérifiée";
        else if (alert.lastCheck > 0) status = (first == null ? alert.lastResult + " · " : "Vérifiée ")
                + DateUtils.getRelativeTimeSpanString(alert.lastCheck);
        else status = "Pas encore vérifiée";
        TextView details = Ui.hint(this, status);
        details.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(details);
        if (!alert.enabled || alert.isExpired()) card.setAlpha(0.6f);
        return card;
    }

    private void open(String alertId) {
        startActivity(new Intent(this, AlertActivity.class).putExtra(AlertActivity.EXTRA_ID, alertId));
    }

    // endregion

    // region Share from Doctolib

    private void handleShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        setIntent(new Intent());
        Ui.practitionerFromLink(this, text, this::chooseAlert);
    }

    /** Adds a shared practitioner to an existing alert or to a new one. */
    private void chooseAlert(Alert.Practitioner practitioner) {
        List<Alert> alerts = store.load();
        String[] names = new String[alerts.size() + 1];
        names[0] = "+ Nouvelle alerte";
        for (int i = 0; i < alerts.size(); i++) names[i + 1] = alerts.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle("Surveiller " + practitioner.name + " dans")
                .setItems(names, (d, which) -> {
                    if (which == 0) {
                        Alert alert = new Alert();
                        alert.name = practitioner.name;
                        alert.practitioners.add(practitioner);
                        Ui.editAlert(this, alert, true, () -> {
                            store.put(alert);
                            CheckJobService.runNow(this);
                            open(alert.id);
                        });
                        return;
                    }
                    Alert alert = alerts.get(which - 1);
                    if (AlertActivity.add(alert, practitioner)) {
                        store.put(alert);
                        CheckJobService.runNow(this);
                    } else {
                        Ui.toast(this, "Déjà dans cette alerte");
                    }
                    open(alert.id);
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    // endregion
}
