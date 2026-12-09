package com.example.verifit;

import static com.example.verifit.TestData.*;
import static org.junit.Assert.*;

import com.example.verifit.model.WorkoutDay;

import org.junit.Test;

// "Delete Workout" (09/12/2026) : DataStorage.removeWorkoutDay retire le jour entier, et
// seulement lui.
public class DeleteWorkoutTest
{
    private static DataStorage storage3Days()
    {
        WorkoutDay d1 = day(set("2026-12-07", "Squat", "Legs", 5, 100), set("2026-12-07", "Squat", "Legs", 5, 100));
        WorkoutDay d2 = day(set("2026-12-08", "Squat", "Legs", 5, 100), set("2026-12-08", "Row", "Back", 10, 50));
        d2.setComment("Cycle A - Force");
        d2.setSessionStartTimestamp(1000L);
        WorkoutDay d3 = day(set("2026-12-09", "Row", "Back", 10, 50));
        return storage(new String[][]{{"Squat", "Legs"}, {"Row", "Back"}}, d1, d2, d3);
    }

    @Test
    public void retireLeJourEntier()
    {
        DataStorage ds = storage3Days();
        WorkoutDay removed = ds.removeWorkoutDay("2026-12-08");

        assertNotNull(removed);
        assertEquals(2, removed.getSets().size());
        assertEquals("Cycle A - Force", removed.getComment());
        assertEquals(-1, ds.getDayPosition("2026-12-08"));
        assertEquals(2, ds.getWorkoutDays().size());
    }

    @Test
    public void lesAutresJoursNeBougentPas()
    {
        DataStorage ds = storage3Days();
        ds.removeWorkoutDay("2026-12-08");

        assertEquals(2, ds.getWorkoutDays().get(ds.getDayPosition("2026-12-07")).getSets().size());
        assertEquals(1, ds.getWorkoutDays().get(ds.getDayPosition("2026-12-09")).getSets().size());
        assertEquals(2, ds.getKnownExercises().size());
    }

    @Test
    public void jourInexistant_rienNeChange()
    {
        DataStorage ds = storage3Days();
        assertNull(ds.removeWorkoutDay("2026-12-01"));
        assertNull(ds.removeWorkoutDay(null));
        assertEquals(3, ds.getWorkoutDays().size());
    }
}
