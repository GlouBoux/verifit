package com.example.verifit.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// "Move Workout" garde l'etat fait des series (retour Romain 04/12/2026).
public class WorkoutSetMoveProgressTest
{
    @Test
    public void serieFaite_gardeCocheHeureEtDebut()
    {
        WorkoutSet source = new WorkoutSet("2026-12-03", "Row", "Back", 11.0, 56.0);
        source.markStarted(1000L);
        source.markCompleted(true, 40_000L);

        WorkoutSet moved = new WorkoutSet("2026-12-02", "Row", "Back", 11.0, 56.0);
        moved.copyProgressFrom(source);

        assertTrue(moved.isCompleted());
        assertEquals(Long.valueOf(40_000L), moved.getTimestamp());
        assertEquals(Long.valueOf(1000L), moved.getStartTimestamp());
    }

    @Test
    public void seriePasFaite_resteDecochee()
    {
        WorkoutSet source = new WorkoutSet("2026-12-03", "Row", "Back", 11.0, 56.0);
        WorkoutSet moved = new WorkoutSet("2026-12-02", "Row", "Back", 11.0, 56.0);
        moved.copyProgressFrom(source);

        assertFalse(moved.isCompleted());
        assertNull(moved.getTimestamp());
        assertNull(moved.getStartTimestamp());
    }
}
