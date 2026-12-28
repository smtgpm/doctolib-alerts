package app.smtgpm.doctolibalerts;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class HistoryTest {
    @Test public void keepsThirtyMostRecentChecks() {
        String stored = "";
        for (int i = 1; i <= 40; i++) {
            History.Entry entry = new History.Entry();
            entry.time = i;
            stored = History.prepend(stored, entry);
        }
        List<History.Entry> entries = History.parse(stored);
        assertEquals(30, entries.size());
        assertEquals(40, entries.get(0).time);
        assertEquals(11, entries.get(29).time);
    }

    @Test public void distinguishesOfflineFromSetupFailureAndSkipsCorruptLines() {
        History.Entry offline = new History.Entry();
        offline.offline = true;
        offline.manual = true;
        String stored = History.prepend("invalid\n1,0,0,0,0,1", offline);
        List<History.Entry> entries = History.parse(stored);
        assertEquals(2, entries.size());
        assertTrue(entries.get(0).manual);
        assertTrue(entries.get(0).offline);
        assertFalse(entries.get(0).unreachable);
        assertTrue(entries.get(1).unreachable);
        assertFalse(entries.get(1).offline);
    }
}
