package com.example.verifit;

import static com.example.verifit.TestData.*;
import static org.junit.Assert.*;

import com.example.verifit.model.WorkoutDay;

import org.junit.Test;

// Chrono de seance (WorkoutDay.startSessionOnFirstLog / toggleSession / cancelSession).
// Depuis le 09/12/2026 (decision de Romain), il ne demarre qu'a la 1re serie cochee du
// jour (Auto Start actif) ou au bouton Start ; l'import de seance n'y touche plus
// (startOrResumeSession et startOrResumeSessionIfToday supprimees avec leurs tests).
public class SessionTimerTest
{
    private static WorkoutDay day()
    {
        return TestData.day(set("2026-10-01", "Squat", "Legs", 5, 100));
    }

    @Test
    public void premiereSerieValidee_demarreLeChronoDuJour()
    {
        WorkoutDay d = day();
        assertTrue(d.startSessionOnFirstLog(true, 1000L, "2026-10-01"));
        assertEquals(Long.valueOf(1000L), d.getSessionStartTimestamp());
        assertFalse("deja demarre : rien a changer", d.startSessionOnFirstLog(true, 2000L, "2026-10-01"));
        assertEquals(Long.valueOf(1000L), d.getSessionStartTimestamp());
    }

    @Test
    public void premiereSerieValidee_respecteAutoStart()
    {
        WorkoutDay d = day();
        assertFalse(d.startSessionOnFirstLog(false, 1000L, "2026-10-01"));
        assertNull(d.getSessionStartTimestamp());
    }

    @Test
    public void correctionDUneAncienneSeance_neCreePasDeChrono()
    {
        WorkoutDay d = day();
        assertFalse(d.startSessionOnFirstLog(true, 1000L, "2026-10-15"));
        assertNull(d.getSessionStartTimestamp());
    }

    @Test
    public void correctionApresUnStop_neReprendPas()
    {
        // Regle du re-export automatique (D9) : corriger une seance arretee la laisse
        // arretee.
        WorkoutDay d = day();
        d.setSessionStartTimestamp(1000L);
        d.setSessionEndTimestamp(5000L);
        assertFalse(d.startSessionOnFirstLog(true, 9000L, "2026-10-01"));
        assertEquals(Long.valueOf(5000L), d.getSessionEndTimestamp());
        assertFalse(d.isSessionTimerRunning());
    }

    @Test
    public void cleDeJour_formatAAAAMMJJ()
    {
        String key = WorkoutDay.dateKey(System.currentTimeMillis());
        assertTrue(key, key.matches("\\d{4}-\\d{2}-\\d{2}"));
        assertEquals(new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date(0L)),
                WorkoutDay.dateKey(0L));
    }

    @Test
    public void boutonStartStopResume()
    {
        WorkoutDay d = day();
        d.toggleSession(1000L);
        assertTrue("Start", d.isSessionTimerRunning());
        d.toggleSession(5000L);
        assertEquals("Stop", Long.valueOf(5000L), d.getSessionEndTimestamp());
        d.toggleSession(9000L);
        assertTrue("Resume", d.isSessionTimerRunning());
        assertEquals(Long.valueOf(1000L), d.getSessionStartTimestamp());
    }

    @Test
    public void annulation_effaceLeChronoPasLesSeries()
    {
        WorkoutDay d = day();
        d.toggleSession(1000L);
        d.toggleSession(5000L);
        d.cancelSession();
        assertNull(d.getSessionStartTimestamp());
        assertNull(d.getSessionEndTimestamp());
        assertEquals(1, d.getSets().size());
    }
}
