package app.smtgpm.doctolibalerts;

import org.json.JSONObject;
import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.Assert.*;

public class AlertTest {
    @Test public void finalDayIsIncluded() {
        Alert a = new Alert();
        a.mode = Alert.MODE_BEFORE;
        a.to = LocalDate.now();
        assertFalse(a.isExpired());
        assertEquals(a.to.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime(), a.end());
        a.to = a.to.minusDays(1);
        assertTrue(a.isExpired());
        a.mode = Alert.MODE_DAYS;
        assertFalse(a.isExpired());
    }

    @Test public void legacyPractitionerDefaultsToFranceAndSingleMotive() throws Exception {
        Alert.Practitioner p = Alert.Practitioner.fromJson(new JSONObject().put("visitMotiveId", 42));
        assertEquals("fr", p.site);
        assertEquals(1, p.motives().size());
        assertEquals(42, p.motives().get(0).id);
    }

    @Test public void savePreservesCountryAndMultipleMotives() throws Exception {
        Alert a = new Alert();
        Alert.Practitioner p = new Alert.Practitioner();
        p.site = "de";
        p.visitMotiveId = 1;
        Alert.Motive other = new Alert.Motive();
        other.id = 2;
        other.telehealth = true;
        other.agendaIds.add(3L);
        p.otherMotives.add(other);
        p.lastSlotMotive = "Test";
        a.practitioners.add(p);
        Alert.Practitioner saved = Alert.fromJson(new JSONObject(a.toJson().toString())).practitioners.get(0);
        assertEquals("de", saved.site);
        assertEquals(2, saved.motives().size());
        assertEquals(2, saved.motives().get(1).id);
        assertTrue(saved.motives().get(1).telehealth);
        assertEquals(Long.valueOf(3), saved.motives().get(1).agendaIds.get(0));
        assertEquals("Test", saved.lastSlotMotive);
    }
}
