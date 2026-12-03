package com.example.verifit.model;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

// "Move Workout" : le commentaire de seance suit la seance deplacee (retour Romain 03/12/2026).
public class WorkoutDayMovedCommentTest
{
    @Test
    public void destinationSansCommentaire_reprendLeCommentaire()
    {
        WorkoutDay day = new WorkoutDay();
        day.receiveMovedComment("Cycle A Force");
        assertEquals("Cycle A Force", day.getComment());
    }

    @Test
    public void destinationAvecCommentaire_ajouteALaLigne()
    {
        WorkoutDay day = new WorkoutDay();
        day.setComment("Genou un peu sensible");
        day.receiveMovedComment("Cycle B Volume");
        assertEquals("Genou un peu sensible\nCycle B Volume", day.getComment());
    }

    @Test
    public void memeCommentaire_pasDeDoublon()
    {
        WorkoutDay day = new WorkoutDay();
        day.setComment("Cycle A Force");
        day.receiveMovedComment("Cycle A Force");
        assertEquals("Cycle A Force", day.getComment());
    }

    @Test
    public void commentaireVideOuNull_neChangeRien()
    {
        WorkoutDay day = new WorkoutDay();
        day.setComment("Cycle A Force");
        day.receiveMovedComment("");
        day.receiveMovedComment(null);
        assertEquals("Cycle A Force", day.getComment());
    }
}
