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
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Language.wrap(base));
    }

    static final String ACTION_CHECKED = "app.smtgpm.doctolibalerts.CHECKED";
    private static final int[] INTERVALS = {30, 60, 360};
    /** JobScheduler does not run periodic jobs more often. */
    private static final int MIN_INTERVAL = 15;

    private Alert.Store store;
    private LinearLayout setup;
    private LinearLayout list;
    private TextView checking;
    /** Alerts ticked by a long press, to delete them together. */
    private final java.util.Set<String> selection = new java.util.LinkedHashSet<>();
    private LinearLayout selectionBar;
    private TextView selectionCount;
    private ScrollView scroll;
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
        store = Alert.Store.getInstance(this);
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
        int flags = Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_NOT_EXPORTED : 0;
        a.registerReceiver(receiver, new IntentFilter(ACTION_CHECKED), flags);
    }

    // region UI

    private void buildUi() {
        scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = Ui.column(this);
        // Rebuilding the list moved the focus to a button further down, and the page scrolled to it.
        root.setFocusableInTouchMode(true);
        root.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        scroll.addView(root);

        // Navy band with a search field, as on Doctolib's home screen.
        LinearLayout band = Ui.band(this);
        TextView headline = Ui.title(this, getString(R.string.headline));
        headline.setTextColor(0xFFFFFFFF);
        headline.setTextSize(20);
        headline.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        band.addView(headline);
        TextView search = Ui.text(this, getString(R.string.search_hint));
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
        header.addView(Ui.section(this, getString(R.string.my_alerts)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        header.addView(Ui.small(this, getString(R.string.check_all), v -> {
            // Scheduling the job again while it runs would stop it and start over.
            if (CheckJobService.running) return;
            CheckJobService.runNow(this);
            checking.setText(R.string.check_requested);
            checking.setVisibility(View.VISIBLE);
        }));
        body.addView(header);
        selectionBar = Ui.row(this);
        selectionBar.setBackground(Ui.rounded(this, 0xFFE3F0FB, 8));
        selectionBar.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        selectionCount = Ui.text(this, "");
        selectionBar.addView(selectionCount, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        selectionBar.addView(Ui.small(this, getString(R.string.cancel), v -> {
            selection.clear();
            refresh();
        }));
        selectionBar.addView(Ui.danger(this, getString(R.string.delete), v -> confirmDelete(new java.util.ArrayList<>(selection))));
        selectionBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barParams.bottomMargin = Ui.dp(this, 8);
        body.addView(selectionBar, barParams);
        checking = Ui.hint(this, "");
        body.addView(checking);

        list = Ui.column(this);
        body.addView(list);
        body.addView(Ui.button(this, getString(R.string.new_alert), v -> startActivity(new Intent(this, SearchActivity.class))));

        body.addView(Ui.section(this, getString(R.string.settings)));
        LinearLayout settings = Ui.card(this);
        LinearLayout intervalRow = Ui.row(this);
        intervalRow.addView(Ui.text(this, getString(R.string.check_every)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        interval = Ui.small(this, "", v -> chooseInterval());
        showInterval();
        intervalRow.addView(interval);
        settings.addView(intervalRow);
        LinearLayout languageRow = Ui.row(this);
        languageRow.addView(Ui.text(this, getString(R.string.language)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        languageRow.addView(Ui.small(this, Language.name(this, Language.current(this)) + " ▾", v -> chooseLanguage()));
        settings.addView(languageRow);
        LinearLayout countryRow = Ui.row(this);
        countryRow.addView(Ui.text(this, getString(R.string.country)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button countryButton = Ui.small(this, "", null);
        countryButton.setOnClickListener(v -> chooseCountry(countryButton));
        countryButton.setText(Country.name(this, Country.current(this)) + " ▾");
        countryRow.addView(countryButton);
        settings.addView(countryRow);
        LinearLayout historyRow = Ui.row(this);
        historyRow.addView(Ui.text(this, getString(R.string.history)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        historyRow.addView(Ui.small(this, getString(R.string.history_show), v -> showHistory()));
        settings.addView(historyRow);
        settings.addView(Ui.hint(this, getString(R.string.settings_hint)));
        body.addView(settings);

        body.addView(Ui.section(this, getString(R.string.privacy)));
        body.addView(Ui.hint(this, getString(R.string.privacy_info)));
        body.addView(Ui.small(this, getString(R.string.source_code), v -> {
            String url = "https://github.com/smtgpm/doctolib-assistant";
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (android.content.ActivityNotFoundException e) {
                Ui.toast(this, url);
            }
        }));

        setContentView(scroll);
    }

    private void refresh() {
        refreshSetup();
        checking.setText(CheckJobService.running ? getString(R.string.checking) : "");
        checking.setVisibility(CheckJobService.running ? View.VISIBLE : View.GONE);
        int scrollY = scroll.getScrollY();
        list.removeAllViews();
        List<Alert> alerts = store.load();
        // Forget alerts deleted meanwhile (from their own screen).
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Alert a : alerts) ids.add(a.id);
        selection.retainAll(ids);
        selectionBar.setVisibility(selection.isEmpty() ? View.GONE : View.VISIBLE);
        selectionCount.setText(getResources().getQuantityString(R.plurals.alerts_selected, selection.size(), selection.size()));
        if (alerts.isEmpty()) {
            LinearLayout empty = Ui.card(this);
            empty.addView(Ui.title(this, getString(R.string.no_alerts)));
            empty.addView(Ui.hint(this, getString(R.string.no_alerts_hint)));
            list.addView(empty);
        }
        for (Alert alert : alerts) list.addView(row(alert));
        scroll.post(() -> scroll.scrollTo(0, scrollY));
    }

    /** What still prevents alerts from working, each with a way to fix it. */
    private void refreshSetup() {
        setup.removeAllViews();
        if (!DoctolibClient.isDoctolibInstalled(this)) {
            problem(getString(R.string.problem_not_installed), null, null);
        } else if (!DoctolibClient.hasService(this)) {
            problem(getString(R.string.problem_not_patched), null, null);
        }
        if (DoctolibClient.isDoctolibInstalled(this) && !getSystemService(PowerManager.class)
                .isIgnoringBatteryOptimizations(DoctolibClient.DOCTOLIB_PACKAGE)) {
            problem(getString(R.string.problem_doctolib_battery), getString(R.string.action_open), v -> openDoctolibBattery());
        }
        if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            problem(getString(R.string.problem_notifications), getString(R.string.action_allow), v ->
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        }
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) {
            problem(getString(R.string.problem_battery), getString(R.string.action_disable), v ->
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
        return minutes / 60 + " h " + String.format(java.util.Locale.ROOT, "%02d", minutes % 60);
    }

    private void showInterval() {
        interval.setText(formatInterval(store.intervalMinutes()) + " ▾");
    }

    private void setInterval(int minutes) {
        store.setIntervalMinutes(minutes);
        CheckJobService.schedule(this);
        showInterval();
    }

    /** The last checks: when, how long, what they found. */
    private void showHistory() {
        java.util.List<History.Entry> entries = History.load(this);
        StringBuilder text = new StringBuilder();
        java.time.format.DateTimeFormatter when = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM HH:mm", java.util.Locale.getDefault());
        for (History.Entry e : entries) {
            if (text.length() > 0) text.append("\n\n");
            text.append(java.time.Instant.ofEpochMilli(e.time).atZone(java.time.ZoneId.systemDefault()).format(when))
                    .append(" · ").append(getString(e.manual ? R.string.history_manual : R.string.history_auto));
            text.append('\n');
            if (e.unreachable) text.append(getString(R.string.history_unreachable));
            else if (e.offline) text.append(getString(R.string.history_offline));
            else {
                text.append(getString(R.string.history_counts, e.practitioners, e.slots));
                if (e.failures > 0) text.append(getString(R.string.history_failures, e.failures));
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.history)
                .setMessage(entries.isEmpty() ? getString(R.string.history_empty) : text)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    /** The Doctolib site of new searches; practitioners already added keep theirs. */
    private void chooseCountry(Button button) {
        String current = Country.current(this);
        String[] names = new String[Country.CODES.length];
        int checked = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = Country.name(this, Country.CODES[i]);
            if (Country.CODES[i].equals(current)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.country)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    Country.set(this, Country.CODES[which]);
                    button.setText(Country.name(this, Country.CODES[which]) + " ▾");
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void chooseLanguage() {
        String current = Language.current(this);
        String[] names = new String[Language.TAGS.length];
        int checked = 0;
        for (int i = 0; i < names.length; i++) {
            names[i] = Language.name(this, Language.TAGS[i]);
            if (Language.TAGS[i].equals(current)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.language)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    if (!Language.TAGS[which].equals(current)) Language.set(this, Language.TAGS[which]);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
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
                ? getString(R.string.interval_custom_current, formatInterval(current)) : getString(R.string.interval_custom);
        new AlertDialog.Builder(this)
                .setTitle(R.string.check_every)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    if (which < INTERVALS.length) setInterval(INTERVALS[which]);
                    else customInterval();
                })
                .setNegativeButton(R.string.cancel, null)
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
        minutes.setText(R.string.unit_minutes);
        RadioButton hours = new RadioButton(this);
        hours.setId(View.generateViewId());
        hours.setText(R.string.unit_hours);
        unit.addView(minutes);
        unit.addView(hours);
        (inHours ? hours : minutes).setChecked(true);
        unit.setPadding(Ui.dp(this, 12), 0, 0, 0);
        row.addView(unit);
        layout.addView(row);
        layout.addView(Ui.hint(this, getString(R.string.interval_custom_hint, MIN_INTERVAL)));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.interval_custom_title)
                .setView(layout)
                .setPositiveButton(R.string.ok, (d, w) -> {
                    int n;
                    try {
                        n = Integer.parseInt(value.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        return;
                    }
                    int total = hours.isChecked() ? n * 60 : n;
                    if (total < MIN_INTERVAL) {
                        Ui.toast(this, getString(R.string.interval_min_toast, MIN_INTERVAL));
                        total = MIN_INTERVAL;
                    }
                    setInterval(Math.min(total, 7 * 24 * 60));
                })
                .setNegativeButton(R.string.cancel, null)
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
        boolean selected = selection.contains(alert.id);
        android.graphics.drawable.GradientDrawable shape = Ui.rounded(this, selected ? 0xFFE3F0FB : 0xFFFFFFFF, 12);
        if (selected) shape.setStroke(Ui.dp(this, 2), Ui.BLUE);
        card.setBackground(Ui.ripple(this, shape, 12));
        card.setClickable(true);
        // A long press ticks the alert; while some are ticked, a tap ticks or unticks.
        card.setOnClickListener(v -> {
            if (selection.isEmpty()) open(alert.id);
            else toggleSelected(alert.id);
        });
        card.setOnLongClickListener(v -> {
            toggleSelected(alert.id);
            return true;
        });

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

        card.addView(Ui.hint(this, getResources().getQuantityString(R.plurals.practitioners_count,
                alert.practitioners.size(), alert.practitioners.size()) + " · " + alert.periodText(this)));

        OffsetDateTime first = null;
        Alert.Practitioner firstBy = null;
        if (alert.enabled && !alert.isExpired()) {
            OffsetDateTime end = alert.end();
            OffsetDateTime now = OffsetDateTime.now();
            for (Alert.Practitioner p : alert.practitioners) {
                OffsetDateTime slot = AlertActivity.slot(p);
                // A slot already past (no check since) is not offered any more.
                if (p.lastError == null && slot != null && slot.isAfter(now) && slot.isBefore(end) && (first == null || slot.isBefore(first))) {
                    first = slot;
                    firstBy = p;
                }
            }
        }
        if (first != null) {
            String when = getString(R.string.slot_from, first.format(Checker.day()));
            // Checks before the type was stored: known only when the practitioner has one.
            String type = firstBy.lastSlotMotive != null ? firstBy.lastSlotMotive
                    : firstBy.otherMotives.isEmpty() ? firstBy.visitMotiveName : null;
            TextView slot = Ui.slot(this, when);
            if (type != null) {
                // The date in bold, the type of appointment under it.
                android.text.SpannableString text = new android.text.SpannableString(when + "\n" + type);
                text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, when.length(), 0);
                slot.setTypeface(android.graphics.Typeface.DEFAULT);
                slot.setText(text);
            }
            card.addView(slot);
        }
        String status = null;
        if (!alert.enabled) status = getString(R.string.paused);
        else if (alert.isExpired()) status = getString(R.string.expired);
        else if (alert.lastCheck > 0) {
            CharSequence ago = Ui.ago(this, alert.lastCheck);
            status = first == null ? alert.lastResult + " · " + ago : getString(R.string.checked_ago, ago);
        }
        else status = getString(R.string.not_checked_yet);
        boolean active = alert.enabled && !alert.isExpired() && !alert.practitioners.isEmpty();
        if (CheckJobService.running && active) {
            if (alert.id.equals(CheckJobService.currentAlert)) {
                status = getString(R.string.checking_progress, CheckJobService.currentDone, CheckJobService.currentTotal);
            } else if (alert.lastCheck < CheckJobService.runStarted) {
                status = getString(R.string.check_waiting, status);
            }
        }
        TextView details = Ui.hint(this, status);
        if (CheckJobService.running && alert.id.equals(CheckJobService.currentAlert)) details.setTextColor(Ui.BLUE);
        details.setPadding(0, Ui.dp(this, 6), 0, 0);
        LinearLayout bottom = Ui.row(this);
        bottom.addView(details, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        java.util.List<String> one = new java.util.ArrayList<>();
        one.add(alert.id);
        bottom.addView(Ui.danger(this, getString(R.string.delete), v -> confirmDelete(one)));
        card.addView(bottom);
        if (!alert.enabled || alert.isExpired()) card.setAlpha(0.6f);
        return card;
    }

    private void toggleSelected(String id) {
        if (!selection.remove(id)) selection.add(id);
        refresh();
    }

    private void confirmDelete(java.util.List<String> ids) {
        if (ids.isEmpty()) return;
        String message;
        if (ids.size() == 1) {
            Alert alert = store.get(ids.get(0));
            if (alert == null) return;
            message = getString(R.string.delete_alert_confirm, alert.name);
        } else {
            message = getResources().getQuantityString(R.plurals.delete_alerts_confirm, ids.size(), ids.size());
        }
        new AlertDialog.Builder(this)
                .setMessage(message)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    for (String id : ids) store.remove(id);
                    selection.removeAll(ids);
                    refresh();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public void onBackPressed() {
        if (!selection.isEmpty()) {
            selection.clear();
            refresh();
            return;
        }
        super.onBackPressed();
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
        names[0] = getString(R.string.new_alert);
        for (int i = 0; i < alerts.size(); i++) names[i + 1] = alerts.get(i).name;
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.watch_in, practitioner.name))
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
                        Ui.toast(this, getString(R.string.already_in_alert));
                    }
                    open(alert.id);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // endregion
}
