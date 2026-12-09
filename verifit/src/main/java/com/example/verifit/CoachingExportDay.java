package com.example.verifit;

import com.example.verifit.model.SetRest;
import com.example.verifit.model.WorkoutDay;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

// Un jour de seance, pour l'export JSON dedie au pipeline Coaching - voir
// CoachingExportSet pour le detail du contrat et pourquoi ce format est separe du
// modele interne WorkoutDay/WorkoutSet.
public class CoachingExportDay
{
    private final String date;
    // Heure de demarrage du chrono de seance (09/12/2026, WorkoutDay.SessionStartTimestamp),
    // OPTIONNELLE, meme format ISO 8601 avec decalage que CoachingExportSet.completedAt.
    // Absente si le chrono n'a jamais demarre ce jour-la, a ete annule (Cancel Timer) ou
    // pour un jour sauvegarde avant l'existence du chrono. Depuis le 09/12/2026, le chrono
    // ne demarre qu'a la 1re serie cochee du jour (Auto Start actif) ou au bouton Start
    // du dialogue Workout Time ; l'import de seance n'y touche plus. Un Stop puis Resume
    // (pause) ne le change pas : c'est le debut de la seance, pas de sa derniere reprise.
    // Les jours importes avant le 09/12/2026 peuvent encore porter l'heure de l'import.
    private final String sessionStartedAt;
    private final List<CoachingExportSet> sets;

    public CoachingExportDay(String date, List<CoachingExportSet> sets)
    {
        this(date, null, sets);
    }

    public CoachingExportDay(String date, String sessionStartedAt, List<CoachingExportSet> sets)
    {
        this.date = date;
        this.sessionStartedAt = sessionStartedAt;
        this.sets = sets;
    }

    // Point d'entree de l'export (DataStorage.buildCoachingExportJson) et de l'empreinte
    // du re-export (CoachingReexportTracker) : le jour complet, chrono de seance compris,
    // dans le fuseau du telephone.
    public static CoachingExportDay fromWorkoutDay(WorkoutDay day)
    {
        return fromWorkoutDay(day, TimeZone.getDefault());
    }

    public static CoachingExportDay fromWorkoutDay(WorkoutDay day, TimeZone zone)
    {
        return fromWorkoutSets(day.getDate(), day.getSets(), day.getSessionStartTimestamp(), zone);
    }

    // Sans chrono de seance (sessionStartedAt absent), fuseau du telephone.
    public static CoachingExportDay fromWorkoutSets(String date, List<WorkoutSet> daySets)
    {
        return fromWorkoutSets(date, daySets, null, TimeZone.getDefault());
    }

    // Construit le jour a partir des series du modele, en ajoutant le repos reel de
    // chaque serie (SetRest.restSecondsForDay, lot D etape D4) : temps depuis la
    // derniere serie validee du jour, tous exercices confondus (regle du 14/10/2026).
    // sessionStartMillis : debut du chrono de seance (null si inconnu) ; zone : fuseau
    // des horodatages ISO (completedAt, startedAt, sessionStartedAt).
    public static CoachingExportDay fromWorkoutSets(String date, List<WorkoutSet> daySets,
                                                    Long sessionStartMillis, TimeZone zone)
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
            exportSets.add(new CoachingExportSet(set, rests.get(i), exact, SetRest.setDurationSeconds(set), zone));
        }
        String sessionStartedAt = sessionStartMillis == null ? null
                : CoachingExportSet.isoLocal(sessionStartMillis, zone);
        return new CoachingExportDay(date, sessionStartedAt, exportSets);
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
