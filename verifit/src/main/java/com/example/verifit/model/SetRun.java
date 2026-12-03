package com.example.verifit.model;

import java.util.List;

/**
 * Serie EN COURS, demarree par le bouton Start et terminee par Stop (retour Romain
 * 03/12/2026, remplace l'appui long sur la case "serie faite", invisible a l'usage).
 *
 * Start pose le debut de la serie (WorkoutSet.markStarted()), Stop la coche
 * (WorkoutSet.markCompleted()) : la duree de la serie et le repos exact en decoulent
 * (voir SetRest). Une serie est "en cours" tant qu'elle a un debut, n'est pas cochee, et
 * que ce debut date de moins de MAX_RUN_SECONDS (au-dela : Start oublie, on l'ignore pour
 * ne pas laisser la barre affichee indefiniment).
 *
 * Classe pure (aucune dependance Android) : testee par SetRunTest.
 */
public final class SetRun
{
    public static final long MAX_RUN_SECONDS = SetRest.MAX_REST_SECONDS;

    private SetRun() {}

    // Vrai si la serie est en cours a l'instant donne.
    public static boolean isRunning(WorkoutSet set, long nowMillis)
    {
        if (set == null || set.isCompleted() || !set.hasStartTimestamp())
        {
            return false;
        }
        long elapsed = nowMillis - set.getStartTimestamp();
        return elapsed >= 0 && elapsed <= MAX_RUN_SECONDS * 1000L;
    }

    // Serie en cours du jour (la plus recemment demarree s'il y en a plusieurs), ou null.
    public static WorkoutSet findRunning(List<WorkoutSet> daySets, long nowMillis)
    {
        if (daySets == null)
        {
            return null;
        }
        WorkoutSet best = null;
        for (WorkoutSet set : daySets)
        {
            if (isRunning(set, nowMillis)
                    && (best == null || set.getStartTimestamp() > best.getStartTimestamp()))
            {
                best = set;
            }
        }
        return best;
    }

    // Numero de la serie parmi celles du meme exercice ce jour-la (1 pour la premiere),
    // dans l'ordre de la liste ; 0 si elle n'y est pas.
    public static int setNumber(List<WorkoutSet> daySets, WorkoutSet set)
    {
        if (daySets == null || set == null)
        {
            return 0;
        }
        int number = 0;
        for (WorkoutSet candidate : daySets)
        {
            if (sameExercise(candidate, set))
            {
                number++;
                if (candidate == set)
                {
                    return number;
                }
            }
        }
        return 0;
    }

    // Temps ecoule depuis le debut, "0:42" ou "12:05" (jamais negatif).
    public static String elapsedLabel(WorkoutSet set, long nowMillis)
    {
        if (set == null || !set.hasStartTimestamp())
        {
            return "";
        }
        long seconds = Math.max(0, (nowMillis - set.getStartTimestamp()) / 1000L);
        return SetRest.formatRest(seconds);
    }

    private static boolean sameExercise(WorkoutSet a, WorkoutSet b)
    {
        String na = a.getExerciseName() == null ? "" : a.getExerciseName();
        String nb = b.getExerciseName() == null ? "" : b.getExerciseName();
        return na.equals(nb);
    }
}
