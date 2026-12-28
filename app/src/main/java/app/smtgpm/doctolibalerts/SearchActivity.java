package app.smtgpm.doctolibalerts;

import android.content.Context;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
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

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
    private CheckBox noExtraFees;
    private LinearLayout results;
    private Button more;
    /** Doctolib has no more results. */
    private boolean lastPage;
    /** Doctolib's count of results, at any distance. */
    private int total;
    /** Results farther than this are not shown, in km (0: no limit); remembered. */
    private int maxKm;
    private static final int[] MAX_KM = {0, 1, 2, 5, 10, 20, 50};
    private static final int DEFAULT_MAX_KM = 2;
    /** A request of the search fields (suggestions, place, results page) is running. */
    private boolean requestRunning;
    private TextView loading;
    private Button maxDistance;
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
    private static final MotiveCache recentProfiles = new MotiveCache();
    private final Map<String, List<DoctolibApi.Motive>> profiles = new HashMap<>();
    /** Profiles read at the same time: Doctolib's own search page loads its 20 results at once. */
    private static final int PARALLEL_PROFILES = 4;
    /** The types of appointment to watch (motive names); empty: the one Doctolib's search picked. */
    private final Set<String> chosenMotives = new LinkedHashSet<>();
    /** The panel of the types of appointment, as chips to tick, with a filter. */
    private LinearLayout motivePanel;
    private EditText motiveFilter;
    private FlowLayout motiveChips;
    private boolean allMotivesShown;
    private static final int CHIPS_SHOWN = 8;

    /** Slots read at the same time, as for the profiles. */
    private final ExecutorService slotPool = Executors.newFixedThreadPool(PARALLEL_PROFILES);
    /** Weeks of slots read, by profile, motive and first day; kept while the screen is open. */
    private final Map<String, DoctolibApi.Week> weeks = new ConcurrentHashMap<>();
    private final Set<String> weeksLoading = ConcurrentHashMap.newKeySet();
    private final Set<String> weeksFailed = ConcurrentHashMap.newKeySet();
    /** Practitioners whose week is open, with its first day. */
    private final Map<DoctolibApi.Hcp, LocalDate> openWeeks = new HashMap<>();
    /** The slot area of each card shown, filled again as slots come in. */
    private final Map<DoctolibApi.Hcp, LinearLayout> slotAreas = new HashMap<>();
    private boolean slotsRefreshPending;
    private boolean sortBySlot;
    private CheckBox selectAll;
    private Button sortButton;
    /** The results shown, in their order (filters applied). */
    private final List<DoctolibApi.Hcp> shown = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = Alert.Store.getInstance(this);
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
        suggestWhat("");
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
        main.removeCallbacksAndMessages(null);
        slotPool.shutdownNow();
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
            suggestWhat(what.getText().toString().trim());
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
            suggestWhere(where.getText().toString().trim());
        });
        // Part of the search: Doctolib has no distance filter, so farther results are left out
        // here, and their slots and profiles never read.
        maxKm = getSharedPreferences("settings", MODE_PRIVATE).getInt("maxKm", DEFAULT_MAX_KM);
        maxDistance = Ui.small(this, "", v -> chooseMaxDistance());
        maxDistance.setTextColor(0xFFFFFFFF);
        maxDistance.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        whereSection.addView(maxDistance);
        showMaxDistance();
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
        loading = Ui.hint(this, "");
        loading.setTextColor(Ui.BLUE);
        loading.setVisibility(View.GONE);
        resultsSection.addView(loading);
        motiveButton = Ui.secondary(this, "", v -> toggleMotivePanel());
        GradientDrawable border = Ui.rounded(this, 0x00000000, 8);
        border.setStroke(Ui.dp(this, 1), Ui.BLUE);
        motiveFill = new ClipDrawable(Ui.rounded(this, 0xFFB9D9F5, 8), Gravity.START, ClipDrawable.HORIZONTAL);
        motiveButton.setBackground(Ui.ripple(this, new LayerDrawable(new Drawable[]{
                Ui.rounded(this, 0xFFFFFFFF, 8), motiveFill, border}), 8));
        resultsSection.addView(motiveButton);
        motivePanel = Ui.column(this);
        motivePanel.setVisibility(View.GONE);
        motivePanel.addView(Ui.hint(this, getString(R.string.motive_chips_hint)));
        motiveFilter = Ui.field(this, motivePanel, getString(R.string.motive_list_filter), null, InputType.TYPE_CLASS_TEXT);
        motiveFilter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence t, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence t, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable t) {
                buildChips();
            }
        });
        motiveChips = new FlowLayout(this, Ui.dp(this, 6));
        motiveChips.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        motivePanel.addView(motiveChips);
        resultsSection.addView(motivePanel);
        updateMotiveButton();
        newPatientsOnly = new CheckBox(this);
        newPatientsOnly.setText(R.string.new_patients_only);
        newPatientsOnly.setTextColor(Ui.TEXT);
        newPatientsOnly.setOnCheckedChangeListener((b, on) -> showResults());

        newPatientsOnly.setPadding(0, 0, 0, Ui.dp(this, 4));
        resultsSection.addView(newPatientsOnly);
        noExtraFees = new CheckBox(this);
        noExtraFees.setText(R.string.no_extra_fees_only);
        noExtraFees.setTextColor(Ui.TEXT);
        noExtraFees.setOnCheckedChangeListener((b, on) -> showResults());
        noExtraFees.setPadding(0, 0, 0, Ui.dp(this, 4));
        // Sectors are French: Doctolib Germany has none.
        noExtraFees.setVisibility("fr".equals(site) ? View.VISIBLE : View.GONE);
        resultsSection.addView(noExtraFees);
        LinearLayout tools = Ui.row(this);
        selectAll = new CheckBox(this);
        selectAll.setText(R.string.select_all);
        selectAll.setTextColor(Ui.TEXT);
        selectAll.setOnClickListener(v -> selectAllShown(selectAll.isChecked()));
        tools.addView(selectAll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        sortButton = Ui.small(this, "", v -> {
            sortBySlot = !sortBySlot;
            showResults();
        });
        tools.addView(sortButton);
        resultsSection.addView(tools);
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
        requestRunning = true;
        updateLoading();
        doctolib.execute(() -> {
            try {
                T result = call.call(client());
                main.post(() -> {
                    if (id != generation || isFinishing() || isDestroyed()) return;
                    requestRunning = false;
                    updateLoading();
                    done.accept(result);
                });
            } catch (Exception e) {
                Log.w("DoctolibAlerts", "Request failed: " + e.getClass().getSimpleName());
                main.post(() -> {
                    if (id != generation || isFinishing() || isDestroyed()) return;
                    requestRunning = false;
                    updateLoading();
                    status.setText("⚠ " + DoctolibClient.explain(this, e));
                });
            }
        });
    }

    private void suggestWhat(String query) {
        if (specialty != null) return;
        if (query.length() < 2) {
            ++generation;
            requestRunning = false;
            updateLoading();
            List<DoctolibApi.Suggestion> recent = query.isEmpty()
                    ? RecentSearches.read(getSharedPreferences("settings", MODE_PRIVATE)
                            .getString("recentSearches_" + site, "[]")) : new ArrayList<>();
            whatStatus.setText(recent.isEmpty() ? R.string.what_status_initial : R.string.recent_searches);
            showSuggestions(recent, true);
            return;
        }
        whatStatus.setText(R.string.searching_suggestions);
        request(whatStatus, client -> DoctolibApi.autocomplete(client, query), list -> {
            whatStatus.setText(list.isEmpty() ? getString(R.string.no_suggestion, query)
                    : getString(R.string.suggestions_hint));
            showSuggestions(list, false);
        });
    }

    private void showSuggestions(List<DoctolibApi.Suggestion> list, boolean recent) {
        List<View> rows = new ArrayList<>();
        android.content.SharedPreferences prefs = getSharedPreferences("settings", MODE_PRIVATE);
        String key = "recentSearches_" + site;
        for (DoctolibApi.Suggestion s : list) {
            rows.add(suggestionRow((recent ? "🕘 " : "") + s.name, s.slug == null ? s.detail
                    : getString(s.specialty ? R.string.suggestion_specialty : R.string.suggestion_search), v -> {
                prefs.edit().putString(key, RecentSearches.remember(prefs.getString(key, "[]"), s)).apply();
                if (s.slug != null) chooseSpecialty(s);
                else choosePractitioner(s);
            }));
        }
        if (recent && !rows.isEmpty()) {
            rows.add(Ui.small(this, getString(R.string.clear_searches), v -> {
                prefs.edit().remove(key).apply();
                suggestWhat("");
            }));
        }
        setSuggestions(whatSuggestions, rows);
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
            suggestWhere(where.getText().toString().trim());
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
            requestRunning = false;
            updateLoading();
            // The last addresses picked, until the user types one.
            List<View> rows = new ArrayList<>();
            for (DoctolibApi.Place p : recentPlaces()) {
                rows.add(suggestionRow("🕘 " + p.label, null, v -> choosePlace(p)));
            }
            setSuggestions(whereSuggestions, rows);
            whereStatus.setText(rows.isEmpty() ? R.string.where_status_initial : R.string.recent_addresses);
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

    private static final int RECENT_PLACES = 3;

    /** The last addresses picked, most recent first (per Doctolib site, as their ids differ). */
    private List<DoctolibApi.Place> recentPlaces() {
        List<DoctolibApi.Place> list = new ArrayList<>();
        try {
            org.json.JSONArray array = new org.json.JSONArray(getSharedPreferences("settings", MODE_PRIVATE)
                    .getString("recentPlaces_" + site, "[]"));
            for (int i = 0; i < array.length(); i++) {
                org.json.JSONObject o = array.getJSONObject(i);
                DoctolibApi.Place p = new DoctolibApi.Place();
                p.id = o.getString("id");
                p.label = o.getString("label");
                list.add(p);
            }
        } catch (org.json.JSONException ignored) {
            // A damaged list: start again.
        }
        return list;
    }

    private void rememberPlace(DoctolibApi.Place chosen) {
        List<DoctolibApi.Place> list = recentPlaces();
        list.removeIf(p -> p.id.equals(chosen.id));
        list.add(0, chosen);
        org.json.JSONArray array = new org.json.JSONArray();
        try {
            for (int i = 0; i < Math.min(RECENT_PLACES, list.size()); i++) {
                array.put(new org.json.JSONObject().put("id", list.get(i).id).put("label", list.get(i).label));
            }
        } catch (org.json.JSONException e) {
            return;
        }
        getSharedPreferences("settings", MODE_PRIVATE).edit().putString("recentPlaces_" + site, array.toString()).apply();
    }

    /** Validates the address: Doctolib locates it, then the search starts. */
    private void choosePlace(DoctolibApi.Place chosen) {
        setSuggestions(whereSuggestions, new ArrayList<>());
        whereStatus.setText(R.string.checking_address);
        request(whereStatus, client -> DoctolibApi.locate(client, specialty.slug, chosen), latLng -> {
            location = latLng;
            place = chosen;
            rememberPlace(chosen);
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
        lastPage = false;
        chosenMotives.clear();
        openWeeks.clear();
        motivePanel.setVisibility(View.GONE);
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
            lastPage = result.last;
            more.setEnabled(true);
            total = result.total;
            // With types of appointment chosen, the new results are shown once their profiles are read.
            if (chosenMotives.isEmpty() && motivePanel.getVisibility() != View.VISIBLE) showResults();
            else readProfiles(() -> {
                buildChips();
                showResults();
            });
        });
    }

    // endregion

    // region Results and selection

    private void showResults() {
        results.removeAllViews();
        slotAreas.clear();
        shown.clear();
        Alert alert = alertId == null ? null : store.get(alertId);
        boolean byMotive = !chosenMotives.isEmpty();
        int near = 0;
        for (DoctolibApi.Hcp hcp : loaded) {
            if (tooFar(hcp)) continue;
            near++;
            if (byMotive && motivesFor(hcp).isEmpty()) continue;
            if (newPatientsOnly.isChecked() && Boolean.FALSE.equals(newPatients(hcp))) continue;
            if (noExtraFees.isChecked() && !noExtraFees(hcp.sector)) continue;
            shown.add(hcp);
        }
        if (sortBySlot) {
            // Earliest slot first; those without one (or not read yet) after, by distance.
            shown.sort(Comparator.comparing(hcp -> {
                OffsetDateTime first = earliest(hcp).first;
                return first == null ? OffsetDateTime.MAX : first;
            }));
        }
        sortButton.setText(getString(sortBySlot ? R.string.sort_soonest : R.string.sort_distance));
        int selectable = 0;
        int ticked = 0;
        for (DoctolibApi.Hcp hcp : shown) {
            boolean already = isInAlert(alert, hcp);
            if (!already) {
                selectable++;
                if (selected.contains(hcp)) ticked++;
            }
            results.addView(card(hcp, already));
        }
        selectAll.setEnabled(selectable > 0);
        selectAll.setChecked(selectable > 0 && ticked == selectable);
        if (byMotive) {
            TextView offered = Ui.hint(this, getString(R.string.motive_offered, shown.size(), near));
            offered.setPadding(Ui.dp(this, 2), 0, 0, Ui.dp(this, 8));
            results.addView(offered, 0);
        }
        // Results come closest first: past the limit, the next pages are all too far.
        boolean pastLimit = !loaded.isEmpty() && tooFar(loaded.get(loaded.size() - 1));
        more.setVisibility(lastPage || pastLimit ? View.GONE : View.VISIBLE);
        String hidden = notBookable > 0 ? getString(R.string.hidden_not_bookable, notBookable) : "";
        if (maxKm == 0) {
            summary.setText(getString(R.string.results_summary, total, loaded.size(), hidden));
        } else if (lastPage || pastLimit) {
            // Every result within the limit is loaded: the count is exact.
            summary.setText(getString(R.string.results_within, near, maxKm, hidden));
        } else {
            summary.setText(getString(R.string.results_within_more, near, maxKm, hidden));
        }
        if (shown.isEmpty() && !loaded.isEmpty()) {
            results.addView(Ui.hint(this, getString(R.string.no_result_filter)));
        }
        updateAddButton();
    }

    private boolean tooFar(DoctolibApi.Hcp hcp) {
        return maxKm > 0 && !Double.isNaN(hcp.distanceMeters) && hcp.distanceMeters > maxKm * 1000.0;
    }

    private void showMaxDistance() {
        maxDistance.setText(getString(R.string.max_distance,
                maxKm == 0 ? getString(R.string.max_distance_none) : maxKm + " km"));
    }

    private void chooseMaxDistance() {
        String[] names = new String[MAX_KM.length];
        int checked = 0;
        for (int i = 0; i < MAX_KM.length; i++) {
            names[i] = MAX_KM[i] == 0 ? getString(R.string.max_distance_none) : MAX_KM[i] + " km";
            if (MAX_KM[i] == maxKm) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.max_distance_title)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    maxKm = MAX_KM[which];
                    getSharedPreferences("settings", MODE_PRIVATE).edit().putInt("maxKm", maxKm).apply();
                    showMaxDistance();
                    // Ticked practitioners now too far are no longer shown: untick them.
                    selected.removeIf(this::tooFar);
                    // A wider limit brings in practitioners whose profiles are not read yet.
                    if (chosenMotives.isEmpty() && motivePanel.getVisibility() != View.VISIBLE) showResults();
                    else readProfiles(() -> {
                        buildChips();
                        showResults();
                    });
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Whether the practitioner accepts new patients for the chosen types (null: unknown). */
    private Boolean newPatients(DoctolibApi.Hcp hcp) {
        if (chosenMotives.isEmpty()) return hcp.allowNewPatients;
        boolean any = false;
        for (DoctolibApi.Motive m : motivesFor(hcp)) any |= m.newPatients;
        return any;
    }

    private boolean isInAlert(Alert alert, DoctolibApi.Hcp hcp) {
        if (alert == null) return false;
        Alert.Practitioner candidate = toPractitioner(hcp);
        for (Alert.Practitioner p : alert.practitioners) if (p.sameAs(candidate)) return true;
        return false;
    }

    private View card(DoctolibApi.Hcp hcp, boolean already) {
        boolean isSelected = already || selected.contains(hcp);
        LinearLayout card = Ui.card(this);
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14));
        GradientDrawable shape = Ui.rounded(this, 0xFFFFFFFF, 12);
        if (isSelected) shape.setStroke(Ui.dp(this, 2), Ui.BLUE);
        card.setBackground(Ui.ripple(this, shape, 12));
        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.TOP);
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
        // A type can be offered twice under the same name (two agendas): named once.
        Set<String> names = new LinkedHashSet<>();
        for (DoctolibApi.Motive m : slotMotives(hcp)) names.add(key(m));
        text.append('\n').append(getString(R.string.motive, String.join(" / ", names)));
        String sector = sectorName(hcp.sector);
        if (sector != null) text.append('\n').append(sector);
        Boolean newPatients = newPatients(hcp);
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

        LinearLayout slots = Ui.column(this);
        slots.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 8), 0);
        slotAreas.put(hcp, slots);
        fillSlots(slots, hcp);
        card.addView(slots);

        if (!already) {
            card.setOnClickListener(v -> {
                if (selected.contains(hcp)) selected.remove(hcp);
                else selected.add(hcp);
                box.setChecked(selected.contains(hcp));
                if (selected.contains(hcp)) shape.setStroke(Ui.dp(this, 2), Ui.BLUE);
                else shape.setStroke(0, 0);
                syncSelectAll();
                updateAddButton();
            });
        } else {
            card.setAlpha(0.7f);
        }
        card.setOnLongClickListener(v -> {
            startActivity(Notifier.openInDoctolib(this, hcp.site, hcp.link));
            return true;
        });
        return card;
    }

    private void selectAllShown(boolean on) {
        Alert alert = alertId == null ? null : store.get(alertId);
        for (DoctolibApi.Hcp hcp : shown) {
            if (isInAlert(alert, hcp)) continue;
            if (on && !selected.contains(hcp)) selected.add(hcp);
            if (!on) selected.remove(hcp);
        }
        showResults();
    }

    private void syncSelectAll() {
        Alert alert = alertId == null ? null : store.get(alertId);
        int selectable = 0;
        int ticked = 0;
        for (DoctolibApi.Hcp hcp : shown) {
            if (isInAlert(alert, hcp)) continue;
            selectable++;
            if (selected.contains(hcp)) ticked++;
        }
        selectAll.setChecked(selectable > 0 && ticked == selectable);
    }

    private void updateAddButton() {
        addBar.setVisibility(loaded.isEmpty() ? View.GONE : View.VISIBLE);
        add.setEnabled(!selected.isEmpty());
        String count = getResources().getQuantityString(R.plurals.practitioners_count, selected.size(), selected.size());
        add.setText(selected.isEmpty() ? getString(alertId == null ? R.string.tick_to_alert : R.string.tick_to_add)
                : getString(alertId == null ? R.string.create_alert_with : R.string.add_to_alert, count));
    }

    // region Slots

    /** The types of appointment whose slots count: the chosen ones offered, else Doctolib's pick. */
    private List<DoctolibApi.Motive> slotMotives(DoctolibApi.Hcp hcp) {
        if (!chosenMotives.isEmpty()) return motivesFor(hcp);
        List<DoctolibApi.Motive> list = new ArrayList<>();
        if (hcp.visitMotiveId == 0) return list;
        DoctolibApi.Motive m = new DoctolibApi.Motive(hcp.visitMotiveId,
                hcp.visitMotiveName == null ? "" : hcp.visitMotiveName, hcp.telehealth);
        m.agendaIds.addAll(hcp.agendaIds);
        m.practiceIds.add(hcp.practiceId);
        list.add(m);
        return list;
    }

    private static String weekKey(DoctolibApi.Hcp hcp, DoctolibApi.Motive m, LocalDate day) {
        return profileKey(hcp) + "#" + m.id + (m.telehealth ? "v" : "") + "@" + day;
    }

    /** The first slot among the practitioner's types, from this week's reads. */
    private static final class Earliest {
        OffsetDateTime first;
        DoctolibApi.Motive motive;
        boolean pending;
        int failed;
    }

    private Earliest earliest(DoctolibApi.Hcp hcp) {
        Earliest e = new Earliest();
        LocalDate today = LocalDate.now();
        for (DoctolibApi.Motive m : slotMotives(hcp)) {
            String key = weekKey(hcp, m, today);
            DoctolibApi.Week week = weeks.get(key);
            if (week == null) {
                if (weeksFailed.contains(key)) e.failed++;
                else e.pending = true;
                continue;
            }
            if (week.first != null && (e.first == null || week.first.isBefore(e.first))) {
                e.first = week.first;
                e.motive = m;
            }
        }
        return e;
    }

    /** Reads a week of slots in the background, unless read or being read. */
    private void readWeek(DoctolibApi.Hcp hcp, DoctolibApi.Motive m, LocalDate day) {
        String key = weekKey(hcp, m, day);
        if (weeks.containsKey(key) || weeksFailed.contains(key) || !weeksLoading.add(key)) return;
        updateLoading();
        OffsetDateTime from = day.equals(LocalDate.now()) ? OffsetDateTime.now()
                : day.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime();
        slotPool.execute(() -> {
            try {
                if (!isFinishing()) {
                    weeks.put(key, DoctolibApi.week(client(), m.id, m.agendaIds, m.practiceIds, m.telehealth, from));
                }
            } catch (Exception e) {
                Log.w("DoctolibAlerts", "Slots failed: " + e.getClass().getSimpleName());
                weeksFailed.add(key);
            } finally {
                weeksLoading.remove(key);
                main.post(this::slotsChanged);
            }
        });
    }

    /** The bar under the search fields while anything loads, and what loads under the summary. */
    private void updateLoading() {
        int slots = weeksLoading.size();
        boolean busy = requestRunning || readingProfiles || slots > 0;
        progress.setVisibility(busy ? View.VISIBLE : View.INVISIBLE);
        if (loading == null) return;
        if (readingProfiles) loading.setText(R.string.loading_profiles);
        else if (slots > 0) loading.setText(getString(R.string.loading_slots, slots));
        loading.setVisibility(readingProfiles || slots > 0 ? View.VISIBLE : View.GONE);
    }

    /** Contracted at the Sécurité sociale rates, without extra fees: sector 1 and health centres. */
    private static boolean noExtraFees(String sector) {
        return "contracted_1".equals(sector) || "organization_contracted".equals(sector);
    }

    /** The French sector, as patients know it; null when Doctolib does not give it. */
    private String sectorName(String sector) {
        if (sector == null) return null;
        switch (sector) {
            case "contracted_1": return getString(R.string.sector_1);
            case "contracted_2": return getString(R.string.sector_2);
            case "contracted_2_with_optam": return getString(R.string.sector_2_optam);
            case "non_contracted": return getString(R.string.sector_none);
            case "organization_contracted": return getString(R.string.sector_centre);
            default: return null;
        }
    }

    private synchronized DoctolibClient client() {
        if (client == null) client = new DoctolibClient(this, site);
        return client;
    }

    /** New slots came in: the slot areas are filled again (all cards when sorted by slot), once for a burst. */
    private void slotsChanged() {
        if (isFinishing() || isDestroyed()) return;
        updateLoading();
        if (slotsRefreshPending) return;
        slotsRefreshPending = true;
        main.postDelayed(() -> {
            slotsRefreshPending = false;
            if (isFinishing() || isDestroyed()) return;
            if (sortBySlot) {
                showResults();
                return;
            }
            for (Map.Entry<DoctolibApi.Hcp, LinearLayout> e : slotAreas.entrySet()) fillSlots(e.getValue(), e.getKey());
        }, 250);
    }

    private static DateTimeFormatter slotFormat() {
        return DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.getDefault());
    }

    /** The next slot of the card, and its week when open. */
    private void fillSlots(LinearLayout area, DoctolibApi.Hcp hcp) {
        area.removeAllViews();
        List<DoctolibApi.Motive> motives = slotMotives(hcp);
        if (motives.isEmpty()) return;
        LocalDate today = LocalDate.now();
        for (DoctolibApi.Motive m : motives) readWeek(hcp, m, today);
        Earliest e = earliest(hcp);
        if (e.first == null) {
            int text = e.pending ? R.string.slots_loading
                    : e.failed > 0 ? R.string.slots_failed : R.string.slots_none;
            area.addView(Ui.hint(this, getString(text)));
            return;
        }
        LinearLayout row = Ui.row(this);
        String next = getString(R.string.next_slot, e.first.format(slotFormat()));
        Set<String> names = new LinkedHashSet<>();
        for (DoctolibApi.Motive m : motives) names.add(key(m));
        if (names.size() > 1) next += "\n" + key(e.motive);
        TextView label = Ui.slot(this, next);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        labelParams.topMargin = 0;
        row.addView(label, labelParams);
        LocalDate open = openWeeks.get(hcp);
        row.addView(Ui.small(this, getString(open == null ? R.string.week_show : R.string.week_hide), v -> {
            if (openWeeks.containsKey(hcp)) {
                openWeeks.remove(hcp);
            } else {
                // The week of the first slot: this one, or a later one when this one is empty.
                LocalDate firstDay = e.first.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate();
                openWeeks.put(hcp, firstDay.isBefore(today.plusDays(7)) ? today : firstDay);
            }
            fillSlots(area, hcp);
        }));
        area.addView(row);
        if (names.size() > 1) {
            // The other types' first slots, for the record.
            for (DoctolibApi.Motive m : motives) {
                if (key(m).equals(key(e.motive))) continue;
                DoctolibApi.Week w = weeks.get(weekKey(hcp, m, today));
                String when = w == null ? "…" : w.first == null ? getString(R.string.slots_none)
                        : w.first.format(slotFormat());
                area.addView(Ui.hint(this, key(m) + " : " + when));
            }
        }
        if (open != null) area.addView(weekView(hcp, e.motive, open, area));
    }

    /** Seven days from {@code day}, with their times; arrows move by a week. */
    private View weekView(DoctolibApi.Hcp hcp, DoctolibApi.Motive m, LocalDate day, LinearLayout area) {
        LinearLayout box = Ui.column(this);
        box.setPadding(0, Ui.dp(this, 8), 0, 0);
        LocalDate today = LocalDate.now();
        DoctolibApi.Week week = weeks.get(weekKey(hcp, m, day));
        if (week == null) {
            readWeek(hcp, m, day);
            box.addView(Ui.hint(this, getString(weeksFailed.contains(weekKey(hcp, m, day))
                    ? R.string.slots_failed : R.string.slots_loading)));
        } else {
            LinearLayout columns = Ui.row(this);
            columns.setGravity(Gravity.TOP);
            DateTimeFormatter dayName = DateTimeFormatter.ofPattern("EEE", Locale.getDefault());
            DateTimeFormatter dayDate = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault());
            DateTimeFormatter time = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault());
            for (int i = 0; i < 7; i++) {
                LocalDate d = day.plusDays(i);
                LinearLayout column = Ui.column(this);
                column.setGravity(Gravity.CENTER_HORIZONTAL);
                TextView head = Ui.hint(this, d.format(dayName) + "\n" + d.format(dayDate));
                head.setGravity(Gravity.CENTER);
                head.setTextSize(11);
                column.addView(head);
                List<OffsetDateTime> times = new ArrayList<>();
                for (OffsetDateTime t : week.slots) {
                    if (t.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate().equals(d)) times.add(t);
                }
                int max = 5;
                for (int j = 0; j < Math.min(times.size(), max); j++) {
                    TextView t = Ui.text(this, times.get(j).atZoneSameInstant(ZoneId.systemDefault()).format(time));
                    t.setTextSize(12);
                    t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    t.setTextColor(Ui.TEXT);
                    t.setGravity(Gravity.CENTER);
                    t.setBackground(Ui.ripple(this, Ui.rounded(this, Ui.SLOT, 4), 4));
                    t.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
                    t.setOnClickListener(v -> startActivity(Notifier.openInDoctolib(this, hcp.site, hcp.link)));
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    p.topMargin = Ui.dp(this, 4);
                    column.addView(t, p);
                }
                if (times.size() > max) {
                    TextView more = Ui.hint(this, "+" + (times.size() - max));
                    more.setGravity(Gravity.CENTER);
                    column.addView(more);
                }
                if (times.isEmpty()) {
                    TextView none = Ui.hint(this, "—");
                    none.setGravity(Gravity.CENTER);
                    column.addView(none);
                }
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                cp.leftMargin = Ui.dp(this, 2);
                cp.rightMargin = Ui.dp(this, 2);
                columns.addView(column, cp);
            }
            box.addView(columns);
        }
        LinearLayout nav = Ui.row(this);
        Button previous = Ui.small(this, getString(R.string.week_previous), v -> {
            LocalDate back = day.minusDays(7);
            openWeeks.put(hcp, back.isBefore(today) ? today : back);
            fillSlots(area, hcp);
        });
        previous.setEnabled(day.isAfter(today));
        if (!previous.isEnabled()) previous.setAlpha(0.4f);
        nav.addView(previous);
        nav.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        nav.addView(Ui.small(this, getString(R.string.week_next), v -> {
            openWeeks.put(hcp, day.plusDays(7));
            fillSlots(area, hcp);
        }));
        box.addView(nav);
        TextView hint = Ui.hint(this, getString(R.string.week_book_hint));
        hint.setTextSize(12);
        box.addView(hint);
        return box;
    }

    // endregion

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
        boolean open = motivePanel != null && motivePanel.getVisibility() == View.VISIBLE;
        motiveButton.setText(getString(R.string.motive_type, value) + (open ? " ▴" : " ▾"));
    }

    /**
     * Reads the profiles of the loaded results not read yet: Doctolib's search gives one motive
     * per practitioner, the profile gives all those bookable online. One request per distinct profile.
     */
    private void readProfiles(Runnable done) {
        afterProfiles.add(done);
        if (readingProfiles) return;
        Map<String, Map<String, DoctolibApi.ProfileLink>> missing = new LinkedHashMap<>();
        long now = SystemClock.elapsedRealtime();
        for (DoctolibApi.Hcp hcp : loaded) {
            if (tooFar(hcp)) continue;
            String key = profileKey(hcp);
            if (profiles.containsKey(key)) continue;
            List<DoctolibApi.Motive> cached = recentProfiles.get(key, now);
            if (cached != null) {
                profiles.put(key, cached);
                continue;
            }
            DoctolibApi.ProfileLink link = DoctolibApi.profile(hcp.site, hcp.link,
                    hcp.practiceId == 0 ? null : hcp.practiceId);
            if (link != null) missing.computeIfAbsent(link.slug, ignored -> new LinkedHashMap<>()).put(key, link);
        }
        if (missing.isEmpty()) {
            profilesRead();
            return;
        }
        readingProfiles = true;
        updateLoading();
        motiveButton.setEnabled(false);
        more.setEnabled(false);
        showProfileProgress(0, missing.size());
        boolean hasCachedResults = loaded.stream().anyMatch(h -> !tooFar(h) && profiles.containsKey(profileKey(h)));
        doctolib.execute(() -> {
            Map<String, List<DoctolibApi.Motive>> read = new ConcurrentHashMap<>();
            AtomicReference<Exception> failure = new AtomicReference<>();
            AtomicInteger count = new AtomicInteger();
            ExecutorService pool = Executors.newFixedThreadPool(PARALLEL_PROFILES);
            try {
                DoctolibClient c = client();
                missing.forEach((slug, practices) -> {
                    pool.execute(() -> {
                        if (isFinishing() || isDestroyed() || Thread.currentThread().isInterrupted()) return;
                        try {
                            org.json.JSONObject data = DoctolibApi.profileData(c, slug);
                            for (Map.Entry<String, DoctolibApi.ProfileLink> practice : practices.entrySet()) {
                                read.put(practice.getKey(), DoctolibApi.parsePractitioner(data, practice.getValue()).motives);
                            }
                        } catch (Exception e) {
                            Log.w("DoctolibAlerts", "Profile failed: " + e.getClass().getSimpleName());
                            failure.set(e);
                        }
                        int n = count.incrementAndGet();
                        main.post(() -> showProfileProgress(n, missing.size()));
                    });
                });
                pool.shutdown();
                if (!pool.awaitTermination(3, TimeUnit.MINUTES)) {
                    pool.shutdownNow();
                    failure.set(new java.io.IOException("Timeout"));
                }
            } catch (Exception e) {
                failure.compareAndSet(null, e);
                pool.shutdownNow();
            }
            // Every profile failed: Doctolib is not reachable, say so rather than show no motive.
            boolean failed = failure.get() != null && read.isEmpty() && !hasCachedResults;
            Exception error = failure.get();
            main.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                readingProfiles = false;
                updateLoading();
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
                long completed = SystemClock.elapsedRealtime();
                read.forEach((key, motives) -> recentProfiles.put(key, motives, completed));
                profilesRead();
            });
        });
    }

    private static String profileKey(DoctolibApi.Hcp hcp) {
        return hcp.site + "#" + hcp.link + "#" + hcp.practiceId;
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

    /** Opens the chips of the types of appointment (reading the profiles first), or closes them. */
    private void toggleMotivePanel() {
        if (motivePanel.getVisibility() == View.VISIBLE) {
            motivePanel.setVisibility(View.GONE);
            updateMotiveButton();
            return;
        }
        readProfiles(() -> {
            motivePanel.setVisibility(View.VISIBLE);
            buildChips();
            updateMotiveButton();
        });
    }

    /** The types of appointment of the loaded results, most offered first, as chips to tick. */
    private void buildChips() {
        motiveChips.removeAllViews();
        Map<String, Integer> offeredBy = new HashMap<>();
        for (DoctolibApi.Hcp hcp : loaded) {
            if (tooFar(hcp)) continue;
            List<DoctolibApi.Motive> motives = profiles.get(profileKey(hcp));
            if (motives == null) continue;
            Set<String> names = new HashSet<>();
            for (DoctolibApi.Motive m : motives) names.add(key(m));
            for (String n : names) offeredBy.merge(n, 1, Integer::sum);
        }
        if (offeredBy.isEmpty()) {
            motiveChips.addView(Ui.hint(this, getString(R.string.no_motive_found)));
            return;
        }
        List<String> names = new ArrayList<>(offeredBy.keySet());
        names.sort((a, b) -> {
            int byCount = offeredBy.get(b) - offeredBy.get(a);
            return byCount != 0 ? byCount : a.compareToIgnoreCase(b);
        });
        String query = motiveFilter.getText().toString().trim();
        int count = 0;
        int hidden = 0;
        for (String name : names) {
            boolean on = chosenMotives.contains(name);
            if (!on && !DoctolibApi.matches(name, query)) continue;
            if (!on && query.isEmpty() && !allMotivesShown && count >= CHIPS_SHOWN) {
                hidden++;
                continue;
            }
            count++;
            motiveChips.addView(chip(name + " · " + offeredBy.get(name), on, v -> {
                Set<String> next = new LinkedHashSet<>(chosenMotives);
                if (!next.remove(name)) next.add(name);
                applyMotives(next);
            }));
        }
        if (hidden > 0) {
            motiveChips.addView(chip(getString(R.string.motive_show_all, hidden), false, v -> {
                allMotivesShown = true;
                buildChips();
            }));
        }
        if (!chosenMotives.isEmpty()) {
            motiveChips.addView(chip(getString(R.string.clear_all), false, v -> applyMotives(new HashSet<>())));
        }
    }

    private TextView chip(String text, boolean on, View.OnClickListener click) {
        TextView chip = Ui.text(this, (on ? "✓ " : "") + text);
        chip.setTextSize(13);
        chip.setTextColor(on ? 0xFFFFFFFF : Ui.TEXT);
        GradientDrawable shape = Ui.rounded(this, on ? Ui.BLUE : 0xFFFFFFFF, 16);
        if (!on) shape.setStroke(Ui.dp(this, 1), Ui.BORDER);
        chip.setBackground(Ui.ripple(this, shape, 16));
        chip.setPadding(Ui.dp(this, 12), Ui.dp(this, 7), Ui.dp(this, 12), Ui.dp(this, 7));
        chip.setOnClickListener(click);
        return chip;
    }

    private void applyMotives(Set<String> motives) {
        chosenMotives.clear();
        chosenMotives.addAll(motives);
        // Selected practitioners who do not offer them are no longer shown: unselect them.
        if (!chosenMotives.isEmpty()) selected.removeIf(hcp -> motivesFor(hcp).isEmpty());
        updateMotiveButton();
        buildChips();
        showResults();
    }

    // endregion

    private void addSelection() {
        String city = place == null ? null : place.label.split(",")[place.label.split(",").length > 2 ? 1 : 0].trim();
        String name = specialty.name + (city == null || city.isEmpty() ? "" : " — " + city)
                + (chosenMotives.size() == 1 ? " (" + chosenMotives.iterator().next() + ")" : "");
        resolve(new ArrayList<>(selected), 0, new ArrayList<>(), name);
    }

    /** Each practitioner with the chosen types of appointment they offer (all of them), then saves. */
    private void resolve(List<DoctolibApi.Hcp> list, int unused, List<Alert.Practitioner> found, String name) {
        for (DoctolibApi.Hcp hcp : list) found.add(toPractitioner(hcp));
        if (!found.isEmpty()) save(found, name);
    }

    /** The practitioner as watched: every chosen type they offer, else Doctolib's pick. */
    private Alert.Practitioner toPractitioner(DoctolibApi.Hcp hcp) {
        List<DoctolibApi.Motive> motives = motivesFor(hcp);
        Alert.Practitioner p = hcp.toPractitioner();
        if (!motives.isEmpty()) Ui.setMotives(p, motives);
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
