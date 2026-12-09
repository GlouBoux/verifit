package com.example.verifit.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

// "pause" au lieu de "repos" au-dela de PAUSE_FACTOR fois la duree du minuteur (09/12/2026).
public class SetRestPauseTest
{
    private static final long T0 = 1_000_000_000_000L;
    private static final long TIMER = 180;

    private static WorkoutSet checked(long timestamp, double reps)
    {
        WorkoutSet s = new WorkoutSet("2026-12-09", "Squat", "Legs", reps, 100.0);
        s.markCompleted(true, timestamp);
        return s;
    }

    private static String label(List<WorkoutSet> sets, long timer)
    {
        return SetRest.labelAt(sets, 1, sets, null, timer);
    }

    @Test
    public void reposNormal_resteRepos()
    {
        // Ecart 220 s, 5 reps estimees a 20 s : repos ~3:20, sous 2 x 180 s.
        List<WorkoutSet> sets = Arrays.asList(checked(T0, 5), checked(T0 + 220_000L, 5));
        assertEquals("repos ~3:20", label(sets, TIMER));
    }

    @Test
    public void ecartTresLong_devientPause()
    {
        // Ecart 620 s - 20 s = 600 s estimes, plus de 2 x 180 s.
        List<WorkoutSet> sets = Arrays.asList(checked(T0, 5), checked(T0 + 620_000L, 5));
        assertEquals("pause ~10:00", label(sets, TIMER));
    }

    @Test
    public void seuilExact_resteRepos()
    {
        // 360 s pile = 2 x 180 : pas encore une pause.
        List<WorkoutSet> sets = Arrays.asList(checked(T0, 5), checked(T0 + 380_000L, 5));
        assertEquals("repos ~6:00", label(sets, TIMER));
    }

    @Test
    public void reposExactAvecStart_aussiClasse()
    {
        WorkoutSet next = new WorkoutSet("2026-12-09", "Squat", "Legs", 5.0, 100.0);
        next.markStarted(T0 + 500_000L);
        next.markCompleted(true, T0 + 530_000L);
        List<WorkoutSet> sets = Arrays.asList(checked(T0, 5), next);
        assertEquals("pause 8:20 · série 0:30", label(sets, TIMER));
    }

    @Test
    public void dureeDuMinuteurInconnue_jamaisDePause()
    {
        List<WorkoutSet> sets = Arrays.asList(checked(T0, 5), checked(T0 + 620_000L, 5));
        assertEquals("repos ~10:00", label(sets, 0));
        assertEquals("repos ~10:00", SetRest.labelAt(sets, 1, sets, null));
    }

    @Test
    public void isPause_bornes()
    {
        assertFalse(SetRest.isPause(null, TIMER));
        assertFalse(SetRest.isPause(new SetRest.Rest(360, true), TIMER));
        assertTrue(SetRest.isPause(new SetRest.Rest(361, false), TIMER));
        assertFalse(SetRest.isPause(new SetRest.Rest(9999, true), 0));
    }
}
