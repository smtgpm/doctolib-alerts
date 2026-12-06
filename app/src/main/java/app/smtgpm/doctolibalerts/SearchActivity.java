package app.smtgpm.doctolibalerts;

import android.content.Context;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Doctolib's search, through the app: a specialty or practitioner picked among Doctolib's
 * suggestions, an address picked among its places, then the results, closest first, to select.
 * Opened from an alert, the selection is added to it; otherwise it starts a new alert.
 */
public final class SearchActivity extends Activity {
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Language.wrap(base));
    }

    private static final long TYPING_DELAY_MS = 350;

    private final ExecutorService doctolib = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private DoctolibClient client;
    /** Country code of the Doctolib site searched, from the settings. */
    private String site;

    private Alert.Store store;
    /** The alert to add to, or null for a new alert. */
    private String alertId;

    private EditText what;
    private TextView whatStatus;
    private LinearLayout whatSuggestions;
    private TextView whatChosen;
    private LinearLayout whereSection;
    private EditText where;
    private TextView whereStatus;
    private LinearLayout whereSuggestions;
    private TextView whereChosen;
    private LinearLayout whereBody;
    private LinearLayout addBar;
    private DoctolibApi.Place place;
    private LinearLayout resultsSection;
    private TextView summary;
    private CheckBox newPatientsOnly;
    private LinearLayout results;
    private Button more;
    private Button add;
    private ProgressBar progress;

    private int generation;
    private DoctolibApi.Suggestion specialty;
    private double[] location;
    private int nextPage;
    private final List<DoctolibApi.Hcp> loaded = new ArrayList<>();
    private final List<DoctolibApi.Hcp> selected = new ArrayList<>();
    private int notBookable;
    private Button motiveButton;
    /** Fills the button from the left while the profiles are read. */
    private ClipDrawable motiveFill;
    private boolean readingProfiles;
    /** What to do once the profiles being read are in. */
    private final List<Runnable> afterProfiles = new ArrayList<>();
    /**
     * Motives bookable online of each profile read, by profile and practice; kept while the
     * screen is open, so a new address does not read the same practitioners again.
     */
    private final Map<String, List<DoctolibApi.Motive>> profiles = new HashMap<>();
    /** Profiles read at the same time: Doctolib's own search page loads its 20 results at once. */
    private static final int PARALLEL_PROFILES = 4;
    /** The types of appointment to watch (motive names); empty: the one Doctolib's search picked. */
    private final Set<String> chosenMotives = new LinkedHashSet<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Alert.Store(this);
        site = Country.current(this);
        alertId = getIntent().getStringExtra(AlertActivity.EXTRA_ID);
        Alert alert = alertId == null ? null : store.get(alertId);
        if (alertId != null && alert == null) {
            finish();
            return;
        }
        setTitle(alert == null ? getString(R.string.new_alert_title) : getString(R.string.add_to_alert_title, alert.name));
        Ui.closeButton(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        buildUi();
        what.requestFocus();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onDestroy() {
        doctolib.execute(() -> {
            if (client != null) client.close();
        });
        doctolib.shutdown();
        super.onDestroy();
    }

    // region UI

    private void buildUi() {
        LinearLayout screen = Ui.column(this);
        screen.setFitsSystemWindows(true);

        // Search fields in a navy band, as on Doctolib's search screen.
        LinearLayout band = Ui.band(this);
        what = Ui.field(this, band, getString(R.string.search_hint), null, InputType.TYPE_CLASS_TEXT);
        whatChosen = chosen(band, v -> {
            specialty = null;
            location = null;
            place = null;
            show(what, whatChosen, true);
            whatStatus.setVisibility(View.VISIBLE);
            showWhere(false);
            resultsSection.setVisibility(View.GONE);
            updateAddButton();
            focus(what);
        });
        whereSection = Ui.column(this);
        whereSection.setVisibility(View.GONE);
        where = Ui.field(this, whereSection, getString(R.string.where_hint), null,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS);
        whereChosen = chosen(whereSection, v -> {
            location = null;
            place = null;
            show(where, whereChosen, true);
            whereBody.setVisibility(View.VISIBLE);
            resultsSection.setVisibility(View.GONE);
            loaded.clear();
            selected.clear();
            updateAddButton();
            focus(where);
        });
        band.addView(whereSection);
        screen.addView(band);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.INVISIBLE);
        screen.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = Ui.column(this);
        int pad = Ui.dp(this, 16);
        root.setPadding(pad, pad / 2, pad, pad);
        scroll.addView(root);
        screen.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        whatStatus = Ui.hint(this, getString(R.string.what_status_initial));
        root.addView(whatStatus);
        whatSuggestions = suggestions();
        root.addView(whatSuggestions);
        onTyping(what, this::suggestWhat);

        whereBody = Ui.column(this);
        whereBody.setVisibility(View.GONE);
        whereStatus = Ui.hint(this, getString(R.string.where_status_initial));
        whereBody.addView(whereStatus);
        whereSuggestions = suggestions();
        whereBody.addView(whereSuggestions);
        onTyping(where, this::suggestWhere);
        root.addView(whereBody);

        resultsSection = Ui.column(this);
        resultsSection.setVisibility(View.GONE);
        TextView resultsTitle = Ui.section(this, getString(R.string.results_title));
        resultsTitle.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), 0, 0);
        resultsSection.addView(resultsTitle);
        summary = Ui.hint(this, "");
        resultsSection.addView(summary);
        motiveButton = Ui.secondary(this, "", v -> readProfiles(this::chooseMotives));
        GradientDrawable border = Ui.rounded(this, 0x00000000, 8);
        border.setStroke(Ui.dp(this, 1), Ui.BLUE);
        motiveFill = new ClipDrawable(Ui.rounded(this, 0xFFB9D9F5, 8), Gravity.START, ClipDrawable.HORIZONTAL);
        motiveButton.setBackground(Ui.ripple(this, new LayerDrawable(new Drawable[]{
                Ui.rounded(this, 0xFFFFFFFF, 8), motiveFill, border}), 8));
        resultsSection.addView(motiveButton);
        updateMotiveButton();
        newPatientsOnly = new CheckBox(this);
        newPatientsOnly.setText(R.string.new_patients_only);
        newPatientsOnly.setTextColor(Ui.TEXT);
        newPatientsOnly.setOnCheckedChangeListener((b, on) -> showResults());
        newPatientsOnly.setPadding(0, 0, 0, Ui.dp(this, 4));
        resultsSection.addView(newPatientsOnly);
        results = Ui.column(this);
        resultsSection.addView(results);
        more = Ui.secondary(this, getString(R.string.more_results), v -> loadPage());
        resultsSection.addView(more);
        root.addView(resultsSection);

        addBar = Ui.column(this);
        addBar.setBackgroundColor(0xFFFFFFFF);
        addBar.setElevation(Ui.dp(this, 8));
        addBar.setPadding(pad, 0, pad, Ui.dp(this, 12));
        add = Ui.button(this, "", v -> addSelection());
        addBar.addView(add);
        screen.addView(addBar);
        updateAddButton();
        setContentView(screen);
    }

    private void showWhere(boolean visible) {
        whereSection.setVisibility(visible ? View.VISIBLE : View.GONE);
        whereBody.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    /** A white card holding suggestion rows; hidden while empty. */
    private LinearLayout suggestions() {
        LinearLayout card = Ui.card(this);
        card.setPadding(0, 0, 0, 0);
        card.setVisibility(View.GONE);
        return card;
    }

    private void setSuggestions(LinearLayout card, List<View> rows) {
        card.removeAllViews();
        for (View row : rows) {
            if (card.getChildCount() > 0) card.addView(Ui.divider(this));
            card.addView(row);
        }
        card.setVisibility(rows.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** The chosen value in a white field, with a link to change it; hidden until something is chosen. */
    private TextView chosen(LinearLayout parent, View.OnClickListener change) {
        LinearLayout row = Ui.row(this);
        row.setBackground(Ui.rounded(this, 0xFFFFFFFF, 8));
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2));
        row.setVisibility(View.GONE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Ui.dp(this, 4);
        params.bottomMargin = Ui.dp(this, 4);
        TextView text = Ui.title(this, "");
        text.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(Ui.small(this, getString(R.string.change), change));
        parent.addView(row, params);
        return text;
    }

    /** Shows the field (to type) or the chosen value. */
    private void show(EditText field, TextView chosen, boolean editing) {
        field.setVisibility(editing ? View.VISIBLE : View.GONE);
        ((View) chosen.getParent()).setVisibility(editing ? View.GONE : View.VISIBLE);
        if (!editing) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
        }
    }

    private void focus(EditText field) {
        field.requestFocus();
        field.post(() -> getSystemService(InputMethodManager.class).showSoftInput(field, 0));
    }

    private void onTyping(EditText field, Consumer<String> search) {
        Runnable[] pending = new Runnable[1];
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (pending[0] != null) main.removeCallbacks(pending[0]);
                String query = s.toString().trim();
                pending[0] = () -> search.accept(query);
                main.postDelayed(pending[0], TYPING_DELAY_MS);
            }
        });
    }

    private View suggestionRow(String name, String detail, View.OnClickListener click) {
        LinearLayout row = Ui.column(this);
        int pad = Ui.dp(this, 14);
        row.setPadding(pad, Ui.dp(this, 12), pad, Ui.dp(this, 12));
        row.addView(Ui.title(this, name));
        if (detail != null && !detail.isEmpty()) {
            TextView d = Ui.hint(this, detail);
            d.setPadding(0, Ui.dp(this, 2), 0, 0);
            row.addView(d);
        }
        row.setBackground(Ui.ripple(this, null, 0));
        row.setClickable(true);
        row.setOnClickListener(click);
        return row;
    }

    // endregion

    // region Doctolib requests

    /**
     * Runs a request on the Doctolib connection. Stale answers (older than the last request) are
     * dropped; errors are shown in {@code status}.
     */
    private <T> void request(TextView status, Ui.DoctolibCall<T> call, Consumer<T> done) {
        int id = ++generation;
        progress.setVisibility(View.VISIBLE);
        doctolib.execute(() -> {
            try {
                if (client == null) client = new DoctolibClient(this, site);
                T result = call.call(client);
                main.post(() -> {
                    if (id != generation || isFinishing()) return;
                    progress.setVisibility(View.INVISIBLE);
                    done.accept(result);
                });
            } catch (Exception e) {
                Log.w("DoctolibAlerts", "Request failed", e);
                main.post(() -> {
                    if (id != generation || isFinishing()) return;
                    progress.setVisibility(View.INVISIBLE);
                    status.setText("⚠ " + DoctolibClient.explain(this, e));
                });
            }
        });
    }

    private void suggestWhat(String query) {
        if (specialty != null) return;
        if (query.length() < 2) {
            ++generation;
            progress.setVisibility(View.INVISIBLE);
            setSuggestions(whatSuggestions, new ArrayList<>());
            whatStatus.setText(R.string.what_status_initial);
            return;
        }
        whatStatus.setText(R.string.searching_suggestions);
        request(whatStatus, client -> DoctolibApi.autocomplete(client, query), list -> {
            whatStatus.setText(list.isEmpty() ? getString(R.string.no_suggestion, query)
                    : getString(R.string.suggestions_hint));
            List<View> rows = new ArrayList<>();
            for (DoctolibApi.Suggestion s : list) {
                rows.add(suggestionRow(s.name, s.slug == null ? s.detail
                        : getString(s.specialty ? R.string.suggestion_specialty : R.string.suggestion_search), v -> {
                    if (s.slug != null) chooseSpecialty(s);
                    else choosePractitioner(s);
                }));
            }
            setSuggestions(whatSuggestions, rows);
        });
    }

    private void chooseSpecialty(DoctolibApi.Suggestion s) {
        specialty = s;
        setSuggestions(whatSuggestions, new ArrayList<>());
        whatStatus.setVisibility(View.GONE);
        whatChosen.setText(s.name);
        show(what, whatChosen, false);
        showWhere(true);
        if (location == null) {
            show(where, whereChosen, true);
            focus(where);
        } else {
            startSearch();
        }
    }

    /** A single practitioner or practice suggested: pick its visit motive and add it. */
    private void choosePractitioner(DoctolibApi.Suggestion s) {
        Ui.practitionerFromLink(this, Country.origin(site) + s.link, p -> {
            List<Alert.Practitioner> list = new ArrayList<>();
            list.add(p);
            save(list, p.name);
        });
    }

    private void suggestWhere(String query) {
        if (location != null) return;
        if (query.length() < 3) {
            ++generation;
            progress.setVisibility(View.INVISIBLE);
            setSuggestions(whereSuggestions, new ArrayList<>());
            whereStatus.setText(R.string.where_status_initial);
            return;
        }
        whereStatus.setText(R.string.searching_address);
        request(whereStatus, client -> DoctolibApi.places(client, query), list -> {
            whereStatus.setText(list.isEmpty() ? R.string.unknown_address : R.string.pick_address);
            List<View> rows = new ArrayList<>();
            for (DoctolibApi.Place p : list) rows.add(suggestionRow(p.label, null, v -> choosePlace(p)));
            setSuggestions(whereSuggestions, rows);
        });
    }

    /** Validates the address: Doctolib locates it, then the search starts. */
    private void choosePlace(DoctolibApi.Place chosen) {
        setSuggestions(whereSuggestions, new ArrayList<>());
        whereStatus.setText(R.string.checking_address);
        request(whereStatus, client -> DoctolibApi.locate(client, specialty.slug, chosen), latLng -> {
            location = latLng;
            place = chosen;
            whereStatus.setText("");
            whereBody.setVisibility(View.GONE);
            whereChosen.setText(chosen.label);
            show(where, whereChosen, false);
            startSearch();
        });
    }

    private void startSearch() {
        loaded.clear();
        selected.clear();
        notBookable = 0;
        nextPage = 0;
        chosenMotives.clear();
        updateMotiveButton();
        results.removeAllViews();
        resultsSection.setVisibility(View.VISIBLE);
        updateAddButton();
        loadPage();
    }

    private void loadPage() {
        String slug = specialty.slug;
        double[] at = location;
        int page = nextPage;
        more.setEnabled(false);
        summary.setText(R.string.searching_practitioners);
        request(summary, client -> DoctolibApi.search(client, slug, at[0], at[1], page), result -> {
            nextPage = page + 1;
            loaded.addAll(result.results);
            notBookable += result.notBookable;
            more.setVisibility(result.last ? View.GONE : View.VISIBLE);
            more.setEnabled(true);
            summary.setText(getString(R.string.results_summary, result.total, loaded.size(),
                    notBookable > 0 ? getString(R.string.hidden_not_bookable, notBookable) : ""));
            // With types of appointment chosen, the new results are shown once their profiles are read.
            if (chosenMotives.isEmpty()) showResults();
            else readProfiles(this::showResults);
        });
    }

    // endregion

    // region Results and selection

    private void showResults() {
        results.removeAllViews();
        Alert alert = alertId == null ? null : store.get(alertId);
        int shown = 0;
        boolean byMotive = !chosenMotives.isEmpty();
        for (DoctolibApi.Hcp hcp : loaded) {
            List<DoctolibApi.Motive> motives = motivesFor(hcp);
            Boolean newPatients = hcp.allowNewPatients;
            if (byMotive) {
                if (motives.isEmpty()) continue;
                newPatients = false;
                for (DoctolibApi.Motive m : motives) newPatients |= m.newPatients;
            }
            if (newPatientsOnly.isChecked() && Boolean.FALSE.equals(newPatients)) continue;
            shown++;
            Alert.Practitioner candidate = motives.isEmpty() ? hcp.toPractitioner() : withMotive(hcp, motives.get(0));
            boolean already = false;
            if (alert != null) for (Alert.Practitioner p : alert.practitioners) already |= p.sameAs(candidate);

            boolean isSelected = already || selected.contains(hcp);
            LinearLayout card = Ui.card(this);
            card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14));
            GradientDrawable shape = Ui.rounded(this, 0xFFFFFFFF, 12);
            if (isSelected) shape.setStroke(Ui.dp(this, 2), Ui.BLUE);
            card.setBackground(Ui.ripple(this, shape, 12));
            LinearLayout top = Ui.row(this);
            top.setGravity(android.view.Gravity.TOP);
            top.addView(Ui.avatar(this, hcp.name));
            LinearLayout info = Ui.column(this);
            TextView name = Ui.title(this, hcp.name);
            name.setTextColor(Ui.BLUE);
            info.addView(name);
            StringBuilder text = new StringBuilder(hcp.speciality);
            if (!Double.isNaN(hcp.distanceMeters)) {
                text.append(" · ").append(hcp.distanceMeters < 1000
                        ? String.format(Locale.getDefault(), "%.0f m", hcp.distanceMeters)
                        : String.format(Locale.getDefault(), "%.1f km", hcp.distanceMeters / 1000));
            }
            text.append('\n').append(hcp.address != null ? hcp.address + ", " : "").append(hcp.city);
            if (byMotive) {
                List<String> names = new ArrayList<>();
                for (DoctolibApi.Motive m : motives) names.add(key(m));
                text.append('\n').append(getString(R.string.motive, String.join(" / ", names)));
            } else {
                text.append('\n').append(getString(R.string.motive, hcp.visitMotiveName));
            }
            if (newPatients != null) {
                text.append('\n').append(getString(newPatients ? R.string.new_patients_accepted : R.string.existing_patients_only));
            }
            info.addView(Ui.hint(this, text));
            if (already) info.addView(Ui.slot(this, getString(R.string.already_in_alert_mark)));
            top.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            CheckBox box = new CheckBox(this);
            box.setChecked(isSelected);
            box.setEnabled(!already);
            box.setClickable(false);
            top.addView(box);
            card.addView(top);
            if (!already) {
                card.setOnClickListener(v -> {
                    if (selected.contains(hcp)) selected.remove(hcp);
                    else selected.add(hcp);
                    box.setChecked(selected.contains(hcp));
                    if (selected.contains(hcp)) shape.setStroke(Ui.dp(this, 2), Ui.BLUE);
                    else shape.setStroke(0, 0);
                    updateAddButton();
                });
            } else {
                card.setAlpha(0.7f);
            }
            card.setOnLongClickListener(v -> {
                startActivity(Notifier.openInDoctolib(this, hcp.site, hcp.link));
                return true;
            });
            results.addView(card);
        }
        if (byMotive) {
            TextView offered = Ui.hint(this, getString(R.string.motive_offered, shown, loaded.size()));
            offered.setPadding(Ui.dp(this, 2), 0, 0, Ui.dp(this, 8));
            results.addView(offered, 0);
        }
        if (shown == 0 && !loaded.isEmpty()) {
            results.addView(Ui.hint(this, getString(R.string.no_result_filter)));
        }
        updateAddButton();
    }

    private void updateAddButton() {
        addBar.setVisibility(loaded.isEmpty() ? View.GONE : View.VISIBLE);
        add.setEnabled(!selected.isEmpty());
        String count = getResources().getQuantityString(R.plurals.practitioners_count, selected.size(), selected.size());
        add.setText(selected.isEmpty() ? getString(R.string.results_title)
                : getString(alertId == null ? R.string.create_alert_with : R.string.add_to_alert, count));
    }

    // region Types of appointment

    /** A motive's name as listed, "(video)" added for video visits. */
    private String key(DoctolibApi.Motive m) {
        return m.telehealth ? getString(R.string.motive_video, m.name) : m.name;
    }

    /** The chosen types of appointment the practitioner offers (none read yet: empty). */
    private List<DoctolibApi.Motive> motivesFor(DoctolibApi.Hcp hcp) {
        List<DoctolibApi.Motive> list = new ArrayList<>();
        List<DoctolibApi.Motive> all = profiles.get(profileKey(hcp));
        if (all == null || chosenMotives.isEmpty()) return list;
        for (DoctolibApi.Motive m : all) if (chosenMotives.contains(key(m))) list.add(m);
        return list;
    }

    private void updateMotiveButton() {
        String value;
        if (chosenMotives.isEmpty()) value = getString(R.string.motive_type_any);
        else if (chosenMotives.size() == 1) value = chosenMotives.iterator().next();
        else value = getString(R.string.motive_types_count, chosenMotives.size());
        motiveButton.setText(getString(R.string.motive_type, value) + " ▾");
    }

    /**
     * Reads the profiles of the loaded results not read yet: Doctolib's search gives one motive
     * per practitioner, the profile gives all those bookable online. One request per result.
     */
    private void readProfiles(Runnable done) {
        afterProfiles.add(done);
        if (readingProfiles) return;
        List<DoctolibApi.Hcp> missing = new ArrayList<>();
        for (DoctolibApi.Hcp hcp : loaded) if (!profiles.containsKey(profileKey(hcp))) missing.add(hcp);
        if (missing.isEmpty()) {
            profilesRead();
            return;
        }
        readingProfiles = true;
        motiveButton.setEnabled(false);
        more.setEnabled(false);
        showProfileProgress(0, missing.size());
        doctolib.execute(() -> {
            Map<String, List<DoctolibApi.Motive>> read = new ConcurrentHashMap<>();
            AtomicReference<Exception> failure = new AtomicReference<>();
            AtomicInteger count = new AtomicInteger();
            ExecutorService pool = Executors.newFixedThreadPool(PARALLEL_PROFILES);
            try {
                if (client == null) client = new DoctolibClient(this, site);
                DoctolibClient c = client;
                for (DoctolibApi.Hcp hcp : missing) {
                    pool.execute(() -> {
                        List<DoctolibApi.Motive> motives = new ArrayList<>();
                        try {
                            if (!isFinishing()) {
                                DoctolibApi.ProfileLink link = DoctolibApi.profile(hcp.site, hcp.link, hcp.practiceId == 0 ? null : hcp.practiceId);
                                if (link != null) motives = DoctolibApi.practitioner(c, link).motives;
                            }
                        } catch (Exception e) {
                            Log.w("DoctolibAlerts", "Profile of " + hcp.name + " failed: " + e.getMessage());
                            failure.set(e);
                        }
                        read.put(profileKey(hcp), motives);
                        int n = count.incrementAndGet();
                        main.post(() -> showProfileProgress(n, missing.size()));
                    });
                }
                pool.shutdown();
                pool.awaitTermination(3, TimeUnit.MINUTES);
            } catch (Exception e) {
                failure.compareAndSet(null, e);
                pool.shutdownNow();
            }
            // Every profile failed: Doctolib is not reachable, say so rather than show no motive.
            boolean failed = failure.get() != null && read.values().stream().allMatch(List::isEmpty);
            Exception error = failure.get();
            main.post(() -> {
                if (isFinishing()) return;
                readingProfiles = false;
                motiveFill.setLevel(0);
                motiveButton.setEnabled(true);
                more.setEnabled(true);
                updateMotiveButton();
                if (failed) {
                    afterProfiles.clear();
                    Ui.toast(this, DoctolibClient.explain(this, error));
                    return;
                }
                profiles.putAll(read);
                profilesRead();
            });
        });
    }

    private static String profileKey(DoctolibApi.Hcp hcp) {
        return hcp.link + "#" + hcp.practiceId;
    }

    private void profilesRead() {
        List<Runnable> waiting = new ArrayList<>(afterProfiles);
        afterProfiles.clear();
        for (Runnable r : waiting) r.run();
    }

    private void showProfileProgress(int done, int total) {
        motiveButton.setText(getString(R.string.reading_profiles, done, total));
        motiveFill.setLevel(total == 0 ? 0 : 10000 * done / total);
    }

    /** All the types of appointment of the loaded results, most offered first, to tick. */
    private void chooseMotives() {
        Map<String, Integer> offeredBy = new HashMap<>();
        for (DoctolibApi.Hcp hcp : loaded) {
            List<DoctolibApi.Motive> motives = profiles.get(profileKey(hcp));
            if (motives == null) continue;
            Set<String> names = new HashSet<>();
            for (DoctolibApi.Motive m : motives) names.add(key(m));
            for (String n : names) offeredBy.merge(n, 1, Integer::sum);
        }
        if (offeredBy.isEmpty()) {
            Ui.toast(this, getString(R.string.no_motive_found));
            return;
        }
        List<String> names = new ArrayList<>(offeredBy.keySet());
        names.sort((a, b) -> {
            int byCount = offeredBy.get(b) - offeredBy.get(a);
            return byCount != 0 ? byCount : a.compareToIgnoreCase(b);
        });
        Set<String> ticked = new LinkedHashSet<>(chosenMotives);

        LinearLayout layout = Ui.dialogLayout(this);
        layout.addView(Ui.hint(this, getString(R.string.motive_list_hint, loaded.size())));
        EditText filter = Ui.field(this, layout, getString(R.string.motive_list_filter), null, InputType.TYPE_CLASS_TEXT);
        List<CheckBox> boxes = new ArrayList<>();
        for (String name : names) {
            CheckBox box = new CheckBox(this);
            box.setText(name + " (" + offeredBy.get(name) + ")");
            box.setTextColor(Ui.TEXT);
            box.setTag(name);
            box.setChecked(ticked.contains(name));
            box.setOnCheckedChangeListener((b, on) -> {
                if (on) ticked.add(name);
                else ticked.remove(name);
            });
            boxes.add(box);
            layout.addView(box);
        }
        filter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence t, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence t, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable t) {
                String query = t.toString().trim();
                for (CheckBox box : boxes) {
                    box.setVisibility(DoctolibApi.matches((String) box.getTag(), query) ? View.VISIBLE : View.GONE);
                }
            }
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        new AlertDialog.Builder(this)
                .setTitle(R.string.motive_list_title)
                .setView(scroll)
                .setPositiveButton(R.string.apply, (d, w) -> applyMotives(ticked))
                .setNeutralButton(R.string.clear_all, (d, w) -> applyMotives(new HashSet<>()))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void applyMotives(Set<String> motives) {
        chosenMotives.clear();
        chosenMotives.addAll(motives);
        // Selected practitioners who do not offer them are no longer shown: unselect them.
        if (!chosenMotives.isEmpty()) selected.removeIf(hcp -> motivesFor(hcp).isEmpty());
        updateMotiveButton();
        showResults();
    }

    // endregion

    private void addSelection() {
        String city = place == null ? null : place.label.split(",")[place.label.split(",").length > 2 ? 1 : 0].trim();
        String name = specialty.name + (city == null || city.isEmpty() ? "" : " — " + city)
                + (chosenMotives.size() == 1 ? " (" + chosenMotives.iterator().next() + ")" : "");
        resolve(new ArrayList<>(selected), 0, new ArrayList<>(), name);
    }

    /** Each practitioner with the chosen type of appointment, asking when they offer several; then saves. */
    private void resolve(List<DoctolibApi.Hcp> list, int i, List<Alert.Practitioner> found, String name) {
        if (isFinishing()) return;
        if (i == list.size()) {
            if (!found.isEmpty()) save(found, name);
            return;
        }
        DoctolibApi.Hcp hcp = list.get(i);
        Runnable next = () -> resolve(list, i + 1, found, name);
        List<DoctolibApi.Motive> motives = motivesFor(hcp);
        if (motives.isEmpty()) {
            found.add(hcp.toPractitioner());
            next.run();
        } else if (motives.size() == 1) {
            found.add(withMotive(hcp, motives.get(0)));
            next.run();
        } else {
            Ui.pickMotive(this, getString(R.string.motive_title, hcp.name), motives, 0, motive -> {
                found.add(withMotive(hcp, motive));
                next.run();
            }, next);
        }
    }

    private static Alert.Practitioner withMotive(DoctolibApi.Hcp hcp, DoctolibApi.Motive motive) {
        Alert.Practitioner p = hcp.toPractitioner();
        Ui.setMotive(p, motive);
        return p;
    }

    /** Adds the practitioners to the alert, or creates one with them (asking its name and period). */
    private void save(List<Alert.Practitioner> practitioners, String suggestedName) {
        if (alertId == null) {
            Alert alert = new Alert();
            alert.name = suggestedName;
            alert.practitioners.addAll(practitioners);
            Ui.editAlert(this, alert, true, () -> {
                store.put(alert);
                CheckJobService.runNow(this);
                startActivity(new Intent(this, AlertActivity.class).putExtra(AlertActivity.EXTRA_ID, alert.id));
                finish();
            });
            return;
        }
        Alert alert = store.get(alertId);
        if (alert == null) {
            finish();
            return;
        }
        int added = 0;
        for (Alert.Practitioner p : practitioners) if (AlertActivity.add(alert, p)) added++;
        store.put(alert);
        CheckJobService.runNow(this);
        Ui.toast(this, added == 0 ? getString(R.string.already_in_alert)
                : getResources().getQuantityString(R.plurals.practitioners_added, added, added));
        finish();
    }

    // endregion
}
