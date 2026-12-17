package com.example.verifit;

import static android.content.Context.MODE_PRIVATE;
import static androidx.constraintlayout.motion.utils.Oscillator.TAG;

import static com.example.verifit.ui.MainActivity.EXPORT_FILENAME;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import com.example.verifit.model.Exercise;
import com.example.verifit.model.Goal;
import com.example.verifit.model.SupersetGroup;
import com.example.verifit.model.ImportedExercise;
import com.example.verifit.model.ImportedSession;
import com.example.verifit.model.ImportedSet;
import com.example.verifit.model.RepsWeight;
import com.example.verifit.model.WorkoutDay;
import com.example.verifit.model.WorkoutExercise;
import com.example.verifit.model.WorkoutSet;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Type;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

public class DataStorage {

    ArrayList<WorkoutDay> workoutDays = new ArrayList<WorkoutDay>();
    ArrayList<Exercise> knownExercises = new ArrayList<Exercise>(); // Initialized with hardcoded exercises
    ArrayList<Goal> goals = new ArrayList<Goal>(); // "Goals" (Vague 4, item 14) - persiste en JSON comme knownExercises ci-dessus
    HashMap<String,Double> volumePRs = new HashMap<String,Double>();
    HashMap<String, RepsWeight> setVolumePRs = new HashMap<String, RepsWeight>(); // model/RepsWeight plutot qu'android.util.Pair : voir sa javadoc (lot C.1)
    HashMap<String,Double> actualOneRepMaxPRs = new HashMap<String,Double>();
    HashMap<String,Double> estimatedOneRMPRs = new HashMap<String,Double>();
    HashMap<String,Double> maxRepsPRs = new HashMap<String,Double>();
    HashMap<String,Double> maxWeightPRs = new HashMap<String,Double>();
    HashMap<String,Double> lastTimeVolume = new HashMap<String,Double>(); // Holds last workout's volume for each exercise
    ArrayList<WorkoutDay> infiniteWorkoutDays = new ArrayList<WorkoutDay>(); // Used to populate the viewPager object in MainActivity with "infinite" days
    HashMap<String, WorkoutSet> maxVolumeSetPRs = new HashMap<String, WorkoutSet>();
    HashMap<String, WorkoutSet> maxRepsSetPRs = new HashMap<String, WorkoutSet>();
    HashMap<String, WorkoutSet> maxWeightSetPRs = new HashMap<String, WorkoutSet>();

    // Revue d'architecture du 28/09/2026 (point 1.2) : vrais tant que les donnees n'ont
    // pas ete relues depuis la sauvegarde (ou definies explicitement par un import CSV /
    // un effacement volontaire). Jusqu'ici seule MainActivity chargeait les donnees : si
    // Android tuait l'app en arriere-plan puis recreait directement un autre ecran (ex.
    // l'ecran de saisie au retour de la salle), dataStorage repartait VIDE et la premiere
    // sauvegarde ecrasait tout l'historique. Desormais ensureLoaded() est appele a la
    // creation de CHAQUE ecran (VerifitApplication), et saveWorkoutData()/
    // saveKnownExerciseData() refusent d'ecrire tant que le chargement n'a pas eu lieu.
    private boolean workoutDataLoaded = false;
    private boolean knownExercisesLoaded = false;

    // Lot S1 de la revue securite du 27/10/2026 (point C3, voir StorageCheck) : etat du
    // dernier chargement. Tant qu'une partie est illisible (ou les seances disparues),
    // rien n'est enregistre et l'ecran de recuperation (ui/RecoveryDialog) s'affiche.
    private StorageCheck.Status workoutsStatus = StorageCheck.Status.OK;
    private int expectedSetCount = StorageCheck.UNKNOWN_COUNT;
    private boolean knownExercisesUnreadable = false;
    private boolean goalsUnreadable = false;
    // Parties dont une copie brute a deja ete ecrite dans Documents (une fois par process).
    private final HashSet<String> unreadableCopies = new HashSet<String>();
    // Compteur de series de la derniere sauvegarde, dans un fichier de preferences SEPARE
    // de "shared preferences" : il survit si ce dernier devient illisible.
    private static final String GUARD_PREFS = "storage_guard";
    private static final String GUARD_SET_COUNT = "workouts_set_count";

    // Lot D, etape D9 (05/10/2026) : re-export automatique du fichier Coaching quand une
    // seance DEJA ARRETEE est corrigee (reps, poids, note, case "faite", ajout ou
    // suppression de serie). Voir CoachingReexportTracker pour la regle et
    // scheduleCoachingReexport() plus bas pour le declenchement.
    private final CoachingReexportTracker coachingReexportTracker = new CoachingReexportTracker();
    private Handler coachingReexportHandler;
    private Runnable pendingCoachingReexport;
    // Delai avant re-export : regroupe une rafale de corrections (plusieurs series de
    // suite) en un seul ecrit, au lieu d'un fichier reecrit puis resynchronise a chaque tap.
    private static final long COACHING_REEXPORT_DELAY_MS = 3000L;

    // Charge (une seule fois par process) seances, exercices connus et objectifs depuis
    // la sauvegarde. Appele par VerifitApplication a la creation de chaque Activity,
    // avant le code propre de l'ecran - voir le commentaire des drapeaux ci-dessus.
    public void ensureLoaded(Context context)
    {
        Context appContext = context.getApplicationContext();
        loadWorkoutData(appContext);
        loadKnownExercisesData(appContext);
        loadGoalsData(appContext);
    }


    public HashMap<String, WorkoutSet> getMaxVolumeSetPRs() {
        return maxVolumeSetPRs;
    }

    public HashMap<String, WorkoutSet> getMaxRepsSetPRs() {
        return maxRepsSetPRs;
    }

    public HashMap<String, WorkoutSet> getMaxWeightSetPRs() {
        return maxWeightSetPRs;
    }

    public ArrayList<WorkoutDay> getWorkoutDays() {
        return workoutDays;
    }

    public ArrayList<Exercise> getKnownExercises() {
        return knownExercises;
    }

    public HashMap<String, Double> getVolumePRs() {
        return volumePRs;
    }

    public HashMap<String, RepsWeight> getSetVolumePRs() {
        return setVolumePRs;
    }

    public HashMap<String, Double> getActualOneRepMaxPRs() {
        return actualOneRepMaxPRs;
    }

    public HashMap<String, Double> getEstimatedOneRMPRs() {
        return estimatedOneRMPRs;
    }

    public HashMap<String, Double> getMaxRepsPRs() {
        return maxRepsPRs;
    }

    public HashMap<String, Double> getMaxWeightPRs() {
        return maxWeightPRs;
    }

    public ArrayList<WorkoutDay> getInfiniteWorkoutDays() {
        return infiniteWorkoutDays;
    }

    // Returns index of day
    public int getDayPosition(String Date)
    {
        for(int i = 0; i < workoutDays.size(); i++)
        {
            if(workoutDays.get(i).getDate().equals(Date))
            {
                return i;
            }
        }
        return -1;
    }

    // --- Copy/Move a Workout (Vague 3 du plan de migration, retour Romain 07/09/2026) ---

    // Date ("yyyy-MM-dd") du jour avec des series le plus recent STRICTEMENT AVANT
    // beforeDate, ou null s'il n'y en a aucun. Sert a "Copy Previous Workout" (raccourci
    // qui saute l'etape de choix manuel du jour source dans le calendrier) - la
    // comparaison lexicographique suffit puisque le format "yyyy-MM-dd" est trie
    // naturellement dans l'ordre chronologique.
    public String getMostRecentWorkoutDateBefore(String beforeDate)
    {
        String mostRecent = null;
        for (WorkoutDay day : workoutDays)
        {
            String date = day.getDate();
            if (day.getSets() == null || day.getSets().isEmpty())
            {
                continue;
            }
            if (date.compareTo(beforeDate) >= 0)
            {
                continue;
            }
            if (mostRecent == null || date.compareTo(mostRecent) > 0)
            {
                mostRecent = date;
            }
        }
        return mostRecent;
    }

    // Copie les series des exercices nommes depuis sourceDate vers destinationDate (les
    // deux peuvent etre le meme jour dans le cas degenere, meme si l'UI ne propose pas
    // ce cas). Chaque serie copiee est un WorkoutSet TOUT NEUF (nouvelle date, pas
    // d'id/timestamp/valeurs "prevues" repris du set source - voir les champs laisses a
    // leur valeur par defaut dans le constructeur utilise) plutot qu'un WorkoutSet
    // partage entre les deux jours, pour que modifier la copie n'affecte jamais
    // l'original. Cree destinationDate dans workoutDays s'il n'existe pas encore.
    // Retourne le nombre de series copiees (0 si sourceDate/exerciseNames ne
    // correspond a rien - l'appelant peut alors avertir l'utilisateur sans avoir
    // modifie quoi que ce soit).
    // keepProgress (BUG corrige, retour Romain 04/12/2026) : vrai pour "Move Workout",
    // qui doit garder les coches, leurs heures et les debuts de serie (une seance
    // deplacee perdait tout, donc repos et export Coaching) ; faux pour "Copy Workout",
    // dont les copies sont des series a refaire.
    public int copySetsToDay(String sourceDate, String destinationDate, List<String> exerciseNames,
                             boolean keepProgress)
    {
        int sourceDayPosition = getDayPosition(sourceDate);
        if (sourceDayPosition < 0)
        {
            return 0;
        }

        WorkoutDay sourceDay = workoutDays.get(sourceDayPosition);
        List<WorkoutSet> setsToCopy = new ArrayList<WorkoutSet>();
        for (WorkoutSet set : sourceDay.getSets())
        {
            if (exerciseNames.contains(set.getExerciseName()))
            {
                setsToCopy.add(set);
            }
        }

        if (setsToCopy.isEmpty())
        {
            return 0;
        }

        int destinationDayPosition = getDayPosition(destinationDate);
        WorkoutDay destinationDay;
        if (destinationDayPosition >= 0)
        {
            destinationDay = workoutDays.get(destinationDayPosition);
        }
        else
        {
            destinationDay = new WorkoutDay();
            destinationDay.setDate(destinationDate);
            workoutDays.add(destinationDay);
        }

        for (WorkoutSet set : setsToCopy)
        {
            WorkoutSet copy = new WorkoutSet(destinationDate, set.getExerciseName(), set.getCategory(), set.getReps(), set.getWeight(), set.getComment());
            // Le plan du script suit la copie, comme le faisait avant lui le commentaire
            // unique (sinon "Copy Workout" ferait disparaitre le texte d'analyse d'une
            // seance importee, alors qu'il etait recopie jusqu'ici).
            copy.setPlanComment(set.getPlanComment());
            // BUG corrige (retour Romain 28/09/2026, badge Ecart Prevu/Realise absent
            // apres "Move Workout") : les valeurs prevues (plannedReps/plannedWeight)
            // n'etaient PAS recopiees ici - le constructeur ci-dessus les laisse a leur
            // valeur par defaut (null), donc hasDiscrepancy() redevenait
            // silencieusement faux pour toute serie deplacee/copiee, meme avec un
            // ecart reel deja logue avant le Move. C'etait deja note comme correctif
            // "B" a faire dans verifit-uat-retours-2026-09-21.md (cas 3) - jamais
            // code jusqu'ici. "Move Workout" (MainActivity/DayActivity.moveWorkout())
            // utilise cette meme methode puis supprime le jour source - c'est donc
            // le chemin qui a expose ce manque en premier, mais "Copy Workout"
            // partage exactement le meme risque.
            copy.setPlannedReps(set.getPlannedReps());
            copy.setPlannedWeight(set.getPlannedWeight());
            if (keepProgress)
            {
                copy.copyProgressFrom(set);
            }
            destinationDay.addSet(copy);
        }

        return setsToCopy.size();
    }

    // "Move a Workout" de la seance ENTIERE (tous les exercices coches) : le commentaire
    // de seance suit les series vers la destination (voir
    // WorkoutDay.receiveMovedComment()). A appeler apres copySetsToDay() et AVANT
    // removeExerciseSetsFromDay(), qui supprime le jour source une fois vide.
    public void moveWorkoutComment(String sourceDate, String destinationDate)
    {
        int sourceDayPosition = getDayPosition(sourceDate);
        int destinationDayPosition = getDayPosition(destinationDate);
        if (sourceDayPosition < 0 || destinationDayPosition < 0)
        {
            return;
        }
        WorkoutDay sourceDay = workoutDays.get(sourceDayPosition);
        WorkoutDay destinationDay = workoutDays.get(destinationDayPosition);
        destinationDay.receiveMovedComment(sourceDay.getComment());
        sourceDay.setComment("");

        // Chrono de la seance (retour Romain 04/12/2026) : il suit aussi la seance, sauf si
        // le jour d'arrivee a deja le sien (on ne l'ecrase pas).
        if (destinationDay.getSessionStartTimestamp() == null && sourceDay.getSessionStartTimestamp() != null)
        {
            destinationDay.setSessionStartTimestamp(sourceDay.getSessionStartTimestamp());
            destinationDay.setSessionEndTimestamp(sourceDay.getSessionEndTimestamp());
            sourceDay.cancelSession();
        }
    }

    // Retire les series des exercices nommes du jour donne - utilise par "Move a
    // Workout" APRES copySetsToDay() vers la destination, pour ne pas dupliquer les
    // series (voir MainActivity/DayActivity.moveWorkout()). Supprime le jour lui-meme
    // de workoutDays s'il ne reste plus aucune serie, meme logique que
    // la suppression d'exercices selectionnes (DayActions).
    // Renvoie le nombre de series retirees (0 si le jour n'existe pas ou n'a aucune
    // serie de ces exercices).
    public int removeExerciseSetsFromDay(String date, List<String> exerciseNames)
    {
        int dayPosition = getDayPosition(date);
        if (dayPosition < 0)
        {
            return 0;
        }

        WorkoutDay day = workoutDays.get(dayPosition);
        List<WorkoutSet> setsToRemove = new ArrayList<WorkoutSet>();
        for (WorkoutSet set : day.getSets())
        {
            if (exerciseNames.contains(set.getExerciseName()))
            {
                setsToRemove.add(set);
            }
        }

        day.removeSets(setsToRemove);

        if (day.getSets().isEmpty())
        {
            workoutDays.remove(dayPosition);
        }
        return setsToRemove.size();
    }

    // Returns index of exercise
    public int getExercisePosition(String Date, String exerciseName)
    {
        int day_position = getDayPosition(Date);

        // The day doesn't even have an exercise
        if (day_position == -1)
        {
            return -1;
        }

        ArrayList<WorkoutExercise> Exercises = workoutDays.get(day_position).getExercises();

        for(int i = 0; i < Exercises.size(); i++)
        {
            if(Exercises.get(i).getExercise().equals(exerciseName))
            {
                return i;
            }
        }
        return -1;
    }

    // Lit les lignes du CSV (la premiere est l'en-tete) dans une NOUVELLE liste, sans
    // toucher aux donnees de l'app. Leve IllegalArgumentException avec le numero de
    // ligne (tel qu'affiche dans un tableur, en-tete = ligne 1) si une ligne a moins de 5
    // colonnes ou des reps/poids non numeriques. Les lignes entierement vides sont
    // ignorees.
    public static ArrayList<WorkoutSet> parseCsvSets(List csvList)
    {
        ArrayList<WorkoutSet> parsed = new ArrayList<WorkoutSet>();

        // i = 1 since first row is only Strings
        for(int i = 1; i < csvList.size(); i++)
        {
            String[] row = (String[]) csvList.get(i);
            int lineNumber = i + 1;

            if (row.length == 0 || (row.length == 1 && row[0].trim().isEmpty()))
            {
                continue;
            }
            if (row.length < 5)
            {
                throw new IllegalArgumentException("ligne " + lineNumber + " incomplète (" + row.length + " colonnes au lieu d'au moins 5)");
            }

            String Date = row[0];
            String Exercise = row[1];
            String Category = row[2];
            // Ordre reel des colonnes (voir l'en-tete ecrit par writeFile()) :
            // 4e = "Weight (kg)", 5e = "Reps". Les anciens noms de variables (Reps pour
            // row[3], Weight pour row[4]) etaient inverses ; renommes le 29/09/2026 sans
            // changer le resultat de l'import.
            String WeightText = row[3];
            String RepsText = row[4];

            String Comment = "";

            if(row.length >= 6)
            {
                Comment = row[5];
            }

            // Colonne "Is Completed" (Mark Sets Complete, retour Romain 17/09/2026) -
            // absente d'un CSV genere avant l'ajout de cette fonctionnalite (5 ou 6
            // colonnes) : reste a false par defaut, coherent avec la decision 1 de
            // claude/fitnotes-feature-mark-sets-complete.md. Presente (7e colonne) pour
            // un CSV issu du script scripts/convert_fitnotes_to_verifit_csv.py mis a
            // jour, ou d'un export de l'app (writeFile() ci-dessous) - voir la decision
            // migration du meme document.
            boolean isCompleted = false;
            if(row.length >= 7)
            {
                isCompleted = Boolean.parseBoolean(row[6]);
            }

            // Colonne "Plan Comment" (8e, retour Romain 21/09/2026 - commentaires "plan"
            // du script separes de la note perso, voir WorkoutSet.planComment) : absente
            // d'un CSV genere avant cet ajout (7 colonnes ou moins) - reste vide, aucune
            // valeur inventee. Ecrite par writeFile() ci-dessous, qui remplace virgules
            // et retours a la ligne dans les commentaires (ce lecteur decoupe sur ",").
            String PlanComment = "";
            if(row.length >= 8)
            {
                PlanComment = row[7];
            }

            double weightValue;
            double repsValue;
            try
            {
                weightValue = Double.parseDouble(WeightText.trim());
                repsValue = Double.parseDouble(RepsText.trim());
            }
            catch (NumberFormatException e)
            {
                throw new IllegalArgumentException("ligne " + lineNumber + " : poids ou reps non numérique (\"" + WeightText + "\", \"" + RepsText + "\")");
            }
            // Lot S2 (revue securite du 27/10/2026) : parseDouble accepte "NaN" et
            // "Infinity", qui feraient ensuite echouer toutes les sauvegardes.
            String valueProblem = SetValueRules.restoreProblem(weightValue, repsValue);
            if (valueProblem != null)
            {
                throw new IllegalArgumentException("ligne " + lineNumber + " : " + valueProblem);
            }

            WorkoutSet workoutSet = new WorkoutSet(Date,Exercise,Category,repsValue,weightValue,Comment);
            workoutSet.setCompleted(isCompleted);
            workoutSet.setPlanComment(PlanComment);
            parsed.add(workoutSet);
        }

        return parsed;
    }

    // Reconstruit workoutDays a partir des series lues dans un CSV (import complet).
    private void setsToEverything(List<WorkoutSet> sets)
    {
        Set<String> days = new TreeSet<String>();
        workoutDays.clear();

        for(int i = 0; i < sets.size(); i++)
        {
            days.add(sets.get(i).getDate());
        }


        Iterator<String> it = days.iterator();

        // Construct Workout_Days Array List
        while (it.hasNext())
        {
            String Date = it.next();
            WorkoutDay temp_day = new WorkoutDay();

            for(int i = 0; i < sets.size(); i++)
            {
                // If Date matches add Set Object to Workout_Day Object
                if(Date.equals(sets.get(i).getDate()))
                {
                    temp_day.addSet(sets.get(i));
                }
            }
            workoutDays.add(temp_day);
        }
    }

    // Initialized KnownExercises ArrayList with some hardcoded exercises
    public void initKnownExercises()
    {
        knownExercises.clear();
        // Some hardcoded Exercises
        knownExercises.add(new Exercise("Flat Barbell Bench Press","Chest"));
        knownExercises.add(new Exercise("Incline Barbell Bench Press","Chest"));
        knownExercises.add(new Exercise("Decline Barbell Bench Press","Chest"));
        knownExercises.add(new Exercise("Flat Dumbbell Bench Press","Chest"));
        knownExercises.add(new Exercise("Incline Dumbbell Bench Press","Chest"));
        knownExercises.add(new Exercise("Decline Dumbbell Bench Press","Chest"));
        knownExercises.add(new Exercise("Chin Up","Back"));
        knownExercises.add(new Exercise("Seated Dumbbell Press","Shoulders"));
        knownExercises.add(new Exercise("Ring Dip","Chest"));
        knownExercises.add(new Exercise("Lateral Cable Raise","Shoulders"));
        knownExercises.add(new Exercise("Lateral Dumbbell Raise","Shoulders"));
        knownExercises.add(new Exercise("Barbell Curl","Biceps"));
        knownExercises.add(new Exercise("Tricep Extension","Triceps"));
        knownExercises.add(new Exercise("Squat","Legs"));
        knownExercises.add(new Exercise("Leg Extension","Legs"));
        knownExercises.add(new Exercise("Hammstring Leg Curl","Legs"));
        knownExercises.add(new Exercise("Deadlift","Back"));
        knownExercises.add(new Exercise("Sumo Deadlift","Back"));
        knownExercises.add(new Exercise("Seated Machine Chest Press","Chest"));
        knownExercises.add(new Exercise("Seated Machine Shoulder Press","Shoulders"));
        knownExercises.add(new Exercise("Seated Calf Raise","Legs"));
        knownExercises.add(new Exercise("Donkey Calf Raise","Legs"));
        knownExercises.add(new Exercise("Standing Calf Raise","Legs"));
        knownExercises.add(new Exercise("Seated Machine Curl","Biceps"));
        knownExercises.add(new Exercise("Lat Pulldown","Back"));
        knownExercises.add(new Exercise("Pull Up","Back"));
        knownExercises.add(new Exercise("Push Up","Chest"));
        knownExercises.add(new Exercise("Leg Press","Legs"));
        knownExercises.add(new Exercise("Push Press","Shoulders"));
        knownExercises.add(new Exercise("Dumbbell Curl","Biceps"));
        knownExercises.add(new Exercise("Decline Hammer Strength Chest Press","Chest"));
        knownExercises.add(new Exercise("Leg Extension Machine","Legs"));
        knownExercises.add(new Exercise("Seated Calf Raise Machine","Legs"));
        knownExercises.add(new Exercise("Lying Triceps Extension","Triceps"));
        knownExercises.add(new Exercise("Cable Curl","Biceps"));
        knownExercises.add(new Exercise("Hammer Strength Shoulder Press","Shoulders"));
    }

    public void setFavoriteExercise(String exerciseName, Boolean isFavorite)
    {
        // Initialize Volume Record Hashmap
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getName().equals(exerciseName))
            {
                knownExercises.get(i).setFavorite(isFavorite);
            }
        }
    }

    // Calculate all Volume Personal Records from scratch
    public void calculatePersonalRecords()
    {
        volumePRs.clear();
        setVolumePRs.clear();
        actualOneRepMaxPRs.clear();
        estimatedOneRMPRs.clear();
        maxRepsPRs.clear();
        maxWeightPRs.clear();
        lastTimeVolume.clear();
        // Vides aussi (30/09/2026) : sinon un exercice dont on a supprime les series
        // gardait son ancienne "meilleure serie" jusqu'au redemarrage de l'app.
        maxVolumeSetPRs.clear();
        maxRepsSetPRs.clear();
        maxWeightSetPRs.clear();

        // Initialize Volume Record Hashmap
        for(int i = 0; i < knownExercises.size(); i++)
        {
            volumePRs.put((knownExercises.get(i).getName()),0.0);
            setVolumePRs.put((knownExercises.get(i).getName()),new RepsWeight(0.0, 0.0));
            actualOneRepMaxPRs.put((knownExercises.get(i).getName()),0.0);
            estimatedOneRMPRs.put((knownExercises.get(i).getName()),0.0);
            maxRepsPRs.put((knownExercises.get(i).getName()),0.0);
            maxWeightPRs.put((knownExercises.get(i).getName()),0.0);
            lastTimeVolume.put((knownExercises.get(i).getName()),0.0);
        }

        // Calculate Volume PRs
        for(int i = 0; i < knownExercises.size(); i++)
        {
            for(int j = 0; j < workoutDays.size(); j++)
            {
                for(int k = 0; k < workoutDays.get(j).getExercises().size(); k++)
                {
                    if(workoutDays.get(j).getExercises().get(k).getExercise().equals(knownExercises.get(i).getName()))
                    {
                        // Per Exercise Volume Personal Records
                        if(volumePRs.get(knownExercises.get(i).getName()) < (workoutDays.get(j).getExercises().get(k).getVolume()))
                        {
                            workoutDays.get(j).getExercises().get(k).setVolumePR(true);
                            volumePRs.put(knownExercises.get(i).getName(),workoutDays.get(j).getExercises().get(k).getVolume());
                        }

                        Double setVolume = setVolumePRs.get(knownExercises.get(i).getName()).getReps() * setVolumePRs.get(knownExercises.get(i).getName()).getWeight();

                        // Per Set Volume Personal Records : la serie reelle au plus gros
                        // reps x poids du jour (WorkoutExercise.getMaxVolumeSet()). Corrige le
                        // 30/09/2026 : on combinait les reps max et le poids max du jour, qui
                        // ne viennent pas de la meme serie (ex. 12 reps x 100 kg alors que
                        // les series etaient 5 x 100 et 12 x 60).
                        if(setVolume  < (workoutDays.get(j).getExercises().get(k).getMaxSetVolume()))
                        {
                            WorkoutSet bestSet = workoutDays.get(j).getExercises().get(k).getMaxVolumeSet();

                            setVolumePRs.put(knownExercises.get(i).getName(), new RepsWeight(bestSet.getReps(), bestSet.getWeight()));
                            maxVolumeSetPRs.put(knownExercises.get(i).getName(), bestSet);
                        }

                        // Actual One Repetition Maximum
                        if(actualOneRepMaxPRs.get(knownExercises.get(i).getName()) < (workoutDays.get(j).getExercises().get(k).getActualOneRepMax()))
                        {
                            workoutDays.get(j).getExercises().get(k).setActualOneRepMaxPR(true);
                            actualOneRepMaxPRs.put(knownExercises.get(i).getName(),workoutDays.get(j).getExercises().get(k).getActualOneRepMax());
                        }

                        // Estimated One Repetition Maximum
                        if(estimatedOneRMPRs.get(knownExercises.get(i).getName()) < (workoutDays.get(j).getExercises().get(k).getEstimatedOneRepMax()))
                        {
                            workoutDays.get(j).getExercises().get(k).setEstimatedOneRepMaxPR(true);
                            estimatedOneRMPRs.put(knownExercises.get(i).getName(),workoutDays.get(j).getExercises().get(k).getEstimatedOneRepMax());
                        }

                        // Max Repetitions Personal Records
                        if(maxRepsPRs.get(knownExercises.get(i).getName()) < (workoutDays.get(j).getExercises().get(k).getMaxReps()))
                        {
                            workoutDays.get(j).getExercises().get(k).setMaxRepsPR(true);
                            maxRepsPRs.put(knownExercises.get(i).getName(),workoutDays.get(j).getExercises().get(k).getMaxReps());
                            maxRepsSetPRs.put(knownExercises.get(i).getName(), workoutDays.get(j).getExercises().get(k).getMaxRepsSet());
                        }

                        // Max Weight Personal Records
                        if(maxWeightPRs.get(knownExercises.get(i).getName()) < (workoutDays.get(j).getExercises().get(k).getMaxWeight()))
                        {
                            workoutDays.get(j).getExercises().get(k).setMaxWeightPR(true);
                            maxWeightPRs.put(knownExercises.get(i).getName(),workoutDays.get(j).getExercises().get(k).getMaxWeight());
                            maxWeightSetPRs.put(knownExercises.get(i).getName(),workoutDays.get(j).getExercises().get(k).getMaxWeightSet());
                        }

                        // Harder Than Last Time!
                        if(lastTimeVolume.get(knownExercises.get(i).getName()) < (workoutDays.get(j).getExercises().get(k).getVolume()))
                        {
                            workoutDays.get(j).getExercises().get(k).setHTLT(true);
                            lastTimeVolume.put(knownExercises.get(i).getName(),workoutDays.get(j).getExercises().get(k).getVolume());
                        }
                        // This needs to be updates since we are dealing with last time and not overall maximums
                        else
                        {
                            lastTimeVolume.put(knownExercises.get(i).getName(),workoutDays.get(j).getExercises().get(k).getVolume());
                        }
                    }
                }
            }
        }
    }

    // Retour Romain 06/09/2026 : "Un PR c'est un record (Personal Record) pour ce rep
    // range (reps) pour ce poids (kgs) [...] Fitnotes garde un historique de PR pour
    // chaque exercice". calculatePersonalRecords() ci-dessus ne trackait jusque-la que
    // des records GLOBAUX (poids max tous nombres de reps confondus, reps max tous
    // poids confondus, volume, 1RM) - pas de table "pour N reps precis, quel est le
    // poids max jamais souleve", qui est la vraie definition d'un PR selon Romain.
    //
    // Retour Romain complementaire : "Les PRs sont egalement deduis (20 kgs pour 8
    // reps est egalement un PR pour 7 reps s'il n'y a pas de valeur. transitivite).
    // [...] les PR deduits sont grises/non mis en avant." Une serie de R reps a un
    // poids W prouve, par transitivite, qu'un record d'AU MOINS W est atteignable
    // pour TOUT nombre de reps r <= R (si on a reussi R repetitions, on a forcement pu
    // en faire moins) - c'est la convention standard des tables "rep-max"
    // (1RM/2RM/3RM...) que Fitnotes affiche. Pour chaque case (nombre de reps r), le
    // record retenu est donc le MAX parmi TOUTES les series realisees avec un nombre
    // de reps >= r, pas seulement celles a EXACTEMENT r reps - une serie propage donc
    // sa mise a jour vers toutes les cases r = 1..setReps qu'elle ameliore.
    //
    // Calcule ici a la volee (pas de nouveau champ persiste sur WorkoutSet) en
    // reparcourant tout l'historique de l'exercice, trie chronologiquement (dates au
    // format "yyyy-MM-dd", donc un simple tri de chaines suffit). Retourne, pour
    // chaque nombre de reps distinct concerne, la liste chronologique des
    // RepRangePREvent qui ont chacun etabli un nouveau record a cette case (le
    // dernier de la liste = record actuel) - RepRangePREvent.isDeduced() indique si
    // l'evenement provient d'une serie a un nombre de reps different de la case
    // (deduit) ou exactement egal (reel). Exclut les series a 0 reps (retour Romain :
    // "ca n'a pas de sens"). Source de verite unique reutilisee a la fois par
    // RepRangeRecordsActivity (affichage de l'historique complet) et par l'export de
    // seance (tag [PR] par serie, cf. getRepRangePRKeys() ci-dessous) pour garantir
    // la meme regle partout.
    public TreeMap<Integer, ArrayList<RepRangePREvent>> calculateRepRangeHistory(String exerciseName)
    {
        TreeMap<Integer, ArrayList<RepRangePREvent>> history = new TreeMap<Integer, ArrayList<RepRangePREvent>>();
        HashMap<Integer, Double> bestWeightSoFar = new HashMap<Integer, Double>();

        ArrayList<WorkoutDay> sortedDays = new ArrayList<WorkoutDay>(workoutDays);
        Collections.sort(sortedDays, new Comparator<WorkoutDay>() {
            @Override
            public int compare(WorkoutDay a, WorkoutDay b)
            {
                return a.getDate().compareTo(b.getDate());
            }
        });

        for (WorkoutDay day : sortedDays)
        {
            for (WorkoutSet set : day.getSets())
            {
                if (set.getExerciseName() == null || !set.getExerciseName().equals(exerciseName)
                        || set.getReps() == null || set.getWeight() == null
                        || set.getReps() == 0.0)
                {
                    continue;
                }

                int setReps = (int) Math.round(set.getReps());

                for (int r = 1; r <= setReps; r++)
                {
                    Double previousBest = bestWeightSoFar.get(r);

                    if (previousBest == null || set.getWeight() > previousBest)
                    {
                        bestWeightSoFar.put(r, set.getWeight());

                        if (!history.containsKey(r))
                        {
                            history.put(r, new ArrayList<RepRangePREvent>());
                        }
                        history.get(r).add(new RepRangePREvent(set.getWeight(), set.getDate(), setReps, setReps != r, set));
                    }
                }
            }
        }

        return history;
    }

    // Series qui etablissent un PR REEL (evenement non deduit : la case correspond
    // exactement au nombre de reps de la serie ; un evenement deduit designe la meme
    // serie source, deja comptee a sa propre case), identifiees par CLE VALEUR
    // ("date#reps#weight"). Source unique du badge trophee (WorkoutSetAdapter,
    // AddExerciseWorkoutSetAdapter) ET du tag [PR] du Share (WorkoutReportGenerator,
    // bascule le 28/09/2026 : l'ancienne getRepRangePRSets(), comparaison par identite
    // d'objet, a ete supprimee). Historique : ce matching par cle valeur a ete introduit
    // le 17/09/2026 comme contournement du meme bug de duplication que le point 1.1 de la
    // revue du 28/09/2026 ; il reste le plus robuste des deux, meme maintenant que ce
    // bug est corrige a la source (WorkoutDay.Exercises transient).
    // ("date#reps#weight") plutot que par identite d'objet Java (retour Romain
    // 17/09/2026 : trophee disparu sur le resume du jour/onglet Workout pour une
    // journee vieille de quelques jours). Cause : WorkoutDay.Sets (lu ici, via
    // calculateRepRangeHistory()) et WorkoutDay.Exercises[].Sets (lu par
    // WorkoutSetAdapter, via WorkoutExercise.getSets()) sont deux listes distinctes
    // qui redeviennent des objets WorkoutSet INDEPENDANTS en memoire des qu'un cycle
    // de sauvegarde/chargement (Gson) a eu lieu depuis - Gson ne preserve aucun
    // partage de reference a la deserialisation. Un HashSet<WorkoutSet> base sur
    // l'identite (WorkoutSet ne redefinit pas equals()/hashCode()) echoue donc
    // silencieusement pour toute journee ayant deja survecu a un redemarrage de
    // l'app, ce qui explique que le badge n'apparaissait plus que par coincidence
    // (journee du jour meme, jamais encore rechargee).
    public static String repRangePRKey(String date, int reps, Double weight)
    {
        return date + "#" + reps + "#" + weight;
    }

    // true si cette serie precise est un PR reel, d'apres les cles calculees par
    // getRepRangePRKeys() pour son exercice. Regle unique du badge trophee des deux
    // adapters de series (lot C.3, 30/09/2026 : elle etait copiee dans chacun).
    public static boolean isRepRangePR(Set<String> prKeys, WorkoutSet set)
    {
        if (set.getDate() == null || set.getReps() == null || set.getWeight() == null)
        {
            return false;
        }
        return prKeys.contains(repRangePRKey(set.getDate(), (int) Math.round(set.getReps()), set.getWeight()));
    }

    public HashSet<String> getRepRangePRKeys(String exerciseName)
    {
        HashSet<String> prKeys = new HashSet<String>();

        for (ArrayList<RepRangePREvent> events : calculateRepRangeHistory(exerciseName).values())
        {
            for (RepRangePREvent event : events)
            {
                if (!event.isDeduced())
                {
                    WorkoutSet source = event.getSourceSet();
                    prKeys.add(repRangePRKey(source.getDate(), (int) Math.round(source.getReps()), source.getWeight()));
                }
            }
        }

        return prKeys;
    }

    // "Echec d'un N RM" du Share workout (retour Romain 01/10/2026) : pour chaque serie
    // de travail de cet exercice qui ne bat aucun record, N = le plus petit nombre de reps
    // pour lequel son poids aurait ete un PR. Cles "date#reps#weight" (repRangePRKey),
    // comme getRepRangePRKeys(). Regle et exemples : FailedRmCalculator.
    public HashMap<String, Integer> getFailedRmByKey(String exerciseName)
    {
        ArrayList<WorkoutDay> sortedDays = new ArrayList<WorkoutDay>(workoutDays);
        Collections.sort(sortedDays, new Comparator<WorkoutDay>() {
            @Override
            public int compare(WorkoutDay a, WorkoutDay b)
            {
                return a.getDate().compareTo(b.getDate());
            }
        });

        ArrayList<WorkoutSet> exerciseSets = new ArrayList<WorkoutSet>();
        for (WorkoutDay day : sortedDays)
        {
            for (WorkoutSet set : day.getSets())
            {
                if (set.getExerciseName() != null && set.getExerciseName().equals(exerciseName))
                {
                    exerciseSets.add(set);
                }
            }
        }

        return FailedRmCalculator.compute(exerciseSets);
    }

    // Saves Workout_Days Array List in shared preferences
    // For some reason when I pass the context it works so let's roll with it :D
    public void saveWorkoutData(Context ct)
    {
        if (!workoutDataLoaded)
        {
            // Garde-fou (point 1.2 de la revue du 28/09/2026) : jamais d'ecriture d'un
            // etat qui n'a pas ete charge, sinon on ecraserait l'historique sauvegarde.
            Log.e("DataStorage", "saveWorkoutData ignore : donnees pas encore chargees");
            return;
        }
        android.content.SharedPreferences sharedPreferences = ct.getSharedPreferences("shared preferences",MODE_PRIVATE);
        android.content.SharedPreferences.Editor editor = sharedPreferences.edit();
        Gson gson = new Gson();
        String json = gson.toJson(workoutDays);

        // Lot S1 : compteur de series relu au prochain chargement (voir loadWorkoutData()).
        // L'ordre des deux ecritures evite une fausse alerte en cas d'arret brutal entre
        // les deux (StorageCheck.writeCountBeforeData()).
        int setCount = StorageCheck.countSets(workoutDays);
        boolean countFirst = StorageCheck.writeCountBeforeData(setCount);
        if (countFirst)
        {
            writeSavedSetCount(ct, setCount);
        }
        editor.putString("workouts",json);
        editor.apply();
        if (!countFirst)
        {
            writeSavedSetCount(ct, setCount);
        }

        // D9 : si une seance arretee vient d'etre corrigee, refaire l'export Coaching.
        scheduleCoachingReexport(ct.getApplicationContext());
    }

    // Planifie (apres COACHING_REEXPORT_DELAY_MS, delai relance a chaque nouvelle
    // sauvegarde) la verification "un jour au chrono arrete differe-t-il du fichier
    // exporte ?". La verification et l'ecriture se font au declenchement, pas ici : une
    // sauvegarde reste aussi legere qu'avant. Fil principal uniquement.
    private void scheduleCoachingReexport(final Context appContext)
    {
        if (coachingReexportHandler == null)
        {
            coachingReexportHandler = new Handler(Looper.getMainLooper());
        }
        if (pendingCoachingReexport != null)
        {
            coachingReexportHandler.removeCallbacks(pendingCoachingReexport);
        }
        pendingCoachingReexport = new Runnable()
        {
            @Override
            public void run()
            {
                pendingCoachingReexport = null;
                runCoachingReexportIfNeeded(appContext);
            }
        };
        coachingReexportHandler.postDelayed(pendingCoachingReexport, COACHING_REEXPORT_DELAY_MS);
    }

    // Execute tout de suite un re-export en attente (sans attendre le delai) : appele
    // quand l'utilisateur quitte un ecran (VerifitApplication.onActivityPaused), pour ne
    // pas perdre une correction si Android tue l'app juste apres. Sans effet s'il n'y a
    // rien en attente.
    public void flushCoachingReexport()
    {
        if (pendingCoachingReexport == null)
        {
            return;
        }
        Runnable pending = pendingCoachingReexport;
        coachingReexportHandler.removeCallbacks(pending);
        pending.run();
    }

    private void runCoachingReexportIfNeeded(Context appContext)
    {
        if (!workoutDataLoaded || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
        {
            return;
        }
        if (coachingReexportTracker.stoppedDayChanged(workoutDays))
        {
            exportLatestCoachingAndNotify(appContext);
        }
    }

    // Loads Workout_Days Array List from shared preferences
    public void loadWorkoutData(Context context)
    {
        // Une seule lecture par process (drapeau plutot que workoutDays.isEmpty() : une
        // liste non vide avant tout chargement est justement le cas dangereux du point
        // 1.2 - on relit alors la sauvegarde, qui fait foi).
        if(!workoutDataLoaded)
        {
            android.content.SharedPreferences sharedPreferences = context.getSharedPreferences("shared preferences",MODE_PRIVATE);
            Gson gson = new Gson();
            Type type = new TypeToken<ArrayList<WorkoutDay>>(){}.getType();

            // Lot S1 (revue securite du 27/10/2026, point C3) : un JSON illisible plantait
            // l'app a chaque ouverture, et un fichier de preferences illisible (lu VIDE
            // par Android) laissait la premiere serie loguee ecraser tout l'historique.
            // Desormais : lecture protegee, puis comparaison avec le compteur de la
            // derniere sauvegarde. En cas de probleme, workoutDataLoaded reste false
            // (aucune sauvegarde possible) et l'ecran de recuperation s'affiche.
            String json = null;
            ArrayList<WorkoutDay> loaded = null;
            boolean readable = true;
            try
            {
                json = sharedPreferences.getString("workouts",null);
                loaded = gson.fromJson(json,type);
            }
            catch (RuntimeException e)
            {
                readable = false;
                Log.e("DataStorage", "Seances enregistrees illisibles", e);
            }

            // If there are no previously saved entries make a new object
            if(loaded == null)
            {
                loaded = new ArrayList<WorkoutDay>();
            }
            loaded.removeAll(Collections.singleton((WorkoutDay) null));

            int expected = readSavedSetCount(context);
            StorageCheck.Status status = StorageCheck.workouts(readable, StorageCheck.countSets(loaded), expected);
            if (status != StorageCheck.Status.OK)
            {
                workoutsStatus = status;
                expectedSetCount = expected;
                workoutDays = new ArrayList<WorkoutDay>(); // rien d'affiche ni d'exporte
                if (status == StorageCheck.Status.UNREADABLE)
                {
                    saveUnreadableCopyOnce(context, "seances", json);
                }
                Log.e("DataStorage", "Chargement bloque (" + status + "), " + expected + " series attendues");
                return;
            }
            workoutsStatus = StorageCheck.Status.OK;
            workoutDays = loaded;
            int loadedCount = StorageCheck.countSets(workoutDays);
            if (loadedCount != expected)
            {
                // Premier chargement depuis le lot S1, ou compteur en retard apres un
                // arret brutal : recale sur ce qui vient d'etre lu.
                writeSavedSetCount(context, loadedCount);
            }

            // Revue d'architecture du 28/09/2026 (point 1.1) : WorkoutDay.Exercises n'est
            // plus sauvegardee (transient) - on la reconstruit ici a partir de Sets, avec
            // les MEMES objets WorkoutSet, pour que tous les ecrans (onglet Workout,
            // resume du jour, saisie, export, Share) modifient et lisent les memes series.
            // Un jour qui echouerait a se reconstruire (donnee corrompue) garde une liste
            // d'exercices vide plutot que d'empecher le chargement de tout l'historique.
            rebuildAllDerivedData();

            // D9 : l'etat charge sert de reference "deja exporte" (sans cela, la premiere
            // sauvegarde apres un redemarrage de l'app refairait l'export a tort).
            coachingReexportTracker.remember(workoutDays);

            workoutDataLoaded = true;
        }
    }

    // Reconstruit Exercises (liste derivee, non sauvegardee) pour chaque jour - voir
    // loadWorkoutData() ci-dessus et restoreFullBackup().
    private void rebuildAllDerivedData()
    {
        for (WorkoutDay day : workoutDays)
        {
            try
            {
                day.rebuildDerivedData();
            }
            catch (RuntimeException e)
            {
                Log.e("DataStorage", "rebuildDerivedData a echoue pour le jour " + day.getDate(), e);
                day.setExercises(new ArrayList<WorkoutExercise>());
            }
        }
    }

    public boolean isWorkoutDataLoaded()
    {
        return workoutDataLoaded;
    }

    // ---------------------------------------------------------------- lot S1 : recuperation
    // Revue securite du 27/10/2026, point C3 (voir StorageCheck et ui/RecoveryDialog).

    // Vrai si une partie des donnees enregistrees n'a pas pu etre chargee : rien n'est
    // alors enregistre ni exporte, et l'ecran de recuperation s'affiche.
    public boolean hasLoadProblem()
    {
        return workoutsStatus != StorageCheck.Status.OK || knownExercisesUnreadable || goalsUnreadable;
    }

    // Texte de l'ecran de recuperation.
    public String describeLoadProblem()
    {
        StringBuilder text = new StringBuilder();
        if (workoutsStatus == StorageCheck.Status.UNREADABLE)
        {
            text.append("- Les séances enregistrées sont illisibles.\n");
        }
        else if (workoutsStatus == StorageCheck.Status.MISSING)
        {
            text.append("- Les séances enregistrées ont disparu : ").append(expectedSetCount)
                    .append(" séries à la dernière sauvegarde, aucune aujourd'hui.\n");
        }
        if (knownExercisesUnreadable)
        {
            text.append("- La liste des exercices est illisible.\n");
        }
        if (goalsUnreadable)
        {
            text.append("- Les objectifs sont illisibles.\n");
        }
        text.append("\nPour ne rien écraser, ").append(AppNames.APP_NAME)
                .append(" n'enregistre plus rien tant que ce n'est pas réglé.");
        if (!unreadableCopies.isEmpty())
        {
            text.append(" Une copie brute des données illisibles est dans Documents/")
                    .append(AppNames.EXPORT_FOLDER).append("/").append(BackupManager.UNREADABLE_SUBFOLDER).append(".");
        }
        text.append("\n\nRestaure la copie la plus récente du dossier Documents/")
                .append(AppNames.EXPORT_FOLDER).append("/").append(AppNames.AUTO_SUBFOLDER)
                .append(", ou ton dernier backup complet.");
        return text.toString();
    }

    // Bouton "Repartir de zero" de l'ecran de recuperation : les parties illisibles sont
    // remplacees par des donnees vides, cette fois enregistrees. Les parties lisibles ne
    // sont pas touchees.
    public void resetUnreadableData(Context context)
    {
        if (workoutsStatus != StorageCheck.Status.OK)
        {
            workoutDays = new ArrayList<WorkoutDay>();
            workoutsStatus = StorageCheck.Status.OK;
            workoutDataLoaded = true;
            coachingReexportTracker.remember(workoutDays);
            saveWorkoutData(context);
        }
        if (knownExercisesUnreadable)
        {
            knownExercises = new ArrayList<Exercise>();
            initKnownExercises();
            csvToKnownExercises(); // exercices des series encore presentes
            normalizeKnownExercises();
            knownExercisesUnreadable = false;
            knownExercisesLoaded = true;
            saveKnownExerciseData(context);
        }
        if (goalsUnreadable)
        {
            goals = new ArrayList<Goal>();
            goalsUnreadable = false;
            saveGoalsData(context);
        }
    }

    // Copie brute d'une partie illisible dans Documents (avant qu'une restauration ne la
    // remplace), une seule fois par partie et par process.
    private void saveUnreadableCopyOnce(Context context, String part, String raw)
    {
        if (raw == null || raw.trim().isEmpty() || unreadableCopies.contains(part))
        {
            return;
        }
        if (BackupManager.saveUnreadableCopy(context, part, raw))
        {
            unreadableCopies.add(part);
        }
    }

    // Exports manuels (CSV, JSON) : refuses tant que les donnees ne sont pas chargees.
    private boolean refuseExportIfLoadProblem(Context context)
    {
        if (!hasLoadProblem())
        {
            return false;
        }
        Toast.makeText(context, "Export impossible : les données de l'app sont illisibles. Restaure d'abord un backup.", Toast.LENGTH_LONG).show();
        return true;
    }

    private static int readSavedSetCount(Context context)
    {
        try
        {
            return context.getSharedPreferences(GUARD_PREFS, MODE_PRIVATE).getInt(GUARD_SET_COUNT, StorageCheck.UNKNOWN_COUNT);
        }
        catch (RuntimeException e)
        {
            return StorageCheck.UNKNOWN_COUNT;
        }
    }

    private static void writeSavedSetCount(Context context, int count)
    {
        context.getSharedPreferences(GUARD_PREFS, MODE_PRIVATE).edit().putInt(GUARD_SET_COUNT, count).apply();
    }

    // Restauration d'un backup complet (point 1.4 de la revue du 28/09/2026) : REMPLACE
    // seances, exercices connus et objectifs par ceux du backup, deja valide par
    // BackupManager.parse(). La copie automatique de l'etat precedent est faite par
    // BackupManager.restore() avant l'appel.
    public void restoreFullBackup(BackupManager.FullBackup backup, Context context)
    {
        workoutDays = backup.getWorkoutDays();
        rebuildAllDerivedData();
        sortWorkoutDaysDate();

        knownExercises = backup.getKnownExercises();
        normalizeKnownExercises();
        csvToKnownExercises(); // ajoute tout exercice present dans les series mais absent de la liste

        goals = backup.getGoals();

        workoutDataLoaded = true;
        knownExercisesLoaded = true;
        // Lot S1 : une restauration regle tout probleme de chargement.
        workoutsStatus = StorageCheck.Status.OK;
        knownExercisesUnreadable = false;
        goalsUnreadable = false;
        coachingReexportTracker.remember(workoutDays); // D9 : une restauration ne declenche pas de re-export
        saveWorkoutData(context);
        saveKnownExerciseData(context);
        saveGoalsData(context);
    }

    // Saves Workout_Days Array List in shared preferences
    // For some reason when I pass the context it works so let's roll with it :D
    public void saveKnownExerciseData(Context ct)
    {
        if (!knownExercisesLoaded)
        {
            // Meme garde-fou que saveWorkoutData() (point 1.2 de la revue du 28/09/2026).
            Log.e("DataStorage", "saveKnownExerciseData ignore : exercices pas encore charges");
            return;
        }
        android.content.SharedPreferences sharedPreferences = ct.getSharedPreferences("shared preferences",MODE_PRIVATE);
        android.content.SharedPreferences.Editor editor = sharedPreferences.edit();
        Gson gson = new Gson();
        String json = gson.toJson(knownExercises);
        editor.putString("known_exercises",json);
        editor.apply();
    }

    // Loads Workout_Days Array List from shared preferences
    public void loadKnownExercisesData(Context context)
    {
        if(!knownExercisesLoaded)
        {
            SharedPreferences sharedPreferences = context.getSharedPreferences("shared preferences",MODE_PRIVATE);
            Gson gson = new Gson();
            Type type = new TypeToken<ArrayList<Exercise>>(){}.getType();

            // Lot S1 : meme protection que loadWorkoutData(). Illisible : liste vide en
            // memoire, knownExercisesLoaded reste false (aucune sauvegarde possible) et
            // l'ecran de recuperation s'affiche.
            String json = null;
            ArrayList<Exercise> loaded = null;
            boolean readable = true;
            try
            {
                json = sharedPreferences.getString("known_exercises",null);
                loaded = gson.fromJson(json,type);
            }
            catch (RuntimeException e)
            {
                readable = false;
                Log.e("DataStorage", "Exercices enregistres illisibles", e);
            }

            if (!readable)
            {
                knownExercisesUnreadable = true;
                knownExercises = new ArrayList<Exercise>();
                saveUnreadableCopyOnce(context, "exercices", json);
            }
            else
            {
                knownExercisesUnreadable = false;
                knownExercises = loaded;

                // If there are no previously saved entries make a new object
                if(knownExercises == null || knownExercises.isEmpty())
                {
                    knownExercises = new ArrayList<Exercise>();
                    initKnownExercises();
                }
                knownExercises.removeAll(Collections.singleton((Exercise) null));

                knownExercisesLoaded = true;
            }
        }

        normalizeKnownExercises();
    }

    // Valeurs par defaut des champs ajoutes apres coup (favori, notes) pour les
    // exercices deserialises depuis une ancienne sauvegarde ou un backup.
    private void normalizeKnownExercises()
    {
        // Those who have previously saved entries will have null in this case
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getFavorite() == null)
            {
                knownExercises.get(i).setFavorite(false);
            }

            // "Exercise Notes" (28/09/2026) : meme migration douce que Favorite ci-dessus
            // pour les exercices connus deserialises depuis un JSON sauvegarde avant
            // l'ajout du champ notes - Gson laisse notes a null plutot que de la creer a
            // "", ce qui ferait planter tout code appelant notes.isEmpty()/length() sans
            // verification.
            if(knownExercises.get(i).getNotes() == null)
            {
                knownExercises.get(i).setNotes("");
            }
        }
    }

    // "Goals" (Vague 4 du plan de migration, item 14, retour Romain 08/09/2026 :
    // "passe a la vague 4") - meme motif de persistance (JSON via Gson dans les
    // SharedPreferences) que saveKnownExerciseData()/loadKnownExercisesData()
    // ci-dessus, sous une cle "goals" dediee.
    public ArrayList<Goal> getGoals()
    {
        return goals;
    }

    public void setGoals(ArrayList<Goal> goals)
    {
        this.goals = goals;
    }

    // Le plus petit entier libre plutot qu'un simple compteur incremental persiste a
    // part - suffisant tant que les objectifs ne sont pas supprimes/recrees en
    // rafale, et evite un champ supplementaire a synchroniser.
    public int getNextGoalId()
    {
        int maxId = 0;
        for (Goal goal : goals)
        {
            if (goal.getId() > maxId)
            {
                maxId = goal.getId();
            }
        }
        return maxId + 1;
    }

    public void saveGoalsData(Context ct)
    {
        if (goalsUnreadable)
        {
            // Lot S1 : jamais d'ecriture par-dessus des objectifs illisibles.
            Log.e("DataStorage", "saveGoalsData ignore : objectifs illisibles");
            return;
        }
        android.content.SharedPreferences sharedPreferences = ct.getSharedPreferences("shared preferences",MODE_PRIVATE);
        android.content.SharedPreferences.Editor editor = sharedPreferences.edit();
        Gson gson = new Gson();
        String json = gson.toJson(goals);
        editor.putString("goals",json);
        editor.apply();
    }

    public void loadGoalsData(Context context)
    {
        if(goals.isEmpty())
        {
            SharedPreferences sharedPreferences = context.getSharedPreferences("shared preferences",MODE_PRIVATE);
            Gson gson = new Gson();
            Type type = new TypeToken<ArrayList<Goal>>(){}.getType();

            // Lot S1 : meme protection que loadWorkoutData().
            String json = null;
            try
            {
                json = sharedPreferences.getString("goals",null);
                goals = gson.fromJson(json,type);
                goalsUnreadable = false;
            }
            catch (RuntimeException e)
            {
                Log.e("DataStorage", "Objectifs enregistres illisibles", e);
                goals = null;
                goalsUnreadable = true;
                saveUnreadableCopyOnce(context, "objectifs", json);
            }

            if(goals == null)
            {
                goals = new ArrayList<Goal>();
            }
            goals.removeAll(Collections.singleton((Goal) null));
        }
    }

    // Valeur actuelle "depuis toujours" (meme perimetre que Personal Records) pour le
    // type suivi par cet objectif - reutilise telle quelle l'agregation ecrite pour
    // "Statistics par periode" (item 13 ci-dessus) plutot que de recalculer un
    // chiffre en parallele.
    public Double calculateGoalCurrentValue(Goal goal)
    {
        ExercisePersonalStats stats = calculateExerciseStatsForPeriod(goal.getExerciseName(), null, null);

        switch (goal.getType())
        {
            case MAX_WEIGHT:
                return stats.getMaxWeight();
            case MAX_REPS:
                return stats.getMaxReps();
            case TOTAL_VOLUME:
                return stats.getTotalVolume();
            case ESTIMATED_1RM:
                return stats.getEstimated1RM();
            default:
                return 0.0;
        }
    }

    // Import d'un backup CSV : REMPLACE toutes les seances par le contenu du fichier.
    // Revue d'architecture du 28/09/2026 (point 1.3) : auparavant, un fichier illisible
    // declenchait clearDataStructures() - tout l'historique etait vide ET sauvegarde vide -
    // et une ligne malformee faisait planter l'app au milieu de l'import. Desormais le
    // fichier est lu puis valide ENTIEREMENT avant de toucher aux donnees : au moindre
    // probleme, message explicite (avec le numero de ligne) et donnees inchangees.
    public boolean readFile(Uri uri, Context context)
    {
        List csvList;
        try
        {
            InputStream inputStream = context.getContentResolver().openInputStream(uri);
            if (inputStream == null)
            {
                throw new IOException("flux vide");
            }
            csvList = new CSVFile(inputStream).read();
        }
        catch (IOException | RuntimeException e)
        {
            Log.e("DataStorage", "Import CSV : lecture impossible", e);
            Toast.makeText(context, "Import annulé : fichier illisible (" + e.getMessage() + "). Tes données n'ont pas été modifiées.", Toast.LENGTH_LONG).show();
            return false;
        }

        ArrayList<WorkoutSet> parsedSets;
        try
        {
            parsedSets = parseCsvSets(csvList);
        }
        catch (IllegalArgumentException e)
        {
            Log.e("DataStorage", "Import CSV : fichier invalide", e);
            Toast.makeText(context, "Import annulé : " + e.getMessage() + ". Tes données n'ont pas été modifiées.", Toast.LENGTH_LONG).show();
            return false;
        }

        if (parsedSets.isEmpty())
        {
            Toast.makeText(context, "Import annulé : aucune série trouvée dans le fichier. Tes données n'ont pas été modifiées.", Toast.LENGTH_LONG).show();
            return false;
        }

        // Fichier entierement valide : seulement maintenant on remplace les donnees, apres
        // une copie automatique de l'etat actuel (point 1.4, voir BackupManager).
        BackupManager.snapshot(context, this, "avant_import_csv");
        setsToEverything(parsedSets); // Convert Set Objects to Day Objects
        csvToKnownExercises(); // Find all Exercises in CSV and add them to known exercises
        workoutDataLoaded = true; // donnees definies explicitement par l'import (voir ensureLoaded())
        knownExercisesLoaded = true;
        workoutsStatus = StorageCheck.Status.OK; // lot S1 : l'import remplace les seances et les exercices
        knownExercisesUnreadable = false;
        saveKnownExerciseData(context);
        saveWorkoutData(context);
        return true;
    }

    // Rend un commentaire ecrivable dans une cellule du CSV de backup. Le lecteur
    // (CSVFile.read()) lit ligne par ligne : un retour a la ligne couperait la ligne en
    // deux, il devient " / " (le champ "My note" est multiligne depuis le 21/09/2026 ; le
    // stockage interne de l'app - Gson - garde le texte exact). Depuis le 30/09/2026 les
    // virgules sont gardees : le champ est mis entre guillemets (CSVFile.field()) au lieu
    // de remplacer "," par ";".
    private static String csvSafe(String text)
    {
        if (text == null || text.equals("null"))
        {
            return "";
        }
        return CSVFile.field(text.replace("\r\n", " / ").replace("\n", " / ").replace("\r", " / "));
    }

    // Contenu complet du backup CSV (en-tete compris), sans aucune dependance Android :
    // separe de l'ecriture MediaStore de writeFile() pour etre teste en JUnit (lot C,
    // etape C.1, 29/09/2026). Noms, categories et commentaires contenant une virgule
    // sont entre guillemets depuis le 30/09/2026 (voir CSVFile).
    public String buildCsvBackup()
    {
        StringBuilder csv = new StringBuilder();
        // 7e colonne "Is Completed" (Mark Sets Complete, retour Romain 17/09/2026) -
        // voir parseCsvSets() ci-dessus, qui la lit en retombant sur false si absente
        // (retro-compatibilite avec un CSV genere avant cet ajout).
        //
        // 8e colonne "Plan Comment" (retour Romain 21/09/2026, voir
        // WorkoutSet.planComment) : le texte pre-rempli par le script generateur,
        // separe de la note perso ("Comment"). Toujours en DERNIERE colonne : les
        // colonnes "prevu" (correctif A de verifit-uat-retours-2026-09-21.md) viendront
        // s'ajouter apres, sans decaler celles-ci.
        //
        // La colonne "Comment" contient desormais le commentaire PROPRE de chaque
        // serie. Elle contenait jusqu'ici celui de l'EXERCICE (copie du commentaire
        // de la derniere serie de l'exercice ce jour-la, champ supprime depuis) : un
        // backup CSV ecrasait donc les
        // commentaires individuels de toutes les series d'un exercice par celui de la
        // derniere a la restauration.
        csv.append("Date,Exercise,Category,Weight (kg),Reps,Comment,Is Completed,Plan Comment\n");

        for(int i = 0; i < workoutDays.size(); i++)
        {
            for(int j = 0; j < workoutDays.get(i).getExercises().size(); j++)
            {
                for(int k = 0; k < workoutDays.get(i).getExercises().get(j).getSets().size(); k++)
                {
                    String Date = workoutDays.get(i).getExercises().get(j).getDate();
                    String exerciseName = CSVFile.field(workoutDays.get(i).getExercises().get(j).getSets().get(k).getExerciseName());
                    String exerciseCategory = CSVFile.field(workoutDays.get(i).getExercises().get(j).getSets().get(k).getCategory());
                    Double Weight = workoutDays.get(i).getExercises().get(j).getSets().get(k).getWeight();
                    Double Reps = workoutDays.get(i).getExercises().get(j).getSets().get(k).getReps();
                    boolean isCompleted = workoutDays.get(i).getExercises().get(j).getSets().get(k).isCompleted();
                    String setComment = csvSafe(workoutDays.get(i).getExercises().get(j).getSets().get(k).getComment());
                    String setPlanComment = csvSafe(workoutDays.get(i).getExercises().get(j).getSets().get(k).getPlanComment());
                    csv.append(Date + "," + exerciseName+ "," + exerciseCategory + "," + Weight + "," + Reps + "," + setComment + "," + isCompleted + "," + setPlanComment + "\n");
                }
            }
        }
        return csv.toString();
    }

    // Export backup function using Storage Access Framework
    public void writeFile(Context context)
    {
        if (refuseExportIfLoadProblem(context))
        {
            return;
        }
        String fileName = EXPORT_FILENAME;

        try
        {
            OutputStream outputStream;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName); // file name required to contain extestion file mime
                values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS+"/"+AppNames.EXPORT_FOLDER); //DIRECTORY
                Uri extVolumeUri = MediaStore.Files.getContentUri("external");
                Uri fileUri = context.getContentResolver().insert(extVolumeUri, values);
                outputStream = context.getContentResolver().openOutputStream(fileUri);
            }
            else {
                File root = new File(Environment.getExternalStorageDirectory()+File.separator+"DIRECTORY_NAME", "images");
                File file = new File(root, fileName );
                Log.d(TAG, "saveFile: file path - " + file.getAbsolutePath());
                outputStream = new FileOutputStream(file);
            }
            outputStream.write(buildCsvBackup().getBytes());
            outputStream.close();
            Toast.makeText(context, "Backup saved in " + Environment.DIRECTORY_DOCUMENTS+"/"+AppNames.EXPORT_FOLDER , Toast.LENGTH_LONG).show();
        }
        catch (Exception e)
        {
            System.out.println(e.toString());
            Toast.makeText(context, e.toString(), Toast.LENGTH_LONG).show();
        }
    }

    // Export JSON dedie au pipeline Coaching (workout_engine.py / pr_tracking.py), en
    // complement de l'export CSV ci-dessus (writeFile()) - retour Romain 24/09/2026,
    // voir claude/verifit-migration-plan.md, story 2.2 du Groupe 2 ("il n'existe
    // aujourd'hui aucun chemin d'extraction equivalent a FitNotes pour les donnees
    // l'app"). Contrairement au CSV, qui n'expose ni plannedWeight/plannedReps ni un
    // format extensible sans decaler des colonnes (voir le commentaire de writeFile()
    // ci-dessus sur ce point deja rencontre plusieurs fois), ce JSON expose directement
    // les memes champs que le modele interne (WorkoutSet), a travers un DTO dedie
    // (CoachingExportSet) qui isole ce contrat des futurs changements internes.
    //
    // Meme mecanique d'ecriture que writeFile() (Storage Access Framework, meme dossier
    // Documents/FitEngine, meme prefixe de nom de fichier EXPORT_FILENAME deja calcule
    // par MainActivity.setExportBackupName() avant l'appel) - seule differe l'extension
    // (.json) et le contenu ecrit. Reutilise le flux plat WorkoutDay.getSets() (jamais
    // WorkoutDay.getExercises()[].getSets(), qui est une liste DERIVEE et sujette au bug
    // de duplication Gson deja documente plus haut dans ce fichier - voir le commentaire
    // sur repRangePRKey()) : chaque serie n'est donc jamais lue qu'une seule fois.
    public void writeJsonExport(Context context)
    {
        if (refuseExportIfLoadProblem(context))
        {
            return;
        }
        String fileName = EXPORT_FILENAME + ".json";

        try
        {
            OutputStream outputStream;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS+"/"+AppNames.EXPORT_FOLDER);
                Uri extVolumeUri = MediaStore.Files.getContentUri("external");
                Uri fileUri = context.getContentResolver().insert(extVolumeUri, values);
                outputStream = context.getContentResolver().openOutputStream(fileUri);
            }
            else {
                File root = new File(Environment.getExternalStorageDirectory()+File.separator+"DIRECTORY_NAME", "images");
                File file = new File(root, fileName);
                outputStream = new FileOutputStream(file);
            }

            String exportedAt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(new Date());
            outputStream.write(buildCoachingExportJson(exportedAt).getBytes());
            outputStream.close();
            Toast.makeText(context, "Export JSON Coaching enregistré dans " + Environment.DIRECTORY_DOCUMENTS+"/"+AppNames.EXPORT_FOLDER, Toast.LENGTH_LONG).show();

            // Lot D (D5) : met aussi a jour le fichier a nom fixe (l'export automatique de
            // fin de seance, D6, fait la meme chose a l'arret du chrono).
            exportLatestCoachingAndNotify(context);
        }
        catch (Exception e)
        {
            System.out.println(e.toString());
            Toast.makeText(context, e.toString(), Toast.LENGTH_LONG).show();
        }
    }

    // Nom FIXE de l'export Coaching "dernier etat" (lot D, etape D5, 01/10/2026) : toujours
    // le meme fichier, mis a jour sur place, pour que la synchro vers le PC (Syncthing)
    // n'accumule pas "(1)", "(2)"... Meme dossier que les autres exports (Documents/FitEngine).
    public static final String LATEST_COACHING_EXPORT_NAME = AppNames.LATEST_COACHING_EXPORT_NAME;

    // Ecrit (ou met a jour) fitengine_coaching_latest.json avec l'etat actuel des seances.
    // Android 10+ seulement (meme garde que les autres exports) : renvoie null en dessous.
    // BLOCKED_BY_FOREIGN_FILE = un fichier du meme nom d'une installation precedente
    // occupe la place (voir FixedNameExport) : a signaler a l'utilisateur.
    public FixedNameExport.Result writeLatestCoachingExport(Context context) throws IOException
    {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
        {
            return null;
        }
        if (hasLoadProblem())
        {
            // Lot S1 : un export a partir de donnees non chargees enverrait au PC un
            // historique vide ou partiel.
            throw new IOException("données de l'app illisibles, export bloqué");
        }

        String exportedAt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(new Date());
        MediaStoreExportStore store = new MediaStoreExportStore(
                context, Environment.DIRECTORY_DOCUMENTS + "/" + AppNames.EXPORT_FOLDER, "application/json");
        FixedNameExport.Result result = FixedNameExport.write(
                store, LATEST_COACHING_EXPORT_NAME, buildCoachingExportJson(exportedAt).getBytes("UTF-8"));

        // D9 : le fichier vient d'etre ecrit, cet etat devient la reference "deja exporte"
        // (arret du chrono, bouton Export JSON et re-export automatique passent tous ici).
        if (result != FixedNameExport.Result.BLOCKED_BY_FOREIGN_FILE)
        {
            coachingReexportTracker.remember(workoutDays);
        }
        return result;
    }

    // Met a jour fitengine_coaching_latest.json et previent l'utilisateur par un toast
    // (lot D, etape D6) : appele par le bouton "Export JSON" des reglages et, surtout,
    // automatiquement a l'arret du chrono de seance (SessionTimerController). Ne leve
    // jamais : un echec d'export ne doit pas gener l'arret du chrono.
    public void exportLatestCoachingAndNotify(Context context)
    {
        try
        {
            FixedNameExport.Result latest = writeLatestCoachingExport(context);
            if (latest == FixedNameExport.Result.BLOCKED_BY_FOREIGN_FILE)
            {
                Toast.makeText(context, LATEST_COACHING_EXPORT_NAME + " existe deja (installation precedente) et ne peut pas etre modifie : supprime-le dans Fichiers > Documents > " + AppNames.EXPORT_FOLDER + ", puis relance l'export (Reglages > Export JSON).", Toast.LENGTH_LONG).show();
            }
            else if (latest != null)
            {
                Toast.makeText(context, "Export Coaching " + (latest == FixedNameExport.Result.CREATED ? "cree" : "mis a jour"), Toast.LENGTH_SHORT).show();
            }
        }
        catch (Exception e)
        {
            Toast.makeText(context, "Export Coaching non ecrit : " + e, Toast.LENGTH_LONG).show();
        }
    }

    // Contenu de l'export JSON Coaching (contrat lu par sync_verifit_to_excel.py cote
    // Coaching), sans aucune dependance Android : separe de l'ecriture MediaStore de
    // writeJsonExport() pour etre teste en JUnit (lot C, etape C.1, 29/09/2026).
    // exportedAt est passe par l'appelant (horodatage fixe dans les tests).
    public String buildCoachingExportJson(String exportedAt)
    {
        CoachingExport export = new CoachingExport(exportedAt);

        for (int i = 0; i < workoutDays.size(); i++)
        {
            WorkoutDay day = workoutDays.get(i);
            export.addDay(CoachingExportDay.fromWorkoutDay(day));
        }

        Gson gson = new Gson();
        return gson.toJson(export);
    }

    // "Delete Workout" (retour Romain 09/12/2026 : "c'est long et chiant de supprimer plein
    // de lignes a la main") : retire le jour ENTIER (toutes ses series, son commentaire de
    // seance, son chrono, ses supersets). Renvoie le jour retire, ou null s'il n'existe
    // pas. Ne sauvegarde rien : l'appelant (DayActions.confirmDeleteWorkout) fait la copie
    // automatique AVANT, puis sauvegarde. Les exercices connus et l'historique des autres
    // jours ne bougent pas.
    public WorkoutDay removeWorkoutDay(String date)
    {
        int dayPosition = getDayPosition(date);
        if (dayPosition < 0)
        {
            return null;
        }
        return workoutDays.remove(dayPosition);
    }

    // Reglages > "Clear Data" : efface toutes les seances (les exercices connus, leurs
    // notes et les objectifs sont gardes, comme avant). Lot B (29/09/2026) : remplace
    // clearDataStructures(), qui n'avait plus d'appelant, et ajoute la copie automatique
    // qui manquait sur ce chemin (l'ecran effacait directement workoutDays).
    public void deleteAllWorkouts(Context context)
    {
        // Copie automatique avant tout effacement (point 1.4, voir BackupManager) - ne
        // fait rien si les donnees sont deja vides.
        BackupManager.snapshot(context, this, "avant_effacement");

        this.workoutDays.clear();
        // Effacement VOLONTAIRE : l'etat vide est l'etat voulu, il doit pouvoir etre
        // sauvegarde (voir ensureLoaded()).
        this.workoutDataLoaded = true;
        this.workoutsStatus = StorageCheck.Status.OK; // lot S1 : effacement voulu, plus rien a proteger
        this.saveWorkoutData(context);
    }

    // Inefficient bubble sort but does the job
    public void sortWorkoutDaysDate()
    {
        Collections.sort(workoutDays, new Comparator<WorkoutDay>() {
            @Override
            public int compare(WorkoutDay workoutDay, WorkoutDay t1)
            {
                String date1 = workoutDay.getDate();
                String date2 = t1.getDate();
                Date date_object1 = new Date();
                Date date_object2 = new Date();

                try {
                    date_object1 = new SimpleDateFormat("yyyy-MM-dd").parse(date1);
                    date_object2 = new SimpleDateFormat("yyyy-MM-dd").parse(date2);
                }
                catch (Exception e)
                {
                    System.out.println(e.getMessage());
                }
                return date_object1.compareTo(date_object2);
            }
        });
    }

    // Just Check if an exercise is known
    public boolean doesExerciseExist(String exercise_name)
    {
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getName().equals(exercise_name))
            {
                return true;
            }
        }
        return false;
    }

    // "Show Exercise Details" (Vague 1 du plan de migration, feature FitNotes) :
    // nombre de séances distinctes où cet exercice a été loggé - une occurrence par
    // WorkoutDay meme s'il apparait plusieurs fois dans la meme seance (ex. superset,
    // pas encore implemente a ce jour, mais on ecrit deja la bonne semantique).
    public int getExerciseWorkoutCount(String exerciseName)
    {
        int count = 0;
        for (WorkoutDay day : workoutDays)
        {
            for (WorkoutExercise exercise : day.getExercises())
            {
                if (exercise.getExercise().equals(exerciseName))
                {
                    count++;
                    break;
                }
            }
        }
        return count;
    }

    // "Show Exercise Details" (Vague 1) : date de la derniere seance ayant loggé cet
    // exercice, au format yyyy-MM-dd (meme convention que WorkoutDay.getDate()) - null
    // si l'exercice n'a jamais ete utilise. Comparaison par chaine plutot que
    // SimpleDateFormat (comme sortWorkoutDaysDate() plus haut) : le format ISO
    // yyyy-MM-dd trie deja correctement en ordre lexicographique.
    public String getExerciseLastUsedDate(String exerciseName)
    {
        String lastDate = null;
        for (WorkoutDay day : workoutDays)
        {
            boolean presentThisDay = false;
            for (WorkoutExercise exercise : day.getExercises())
            {
                if (exercise.getExercise().equals(exerciseName))
                {
                    presentThisDay = true;
                    break;
                }
            }

            if (presentThisDay && (lastDate == null || day.getDate().compareTo(lastDate) > 0))
            {
                lastDate = day.getDate();
            }
        }
        return lastDate;
    }

    // Returns the exercise category if exists, else it returns an empty string
    public String getExerciseCategory(String Exercise)
    {
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getName().equals(Exercise))
            {
                return knownExercises.get(i).getBodyPart();
            }
        }
        return "";
    }

    // "Exercise Notes" (retour Romain 28/09/2026) : notes libres attachees a la
    // definition de l'exercice (voir Exercise.notes) - meme convention que
    // getExerciseCategory() ci-dessus (recherche par nom, chaine vide si inconnu/non
    // renseigne).
    public String getExerciseNotes(String exerciseName)
    {
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getName().equals(exerciseName))
            {
                String notes = knownExercises.get(i).getNotes();
                return notes == null ? "" : notes;
            }
        }
        return "";
    }

    // Met a jour les notes d'un exercice connu (no-op silencieux si l'exercice n'existe
    // plus - meme convention defensive que editExercise() plus bas). L'appelant doit
    // penser a appeler saveKnownExerciseData() ensuite pour persister.
    public void setExerciseNotes(String exerciseName, String notes)
    {
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getName().equals(exerciseName))
            {
                knownExercises.get(i).setNotes(notes == null ? "" : notes);
                return;
            }
        }
    }

    // "Import Notes" (retour Romain 28/09/2026) : import en masse depuis un fichier
    // JSON {"Nom d'exercice exact": "notes", ...} - typiquement genere par un script
    // Coaching a partir d'un vieux backup FitNotes (voir ExerciseNotesImporter, menu
    // "..." de ExercisesActivity). Resume de ce qui a ete fait, affiche a l'utilisateur
    // sous forme de Toast (meme convention que DataStorage.ImportSummary/SessionImporter
    // pour "Import Session").
    public static class NotesImportSummary
    {
        public int applied = 0;
        public int skippedAlreadyHasNotes = 0; // jamais d'ecrasement d'une note deja tapee a la main - meme principe que WorkoutComment dans SYNC_FITNOTES_BACKUP.md §2
        public int notFound = 0; // jamais de creation d'exercice a la volee - meme principe que partout ailleurs dans ce pipeline (SessionImporter, inject_session_into_fitnotes_backup)
    }

    public NotesImportSummary mergeExerciseNotes(Map<String, String> notesByExerciseName)
    {
        NotesImportSummary summary = new NotesImportSummary();

        for(Map.Entry<String, String> entry : notesByExerciseName.entrySet())
        {
            String exerciseName = entry.getKey();
            String notes = entry.getValue();

            if(exerciseName == null || exerciseName.trim().isEmpty() || notes == null || notes.trim().isEmpty())
            {
                continue;
            }

            Exercise match = null;
            for(int i = 0; i < knownExercises.size(); i++)
            {
                if(knownExercises.get(i).getName().equals(exerciseName))
                {
                    match = knownExercises.get(i);
                    break;
                }
            }

            if(match == null)
            {
                summary.notFound++;
                continue;
            }

            String currentNotes = match.getNotes();
            if(currentNotes != null && !currentNotes.trim().isEmpty())
            {
                summary.skippedAlreadyHasNotes++;
                continue;
            }

            match.setNotes(notes);
            summary.applied++;
        }

        return summary;
    }

    // "Statistics par periode" (Vague 4 du plan de migration, item 13, retour Romain
    // 08/09/2026 : "passe a la vague 4") - agrege les statistiques d'un exercice sur
    // une plage de dates ISO "yyyy-MM-dd" (bornes incluses, une borne null = illimitee
    // de ce cote, les deux null = "All"). Reprend exactement les formules deja
    // utilisees pour l'agregation par jour dans WorkoutDay.UpdateData()
    // (WorkoutSet.getVolume()/getEplayOneRepMax()) afin que ces stats "par periode"
    // restent coherentes avec celles affichees ailleurs (Personal Records, export
    // Share Workout) plutot que de reinventer un calcul parallele. Voir
    // ExerciseStatsPeriodDialog, seul appelant actuel.
    public ExercisePersonalStats calculateExerciseStatsForPeriod(String exerciseName, String startDateIso, String endDateIso)
    {
        ExercisePersonalStats stats = new ExercisePersonalStats();
        stats.setExerciseName(exerciseName);
        stats.setExerciseCategory(getExerciseCategory(exerciseName));

        double totalSets = 0.0;
        double totalReps = 0.0;
        double totalVolume = 0.0;
        double maxWeight = 0.0;
        double maxReps = 0.0;
        double maxSetVolume = 0.0;
        double actualOneRepMax = 0.0;
        double estimatedOneRepMax = 0.0;

        WorkoutSet maxWeightSet = new WorkoutSet();
        WorkoutSet maxRepsSet = new WorkoutSet();
        WorkoutSet maxVolumeSet = new WorkoutSet();

        HashSet<String> workoutDatesWithExercise = new HashSet<>();

        for (WorkoutDay day : getWorkoutDays())
        {
            String date = day.getDate();
            if (startDateIso != null && date.compareTo(startDateIso) < 0)
            {
                continue;
            }
            if (endDateIso != null && date.compareTo(endDateIso) > 0)
            {
                continue;
            }
            if (day.getSets() == null)
            {
                continue;
            }

            for (WorkoutSet set : day.getSets())
            {
                if (!set.getExerciseName().equals(exerciseName))
                {
                    continue;
                }

                totalSets += 1;
                totalReps += set.getReps();
                totalVolume += set.getVolume();
                workoutDatesWithExercise.add(date);

                if (set.getReps() == 1 && set.getWeight() > actualOneRepMax)
                {
                    actualOneRepMax = set.getWeight();
                }
                if (set.getEplayOneRepMax() > estimatedOneRepMax)
                {
                    estimatedOneRepMax = set.getEplayOneRepMax();
                }
                if (set.getReps() > maxReps)
                {
                    maxReps = set.getReps();
                    maxRepsSet = set;
                }
                if (set.getWeight() > maxWeight)
                {
                    maxWeight = set.getWeight();
                    maxWeightSet = set;
                }
                if (set.getVolume() > maxSetVolume)
                {
                    maxSetVolume = set.getVolume();
                    maxVolumeSet = set;
                }
            }
        }

        stats.setTotalWorkouts((double) workoutDatesWithExercise.size());
        stats.setTotalSets(totalSets);
        stats.setTotalReps(totalReps);
        stats.setTotalVolume(totalVolume);
        stats.setMaxWeight(maxWeight);
        stats.setMaxReps(maxReps);
        stats.setMaxSetVolume(maxSetVolume);
        stats.setActual1RM(actualOneRepMax);
        stats.setEstimated1RM(estimatedOneRepMax);
        stats.setMaxWeightSet(maxWeightSet);
        stats.setMaxRepsSet(maxRepsSet);
        stats.setMaxVolumeSet(maxVolumeSet);

        return stats;
    }

    // Returns the exercise category if exists, else it returns an empty string
    public Boolean isExerciseFavorite(String Exercise)
    {
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getName().equals(Exercise))
            {
                //System.out.println(Exercise + " " + KnownExercises.get(i).getFavorite());
                return knownExercises.get(i).getFavorite();
            }
        }
        return false;
    }

    // Deletes exercise from KnownExercises and from WorkoutDays
    public void deleteExercise(String exercise_name)
    {
        // Iterate Workout Days
        for (Iterator<WorkoutDay> dayIterator = workoutDays.iterator(); dayIterator.hasNext(); )
        {
            WorkoutDay currentDay = dayIterator.next();

            // Iterate Workout Exercises
            for(Iterator<WorkoutExercise> exerciseIterator = currentDay.getExercises().iterator(); exerciseIterator.hasNext();)
            {
                WorkoutExercise current_exercise = exerciseIterator.next();
                if(current_exercise.getExercise().equals(exercise_name))
                {
                    exerciseIterator.remove();
                }
            }

            // Iterate Workout Sets
            for(Iterator<WorkoutSet> setIterator = currentDay.getSets().iterator(); setIterator.hasNext();)
            {
                WorkoutSet current_set = setIterator.next();
                if(current_set.getExerciseName().equals(exercise_name))
                {
                    setIterator.remove();
                }
            }


            if(currentDay.getSets().isEmpty())
            {
                dayIterator.remove();
            }
        }

        // Iterate Known Exercises data structure
        for(Iterator<Exercise> exerciseIterator = knownExercises.iterator(); exerciseIterator.hasNext();)
        {
            Exercise current_exercise = exerciseIterator.next();

            if(current_exercise.getName().equals(exercise_name))
            {
                exerciseIterator.remove();
            }
        }
    }

    // Changes exercise name and body part
    public void editExercise(String exercise_name, String new_exercise_name, String new_exercise_bodypart)
    {
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getName().equals(exercise_name))
            {
                knownExercises.get(i).setName(new_exercise_name);
                knownExercises.get(i).setBodyPart(new_exercise_bodypart);
            }
        }

        for(int i = 0; i < workoutDays.size(); i++)
        {
            for(int j = 0; j < workoutDays.get(i).getSets().size(); j++)
            {
                if(workoutDays.get(i).getSets().get(j).getExerciseName().equals(exercise_name))
                {
                    workoutDays.get(i).getSets().get(j).setExerciseName(new_exercise_name);
                    workoutDays.get(i).getSets().get(j).setCategory(new_exercise_bodypart);
                }
            }

            for(int j = 0; j < workoutDays.get(i).getExercises().size(); j++)
            {
                if(workoutDays.get(i).getExercises().get(j).getExercise().equals(exercise_name))
                {
                    workoutDays.get(i).getExercises().get(j).setExercise(new_exercise_name);

                    for(int k = 0; k < workoutDays.get(i).getExercises().get(j).getSets().size(); k++)
                    {
                        if(workoutDays.get(i).getExercises().get(j).getSets().get(k).getExerciseName().equals(exercise_name))
                        {
                            workoutDays.get(i).getExercises().get(j).getSets().get(k).setExerciseName(new_exercise_name);
                            workoutDays.get(i).getExercises().get(j).getSets().get(k).setCategory(new_exercise_bodypart);
                        }
                    }
                }
            }

            // Renommage (14/10/2026) : l'ordre manuel des exercices du jour et les
            // supersets sont rattaches au NOM. Sans ce report, UpdateData() retirait
            // l'ancien nom de ExerciseOrder (retainAll) et recollait le nouveau en fin
            // de liste sur chaque seance passee, et l'exercice sortait de son superset.
            ArrayList<String> order = workoutDays.get(i).getExerciseOrder();
            if (order != null)
            {
                for (int j = 0; j < order.size(); j++)
                {
                    if (order.get(j).equals(exercise_name))
                    {
                        order.set(j, new_exercise_name);
                    }
                }
            }

            ArrayList<SupersetGroup> groups = workoutDays.get(i).getSupersetGroups();
            if (groups != null)
            {
                for (SupersetGroup group : groups)
                {
                    ArrayList<String> names = group.getExerciseNames();
                    if (names == null) continue;
                    for (int j = 0; j < names.size(); j++)
                    {
                        if (names.get(j).equals(exercise_name))
                        {
                            names.set(j, new_exercise_name);
                        }
                    }
                }
            }
        }

        // Objectifs (Goals) : egalement rattaches au nom de l'exercice.
        if (goals != null)
        {
            for (Goal goal : goals)
            {
                if (exercise_name.equals(goal.getExerciseName()))
                {
                    goal.setExerciseName(new_exercise_name);
                }
            }
        }
    }

    // Add all exercises found in the csv to the Known Exercises local data structure
    public void csvToKnownExercises()
    {
        // Make new ArrayList which will hold duplicates
        ArrayList<Exercise> DuplicateKnownExercises = new ArrayList<>();

        for(int i = 0; i < workoutDays.size(); i++)
        {
            for(int j = 0; j < workoutDays.get(i).getSets().size(); j++)
            {
                String Name = workoutDays.get(i).getSets().get(j).getExerciseName();
                String Bodypart = workoutDays.get(i).getSets().get(j).getCategory();
                DuplicateKnownExercises.add(new Exercise(Name,Bodypart));
            }
        }


        // Manual Implementation "borrowed" from stack overflow
        for (Exercise event : DuplicateKnownExercises) {
            boolean isFound = false;
            // check if the event name exists in noRepeat
            for (Exercise e : knownExercises) {
                if (e.getName().equals(event.getName()) || (e.equals(event))) {
                    isFound = true;
                    break;
                }
            }
            if (!isFound) knownExercises.add(event);
        }
    }

    // Creates a new known exercise that copies the body part of an existing one under a
    // new name. Exercises are only ever matched by name (see doesExerciseExist,
    // deleteExercise, editExercise, ...) so this is the supported way to make a variant
    // of an exercise (e.g. "Incline Dumbbell Press" from "Flat Dumbbell Press") without
    // retyping it and without the copy silently colliding with the original.
    // Caller is expected to have already checked !doesExerciseExist(new_exercise_name).
    // Returns null if source_exercise_name isn't a known exercise.
    public Exercise duplicateExercise(String source_exercise_name, String new_exercise_name)
    {
        Exercise source = null;
        for(int i = 0; i < knownExercises.size(); i++)
        {
            if(knownExercises.get(i).getName().equals(source_exercise_name))
            {
                source = knownExercises.get(i);
                break;
            }
        }

        if(source == null)
        {
            return null;
        }

        Exercise duplicate = new Exercise(new_exercise_name, source.getBodyPart());
        // "Exercise Notes" (28/09/2026) : une variante d'exercice partage generalement
        // les memes elements de standardisation (reglages machine, amplitude...) que sa
        // source - copiee ici par defaut, reste modifiable ensuite comme n'importe quel
        // autre exercice (voir ExerciseAdapter, dialog de duplication qui pre-remplit ce
        // champ avec la valeur copiee et laisse l'utilisateur l'ajuster avant de valider).
        duplicate.setNotes(source.getNotes());
        knownExercises.add(duplicate);
        return duplicate;
    }

    // Summary of an importFromUri()/mergeImportedSession() call, used to tell the user
    // what actually happened (e.g. "12 sets imported, 2 new exercises created").
    public static class ImportSummary
    {
        public int setsImported = 0;
        public int exercisesCreated = 0;
        public int setsSkipped = 0;
        public String date = "";
    }

    // Merges an externally generated session (see ImportedSession, and SessionImporter
    // which reads the JSON file) into the existing workout history.
    //
    // Unlike readFile()/parseCsvSets() - which is a full backup restore and clears
    // everything first - this is ADDITIVE: it only appends new sets, so it's safe to use
    // for a single day/session coming from another tool (e.g. a workout-generator
    // script) without touching any previously logged history. Any exercise name in the
    // file that isn't already known is created automatically, same as a manual CSV
    // import would do.
    //
    // BUG FIX (retour Romain 05/09/2026, PERTE DE DONNÉES) : cette méthode appelait
    // setsToEverything() pour intégrer les séries importées, qui VIDE workoutDays et le
    // RECONSTRUIT ENTIÈREMENT à partir de la liste "sets". Or "sets" n'est peuplée que
    // par un import CSV complet (readFile()/parseCsvSets()) et n'est JAMAIS resynchronisée
    // avec workoutDays après un simple loadWorkoutData() au démarrage de l'app - un
    // redémarrage à froid (ex. après avoir recompilé et réinstallé l'app) laisse donc
    // "sets" vide. Résultat concret vécu par Romain : importer une séance juste après un
    // tel redémarrage effaçait silencieusement TOUT l'historique précédent (workoutDays
    // reconstruit à partir d'un "sets" ne contenant que la séance importée), et ce state
    // tronqué était aussitôt persisté par saveWorkoutData() - l'exact inverse de ce que
    // cette méthode promettait ("additive, ne touche jamais l'historique"). Corrigé en
    // ajoutant les séries importées directement au bon WorkoutDay (existant ou nouveau)
    // dans workoutDays, sans jamais reconstruire toute la liste depuis "sets" (liste
    // supprimee depuis, lot B du 29/09/2026 : elle ne sert plus qu'en local a l'import CSV).
    // Nombre de series deja importees (avec des valeurs "prevues") le jour donne pour les
    // exercices donnes. Sert a detecter un import de seance fait deux fois (point 1.5 de
    // la revue d'architecture du 28/09/2026) : une saisie manuelle n'a jamais de prevu,
    // seul un Import Session en pose.
    public int countImportedSets(String date, java.util.Collection<String> exerciseNames)
    {
        int dayPosition = getDayPosition(date);
        if (dayPosition < 0)
        {
            return 0;
        }
        int count = 0;
        for (WorkoutSet set : workoutDays.get(dayPosition).getSets())
        {
            if (set.hasPlannedValues() && exerciseNames.contains(set.getExerciseName()))
            {
                count++;
            }
        }
        return count;
    }

    public ImportSummary mergeImportedSession(ImportedSession session, String fallbackDate)
    {
        ImportSummary summary = new ImportSummary();

        String date = session.getDate();
        if(date.isEmpty())
        {
            date = fallbackDate;
        }
        summary.date = date;

        WorkoutDay day = null;
        for(WorkoutDay existingDay : workoutDays)
        {
            if(date.equals(existingDay.getDate()))
            {
                day = existingDay;
                break;
            }
        }
        boolean isNewDay = (day == null);
        if(isNewDay)
        {
            day = new WorkoutDay();
        }

        for(ImportedExercise importedExercise : session.getExercises())
        {
            if(importedExercise == null)
            {
                continue; // lot S2 : element null du JSON, comme un exercice sans nom
            }
            String exerciseName = importedExercise.getName();

            // Skip malformed entries rather than failing the whole import
            if(exerciseName.isEmpty())
            {
                continue;
            }

            String bodyPart;
            if(doesExerciseExist(exerciseName))
            {
                // Keep the app's existing category for this exercise so a re-import
                // never silently changes it; a bodyPart in the file is only used to
                // classify a brand new exercise.
                bodyPart = getExerciseCategory(exerciseName);
            }
            else
            {
                bodyPart = importedExercise.getBodyPart();
                knownExercises.add(new Exercise(exerciseName, bodyPart));
                summary.exercisesCreated++;
            }

            for(ImportedSet importedSet : importedExercise.getSets())
            {
                if(importedSet == null || importedSet.getWeight() == null || importedSet.getReps() == null)
                {
                    summary.setsSkipped++;
                    continue;
                }

                day.addSet(plannedSet(date, exerciseName, bodyPart, importedSet)); // recalcule UpdateData() pour CE jour uniquement
                summary.setsImported++;
            }
        }

        if(summary.setsImported > 0)
        {
            // Commentaire de SEANCE du JSON (ex. "Cycle A - Volume", pose par
            // workout_engine.py : retour Romain 06/10/2026, il deduit le cycle a generer
            // en relisant la derniere seance executee) -> "Comment Workout" du jour
            // (WorkoutDay.Comment, affiche en haut de DayActivity). Auparavant lu mais
            // jamais enregistre. Jamais d'ecrasement d'une note deja tapee a la main : si
            // le jour a deja un commentaire, le texte importe est ajoute a la ligne, sauf
            // s'il y figure deja (re-import confirme, meme seance).
            applyImportedWorkoutComment(day, session.getComment());

            if(isNewDay)
            {
                workoutDays.add(day);
            }
            calculatePersonalRecords();
        }

        return summary;
    }

    // Serie prevue, telle que l'import la pose (mergeImportedSession) et telle que la
    // remplacent les actions du moteur en seance (applyPlannedSetReplacement).
    static WorkoutSet plannedSet(String date, String exerciseName, String bodyPart, ImportedSet importedSet)
    {
        // Le "comment" du JSON (texte d'analyse du script generateur) va dans le
        // champ "plan" de la serie, PAS dans sa note perso (retour Romain
        // 21/09/2026 - voir WorkoutSet.planComment) : le contrat JSON reste
        // inchange, le script n'a pas a changer (pr_tracking.py relit ce meme
        // texte depuis le plan sauvegarde cote Coaching).
        WorkoutSet workoutSet = new WorkoutSet(date, exerciseName, bodyPart, importedSet.getReps(), importedSet.getWeight());
        workoutSet.setPlanComment(importedSet.getComment());

        // "Prevu" (Ecarts Prevu/Realise, retour Romain 06/09/2026) : on fige ici
        // les valeurs telles qu'importees. reps/weight ci-dessus restent le
        // "realise", modifiable ensuite dans l'app (AddExerciseActivity.updateSet)
        // sans jamais toucher plannedReps/plannedWeight - les deux coexistent donc
        // pour une serie importee.
        workoutSet.setPlannedReps(importedSet.getReps());
        workoutSet.setPlannedWeight(importedSet.getWeight());
        return workoutSet;
    }

    // Lot M6a.0 (10/12/2026) : applique au carnet un remplacement de series prevues non
    // cochees calcule par PlannedSetReplacement.compute sur les series ACTUELLES de ce jour.
    // - les series retirees sortent du jour, les nouvelles sont inserees a la place de la
    //   premiere retiree (sinon apres la derniere serie de l'exercice), pour que l'exercice
    //   ne saute pas en bas de la journee ;
    // - remplacant (autre nom) : s'il ne reste aucune serie de l'ancien exercice, le
    //   remplacant prend sa place dans l'ordre d'affichage et dans son superset ; un
    //   exercice inconnu de l'app est cree avec bodyPart, comme a l'import ;
    // - un jour vide apres coup (annulation) est retire, comme removeExerciseSetsFromDay.
    // Rien n'est sauvegarde ici : l'appelant fait saveWorkoutData (apres les fichiers du moteur).
    // Renvoie le nombre de series du jour apres coup.
    public int applyPlannedSetReplacement(String date, PlannedSetReplacement.Result r, String bodyPart)
    {
        int dayPosition = getDayPosition(date);
        if (dayPosition < 0)
        {
            throw new IllegalStateException("aucune séance le " + date);
        }
        WorkoutDay day = workoutDays.get(dayPosition);
        ArrayList<WorkoutSet> sets = new ArrayList<WorkoutSet>(day.getSets());
        for (WorkoutSet s : r.removed)
        {
            if (!sets.contains(s))
            {
                throw new IllegalStateException("le carnet a changé depuis le calcul, recommence");
            }
        }

        int insertAt = -1;
        ArrayList<WorkoutSet> remaining = new ArrayList<WorkoutSet>();
        for (WorkoutSet s : sets)
        {
            if (r.removed.contains(s))
            {
                if (insertAt < 0)
                {
                    insertAt = remaining.size();
                }
            }
            else
            {
                remaining.add(s);
            }
        }
        if (insertAt < 0)
        {
            for (int i = 0; i < remaining.size(); i++)
            {
                if (r.exercise.equals(remaining.get(i).getExerciseName()))
                {
                    insertAt = i + 1;
                }
            }
        }
        if (insertAt < 0)
        {
            insertAt = remaining.size();
        }

        String category;
        if (doesExerciseExist(r.newExercise))
        {
            category = getExerciseCategory(r.newExercise);
        }
        else if (r.added.isEmpty())
        {
            category = "";
        }
        else
        {
            category = bodyPart == null ? "" : bodyPart;
            knownExercises.add(new Exercise(r.newExercise, category));
        }
        ArrayList<WorkoutSet> fresh = new ArrayList<WorkoutSet>();
        for (ImportedSet s : r.added)
        {
            fresh.add(plannedSet(date, r.newExercise, category, s));
        }
        remaining.addAll(insertAt, fresh);

        if (!r.newExercise.equals(r.exercise) && !fresh.isEmpty())
        {
            boolean oldLeft = false;
            for (WorkoutSet s : remaining)
            {
                oldLeft |= r.exercise.equals(s.getExerciseName());
            }
            ArrayList<String> order = day.getExerciseOrder();
            if (!oldLeft && order != null && order.contains(r.exercise) && !order.contains(r.newExercise))
            {
                order.set(order.indexOf(r.exercise), r.newExercise);
                SupersetGroup group = day.getSupersetGroupForExercise(r.exercise);
                if (group != null && !group.getExerciseNames().contains(r.newExercise))
                {
                    group.getExerciseNames().set(group.getExerciseNames().indexOf(r.exercise), r.newExercise);
                }
            }
            // Lot M6a.2 : l'ancien garde des series cochees, le remplacant s'affiche juste apres
            // lui (sinon il partait en fin de seance, apres les exercices suivants).
            else if (oldLeft && order != null && order.contains(r.exercise) && !order.contains(r.newExercise))
            {
                order.add(order.indexOf(r.exercise) + 1, r.newExercise);
            }
        }

        if (remaining.isEmpty())
        {
            workoutDays.remove(dayPosition);
        }
        else
        {
            day.setSets(remaining);
            day.UpdateData();
        }
        calculatePersonalRecords();
        return remaining.size();
    }

    // Regle de fusion du commentaire de seance importe (voir mergeImportedSession()).
    // Package-private et statique : testable en JUnit sans Android.
    static void applyImportedWorkoutComment(WorkoutDay day, String importedComment)
    {
        String imported = importedComment == null ? "" : importedComment.trim();
        if(imported.isEmpty())
        {
            return;
        }

        String existing = day.getComment().trim();
        if(existing.isEmpty())
        {
            day.setComment(imported);
        }
        else if(!existing.contains(imported))
        {
            day.setComment(existing + "\n" + imported);
        }
    }

}
