package com.example.verifit.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

// Serie en cours, boutons Start/Stop (retour Romain 03/12/2026).
public class SetRunTest
{
    private static final long T0 = 1_000_000_000_000L;

    private static long s(long seconds)
    {
        return T0 + seconds * 1000L;
    }

    private static WorkoutSet set(String exercise, Long startSec, Long doneSec)
    {
        WorkoutSet w = new WorkoutSet("2026-12-03", exercise, "Arms", 10.0, 30.0);
        if (startSec != null)
        {
            w.markStarted(s(startSec));
        }
        if (doneSec != null)
        {
            w.markCompleted(true, s(doneSec));
        }
        return w;
    }

    @Test
    public void startSansStop_enCours()
    {
        WorkoutSet w = set("Curl barre", 0L, null);
        assertTrue(SetRun.isRunning(w, s(42)));
        assertEquals("0:42", SetRun.elapsedLabel(w, s(42)));
    }

    @Test
    public void stop_plusEnCours_dureeEtLibelle()
    {
        WorkoutSet s1 = set("Curl barre", null, 0L);
        WorkoutSet s2 = set("Curl barre", 120L, 155L);
        List<WorkoutSet> day = Arrays.asList(s1, s2);

        assertFalse(SetRun.isRunning(s2, s(200)));
        assertNull(SetRun.findRunning(day, s(200)));
        assertEquals("repos 2:00 · série 0:35", SetRest.labelAt(day, 1, day));
    }

    @Test
    public void premiereSerie_dureeSeule()
    {
        WorkoutSet s1 = set("Curl barre", 0L, 35L);
        List<WorkoutSet> day = Arrays.asList(s1);
        assertEquals("série 0:35", SetRest.labelAt(day, 0, day));
    }

    @Test
    public void sansStart_pasEnCours()
    {
        assertFalse(SetRun.isRunning(set("A", null, null), s(10)));
        assertFalse(SetRun.isRunning(null, s(10)));
    }

    @Test
    public void startOublie_auDelaDeTrenteMinutes_ignore()
    {
        WorkoutSet w = set("A", 0L, null);
        assertTrue(SetRun.isRunning(w, s(30 * 60)));
        assertFalse(SetRun.isRunning(w, s(30 * 60 + 1)));
    }

    @Test
    public void findRunning_tousExercices_laPlusRecente()
    {
        WorkoutSet a1 = set("Curl barre", 0L, null);
        WorkoutSet b1 = set("Curl alterné", 60L, null);
        WorkoutSet b2 = set("Curl alterné", null, null);
        List<WorkoutSet> day = Arrays.asList(a1, b1, b2);

        assertSame(b1, SetRun.findRunning(day, s(90)));
        assertNull(SetRun.findRunning(null, s(90)));
    }

    @Test
    public void setNumber_parExercice()
    {
        WorkoutSet a1 = set("A", null, null);
        WorkoutSet b1 = set("B", null, null);
        WorkoutSet a2 = set("A", null, null);
        List<WorkoutSet> day = Arrays.asList(a1, b1, a2);

        assertEquals(1, SetRun.setNumber(day, a1));
        assertEquals(2, SetRun.setNumber(day, a2));
        assertEquals(1, SetRun.setNumber(day, b1));
        assertEquals(0, SetRun.setNumber(day, set("A", null, null)));
    }
}
