package app.smtgpm.doctolibalerts;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.drawable.GradientDrawable;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Doctolib's search, through the app: a specialty or practitioner picked among Doctolib's
 * suggestions, an address picked among its places, then the results, closest first, to select.
 * Opened from an alert, the selection is added to it; otherwise it starts a new alert.
 */
public final class SearchActivity extends Activity {
    private static final long TYPING_DELAY_MS = 350;

    private final ExecutorService doctolib = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private DoctolibClient client;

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Alert.Store(this);
        alertId = getIntent().getStringExtra(AlertActivity.EXTRA_ID);
        Alert alert = alertId == null ? null : store.get(alertId);
        if (alertId != null && alert == null) {
            finish();
            return;
        }
        setTitle(alert == null ? "Nouvelle alerte" : "Ajouter à « " + alert.name + " »");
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
        what = Ui.field(this, band, "🔍  Spécialité, praticien…", null, InputType.TYPE_CLASS_TEXT);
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
        where = Ui.field(this, whereSection, "📍  Où ? Adresse, ville, code postal", null,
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

        whatStatus = Ui.hint(this, "Tapez au moins 2 lettres puis choisissez une suggestion de Doctolib.");
        root.addView(whatStatus);
        whatSuggestions = suggestions();
        root.addView(whatSuggestions);
        onTyping(what, this::suggestWhat);

        whereBody = Ui.column(this);
        whereBody.setVisibility(View.GONE);
        whereStatus = Ui.hint(this, "Choisissez une adresse proposée par Doctolib.");
        whereBody.addView(whereStatus);
        whereSuggestions = suggestions();
        whereBody.addView(whereSuggestions);
        onTyping(where, this::suggestWhere);
        root.addView(whereBody);

        resultsSection = Ui.column(this);
        resultsSection.setVisibility(View.GONE);
        TextView resultsTitle = Ui.section(this, "Cochez les praticiens à surveiller");
        resultsTitle.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), 0, 0);
        resultsSection.addView(resultsTitle);
        summary = Ui.hint(this, "");
        resultsSection.addView(summary);
        newPatientsOnly = new CheckBox(this);
        newPatientsOnly.setText("Seulement ceux qui acceptent les nouveaux patients");
        newPatientsOnly.setTextColor(Ui.TEXT);
        newPatientsOnly.setOnCheckedChangeListener((b, on) -> showResults());
        newPatientsOnly.setPadding(0, 0, 0, Ui.dp(this, 4));
        resultsSection.addView(newPatientsOnly);
        results = Ui.column(this);
        resultsSection.addView(results);
        more = Ui.secondary(this, "Afficher 20 résultats de plus", v -> loadPage());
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
        row.addView(Ui.small(this, "Changer", change));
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
                if (client == null) client = new DoctolibClient(this);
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
                    status.setText("⚠ " + DoctolibClient.explain(e));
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
            whatStatus.setText("Tapez au moins 2 lettres puis choisissez une suggestion de Doctolib.");
            return;
        }
        whatStatus.setText("Recherche de suggestions…");
        request(whatStatus, client -> DoctolibApi.autocomplete(client, query), list -> {
            whatStatus.setText(list.isEmpty() ? "Aucune suggestion de Doctolib pour « " + query + " »."
                    : "Spécialité : recherche autour d'une adresse. Praticien : ajouté directement.");
            List<View> rows = new ArrayList<>();
            for (DoctolibApi.Suggestion s : list) {
                rows.add(suggestionRow(s.name, s.detail, v -> {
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
        Ui.practitionerFromLink(this, "https://www.doctolib.fr" + s.link, p -> {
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
            whereStatus.setText("Choisissez une adresse proposée par Doctolib.");
            return;
        }
        whereStatus.setText("Recherche de l'adresse…");
        request(whereStatus, client -> DoctolibApi.places(client, query), list -> {
            whereStatus.setText(list.isEmpty() ? "Adresse inconnue de Doctolib." : "Choisissez l'adresse :");
            List<View> rows = new ArrayList<>();
            for (DoctolibApi.Place p : list) rows.add(suggestionRow(p.label, null, v -> choosePlace(p)));
            setSuggestions(whereSuggestions, rows);
        });
    }

    /** Validates the address: Doctolib locates it, then the search starts. */
    private void choosePlace(DoctolibApi.Place chosen) {
        setSuggestions(whereSuggestions, new ArrayList<>());
        whereStatus.setText("Vérification de l'adresse…");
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
        summary.setText("Recherche des praticiens…");
        request(summary, client -> DoctolibApi.search(client, slug, at[0], at[1], page), result -> {
            nextPage = page + 1;
            loaded.addAll(result.results);
            notBookable += result.notBookable;
            more.setVisibility(result.last ? View.GONE : View.VISIBLE);
            more.setEnabled(true);
            summary.setText(String.format(Locale.FRANCE, "%d résultats chez Doctolib, du plus proche au plus loin "
                            + "(%d affichés%s). Appui long : voir la fiche dans Doctolib.", result.total, loaded.size(),
                    notBookable > 0 ? ", " + notBookable + " sans réservation en ligne masqués" : ""));
            showResults();
        });
    }

    // endregion

    // region Results and selection

    private void showResults() {
        results.removeAllViews();
        Alert alert = alertId == null ? null : store.get(alertId);
        int shown = 0;
        for (DoctolibApi.Hcp hcp : loaded) {
            if (newPatientsOnly.isChecked() && Boolean.FALSE.equals(hcp.allowNewPatients)) continue;
            shown++;
            Alert.Practitioner candidate = hcp.toPractitioner();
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
                        ? String.format(Locale.FRANCE, "%.0f m", hcp.distanceMeters)
                        : String.format(Locale.FRANCE, "%.1f km", hcp.distanceMeters / 1000));
            }
            text.append('\n').append(hcp.address != null ? hcp.address + ", " : "").append(hcp.city);
            text.append("\nMotif : ").append(hcp.visitMotiveName);
            if (hcp.allowNewPatients != null) {
                text.append(hcp.allowNewPatients ? "\nNouveaux patients acceptés" : "\nPatients déjà suivis seulement");
            }
            info.addView(Ui.hint(this, text));
            if (already) info.addView(Ui.slot(this, "✓ Déjà dans l'alerte"));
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
                startActivity(Notifier.openInDoctolib(this, hcp.link));
                return true;
            });
            results.addView(card);
        }
        if (shown == 0 && !loaded.isEmpty()) {
            results.addView(Ui.hint(this, "Aucun résultat avec ce filtre parmi ceux chargés."));
        }
        updateAddButton();
    }

    private void updateAddButton() {
        addBar.setVisibility(loaded.isEmpty() ? View.GONE : View.VISIBLE);
        add.setEnabled(!selected.isEmpty());
        String count = selected.size() + (selected.size() > 1 ? " praticiens" : " praticien");
        add.setText(selected.isEmpty() ? "Cochez les praticiens à surveiller"
                : alertId == null ? "Créer l'alerte avec " + count : "Ajouter " + count + " à l'alerte");
    }

    private void addSelection() {
        List<Alert.Practitioner> list = new ArrayList<>();
        for (DoctolibApi.Hcp hcp : selected) list.add(hcp.toPractitioner());
        String city = place == null ? null : place.label.split(",")[place.label.split(",").length > 2 ? 1 : 0].trim();
        save(list, specialty.name + (city == null || city.isEmpty() ? "" : " — " + city));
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
        Ui.toast(this, added == 0 ? "Déjà dans l'alerte"
                : added + (added > 1 ? " praticiens ajoutés" : " praticien ajouté"));
        finish();
    }

    // endregion
}
