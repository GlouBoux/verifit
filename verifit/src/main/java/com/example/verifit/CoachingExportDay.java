package com.example.verifit;

import com.example.verifit.model.SetRest;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.List;

// Un jour de seance, pour l'export JSON dedie au pipeline Coaching - voir
// CoachingExportSet pour le detail du contrat et pourquoi ce format est separe du
// modele interne WorkoutDay/WorkoutSet.
public class CoachingExportDay
{
    private final String date;
    private final List<CoachingExportSet> sets;

    public CoachingExportDay(String date, List<CoachingExportSet> sets)
    {
        this.date = date;
        this.sets = sets;
    }

    // Construit le jour a partir des series du modele, en ajoutant le repos reel de
    // chaque serie (SetRest.restSecondsForDay, lot D etape D4) : temps depuis la
    // derniere serie validee du jour, tous exercices confondus (regle du 14/10/2026).
    public static CoachingExportDay fromWorkoutSets(String date, List<WorkoutSet> daySets)
    {
        List<Long> rests = SetRest.restSecondsForDay(daySets);
        List<CoachingExportSet> exportSets = new ArrayList<CoachingExportSet>();
        for (int i = 0; i < daySets.size(); i++)
        {
            WorkoutSet set = daySets.get(i);
            // Repos exact et duree reelle (02/12/2026) : seulement si le debut de la serie
            // a ete marque ; pas de repos pour la 1re serie de l'exercice (meme regle
            // que restSeconds).
            Long exact = isLaterSetOfExercise(daySets, i) ? SetRest.exactRestSecondsInDay(daySets, set) : null;
            exportSets.add(new CoachingExportSet(set, rests.get(i), exact, SetRest.setDurationSeconds(set)));
        }
        return new CoachingExportDay(date, exportSets);
    }

    // Vrai si une serie du meme exercice precede la serie i dans la liste du jour.
    private static boolean isLaterSetOfExercise(List<WorkoutSet> daySets, int i)
    {
        String name = daySets.get(i).getExerciseName() == null ? "" : daySets.get(i).getExerciseName();
        for (int j = 0; j < i; j++)
        {
            String other = daySets.get(j).getExerciseName() == null ? "" : daySets.get(j).getExerciseName();
            if (other.equals(name))
            {
                return true;
            }
        }
        return false;
    }
}
