package app.smtgpm.doctolibalerts;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The requests of Doctolib's search screen, run through {@link DoctolibClient}. */
final class DoctolibApi {
    private static final DateTimeFormatter START_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private DoctolibApi() {
    }

    // region Practitioner page

    /** Profile slug and practice of a shared Doctolib link, or null. */
    static final class ProfileLink {
        /** Country code of the site, see {@link Country}. */
        final String site;
        final String slug;
        final Long practiceId;
        final String path;

        ProfileLink(String site, String slug, Long practiceId, String path) {
            this.site = site;
            this.slug = slug;
            this.practiceId = practiceId;
            this.path = path;
        }
    }

    private static final Pattern URL = Pattern.compile("https?://(?:www\\.)?doctolib\\.(?:fr|de)/[^\\s\"'<>]+");

    static ProfileLink parseLink(String text) {
        if (text == null) return null;
        Matcher m = URL.matcher(text);
        if (!m.find()) return null;
        Uri uri = Uri.parse(m.group());
        String site = Country.ofHost(uri);
        if (site == null) return null;
        List<String> segments = uri.getPathSegments();
        // /<speciality>/<city>/<profile>[/booking/...]
        if (segments.size() < 3) return null;
        String slug = segments.get(2);
        Long practice = null;
        String pid = uri.getQueryParameter("pid");
        if (pid != null && pid.startsWith("practice-")) {
            try {
                practice = Long.parseLong(pid.substring("practice-".length()));
            } catch (NumberFormatException ignored) {
            }
        }
        String path = "/" + segments.get(0) + "/" + segments.get(1) + "/" + slug
                + (pid != null ? "?pid=" + pid : "");
        return new ProfileLink(site, slug, practice, path);
    }

    /** The profile behind a stored path (/<speciality>/<city>/<profile>), at one practice or all. */
    static ProfileLink profile(String site, String path, Long practiceId) {
        ProfileLink link = path == null ? null : parseLink(Country.origin(site) + path);
        return link == null ? null : new ProfileLink(link.site, link.slug, practiceId, link.path);
    }

    /** Whether the motive's name holds every word of the query, ignoring accents and case. */
    static boolean matches(String name, String query) {
        if (name == null) return false;
        String folded = fold(name);
        for (String word : fold(query).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isEmpty() && !folded.contains(word)) return false;
        }
        return true;
    }

    static List<Motive> matching(List<Motive> motives, String query) {
        List<Motive> list = new ArrayList<>();
        for (Motive m : motives) if (matches(m.name, query)) list.add(m);
        return list;
    }

    private static String fold(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    static final class Motive {
        final long id;
        final String name;
        final boolean telehealth;
        /** False when the practitioner keeps it for patients they already follow. */
        boolean newPatients = true;
        final List<Long> agendaIds = new ArrayList<>();
        final List<Long> practiceIds = new ArrayList<>();

        Motive(long id, String name, boolean telehealth) {
            this.id = id;
            this.name = name;
            this.telehealth = telehealth;
        }
    }

    static final class Practitioner {
        String name;
        String subtitle;
        final List<Motive> motives = new ArrayList<>();
    }

    /** The visit motives that can be booked online, with their agendas and practices. */
    static Practitioner practitioner(DoctolibClient client, ProfileLink link)
            throws IOException, JSONException {
        return parsePractitioner(profileData(client, link.slug), link);
    }

    // The response covers every practice of this profile. Filter agendas separately per result.
    static JSONObject profileData(DoctolibClient client, String slug) throws IOException, JSONException {
        String path = "/online_booking/api/slot_selection_funnel/v1/info.json?profile_slug="
                + Uri.encode(slug) + "&locale=" + client.site;
        return new JSONObject(client.get(path).body).getJSONObject("data");
    }

    static Practitioner parsePractitioner(JSONObject data, ProfileLink link) throws JSONException {
        Practitioner p = new Practitioner();
        JSONObject profile = data.getJSONObject("profile");
        p.name = profile.optString("name_with_title", link.slug);
        p.subtitle = profile.optString("subtitle", "");

        Map<Long, Motive> motives = new LinkedHashMap<>();
        JSONArray vms = data.optJSONArray("visit_motives");
        for (int i = 0; vms != null && i < vms.length(); i++) {
            JSONObject vm = vms.getJSONObject(i);
            Motive motive = new Motive(vm.getLong("id"), vm.optString("name").trim().replaceAll("\\s+", " "), vm.optBoolean("telehealth"));
            JSONArray restrictions = vm.optJSONArray("new_patient_restrictions");
            motive.newPatients = restrictions == null || restrictions.length() == 0;
            motives.put(motive.id, motive);
        }
        JSONArray agendas = data.optJSONArray("agendas");
        for (int i = 0; agendas != null && i < agendas.length(); i++) {
            JSONObject agenda = agendas.getJSONObject(i);
            if (agenda.optBoolean("booking_disabled") || agenda.optBoolean("booking_temporary_disabled")) continue;
            long practice = agenda.optLong("practice_id");
            if (link.practiceId != null && practice != link.practiceId) continue;
            JSONArray ids = agenda.optJSONArray("visit_motive_ids");
            for (int j = 0; ids != null && j < ids.length(); j++) {
                Motive motive = motives.get(ids.getLong(j));
                if (motive == null) continue;
                if (!motive.agendaIds.contains(agenda.getLong("id"))) motive.agendaIds.add(agenda.getLong("id"));
                if (!motive.practiceIds.contains(practice)) motive.practiceIds.add(practice);
            }
        }
        for (Motive motive : motives.values()) if (!motive.agendaIds.isEmpty()) p.motives.add(motive);
        return p;
    }

    // endregion

    // region Availabilities

    /**
     * First free slot for a visit motive, or null if the practitioner has none. Doctolib answers
     * with the slots of the first days and, when they are empty, the date of the next slot.
     */
    static OffsetDateTime firstSlot(DoctolibClient client, Alert.Practitioner p, OffsetDateTime from)
            throws IOException, JSONException {
        OffsetDateTime first = null;
        String motive = null;
        for (Alert.Motive m : p.motives()) {
            OffsetDateTime slot = week(client, m.id, m.agendaIds, m.practiceIds, m.telehealth, from).first;
            if (slot != null && (first == null || slot.isBefore(first))) {
                first = slot;
                motive = m.name;
            }
        }
        p.lastSlotMotive = motive;
        return first;
    }

    /** The free slots of the 7 days from {@code from}, and the first slot (maybe later). */
    static final class Week {
        final OffsetDateTime from;
        final List<OffsetDateTime> slots = new ArrayList<>();
        OffsetDateTime first;

        Week(OffsetDateTime from) {
            this.from = from;
        }
    }

    static Week week(DoctolibClient client, long visitMotiveId, List<Long> agendaIds,
                     List<Long> practiceIds, boolean telehealth, OffsetDateTime from)
            throws IOException, JSONException {
        // Seconds are required: OffsetDateTime.toString() drops them when they are zero (HTTP 400).
        String start = from.format(START_FORMAT);
        String path = "/search/availabilities.json?telehealth=" + telehealth + "&limit=7"
                + "&start_date_time=" + Uri.encode(start)
                + "&visit_motive_id=" + visitMotiveId
                + "&agenda_ids=" + join(agendaIds)
                + "&practice_ids=" + join(practiceIds);
        return parseWeek(new JSONObject(client.get(path).body), from);
    }

    static Week parseWeek(JSONObject o, OffsetDateTime from) throws JSONException {
        Week week = new Week(from);
        JSONArray days = o.optJSONArray("availabilities");
        for (int i = 0; days != null && i < days.length(); i++) {
            JSONArray slots = days.getJSONObject(i).optJSONArray("slots");
            for (int j = 0; slots != null && j < slots.length(); j++) {
                Object slot = slots.get(j);
                String date = slot instanceof JSONObject
                        ? ((JSONObject) slot).optString("start_date", null) : String.valueOf(slot);
                OffsetDateTime parsed = parse(date);
                if (parsed != null && !parsed.isBefore(from.minusMinutes(1))) week.slots.add(parsed);
            }
        }
        week.slots.sort(null);
        week.first = !week.slots.isEmpty() ? week.slots.get(0)
                : parse(o.isNull("next_slot") ? null : o.optString("next_slot", null));
        return week;
    }

    private static OffsetDateTime parse(String date) {
        if (date == null || date.isEmpty() || date.equals("null")) return null;
        try {
            return OffsetDateTime.parse(date);
        } catch (Exception e) {
            return null;
        }
    }

    private static String join(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            if (sb.length() > 0) sb.append('-');
            sb.append(id);
        }
        return sb.toString();
    }

    // endregion

    // region Search

    /** A suggestion of the search field: a specialty (slug) or a profile (link). */
    static final class Suggestion {
        String name;
        /** For practitioners: specialty and city. */
        String detail;
        /** A specialty (else a free search term), when there is a slug. */
        boolean specialty;
        /** Specialty slug, for a search around a place. */
        String slug;
        /** Profile path, for a single practitioner or practice. */
        String link;
    }

    /** Suggestions for what the user types, as Doctolib's search field shows them. */
    static List<Suggestion> autocomplete(DoctolibClient client, String query) throws IOException, JSONException {
        JSONObject o = new JSONObject(client.post("/patient-health-search/api/v1/autocomplete",
                new JSONObject().put("query", query).toString()).body);
        List<Suggestion> list = new ArrayList<>();
        JSONArray entries = o.optJSONArray("searchEntries");
        for (int i = 0; entries != null && i < entries.length(); i++) {
            JSONObject e = entries.getJSONObject(i);
            Suggestion s = new Suggestion();
            s.name = e.optString("name");
            s.slug = e.optString("slug");
            s.specialty = "SPECIALITY".equals(e.optString("kind"));
            if (!s.slug.isEmpty()) list.add(s);
        }
        JSONArray profiles = o.optJSONArray("profiles");
        for (int i = 0; profiles != null && i < profiles.length(); i++) {
            JSONObject e = profiles.getJSONObject(i);
            Suggestion s = new Suggestion();
            s.name = fullName(e);
            JSONObject speciality = e.optJSONObject("speciality");
            String kind = speciality != null ? speciality.optString("name")
                    : Alert.string(e, "organizationStatus");
            s.detail = join(kind, Alert.string(e, "city"));
            s.link = Alert.string(e, "link");
            if (s.link != null) list.add(s);
        }
        return list;
    }

    /** A place suggested for an address, city or postal code. */
    static final class Place {
        String id;
        String label;
    }

    static List<Place> places(DoctolibClient client, String query) throws IOException, JSONException {
        JSONArray array = new JSONArray(client.get("/patient_app/place_autocomplete.json?query="
                + Uri.encode(query)).body);
        List<Place> list = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.getJSONObject(i);
            Place place = new Place();
            place.id = o.optString("place_id");
            place.label = o.optString("label", o.optString("description"));
            if (!place.id.isEmpty()) list.add(place);
        }
        return list;
    }

    private static final Pattern GPS_POINT =
            Pattern.compile("\"gpsPoint\":\\{\"lat\":(-?[0-9.]+),\"lng\":(-?[0-9.]+)\\}");

    /**
     * Coordinates of a suggested place, as {lat, lng}. Doctolib answers with the path of the
     * search page: it holds them for a street address, otherwise the page itself describes the
     * place (city, postal code, street), with its coordinates.
     */
    static double[] locate(DoctolibClient client, String slug, Place place) throws IOException, JSONException {
        JSONObject o = new JSONObject(client.get("/patient_app/search_doctors.json?speciality=" + Uri.encode(slug)
                + "&country=" + ("de".equals(client.site) ? "Germany" : "France")
                + "&place_id=" + Uri.encode(place.id)).body);
        String path = o.optString("path");
        Uri uri = Uri.parse(Country.origin(client.site) + path);
        String lat = uri.getQueryParameter("latitude");
        String lng = uri.getQueryParameter("longitude");
        if (lat != null && lng != null) return new double[]{Double.parseDouble(lat), Double.parseDouble(lng)};

        String location = uri.getQueryParameter("location");
        if (location == null || !path.startsWith("/search?")) throw new IOException("Address not located by Doctolib");
        String page = client.get(path).body;
        int at = page.indexOf("\"slug\":\"" + location + "\"");
        Matcher m = GPS_POINT.matcher(page);
        if (at < 0 || !m.find(at) || m.start() - at > 2000) throw new IOException("Address not located by Doctolib");
        return new double[]{Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))};
    }

    static final class Hcp {
        /** Country code of the site it was found on. */
        String site;
        String name;
        String speciality;
        String link;
        String city;
        String address;
        double distanceMeters;
        long visitMotiveId;
        String visitMotiveName;
        List<Long> agendaIds = new ArrayList<>();
        long practiceId;
        Boolean allowNewPatients;
        boolean telehealth;
        /** Doctolib's regulationSector (France): contracted_1, contracted_2, …, or null. */
        String sector;

        Alert.Practitioner toPractitioner() {
            Alert.Practitioner p = new Alert.Practitioner();
            p.site = site;
            p.name = name;
            p.detail = join(speciality, city);
            p.link = link;
            p.visitMotiveId = visitMotiveId;
            p.visitMotiveName = visitMotiveName;
            p.agendaIds = new ArrayList<>(agendaIds);
            p.practiceIds = new ArrayList<>();
            p.practiceIds.add(practiceId);
            p.telehealth = telehealth;
            return p;
        }
    }

    static final class SearchPage {
        int total;
        /** Results that can be booked online. */
        final List<Hcp> results = new ArrayList<>();
        /** Results without online booking, left out. */
        int notBookable;
        boolean last;
    }

    /** One page (20 results) of the search, closest first. */
    static SearchPage search(DoctolibClient client, String keyword, double lat, double lng, int page)
            throws IOException, JSONException {
        JSONObject body = new JSONObject()
                .put("keyword", keyword)
                .put("location", new JSONObject().put("gpsPoint", new JSONObject().put("lat", lat).put("lng", lng)))
                .put("filters", new JSONObject());
        JSONObject o = new JSONObject(client.post(
                "/patient-health-search/api/v1/hcp/search?page=" + page, body.toString()).body);
        SearchPage result = new SearchPage();
        result.total = o.optInt("total");
        JSONArray hcps = o.optJSONArray("healthcareProviders");
        result.last = hcps == null || hcps.length() < 20;
        for (int i = 0; hcps != null && i < hcps.length(); i++) {
            JSONObject h = hcps.getJSONObject(i);
            JSONObject motive = h.optJSONObject("matchedVisitMotive");
            JSONObject booking = h.optJSONObject("onlineBooking");
            JSONObject refs = h.optJSONObject("references");
            if (motive == null || booking == null || refs == null) {
                result.notBookable++;
                continue;
            }
            Hcp hcp = new Hcp();
            hcp.name = fullName(h);
            JSONObject speciality = h.optJSONObject("speciality");
            hcp.speciality = speciality != null ? speciality.optString("name") : "";
            hcp.site = client.site;
            hcp.link = h.optString("link");
            JSONObject location = h.optJSONObject("location");
            hcp.city = location != null ? location.optString("city") : "";
            hcp.address = location != null ? Alert.string(location, "address") : null;
            hcp.distanceMeters = location != null ? location.optDouble("distanceInMeters", Double.NaN) : Double.NaN;
            hcp.visitMotiveId = motive.optLong("visitMotiveId");
            hcp.visitMotiveName = motive.optString("name");
            hcp.agendaIds = Alert.longs(motive.optJSONArray("agendaIds"));
            hcp.practiceId = refs.optLong("practiceId");
            hcp.allowNewPatients = motive.isNull("allowNewPatients") ? null : motive.optBoolean("allowNewPatients");
            hcp.sector = Alert.string(h, "regulationSector");
            // onlineBooking.telehealth says the profile offers video visits; the search page itself
            // asks for the availabilities of each result with telehealth=false.
            hcp.telehealth = false;
            if (hcp.agendaIds.isEmpty()) hcp.agendaIds = Alert.longs(booking.optJSONArray("agendaIds"));
            if (hcp.visitMotiveId != 0 && !hcp.agendaIds.isEmpty()) result.results.add(hcp);
            else result.notBookable++;
        }
        return result;
    }

    private static String fullName(JSONObject o) {
        String title = Alert.string(o, "title");
        String first = Alert.string(o, "firstName");
        String name = o.optString("name", "");
        return ((title == null ? "" : title) + " " + (first == null ? "" : first) + " " + name)
                .trim().replaceAll("\\s+", " ");
    }

    static String join(String a, String b) {
        if (a == null || a.isEmpty()) return b == null ? "" : b;
        if (b == null || b.isEmpty()) return a;
        return a + " · " + b;
    }

    // endregion
}
