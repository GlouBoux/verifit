package com.example.verifit.model;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

public class WorkoutDay {

    // Attributes
    // Revue d'architecture du 28/09/2026 (point 1.1) : Exercises est une liste DERIVEE,
    // reconstruite par UpdateData() a partir de Sets (memes objets WorkoutSet). Elle
    // etait jusqu'ici sauvegardee avec Gson EN PLUS de Sets : au rechargement, Gson
    // recreait deux jeux d'objets independants, et selon l'ecran on modifiait l'un ou
    // l'autre (note ecrite depuis l'onglet Workout perdue au prochain ajout de serie,
    // progression "X / Y" fausse, tag [PR] absent du Share, colonne "Is Completed"
    // fausse dans le CSV). "transient" : Gson ne l'ecrit plus et l'ignore a la lecture
    // (les anciennes sauvegardes qui la contiennent encore restent lisibles) ;
    // DataStorage.loadWorkoutData() la reconstruit via rebuildDerivedData() juste apres
    // le chargement. Sets reste la seule source de verite.
    private transient ArrayList<WorkoutExercise> Exercises;
    private ArrayList<WorkoutSet> Sets;
    private Double DayVolume;
    private String Date;
    private int Reps;

    // Display order of this day's exercises (list of exercise names), retour Romain
    // 05/09/2026 : réordonnable à la main, comme FitNotes. Absent des sauvegardes
    // antérieures à cet ajout - Gson (voir DataStorage.saveWorkoutData/loadWorkoutData)
    // appelle ce constructeur par défaut à la désérialisation, donc un ancien fichier
    // sans ce champ retombe simplement sur la liste vide initialisée ici, jamais null ;
    // UpdateData() la garde quand même défensivement.
    private ArrayList<String> ExerciseOrder;

    // Groupes de superset de ce jour (Vague 2 du plan de migration, retour Romain
    // 07/09/2026). Un exercice appartient a au plus un groupe : voir
    // getSupersetGroupForExercise(). Comme ExerciseOrder ci-dessus, absent des
    // sauvegardes anterieures a cet ajout - Gson retombe sur la liste vide
    // initialisee ici ; UpdateData() la garde aussi defensivement contre null et
    // retire les exercices qui ont disparu du jour (suppression de serie) ainsi que
    // les groupes qui tombent a 0 ou 1 membre (un superset suppose au moins 2
    // exercices).
    private ArrayList<SupersetGroup> SupersetGroups;

    // Commentaire de la SEANCE ENTIERE (Vague 3 du plan de migration, retour Romain
    // 07/09/2026 - "Comment a Workout" de FitNotes, distinct du commentaire PAR
    // SERIE deja existant sur WorkoutSet). Absent des sauvegardes anterieures a cet
    // ajout - Gson retombe donc sur null (pas "", contrairement a un champ avec
    // initialiseur : Gson desserialise sans passer par le constructeur) ; getComment()
    // ci-dessous ne renvoie jamais null pour eviter tout NullPointerException cote
    // appelant, et UpdateData() le normalise aussi en "" par coherence avec
    // ExerciseOrder/SupersetGroups.
    private String Comment;

    // Chrono de la seance entiere (retour Romain 06/09/2026) : "je ne sais ni ne peux
    // controler ce timer, il faut que je puisse y acceder [...] je dois pouvoir le
    // controler". Demarre automatiquement (epoch millis) au moment ou la PREMIERE serie
    // de ce jour est loggee (voir AddExerciseActivity.startOrResumeSessionTimer()),
    // arrete manuellement par l'utilisateur (bouton Stop/Resume sur AddExerciseActivity
    // et DayActivity) plutot que par la mecanique de cases a cocher de FitNotes (pas
    // demandee). SessionEndTimestamp reste null tant que la seance n'a pas ete arretee -
    // si une nouvelle serie est loggee apres un Stop, la seance est consideree reprise
    // (SessionEndTimestamp remis a null, voir startOrResumeSessionTimer()) plutot que de
    // laisser un chrono "arrete" pendant qu'un entrainement continue visiblement.
    // Remplace desormais l'ancien calcul par horodatages de series (WorkoutSet.timestamp)
    // comme source de la ligne "Time" de l'export de seance (voir
    // WorkoutReportGenerator) : Romain a explicitement choisi ce chrono manuel comme
    // SEULE source, plutot qu'un repli automatique, pour en garder le controle total.
    // Restent null pour tout jour deja sauvegarde avant l'ajout de ce champ - Gson
    // retombe sur cette valeur par defaut (la ligne "Time" est alors omise a l'export,
    // comme avant que WorkoutSet.timestamp n'existe).
    private Long SessionStartTimestamp;
    private Long SessionEndTimestamp;


    // Default Constructor
    public WorkoutDay()
    {
        Sets = new ArrayList<WorkoutSet>();
        Exercises = new ArrayList<WorkoutExercise>();
        ExerciseOrder = new ArrayList<String>();
        SupersetGroups = new ArrayList<SupersetGroup>();
        Comment = "";
        DayVolume = 0.0;
        Date = "0000-00-00";
        Reps = 0;
    }

    // Add Set to Object
    public void addSet(WorkoutSet Set)
    {
        this.getSets().add(Set);
        UpdateData();
    }

    // Reinsertion a un index precis dans Sets (retour Romain 06/09/2026 : "je voudrai
    // que l'undo remette la serie la ou elle etait avant la suppression" - addSet()
    // ci-dessus l'ajoutait toujours en dernier position, ce qui la faisait apparaitre
    // tout en bas au lieu de sa place d'origine parmi les series de son exercice).
    // L'index est celui qu'occupait la serie dans Sets juste avant sa suppression ;
    // borne aux limites actuelles de la liste au cas ou d'autres series auraient ete
    // ajoutees/supprimees entre-temps (undo tardif).
    public void insertSetAt(int index, WorkoutSet Set)
    {
        int clampedIndex = Math.max(0, Math.min(index, Sets.size()));
        Sets.add(clampedIndex, Set);
        UpdateData();
    }

    // Suppression de series (une ou plusieurs, retour Romain 05/09/2026 : suppression
    // multiple) - une seule UpdateData() pour tout le lot. Si la sélection vide le jour
    // jusqu'à sa dernière série, le jour lui-même
    // (dans DataStorage.getWorkoutDays()) doit alors être retiré séparément par
    // l'appelant, cf. AddExerciseActivity.deleteSetLogic()/deleteSetsLocally() et
    // DayActivity.deleteExerciseSetsLocally().
    public void removeSets(Collection<WorkoutSet> setsToRemove)
    {
        this.getSets().removeAll(setsToRemove);
        UpdateData();
    }

    public ArrayList<String> getExerciseOrder()
    {
        return ExerciseOrder;
    }

    public void setExerciseOrder(ArrayList<String> exerciseOrder)
    {
        ExerciseOrder = exerciseOrder;
    }

    // Réordonne un exercice dans l'affichage du jour (drag & drop, retour Romain
    // 05/09/2026, "comme FitNotes"). N'affecte que l'ordre - aucune série n'est
    // modifiée. Recalcule Exercises via UpdateData() pour rester la seule source de
    // vérité de la liste affichée (cf. commentaire sur UpdateData()).
    public void moveExercise(int fromIndex, int toIndex)
    {
        if (ExerciseOrder == null || fromIndex < 0 || fromIndex >= ExerciseOrder.size()
                || toIndex < 0 || toIndex >= ExerciseOrder.size() || fromIndex == toIndex)
        {
            return;
        }
        String moved = ExerciseOrder.remove(fromIndex);
        ExerciseOrder.add(toIndex, moved);
        UpdateData();
    }

    // Réordonne les séries d'UN exercice (drag & drop sur l'écran de log d'un exercice,
    // retour Romain 06/09/2026 : "un appui long sur la ligne lance l'utilitaire de
    // réordonnement de série"). Sets est une liste unique qui mélange les séries de TOUS
    // les exercices du jour dans l'ordre chronologique de création/import - pas de champ
    // d'ordre dédié comme ExerciseOrder ci-dessus. On retrouve donc les index de Sets
    // qui appartiennent à cet exercice (dans leur ordre actuel, qui correspond à
    // l'affichage - voir AddExerciseActivity.initrecyclerView()/updateTodaysExercises())
    // et on y réécrit newOrder à ces MÊMES positions : ça déplace bien ces séries entre
    // elles sans perturber leur entrelacement avec les séries des autres exercices.
    public void reorderSetsForExercise(String exerciseName, ArrayList<WorkoutSet> newOrder)
    {
        ArrayList<Integer> indices = new ArrayList<Integer>();
        for (int i = 0; i < Sets.size(); i++)
        {
            if (Sets.get(i).getExerciseName().equals(exerciseName))
            {
                indices.add(i);
            }
        }

        // Incohérence inattendue (liste modifiée entre-temps) - on abandonne plutôt que
        // de risquer d'écrire au mauvais endroit dans Sets.
        if (indices.size() != newOrder.size())
        {
            return;
        }

        for (int i = 0; i < indices.size(); i++)
        {
            Sets.set(indices.get(i), newOrder.get(i));
        }
    }

    // Reconstruit les donnees derivees (Exercises, DayVolume, Reps) d'un jour qui vient
    // d'etre charge depuis la sauvegarde - voir le commentaire sur le champ Exercises
    // (revue d'architecture du 28/09/2026, point 1.1). Un jour SANS serie n'est PAS
    // passe dans UpdateData() : celle-ci remettrait sa date a "0000-00-00" et viderait
    // son commentaire de seance (cas d'un jour qui n'a qu'un commentaire ou un chrono) -
    // on se contente de garantir des listes non nulles.
    public void rebuildDerivedData()
    {
        if (Sets == null)
        {
            Sets = new ArrayList<WorkoutSet>();
        }
        if (Sets.isEmpty())
        {
            Exercises = new ArrayList<WorkoutExercise>();
            return;
        }
        UpdateData();
    }

    // Update Data Structure Data
    public void UpdateData()
    {
        if (ExerciseOrder == null)
        {
            ExerciseOrder = new ArrayList<String>();
        }

        if (SupersetGroups == null)
        {
            SupersetGroups = new ArrayList<SupersetGroup>();
        }

        if (Comment == null)
        {
            Comment = "";
        }

        if(Sets.isEmpty())
        {
            Sets.clear();
            Exercises = new ArrayList<WorkoutExercise>();
            ExerciseOrder.clear();
            SupersetGroups.clear();
            Comment = "";
            DayVolume = 0.0;
            Date = "0000-00-00";
            Reps = 0;
            return;
        }

        Date = Sets.get(0).getDate();

        ArrayList day_sets = Sets;
        ArrayList<WorkoutExercise> Day_Exercises = new ArrayList<WorkoutExercise>();
        Double Day_Volume = 0.0;

        // Exercices réellement présents ce jour (encounter order, seulement utilisé
        // comme repli pour un nom pas encore dans ExerciseOrder - voir plus bas).
        Set<String> Exercises_Present = new LinkedHashSet<String>();

        for(int j = 0; j < day_sets.size(); j++)
        {
            WorkoutSet temp_set = (WorkoutSet) day_sets.get(j);
            Day_Volume = Day_Volume + temp_set.getVolume();
            Exercises_Present.add(temp_set.getExerciseName());
        }

        // ExerciseOrder est la source de vérité de l'ordre d'affichage (retour Romain
        // 05/09/2026 : réordonnable à la main, "comme FitNotes" - avant cet ajout,
        // l'ordre était toujours alphabétique, jamais mémorisé). On la retaille sur les
        // exercices réellement présents : un exercice entièrement supprimé du jour sort
        // de la liste, un exercice tout juste ajouté rejoint la fin (nouvel exercice ->
        // en bas, jamais inséré au milieu d'un ordre choisi à la main).
        ExerciseOrder.retainAll(Exercises_Present);
        for (String exercise_name : Exercises_Present)
        {
            if (!ExerciseOrder.contains(exercise_name))
            {
                ExerciseOrder.add(exercise_name);
            }
        }

        // Nettoyage des groupes de superset : un exercice qui a disparu du jour
        // (derniere serie supprimee) sort de son groupe ; un groupe qui tombe a 0
        // ou 1 membre est dissous (un superset suppose au moins 2 exercices).
        Iterator<SupersetGroup> supersetGroupIterator = SupersetGroups.iterator();
        while (supersetGroupIterator.hasNext())
        {
            SupersetGroup group = supersetGroupIterator.next();
            group.getExerciseNames().retainAll(Exercises_Present);
            if (group.getExerciseNames().size() < 2)
            {
                supersetGroupIterator.remove();
            }
        }

        // Iterate Day's Performed Exercises, dans l'ordre d'affichage
        Iterator<String> itt = ExerciseOrder.iterator();
        while (itt.hasNext())
        {
            String exercise_name = itt.next();
            WorkoutExercise day_exercise = new WorkoutExercise();

            day_exercise.setExercise(exercise_name);
            Double exercise_volume = 0.0;
            Double exercise_one_rep_max = 0.0;
            Double exercise_max_reps = 0.0;
            Double exercise_max_weight = 0.0;
            Double exercise_total_reps = 0.0;
            Double exercise_total_sets = 0.0;
            Double exercise_actual_one_rep_max = 0.0;
            String exercise_date = "";
            double exercise_max_set_volume = 0.0;

            WorkoutSet exercise_max_volume_set = new WorkoutSet();
            WorkoutSet exercise_max_reps_set = new WorkoutSet();
            WorkoutSet exercise_max_weight_set = new WorkoutSet();

            ArrayList<WorkoutSet> exercise_sets = new ArrayList<WorkoutSet>();

            for(int j = 0; j < day_sets.size(); j++)
            {
                WorkoutSet temp_set = (WorkoutSet) day_sets.get(j);
                if(temp_set.getExerciseName().equals(exercise_name))
                {
                    // Cumulative Values
                    exercise_volume = exercise_volume + temp_set.getVolume();
                    exercise_total_reps = exercise_total_reps + temp_set.getReps();
                    exercise_total_sets = exercise_total_sets + 1;
                    exercise_sets.add(temp_set);
                    exercise_date = temp_set.getDate();

                    // Max Values
                    if(temp_set.getEplayOneRepMax() > exercise_one_rep_max)
                    {
                        exercise_one_rep_max = temp_set.getEplayOneRepMax();
                    }
                    if(temp_set.getReps() == 1 && temp_set.getWeight() > exercise_actual_one_rep_max)
                    {
                        exercise_actual_one_rep_max = temp_set.getWeight();
                    }
                    if(temp_set.getReps() > exercise_max_reps)
                    {
                        exercise_max_reps = temp_set.getReps();
                        exercise_max_reps_set = temp_set;
                    }
                    if(temp_set.getWeight() > exercise_max_weight)
                    {
                        exercise_max_weight = temp_set.getWeight();
                        exercise_max_weight_set = temp_set;
                    }
                    if((temp_set.getReps()* temp_set.getWeight()) > exercise_max_set_volume)
                    {
                        exercise_max_set_volume = temp_set.getReps()* temp_set.getWeight();
                        exercise_max_volume_set = temp_set;
                    }
                }

                // Update exercise object
                day_exercise.setVolume(exercise_volume);
                day_exercise.setEstimatedOneRepMax(exercise_one_rep_max);
                day_exercise.setMaxReps(exercise_max_reps);
                day_exercise.setMaxWeight(exercise_max_weight);
                day_exercise.setTotalReps(exercise_total_reps);
                day_exercise.setTotalSets(exercise_total_sets);
                day_exercise.setSets(exercise_sets);
                day_exercise.setDate(exercise_date);
                day_exercise.setMaxSetVolume(exercise_max_set_volume);
                day_exercise.setActualOneRepMax(exercise_actual_one_rep_max);
                day_exercise.setMaxVolumeSet(exercise_max_volume_set);
                day_exercise.setMaxWeightSet(exercise_max_weight_set);
                day_exercise.setMaxRepsSet(exercise_max_reps_set);
            }
            Day_Exercises.add(day_exercise);
        }

        Exercises = Day_Exercises;
        DayVolume = Day_Volume;
        Reps = 0;

        // Calculate Total Daily Reps
        for(int i = 0; i < Exercises.size(); i++)
        {
            Reps = Reps + (int)Math.round(Exercises.get(i).getTotalReps());
        }

    }

    public int getReps()
    {
        return this.Reps;
    }

    // Methods
    public ArrayList<WorkoutSet> getSets() {
        return Sets;
    }
    public void setSets(ArrayList<WorkoutSet> sets) {
        this.Sets = sets;
    }
    public void setExercises(ArrayList<WorkoutExercise> exercises) {
        this.Exercises = exercises;
        Reps = 0;
        // Calculate Total Daily Reps
        for(int i = 0; i < Exercises.size(); i++)
        {
            Reps = Reps + (int)Math.round(Exercises.get(i).getTotalReps());
        }

    }
    public void setDate(String date) {
        Date = date;
    }
    public String getDate() {
        return Date;
    }
    public ArrayList<WorkoutExercise> getExercises() {
        return Exercises;
    }
    public Double getDayVolume() {
        return DayVolume;
    }
    public void setDayVolume(Double volume) {
        DayVolume = volume;
    }

    public Long getSessionStartTimestamp() {
        return SessionStartTimestamp;
    }
    public void setSessionStartTimestamp(Long timestamp) {
        SessionStartTimestamp = timestamp;
    }
    public Long getSessionEndTimestamp() {
        return SessionEndTimestamp;
    }
    public void setSessionEndTimestamp(Long timestamp) {
        SessionEndTimestamp = timestamp;
    }

    // Vrai uniquement si le chrono a ete demarre ET n'a pas ete arrete depuis - cf.
    // commentaire sur SessionStartTimestamp/SessionEndTimestamp ci-dessus.
    public boolean isSessionTimerRunning()
    {
        return SessionStartTimestamp != null && SessionEndTimestamp == null;
    }

    // Demarrage automatique du chrono de seance a l'Import Session (via
    // startOrResumeSessionIfToday() ; la saisie dans l'ecran d'exercice ne l'appelle plus
    // depuis le 16/10/2026, voir startSessionOnFirstLog()) : demarre s'il n'a jamais tourne (si le
    // reglage "Auto Start" est actif), reprend s'il avait ete arrete (toujours, quel que
    // soit le reglage : une seance qui continue visiblement ne doit pas rester
    // "arretee"). Renvoie true si quelque chose a change (a sauvegarder). Lot C.3
    // (01/10/2026) : cette regle etait copiee dans AddExerciseActivity et SessionImporter.
    public boolean startOrResumeSession(boolean autoStartEnabled, long nowMillis)
    {
        if (SessionStartTimestamp == null)
        {
            if (!autoStartEnabled)
            {
                return false;
            }
            SessionStartTimestamp = nowMillis;
            return true;
        }
        if (SessionEndTimestamp != null)
        {
            SessionEndTimestamp = null;
            return true;
        }
        return false;
    }

    // Correctif du 15/10/2026 (retour Romain) : une seance importee la veille demarrait
    // son chrono a l'heure de l'IMPORT (jeudi soir pour la seance du vendredi), Auto Start
    // actif. L'import ne demarre (ou ne reprend) donc plus le chrono que si le jour importe
    // est AUJOURD'HUI (today = "AAAA-MM-JJ", jour local). Sinon rien ne change : le chrono
    // demarrera a la premiere serie validee de ce jour (startSessionOnFirstLog()).
    public boolean startOrResumeSessionIfToday(boolean autoStartEnabled, long nowMillis, String today)
    {
        if (today == null || !today.equals(Date))
        {
            return false;
        }
        return startOrResumeSession(autoStartEnabled, nowMillis);
    }

    // Premiere serie cochee ("serie faite") du jour : demarre le chrono s'il n'a jamais
    // tourne, Auto Start actif, et seulement si ce jour est aujourd'hui (corriger une
    // ancienne seance ne doit pas lui creer un chrono). Ne REPREND jamais un chrono
    // arrete : corriger une seance terminee la laisse terminee (regle du re-export
    // automatique, lot D9). Depuis le 16/10/2026 (retour Romain), c'est le seul geste de
    // saisie qui demarre le chrono : Save (ajout d'une serie) et Update ne le font plus,
    // ajouter des series avant de commencer ne demarre donc rien. Renvoie true si le
    // chrono a demarre.
    public boolean startSessionOnFirstLog(boolean autoStartEnabled, long nowMillis, String today)
    {
        if (SessionStartTimestamp != null || !autoStartEnabled || today == null || !today.equals(Date))
        {
            return false;
        }
        SessionStartTimestamp = nowMillis;
        return true;
    }

    // Cle de jour "AAAA-MM-JJ" (format des dates de l'app) pour un instant donne, fuseau
    // du telephone.
    public static String dateKey(long millis)
    {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date(millis));
    }

    // Bouton Start / Stop / Resume du dialogue "Workout Time" : demarre (jamais
    // demarre), arrete (en cours) ou reprend (arrete). Renvoie true UNIQUEMENT quand
    // l'appel vient d'ARRETER une seance en cours (fin de seance : declencheur de
    // l'export Coaching automatique, lot D etape D6) ; false pour un demarrage ou une
    // reprise.
    public boolean toggleSession(long nowMillis)
    {
        if (SessionStartTimestamp == null)
        {
            SessionStartTimestamp = nowMillis;
            return false;
        }
        else if (isSessionTimerRunning())
        {
            SessionEndTimestamp = nowMillis;
            return true;
        }
        else
        {
            SessionEndTimestamp = null;
            return false;
        }
    }

    // "Cancel Timer" : efface le chrono, les series ne sont jamais touchees.
    public void cancelSession()
    {
        SessionStartTimestamp = null;
        SessionEndTimestamp = null;
    }

    // --- Comment a Workout (Vague 3 du plan de migration, retour Romain 07/09/2026) ---

    // Ne renvoie jamais null (voir le commentaire du champ Comment ci-dessus) - les
    // appelants (affichage, export) peuvent tester .isEmpty() sans se soucier de null.
    public String getComment()
    {
        return Comment == null ? "" : Comment;
    }

    public void setComment(String comment)
    {
        Comment = comment;
    }

    // BUG corrige (retour Romain 03/12/2026) : "Move Workout" perdait le commentaire de
    // seance ("Cycle A Force"...) - seules les series etaient recopiees, puis le jour
    // source vide etait supprime avec son commentaire. Recoit le commentaire d'un jour
    // deplace ici : pris tel quel si ce jour n'en a pas, ajoute a la ligne sinon (sans
    // doublon si c'est le meme texte).
    public void receiveMovedComment(String movedComment)
    {
        String moved = movedComment == null ? "" : movedComment.trim();
        if (moved.isEmpty())
        {
            return;
        }
        String current = getComment().trim();
        if (current.isEmpty())
        {
            Comment = moved;
        }
        else if (!current.equals(moved))
        {
            Comment = current + "\n" + moved;
        }
    }

    // --- Supersets (Vague 2 du plan de migration, retour Romain 07/09/2026) ---

    public ArrayList<SupersetGroup> getSupersetGroups()
    {
        return SupersetGroups;
    }

    public void setSupersetGroups(ArrayList<SupersetGroup> supersetGroups)
    {
        SupersetGroups = supersetGroups;
    }

    // Groupe auquel appartient cet exercice ce jour-la, ou null s'il n'est dans
    // aucun groupe.
    public SupersetGroup getSupersetGroupForExercise(String exerciseName)
    {
        if (SupersetGroups == null)
        {
            return null;
        }
        for (SupersetGroup group : SupersetGroups)
        {
            if (group.getExerciseNames().contains(exerciseName))
            {
                return group;
            }
        }
        return null;
    }

    // Cree un nouveau groupe a partir des noms fournis (dans l'ordre fourni -
    // l'appelant doit passer l'ordre d'affichage actuel, voir
    // DayExerciseAdapter.getSelectedExerciseNames()), ou etend/renomme un groupe
    // existant si l'un des exercices selectionnes en fait deja partie (retour
    // Romain implicite : re-selectionner un groupe existant + "Group" sert a le
    // renommer/recolorer plutot qu'a creer un doublon incoherent). Chaque exercice
    // selectionne est d'abord retire de son eventuel ancien groupe (un exercice ne
    // peut etre que dans un seul groupe a la fois) - la purge des groupes devenus
    // vides n'a lieu qu'UNE FOIS a la fin, sans quoi targetGroup pourrait etre
    // supprime entre son detachement et sa reconstitution ci-dessous.
    public SupersetGroup addToSupersetGroup(ArrayList<String> exerciseNames, String name, int color)
    {
        if (SupersetGroups == null)
        {
            SupersetGroups = new ArrayList<SupersetGroup>();
        }

        SupersetGroup targetGroup = null;
        for (String exerciseName : exerciseNames)
        {
            SupersetGroup existing = getSupersetGroupForExercise(exerciseName);
            if (existing != null)
            {
                targetGroup = existing;
                break;
            }
        }

        for (String exerciseName : exerciseNames)
        {
            SupersetGroup previous = getSupersetGroupForExercise(exerciseName);
            if (previous != null)
            {
                previous.getExerciseNames().remove(exerciseName);
            }
        }

        if (targetGroup == null)
        {
            targetGroup = new SupersetGroup(name, color, new ArrayList<String>());
            SupersetGroups.add(targetGroup);
        }
        else
        {
            targetGroup.setName(name);
        }

        for (String exerciseName : exerciseNames)
        {
            if (!targetGroup.getExerciseNames().contains(exerciseName))
            {
                targetGroup.getExerciseNames().add(exerciseName);
            }
        }

        removeEmptySupersetGroups();
        return targetGroup;
    }

    // Retire un exercice de son groupe (le dissout si moins de 2 membres restent).
    public void removeFromSupersetGroup(String exerciseName)
    {
        SupersetGroup group = getSupersetGroupForExercise(exerciseName);
        if (group != null)
        {
            group.getExerciseNames().remove(exerciseName);
        }
        removeEmptySupersetGroups();
    }

    private void removeEmptySupersetGroups()
    {
        if (SupersetGroups == null)
        {
            return;
        }
        Iterator<SupersetGroup> it = SupersetGroups.iterator();
        while (it.hasNext())
        {
            if (it.next().getExerciseNames().size() < 2)
            {
                it.remove();
            }
        }
    }

}
