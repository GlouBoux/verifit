package com.example.verifit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.verifit.model.WorkoutSet;

import org.junit.Test;

// Minuteur de repos lance a la coche d'une serie de travail du jour (09/12/2026).
public class RestTimerAutoStartTest
{
    private static final String TODAY = "2026-12-09";

    private static WorkoutSet set(String date)
    {
        return new WorkoutSet(date, "Squat", "Legs", 5.0, 100.0);
    }

    @Test
    public void serieDeTravailCocheeAujourdhui_lanceLeMinuteur()
    {
        assertTrue(RestTimerAutoStart.shouldStartOnCheck(set(TODAY), true, TODAY));
    }

    @Test
    public void serieAjouteeALaMainSansPlan_compteCommeTravail()
    {
        WorkoutSet s = set(TODAY);
        s.setPlanComment(null);
        assertTrue(RestTimerAutoStart.shouldStartOnCheck(s, true, TODAY));
    }

    @Test
    public void serieDuPlanAvecAnalyse_compteCommeTravail()
    {
        WorkoutSet s = set(TODAY);
        s.setPlanComment("Rep max - vs 18 kg - theorique 20 kg - filet 3 reps");
        assertTrue(RestTimerAutoStart.shouldStartOnCheck(s, true, TODAY));
    }

    @Test
    public void echauffement_neLancePasLeMinuteur()
    {
        WorkoutSet plan = set(TODAY);
        plan.setPlanComment("Échauffement");
        assertFalse(RestTimerAutoStart.shouldStartOnCheck(plan, true, TODAY));

        // Echauffement ajoute a la main, reconnu par sa note.
        WorkoutSet note = new WorkoutSet(TODAY, "Squat", "Legs", 8.0, 60.0, "echauffement 2");
        assertFalse(RestTimerAutoStart.shouldStartOnCheck(note, true, TODAY));
    }

    @Test
    public void decocher_neLancePasLeMinuteur()
    {
        assertFalse(RestTimerAutoStart.shouldStartOnCheck(set(TODAY), false, TODAY));
    }

    @Test
    public void correctionDUneAncienneSeance_neLancePasLeMinuteur()
    {
        assertFalse(RestTimerAutoStart.shouldStartOnCheck(set("2026-12-08"), true, TODAY));
        assertFalse(RestTimerAutoStart.shouldStartOnCheck(set(TODAY), true, null));
        assertFalse(RestTimerAutoStart.shouldStartOnCheck(null, true, TODAY));
    }

    @Test
    public void actifParDefaut()
    {
        assertTrue(RestTimerAutoStart.DEFAULT_ENABLED);
    }
}
