package app.smtgpm.doctolibalerts;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import app.smtgpm.doctolibalerts.DoctolibApi.Suggestion;

/** Only explicit picks, never the text typed in the field. Stored separately per site. */
final class RecentSearches {
    private static final int LIMIT = 3;

    private RecentSearches() {
    }

    static List<Suggestion> read(String json) {
        List<Suggestion> picks = new ArrayList<>();
        try {
            JSONArray entries = new JSONArray(json);
            for (int i = 0; i < entries.length() && picks.size() < LIMIT; i++) {
                JSONObject o = entries.optJSONObject(i);
                if (o == null) continue;
                Suggestion s = new Suggestion();
                s.name = o.optString("name");
                s.slug = Alert.string(o, "slug");
                s.link = Alert.string(o, "link");
                s.detail = Alert.string(o, "detail");
                s.specialty = o.optBoolean("specialty");
                if (!s.name.isEmpty() && (s.slug == null) != (s.link == null)) picks.add(s);
            }
        } catch (JSONException ignored) {
            // Damaged preferences: the next pick starts a fresh list.
        }
        return picks;
    }

    static String remember(String json, Suggestion chosen) {
        List<Suggestion> picks = read(json);
        picks.removeIf(s -> chosen.slug != null ? chosen.slug.equals(s.slug) : chosen.link.equals(s.link));
        picks.add(0, chosen);
        JSONArray entries = new JSONArray();
        try {
            for (Suggestion s : picks) {
                entries.put(new JSONObject().put("name", s.name).put("slug", s.slug)
                        .put("link", s.link).put("detail", s.detail).put("specialty", s.specialty));
                if (entries.length() == LIMIT) break;
            }
        } catch (JSONException ignored) {
            return json;
        }
        return entries.toString();
    }
}
