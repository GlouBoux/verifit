package com.example.verifit;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

// Lot M5b.5 : textes et ordre des jours dont le bilan est a valider (partie sans Android).
public class PendingBilanTest
{
    @Test
    public void oneDay()
    {
        assertEquals("du 04/12", PendingBilan.label(Collections.singletonList("2026-12-04")));
    }

    @Test
    public void twoDaysSortedWhateverTheOrder()
    {
        assertEquals("du 04/12 et du 06/12", PendingBilan.label(Arrays.asList("2026-12-06", "2026-12-04")));
    }

    @Test
    public void threeDays()
    {
        assertEquals("du 30/11, du 04/12 et du 06/12",
                PendingBilan.label(Arrays.asList("2026-12-04", "2026-12-06", "2026-11-30")));
    }

    @Test
    public void yearChangeKeepsChronologicalOrder()
    {
        assertEquals(Arrays.asList("2026-12-31", "2027-01-02"),
                PendingBilan.sorted(Arrays.asList("2027-01-02", "2026-12-31")));
    }

    @Test
    public void unexpectedFormatShownAsIs()
    {
        assertEquals("du hier", PendingBilan.label(Collections.singletonList("hier")));
    }

    @Test
    public void noDay()
    {
        assertEquals("", PendingBilan.label(Collections.<String>emptyList()));
    }

    // Retour Romain 10/12/2026 : une marque sur un jour vide ne compte plus.
    @Test
    public void markedDaysWithoutSetsAreDropped()
    {
        assertEquals(Arrays.asList("2026-12-04", "2026-12-08"),
                PendingBilan.keepDaysWithSets(Arrays.asList("2026-12-09", "2026-12-08", "2026-12-04"),
                        new java.util.HashSet<String>(Arrays.asList("2026-12-04", "2026-12-08", "2026-12-10"))));
        assertEquals(Collections.<String>emptyList(),
                PendingBilan.keepDaysWithSets(Collections.singletonList("2026-12-09"), new java.util.HashSet<String>()));
    }
}
