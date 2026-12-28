package app.smtgpm.doctolibalerts;

import org.json.JSONObject;
import org.junit.Test;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;

import app.smtgpm.doctolibalerts.DoctolibApi.Motive;
import app.smtgpm.doctolibalerts.DoctolibApi.ProfileLink;
import app.smtgpm.doctolibalerts.DoctolibApi.Suggestion;

import static org.junit.Assert.*;

public class SearchTest {
    private static Suggestion specialty(String slug) {
        Suggestion s = new Suggestion();
        s.name = "Test " + slug;
        s.specialty = true;
        s.slug = slug;
        return s;
    }

    @Test public void onlyThreeDistinctPicksNewestFirst() {
        String json = "[]";
        for (String slug : new String[]{"a", "b", "c", "a", "d"}) {
            json = RecentSearches.remember(json, specialty(slug));
        }
        List<Suggestion> picks = RecentSearches.read(json);
        assertEquals(3, picks.size());
        assertEquals("d", picks.get(0).slug);
        assertEquals("a", picks.get(1).slug);
        assertEquals("c", picks.get(2).slug);
        assertTrue(picks.get(2).specialty);
        assertNull(picks.get(2).link);
    }

    @Test public void preservesProfileRouteAndDetailEvenWithIdenticalLabel() {
        Suggestion p = new Suggestion();
        p.name = "Test a";
        p.link = "/test/city/a";
        p.detail = "City";
        String json = RecentSearches.remember("[]", specialty("a"));
        json = RecentSearches.remember(RecentSearches.remember(json, p), p);
        List<Suggestion> picks = RecentSearches.read(json);
        assertEquals(2, picks.size());
        assertNull(picks.get(0).slug);
        assertEquals(p.link, picks.get(0).link);
        assertEquals(p.detail, picks.get(0).detail);
    }

    @Test public void damagedHistoryCanBeReplaced() {
        assertTrue(RecentSearches.read("[null,{},12]").isEmpty());
        assertEquals(1, RecentSearches.read(RecentSearches.remember("bad", specialty("a"))).size());
    }

    @Test public void cacheExpiresEvenWhenReadRepeatedly() {
        MotiveCache cache = new MotiveCache();
        cache.put("fr#a#1", Collections.emptyList(), 100);
        assertNull(cache.get("de#a#1", 101));
        assertNull(cache.get("fr#a#2", 101));
        assertNotNull(cache.get("fr#a#1", 120099));
        assertNull(cache.get("fr#a#1", 120100));
    }

    @Test public void cacheIsBounded() {
        MotiveCache cache = new MotiveCache();
        for (int i = 0; i <= 80; i++) cache.put("key" + i, Collections.emptyList(), i);
        assertNull(cache.get("key0", 81));
        assertNotNull(cache.get("key1", 81));
        assertNotNull(cache.get("key80", 81));
    }

    @Test public void sharedProfileKeepsPracticesAndRestrictionsSeparate() throws Exception {
        JSONObject data = new JSONObject("""
                {"profile":{}, "visit_motives":[
                  {"id":1,"name":" A   B ","new_patient_restrictions":[1]},
                  {"id":2,"name":"C","telehealth":true}],
                 "agendas":[
                  {"id":10,"practice_id":5,"visit_motive_ids":[1,1]},
                  {"id":11,"practice_id":6,"visit_motive_ids":[2]},
                  {"id":12,"practice_id":5,"visit_motive_ids":[2],"booking_disabled":true},
                  {"id":13,"practice_id":6,"visit_motive_ids":[1],"booking_temporary_disabled":true}]}
                """);
        List<Motive> a = DoctolibApi.parsePractitioner(data, new ProfileLink("fr", "a", 5L, "")).motives;
        List<Motive> b = DoctolibApi.parsePractitioner(data, new ProfileLink("fr", "a", 6L, "")).motives;
        assertEquals(1, a.size());
        assertEquals(1, b.size());
        assertEquals("A B", a.get(0).name);
        assertFalse(a.get(0).newPatients);
        assertEquals(List.of(10L), a.get(0).agendaIds);
        assertEquals(List.of(6L), b.get(0).practiceIds);
        assertTrue(b.get(0).telehealth);
        assertTrue(b.get(0).newPatients);
    }

    @Test public void filterIgnoresCaseAccentsAndWordOrder() {
        assertTrue(DoctolibApi.matches("Première séance", "SEANCE prem"));
        assertFalse(DoctolibApi.matches("Première séance", "prem video"));
    }

    @Test public void weekOrdersValidSlotsAndIgnoresOldOrMalformedValues() throws Exception {
        OffsetDateTime from = OffsetDateTime.parse("2026-03-01T10:00Z");
        JSONObject data = new JSONObject("""
                {"availabilities":[{"slots":["bad","2026-02-28T10:00Z","2026-03-01T14:00Z",
                 {"start_date":"2026-03-01T12:00Z"}]}]}
                """);
        DoctolibApi.Week week = DoctolibApi.parseWeek(data, from);
        assertEquals(2, week.slots.size());
        assertEquals(from.plusHours(2), week.first);
    }

    @Test public void emptyWeekFallsBackToNextSlot() throws Exception {
        OffsetDateTime from = OffsetDateTime.parse("2026-03-01T10:00Z");
        JSONObject data = new JSONObject().put("next_slot", from.plusDays(10).toString());
        assertEquals(from.plusDays(10), DoctolibApi.parseWeek(data, from).first);
        assertNull(DoctolibApi.parseWeek(new JSONObject(), from).first);
    }
}
