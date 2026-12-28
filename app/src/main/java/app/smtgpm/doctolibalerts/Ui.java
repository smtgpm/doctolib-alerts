package app.smtgpm.doctolibalerts;

import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Small helpers for the programmatic layouts, and dialogs shared by the screens. */
final class Ui {
    private static final ExecutorService BACKGROUND = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Ui() {
    }

    // Colours close to Doctolib's.
    static final int NAVY = 0xFF00264C;
    static final int BLUE = 0xFF107ACA;
    static final int TEXT = 0xFF00264C;
    static final int SECONDARY = 0xFF4F6175;
    static final int BORDER = 0xFFD5DEE8;
    static final int SLOT = 0xFFDCEBFA;
    static final int DANGER = 0xFFC2283A;
    private static final int DISABLED = 0xFFB9C6D3;

    static int dp(Activity a, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, a.getResources().getDisplayMetrics());
    }

    static LinearLayout column(Activity a) {
        LinearLayout layout = new LinearLayout(a);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout row(Activity a) {
        LinearLayout layout = new LinearLayout(a);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static GradientDrawable rounded(Activity a, int color, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(a, radiusDp));
        return shape;
    }

    /** A pressed effect over {@code content}, or over nothing for flat buttons. */
    static RippleDrawable ripple(Activity a, Drawable content, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x22107ACA), content, rounded(a, 0xFFFFFFFF, radiusDp));
    }

    private static Button baseButton(Activity a, String text, View.OnClickListener listener) {
        Button button = new Button(a);
        button.setText(text);
        button.setAllCaps(false);
        button.setStateListAnimator(null);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setTextSize(15);
        button.setOnClickListener(listener);
        return button;
    }

    /** The main action of a screen: filled blue, full width. */
    static Button button(Activity a, String text, View.OnClickListener listener) {
        Button button = baseButton(a, text, listener);
        GradientDrawable shape = rounded(a, BLUE, 8);
        shape.setColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}}, new int[]{DISABLED, BLUE}));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null));
        button.setTextColor(0xFFFFFFFF);
        button.setMinHeight(dp(a, 48));
        button.setLayoutParams(fullWidth(a, 12));
        return button;
    }

    /** A secondary action: white with a blue outline, full width. */
    static Button secondary(Activity a, String text, View.OnClickListener listener) {
        Button button = baseButton(a, text, listener);
        GradientDrawable shape = rounded(a, 0xFFFFFFFF, 8);
        shape.setStroke(dp(a, 1), BLUE);
        button.setBackground(ripple(a, shape, 8));
        button.setTextColor(BLUE);
        button.setMinHeight(dp(a, 48));
        button.setLayoutParams(fullWidth(a, 12));
        return button;
    }

    /** A text-only action, like Doctolib's blue links. */
    static Button small(Activity a, String text, View.OnClickListener listener) {
        Button button = baseButton(a, text, listener);
        button.setTextSize(14);
        button.setTextColor(BLUE);
        button.setBackground(ripple(a, null, 8));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(a, 40));
        button.setMinimumHeight(dp(a, 40));
        button.setPadding(dp(a, 10), 0, dp(a, 10), 0);
        return button;
    }

    static Button danger(Activity a, String text, View.OnClickListener listener) {
        Button button = small(a, text, listener);
        button.setTextColor(DANGER);
        return button;
    }

    private static LinearLayout.LayoutParams fullWidth(Activity a, int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(a, topMarginDp);
        return params;
    }

    static TextView text(Activity a, CharSequence text) {
        TextView view = new TextView(a);
        view.setText(text);
        view.setTextColor(TEXT);
        view.setTextSize(15);
        return view;
    }

    /** Secondary text: hints, statuses, summaries. */
    static TextView hint(Activity a, CharSequence text) {
        TextView view = text(a, text);
        view.setTextSize(13);
        view.setTextColor(SECONDARY);
        view.setPadding(0, dp(a, 2), 0, dp(a, 4));
        return view;
    }

    static TextView title(Activity a, CharSequence text) {
        TextView view = text(a, text);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextSize(16);
        return view;
    }

    /** A section title between cards. */
    static TextView section(Activity a, CharSequence text) {
        TextView view = title(a, text);
        view.setTextSize(18);
        view.setPadding(dp(a, 2), dp(a, 20), 0, dp(a, 8));
        return view;
    }

    /** A free slot, styled like Doctolib's slot buttons. */
    /** "5 minutes ago", in lower case to follow a word ("Checked 5 minutes ago"); "just now" under a minute. */
    static String ago(Context c, long time) {
        if (System.currentTimeMillis() - time < android.text.format.DateUtils.MINUTE_IN_MILLIS) {
            return c.getString(R.string.just_now);
        }
        String s = android.text.format.DateUtils.getRelativeTimeSpanString(time).toString();
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    static TextView slot(Activity a, CharSequence text) {
        TextView view = text(a, text);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextSize(14);
        view.setBackground(rounded(a, SLOT, 6));
        view.setPadding(dp(a, 10), dp(a, 6), dp(a, 10), dp(a, 6));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(a, 8);
        view.setLayoutParams(params);
        return view;
    }

    /** A round placeholder with the practitioner's initials, where Doctolib shows a photo. */
    static TextView avatar(Activity a, String name) {
        StringBuilder initials = new StringBuilder();
        for (String word : (name == null ? "" : name).split("[\\s-]+")) {
            if (word.isEmpty() || word.endsWith(".") || word.equalsIgnoreCase("Dr") || word.equalsIgnoreCase("Pr")) continue;
            if (initials.length() < 2) initials.append(Character.toUpperCase(word.charAt(0)));
        }
        TextView view = text(a, initials.length() == 0 ? "?" : initials);
        view.setGravity(Gravity.CENTER);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextSize(15);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(SLOT);
        view.setBackground(circle);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44));
        params.rightMargin = dp(a, 12);
        params.gravity = Gravity.TOP;
        view.setLayoutParams(params);
        return view;
    }

    /** A white rounded card, with space below it. */
    static LinearLayout card(Activity a) {
        LinearLayout card = column(a);
        card.setBackground(rounded(a, 0xFFFFFFFF, 12));
        card.setElevation(dp(a, 1));
        int pad = dp(a, 16);
        card.setPadding(pad, dp(a, 12), pad, dp(a, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(a, 12);
        card.setLayoutParams(params);
        return card;
    }

    /** A pale yellow banner for what needs the user's attention. */
    static LinearLayout banner(Activity a) {
        LinearLayout banner = row(a);
        banner.setBackground(rounded(a, 0xFFFFF4DB, 12));
        int pad = dp(a, 12);
        banner.setPadding(pad + dp(a, 4), pad, dp(a, 4), pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(a, 12);
        banner.setLayoutParams(params);
        return banner;
    }

    /** The navy band under the action bar, as on Doctolib's search screens. */
    static LinearLayout band(Activity a) {
        LinearLayout band = column(a);
        band.setBackgroundColor(NAVY);
        int pad = dp(a, 16);
        band.setPadding(pad, dp(a, 4), pad, pad);
        ActionBar bar = a.getActionBar();
        if (bar != null) bar.setElevation(0);
        return band;
    }

    /** A switch in Doctolib's blue (some ROMs force their own colour). */
    static Switch toggle(Activity a) {
        Switch toggle = new Switch(a);
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new ColorStateList(states, new int[]{BLUE, 0xFFFFFFFF}));
        toggle.setTrackTintList(new ColorStateList(states, new int[]{0x88107ACA, 0xFFB9C6D3}));
        return toggle;
    }

    static View divider(Activity a) {
        View line = new View(a);
        line.setBackgroundColor(BORDER);
        line.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1) / 2)));
        return line;
    }

    /** A back arrow in the action bar; the activity finishes on android.R.id.home. */
    static void backButton(Activity a) {
        ActionBar bar = a.getActionBar();
        if (bar != null) bar.setDisplayHomeAsUpEnabled(true);
    }

    /** A cross in the action bar, for screens that are left without saving. */
    static void closeButton(Activity a) {
        ActionBar bar = a.getActionBar();
        if (bar == null) return;
        bar.setDisplayHomeAsUpEnabled(true);
        Drawable cross = a.getDrawable(android.R.drawable.ic_menu_close_clear_cancel).mutate();
        cross.setTint(0xFFFFFFFF);
        bar.setHomeAsUpIndicator(cross);
        bar.setHomeActionContentDescription(R.string.close);
    }

    /** A text field with a rounded white background, like Doctolib's search fields. */
    static EditText input(Activity a, String hint, int inputType) {
        EditText edit = new EditText(a);
        edit.setHint(hint);
        edit.setInputType(inputType);
        edit.setSingleLine(true);
        edit.setTextColor(TEXT);
        edit.setHintTextColor(0xFF7A8A9C);
        edit.setTextSize(16);
        GradientDrawable shape = rounded(a, 0xFFFFFFFF, 8);
        shape.setStroke(dp(a, 1), BORDER);
        edit.setBackground(shape);
        edit.setPadding(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));
        return edit;
    }

    static EditText field(Activity a, LinearLayout parent, String hint, String value, int inputType) {
        EditText edit = input(a, hint, inputType);
        if (value != null) edit.setText(value);
        edit.setSelectAllOnFocus(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(a, 4);
        params.bottomMargin = dp(a, 4);
        parent.addView(edit, params);
        return edit;
    }

    static LinearLayout dialogLayout(Activity a) {
        LinearLayout layout = column(a);
        layout.setPadding(dp(a, 20), dp(a, 8), dp(a, 20), 0);
        return layout;
    }

    static void toast(Activity a, String text) {
        Toast.makeText(a, text, Toast.LENGTH_LONG).show();
    }

    /** Runs {@code work} with a Doctolib client off the main thread, then {@code done} on it. */
    static <T> void withDoctolib(Activity a, String site, DoctolibCall<T> work, Consumer<T> done) {
        BACKGROUND.execute(() -> {
            try (DoctolibClient client = new DoctolibClient(a, site)) {
                T result = work.call(client);
                MAIN.post(() -> {
                    if (!a.isFinishing()) done.accept(result);
                });
            } catch (Exception e) {
                android.util.Log.w("DoctolibAlerts", "Request failed: " + e.getClass().getSimpleName());
                MAIN.post(() -> {
                    if (!a.isFinishing()) toast(a, DoctolibClient.explain(a, e));
                });
            }
        });
    }

    interface DoctolibCall<T> {
        T call(DoctolibClient client) throws Exception;
    }

    // region Practitioner from a profile link

    /**
     * Reads the profile behind a Doctolib link through the app, lets the user pick the visit
     * motive and hands over the practitioner to watch.
     */
    static void practitionerFromLink(Activity a, String text, Consumer<Alert.Practitioner> done) {
        DoctolibApi.ProfileLink link = DoctolibApi.parseLink(text);
        if (link == null) {
            toast(a, a.getString(R.string.no_profile_link));
            return;
        }
        Toast.makeText(a, R.string.reading_profile, Toast.LENGTH_SHORT).show();
        withDoctolib(a, link.site, client -> DoctolibApi.practitioner(client, link),
                practitioner -> chooseMotive(a, link, practitioner, done));
    }

    private static void chooseMotive(Activity a, DoctolibApi.ProfileLink link,
                                     DoctolibApi.Practitioner practitioner, Consumer<Alert.Practitioner> done) {
        if (practitioner.motives.isEmpty()) {
            new AlertDialog.Builder(a).setTitle(practitioner.name)
                    .setMessage(R.string.no_bookable_motive)
                    .setPositiveButton(R.string.ok, null).show();
            return;
        }
        pickMotive(a, a.getString(R.string.motive_title, practitioner.name), practitioner.motives, 0, motive -> {
            Alert.Practitioner p = new Alert.Practitioner();
            p.site = link.site;
            p.name = practitioner.name;
            p.detail = practitioner.subtitle;
            p.link = link.path;
            setMotive(p, motive);
            done.accept(p);
        }, null);
    }

    /** Watches another visit motive of the practitioner; the last check is forgotten. */
    static void setMotive(Alert.Practitioner p, DoctolibApi.Motive motive) {
        p.visitMotiveId = motive.id;
        p.visitMotiveName = motive.name;
        p.agendaIds = new ArrayList<>(motive.agendaIds);
        p.practiceIds = new ArrayList<>(motive.practiceIds);
        p.telehealth = motive.telehealth;
        p.otherMotives = new ArrayList<>();
        p.lastCheck = 0;
        p.lastSlot = null;
        p.lastError = null;
    }

    /** Watches several visit motives of the practitioner, the first in the main fields. */
    static void setMotives(Alert.Practitioner p, List<DoctolibApi.Motive> motives) {
        setMotive(p, motives.get(0));
        for (int i = 1; i < motives.size(); i++) {
            DoctolibApi.Motive m = motives.get(i);
            Alert.Motive other = new Alert.Motive();
            other.id = m.id;
            other.name = m.name;
            other.agendaIds = new ArrayList<>(m.agendaIds);
            other.practiceIds = new ArrayList<>(m.practiceIds);
            other.telehealth = m.telehealth;
            p.otherMotives.add(other);
        }
    }

    /** The names of the motives watched, "(video)" added for video visits. */
    static String motiveNames(Context c, Alert.Practitioner p) {
        // A type can be offered twice under the same name (two agendas): named once.
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        for (Alert.Motive m : p.motives()) names.add(m.telehealth ? c.getString(R.string.motive_video, m.name) : m.name);
        return String.join(" / ", names);
    }

    /**
     * Lets the user pick one of the motives; {@code current} (a motive id, or 0) is shown checked.
     * {@code skipped}, if given, adds a "Skip" button.
     */
    static void pickMotive(Activity a, String title, List<DoctolibApi.Motive> motives, long current,
                           Consumer<DoctolibApi.Motive> chosen, Runnable skipped) {
        String[] names = new String[motives.size()];
        int checked = -1;
        for (int i = 0; i < names.length; i++) {
            DoctolibApi.Motive m = motives.get(i);
            names[i] = m.telehealth ? a.getString(R.string.motive_video, m.name) : m.name;
            if (m.id == current) checked = i;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(a).setTitle(title)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    chosen.accept(motives.get(which));
                });
        if (skipped != null) {
            builder.setNegativeButton(R.string.skip, (d, w) -> skipped.run())
                    .setOnCancelListener(d -> skipped.run());
        } else {
            builder.setNegativeButton(R.string.cancel, null);
        }
        builder.show();
    }

    // endregion

    // region Alert name and period

    /** Edits the name and period of an alert. */
    static void editAlert(Activity a, Alert alert, boolean isNew, Runnable saved) {
        LinearLayout layout = dialogLayout(a);
        if (isNew) {
            layout.addView(hint(a, a.getResources().getQuantityString(R.plurals.will_be_watched,
                    alert.practitioners.size(), alert.practitioners.size())));
        }
        layout.addView(hint(a, a.getString(R.string.alert_name)));
        EditText name = field(a, layout, a.getString(R.string.alert_name_example), alert.name,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        TextView periodLabel = hint(a, a.getString(R.string.notify_if_slot));
        periodLabel.setPadding(0, dp(a, 12), 0, 0);
        layout.addView(periodLabel);

        RadioGroup modes = new RadioGroup(a);
        RadioButton days = radio(a, modes, a.getString(R.string.mode_days));
        RadioButton before = radio(a, modes, a.getString(R.string.mode_before));
        RadioButton between = radio(a, modes, a.getString(R.string.mode_between));
        layout.addView(modes);

        LinearLayout countRow = row(a);
        EditText count = input(a, "14", InputType.TYPE_CLASS_NUMBER);
        count.setText(String.valueOf(alert.days));
        count.setSelectAllOnFocus(true);
        count.setEms(3);
        countRow.addView(text(a, a.getString(R.string.days_count)));
        countRow.addView(count);
        layout.addView(countRow);
        LocalDate[] range = {alert.from != null ? alert.from : LocalDate.now(),
                alert.to != null ? alert.to : LocalDate.now().plusDays(14)};
        Button fromButton = secondary(a, "", null);
        Button toButton = secondary(a, "", null);
        Runnable labels = () -> {
            fromButton.setText(a.getString(R.string.from_date, range[0].format(Alert.date())));
            toButton.setText(a.getString(between.isChecked() ? R.string.to_date : R.string.until_date, range[1].format(Alert.date())));
        };
        fromButton.setOnClickListener(v -> pickDate(a, range[0], d -> {
            range[0] = d;
            if (range[1].isBefore(d)) range[1] = d;
            labels.run();
        }));
        toButton.setOnClickListener(v -> pickDate(a, range[1], d -> {
            range[1] = d;
            if (range[0].isAfter(d)) range[0] = d;
            labels.run();
        }));
        layout.addView(fromButton);
        layout.addView(toButton);

        modes.setOnCheckedChangeListener((group, id) -> {
            countRow.setVisibility(days.isChecked() ? View.VISIBLE : View.GONE);
            fromButton.setVisibility(between.isChecked() ? View.VISIBLE : View.GONE);
            toButton.setVisibility(days.isChecked() ? View.GONE : View.VISIBLE);
            labels.run();
        });
        (Alert.MODE_BEFORE.equals(alert.mode) ? before : Alert.MODE_BETWEEN.equals(alert.mode) ? between : days)
                .setChecked(true);

        new AlertDialog.Builder(a)
                .setTitle(isNew ? R.string.new_alert_title : R.string.edit_alert)
                .setView(layout)
                .setPositiveButton(isNew ? R.string.create_alert : R.string.save, (d, w) -> {
                    String text = name.getText().toString().trim();
                    alert.name = text.isEmpty() ? a.getString(R.string.default_alert_name) : text;
                    alert.mode = days.isChecked() ? Alert.MODE_DAYS : before.isChecked() ? Alert.MODE_BEFORE : Alert.MODE_BETWEEN;
                    try {
                        alert.days = Math.max(1, Integer.parseInt(count.getText().toString().trim()));
                    } catch (NumberFormatException ignored) {
                    }
                    alert.from = between.isChecked() ? range[0] : null;
                    alert.to = days.isChecked() ? null : range[1];
                    alert.lastNotified = null;
                    saved.run();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static RadioButton radio(Activity a, RadioGroup group, String text) {
        RadioButton button = new RadioButton(a);
        button.setId(View.generateViewId());
        button.setText(text);
        group.addView(button);
        return button;
    }

    private static void pickDate(Activity a, LocalDate initial, Consumer<LocalDate> picked) {
        DatePickerDialog dialog = new DatePickerDialog(a, (view, year, month, day) ->
                picked.accept(LocalDate.of(year, month + 1, day)),
                initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
        dialog.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
        dialog.show();
    }

    // endregion
}
