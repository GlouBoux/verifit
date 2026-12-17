package com.example.verifit;

import static com.example.verifit.TestData.*;
import static org.junit.Assert.*;

import com.example.verifit.model.WorkoutDay;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/**
 * Annulation d'une seance planifiee (lot M6a.3, 17/12/2026) : PendingPlanRemoval.carnetRemovals,
 * carnetSummary et forDate. Le plan d'EngineTestData.plans contient un seul exercice, Assisted
 * Pelican, seance du 2026-11-19.
 */
public class PlanRemovalCarnetTest
{
    private static final String DATE = "2026-11-19";
    private static final String PLAN = "Seance_Volume_CycleA_2026-12-10_00-20-00.json";
    private static final String OTHER = "Seance_Force_CycleB_2026-12-04_01-43-00.json";
    private static final String PELICAN = "Assisted Pelican";
    private static final String ROW = "Row TG";

    private static WorkoutSet planned(String exercise, double reps, double weight, String plan, boolean done)
    {
        WorkoutSet s = set(DATE, exercise, "Back", reps, weight);
        s.setPlannedReps(reps);
        s.setPlannedWeight(weight);
        s.setPlanComment(plan);
        s.setCompleted(done);
        return s;
    }

    private static PendingPlanRemoval.Entry entry()
    {
        for (PendingPlanRemoval.Entry e : PendingPlanRemoval.list(EngineTestData.plans(OTHER, PLAN)))
        {
            if (e.fileName.equals(PLAN))
            {
                return e;
            }
        }
        throw new AssertionError("plan absent");
    }

    private static List<String> describe(WorkoutDay d)
    {
        List<String> out = new ArrayList<String>();
        for (WorkoutSet s : d.getSets())
        {
            out.add(s.getExerciseName() + " " + s.getReps().intValue() + "x" + s.getWeight() + (s.isCompleted() ? " ✓" : ""));
        }
        return out;
    }

    @Test
    public void entree_nomsDesExercicesDuPlan()
    {
        assertEquals(Arrays.asList(PELICAN), entry().exerciseNames);
        assertEquals(1, entry().exercises);
    }

    @Test
    public void forDate_plansDuJourSeulement()
    {
        String plans = EngineTestData.plans(OTHER, PLAN);
        List<PendingPlanRemoval.Entry> day = PendingPlanRemoval.forDate(plans, DATE);
        assertFalse(day.isEmpty());
        for (PendingPlanRemoval.Entry e : day)
        {
            assertEquals(DATE, e.sessionDate);
        }
        assertTrue(PendingPlanRemoval.forDate(plans, "2030-01-01").isEmpty());
    }

    @Test
    public void carnet_seulesLesSeriesPrevuesNonCocheesDesExercicesDuPlan()
    {
        WorkoutSet done = planned(PELICAN, 6, 30, "Échauffement", true);
        WorkoutSet open1 = planned(PELICAN, 3, 52.5, "S1", false);
        WorkoutSet open2 = planned(PELICAN, 5, 47.5, "S2", false);
        WorkoutSet manual = set(DATE, PELICAN, "Back", 12, 30);   // ajoutee a la main
        WorkoutSet otherExercise = planned(ROW, 8, 60, "S1 row", false);  // pas dans le plan
        WorkoutDay d = day(done, open1, open2, manual, otherExercise);

        List<PlannedSetReplacement.Result> removals = PendingPlanRemoval.carnetRemovals(d.getSets(), entry());
        assertEquals(1, removals.size());
        assertEquals(Arrays.asList(open1, open2), removals.get(0).removed);
        assertEquals("Carnet du 2026-11-19 : 2 série(s) prévue(s) non cochée(s) retirée(s) (1 exercice(s)), "
                + "1 série(s) cochée(s) gardée(s). Les séries ajoutées à la main restent.",
                PendingPlanRemoval.carnetSummary(removals, DATE));

        DataStorage ds = storage(new String[][] { {PELICAN, "Back"}, {ROW, "Back"} }, d);
        for (PlannedSetReplacement.Result r : removals)
        {
            ds.applyPlannedSetReplacement(DATE, r, null);
        }
        assertEquals(Arrays.asList(PELICAN + " 6x30.0 ✓", PELICAN + " 12x30.0", ROW + " 8x60.0"), describe(d));
    }

    @Test
    public void carnet_rienAFaire()
    {
        WorkoutDay d = day(planned(PELICAN, 6, 30, "Échauffement", true), planned(ROW, 8, 60, "S1 row", false));
        List<PlannedSetReplacement.Result> removals = PendingPlanRemoval.carnetRemovals(d.getSets(), entry());
        assertEquals("exercice du plan avec une série cochée seulement", 1, removals.size());
        assertTrue(removals.get(0).removed.isEmpty());
        assertEquals("Carnet du 2026-11-19 : aucune série prévue non cochée à retirer.",
                PendingPlanRemoval.carnetSummary(removals, DATE));
    }

    @Test
    public void carnet_toutRetire_jourVide()
    {
        WorkoutDay d = day(planned(PELICAN, 3, 52.5, "S1", false));
        DataStorage ds = storage(new String[][] { {PELICAN, "Back"} }, d);
        for (PlannedSetReplacement.Result r : PendingPlanRemoval.carnetRemovals(d.getSets(), entry()))
        {
            ds.applyPlannedSetReplacement(DATE, r, null);
        }
        assertEquals(-1, ds.getDayPosition(DATE));
    }

    @Test
    public void carnet_planSansDate_aucunRetrait()
    {
        String plans = "{\"version\": 1, \"plans\": [{\"fichier\": \"" + PLAN + "\", \"contenu\": \"pas du json {\"}]}\n";
        PendingPlanRemoval.Entry e = PendingPlanRemoval.list(plans).get(0);
        WorkoutDay d = day(planned(PELICAN, 3, 52.5, "S1", false));
        assertTrue(PendingPlanRemoval.carnetRemovals(d.getSets(), e).isEmpty());
    }
}
