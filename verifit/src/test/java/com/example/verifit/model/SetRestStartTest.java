package com.example.verifit.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

// Repos corrige de la duree de la serie (retour Romain 02/12/2026) : exact quand le debut
// de la serie a ete marque (bouton Start), estime sinon.
public class SetRestStartTest
{
    private static final long T0 = 1_000_000_000_000L;

    private static long s(long seconds)
    {
        return T0 + seconds * 1000L;
    }

    private static WorkoutSet set(String exercise, double reps, Long startSec, Long doneSec)
    {
        WorkoutSet w = new WorkoutSet("2026-12-02", exercise, "Legs", reps, 14.5);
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
    public void estime_ecartMoinsRepsFoisQuatreSecondes()
    {
        // Cas du 02/12/2026 : Pendulum 17.5 x 10 coche, puis 14.5 x 14 coche 11:30 plus tard.
        WorkoutSet s2 = set("Pendulum", 10, null, 0L);
        WorkoutSet s3 = set("Pendulum", 14, null, 690L);
        List<WorkoutSet> day = Arrays.asList(s2, s3);

        SetRest.Rest rest = SetRest.restInDay(day, s3, null);
        assertEquals(690 - 56, rest.seconds);
        assertTrue(rest.estimated);
        assertEquals("repos ~10:34", SetRest.labelAt(day, 1, day));
    }

    @Test
    public void exact_debutMarqueMoinsFinPrecedente()
    {
        WorkoutSet s2 = set("Pendulum", 10, null, 0L);
        WorkoutSet s3 = set("Pendulum", 14, 630L, 690L);
        List<WorkoutSet> day = Arrays.asList(s2, s3);

        SetRest.Rest rest = SetRest.restInDay(day, s3, null);
        assertEquals(630, rest.seconds);
        assertFalse(rest.estimated);
        assertEquals("repos 10:30 · série 1:00", SetRest.labelAt(day, 1, day));
        assertEquals(Long.valueOf(60), SetRest.setDurationSeconds(s3));
        // L'ecart brut ne change pas.
        assertEquals(Long.valueOf(690), SetRest.restSecondsInDay(day, s3));
    }

    @Test
    public void enCours_reposExactAfficheAvantLaCoche()
    {
        WorkoutSet s2 = set("Pendulum", 10, null, 0L);
        WorkoutSet s3 = set("Pendulum", 14, 630L, null);
        List<WorkoutSet> day = Arrays.asList(s2, s3);

        assertEquals("repos 10:30 ▶ en cours", SetRest.labelAt(day, 1, day));
        assertNull(SetRest.setDurationSeconds(s3));
    }

    @Test
    public void enCours_premiereSerieDeLExerciceSansRepos()
    {
        WorkoutSet s1 = set("Pendulum", 5, 10L, null);
        List<WorkoutSet> day = Arrays.asList(s1);

        assertEquals("▶ en cours", SetRest.labelAt(day, 0, day));
    }

    @Test
    public void debutPerime_retombeSurLEstimation()
    {
        // Debut marque 11 min avant la coche (> MAX_SET_SECONDS) : Stop oublie.
        WorkoutSet s1 = set("A", 5, null, 0L);
        WorkoutSet s2 = set("A", 5, 100L, 760L);
        List<WorkoutSet> day = Arrays.asList(s1, s2);

        SetRest.Rest rest = SetRest.restInDay(day, s2, null);
        assertTrue(rest.estimated);
        assertEquals(760 - 20, rest.seconds);
        assertNull(SetRest.setDurationSeconds(s2));
    }

    @Test
    public void maintien_dureeEgaleAuxSecondes()
    {
        WorkoutSet h1 = set("Plank", 60, null, 0L);
        WorkoutSet h2 = set("Plank", 60, null, 300L);
        List<WorkoutSet> day = Arrays.asList(h1, h2);

        assertEquals(240, SetRest.restInDay(day, h2, new HashSet<String>(Collections.singletonList("Plank"))).seconds);
        assertEquals(60, SetRest.restInDay(day, h2, null).seconds);
        assertEquals("repos ~4:00",
                SetRest.labelAt(day, 1, day, new HashSet<String>(Collections.singletonList("Plank"))));
    }

    @Test
    public void estimationNegative_reposInconnu()
    {
        // Superset tres rapproche : 20 s d'ecart pour 10 reps estimees a 40 s.
        WorkoutSet a1 = set("A", 10, null, 0L);
        WorkoutSet a2 = set("A", 10, null, 20L);
        List<WorkoutSet> day = Arrays.asList(a1, a2);

        assertNull(SetRest.restInDay(day, a2, null));
        assertEquals("", SetRest.labelAt(day, 1, day));
    }

    @Test
    public void exact_precedentChercheAvantLeDebutTousExercices()
    {
        // B coche pendant le repos de A : le repos exact de A2 part de B1.
        WorkoutSet a1 = set("A", 5, null, 0L);
        WorkoutSet b1 = set("B", 5, null, 200L);
        WorkoutSet a2 = set("A", 5, 500L, 540L);
        List<WorkoutSet> day = Arrays.asList(a1, a2, b1);

        assertEquals(300, SetRest.restInDay(day, a2, null).seconds);
    }

    @Test
    public void exact_pasDePrecedentAvantLeDebut_inconnu()
    {
        WorkoutSet a1 = set("A", 5, 0L, 30L);
        WorkoutSet a2 = set("A", 5, 10L, 60L);
        List<WorkoutSet> day = Arrays.asList(a1, a2);

        // a2 a demarre avant la coche de a1 : aucune serie cochee avant son debut.
        assertNull(SetRest.restInDay(day, a2, null));
    }

    @Test
    public void restsForDay_premiereSerieDeChaqueExerciceNulle()
    {
        WorkoutSet a1 = set("A", 5, null, 0L);
        WorkoutSet a2 = set("A", 5, 100L, 130L);
        WorkoutSet b1 = set("B", 5, null, 200L);
        List<SetRest.Rest> rests = SetRest.restsForDay(Arrays.asList(a1, a2, b1), null);

        assertNull(rests.get(0));
        assertEquals(100, rests.get(1).seconds);
        assertFalse(rests.get(1).estimated);
        assertNull(rests.get(2));
    }

    @Test
    public void markStarted_gardeQuandOnDecoche()
    {
        WorkoutSet w = set("A", 5, 10L, 40L);
        w.markCompleted(false, s(50));
        assertTrue(w.hasStartTimestamp());
        assertEquals(Long.valueOf(s(10)), w.getStartTimestamp());
    }

    @Test
    public void estimatedSetSeconds_repsInconnus()
    {
        assertEquals(0, SetRest.estimatedSetSeconds(null, false));
        assertEquals(0, SetRest.estimatedSetSeconds(new WorkoutSet("d", "A", "c", null, 10.0), false));
        assertEquals(40, SetRest.estimatedSetSeconds(new WorkoutSet("d", "A", "c", 10.0, 10.0), false));
        assertEquals(10, SetRest.estimatedSetSeconds(new WorkoutSet("d", "A", "c", 10.0, 10.0), true));
    }
}
