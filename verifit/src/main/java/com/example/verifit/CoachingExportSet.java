package com.example.verifit;

import com.example.verifit.model.WorkoutSet;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

// Une serie loguee, mise en forme pour l'export JSON dedie au pipeline Coaching
// (workout_engine.py / pr_tracking.py) - retour Romain 24/09/2026, voir
// claude/verifit-migration-plan.md, story 2.2 du Groupe 2 ("historiser les series
// prevues/tentees sans dependre du backup FitNotes"). Contrat delibérément separe du
// modele interne WorkoutSet : un futur renommage/refactor cote app ne casse jamais ce
// format tant que cette classe n'est pas touchee, et un lecteur Python qui ignore les
// cles qu'il ne connait pas encore reste compatible avec un futur ajout de champ ici -
// contrairement au CSV existant (voir le commentaire de DataStorage.writeFile() sur
// son decalage de colonnes a chaque ajout de champ, deja rencontre plusieurs fois).
//
// Serialise par Gson par reflexion sur les champs (pas besoin de getters pour ca) - les
// noms de champs Java ci-dessous SONT les cles JSON produites (schemaVersion,
// isCompleted, planComment, plannedReps, plannedWeight...), aucune annotation
// @SerializedName utilisee ici pour rester simple et verifiable sans compilateur
// Android disponible cote Claude (voir CLAUDE.md du depot Coaching, "limite connue").
public class CoachingExportSet
{
    private final String date;
    private final String exercise;
    private final String category;
    private final Double weight;
    private final Double reps;
    private final boolean isCompleted;
    // null quand la serie n'a pas de note perso (voir WorkoutSet.hasNote()) - jamais la
    // chaine vide ni la chaine "null", pour rester sans ambiguite cote lecteur Python
    // (`is None` plutot que devoir tester une chaine magique).
    private final String comment;
    // null quand la serie n'a pas de plan du script generateur (voir
    // WorkoutSet.hasPlanComment()). Meme texte que celui deja lu cote FitNotes par
    // pr_tracking._parse_set_comment() (methode - vs X kg - theorique Y kg - filet N
    // reps), reutilisable tel quel par un futur lecteur Python de ce JSON.
    private final String planComment;
    // "Prevu" au moment de l'import (voir WorkoutSet.plannedReps/plannedWeight) - null
    // si cette serie n'a jamais ete importee (saisie manuelle, import CSV d'historique).
    private final Double plannedReps;
    private final Double plannedWeight;
    // Repos reellement pris avant cette serie, en secondes (lot D, D4, 01/10/2026) :
    // champ OPTIONNEL, absent du JSON (Gson n'ecrit pas les null) pour la 1re serie d'un
    // exercice ou quand il est inconnu (voir SetRest). Ajout compatible : schemaVersion
    // reste a 1, les lecteurs qui ignorent les cles inconnues ne sont pas affectes.
    //
    // ATTENTION (precision du 09/12/2026, une analyse s'y est trompee) : malgre son nom,
    // restSeconds N'EST PAS UN REPOS. C'est l'ECART BRUT entre la coche de cette serie et
    // la coche de la derniere serie cochee du jour (tous exercices confondus), donc :
    // repos + duree d'execution de cette serie + (en unilateral) le 2e cote + tout temps
    // mort (reglage de machine, telephone, discussion...). Un restSeconds de 600 avec un
    // minuteur regle sur 180 s ne veut PAS dire 10 min de repos. Le SEUL repos fiable est
    // restExactSeconds (present seulement si le debut de la serie a ete marque par Start).
    private final Long restSeconds;
    // Precision du 02/12/2026 : restSeconds reste l'ECART BRUT entre deux coches (voir
    // ci-dessus). Les deux champs suivants, OPTIONNELS eux aussi, n'existent que
    // si le debut de la serie a ete marque (bouton Start, voir WorkoutSet.startTimestamp) :
    // repos exact (debut de cette serie moins coche de la derniere serie cochee du jour)
    // et duree reelle de la serie (coche moins debut). L'estimation affichee dans l'app
    // ("repos ~7:30") n'est volontairement pas exportee : le PC connait is_hold et peut
    // la refaire.
    private final Long restExactSeconds;
    private final Long setSeconds;
    // Horodatages bruts (09/12/2026), OPTIONNELS, ISO 8601 a la seconde avec le decalage
    // horaire local du telephone au moment de l'evenement (ex. "2026-12-08T21:39:16+01:00",
    // "+02:00" en heure d'ete ; jamais "Z"). Ils permettent au PC de reconstruire la
    // chronologie de la seance et de separer repos, execution et temps morts.
    // - completedAt : heure de la coche "serie faite" (WorkoutSet.timestamp), pour TOUTE
    //   serie cochee, echauffements compris. Absent si la serie n'est pas cochee (meme si
    //   elle porte un ancien horodatage, voir SetRest) ou si l'heure est inconnue
    //   (import CSV, donnees anciennes).
    // - startedAt : heure du Start (WorkoutSet.startTimestamp), seulement si le debut a
    //   ete marque. Valeur brute : contrairement a setSeconds, elle est exportee meme si
    //   le debut est juge perime par l'app (plus de 10 min avant la coche) ou si la serie
    //   n'est pas encore cochee ; au PC d'en juger.
    private final String completedAt;
    private final String startedAt;

    public CoachingExportSet(WorkoutSet set)
    {
        this(set, null);
    }

    public CoachingExportSet(WorkoutSet set, Long restSeconds)
    {
        this(set, restSeconds, null, null);
    }

    public CoachingExportSet(WorkoutSet set, Long restSeconds, Long restExactSeconds, Long setSeconds)
    {
        this(set, restSeconds, restExactSeconds, setSeconds, TimeZone.getDefault());
    }

    // zone : fuseau dans lequel ecrire completedAt / startedAt (celui du telephone dans
    // l'app ; fixe dans les tests).
    public CoachingExportSet(WorkoutSet set, Long restSeconds, Long restExactSeconds, Long setSeconds, TimeZone zone)
    {
        this.restExactSeconds = restExactSeconds;
        this.setSeconds = setSeconds;
        this.completedAt = set.isCompleted() && set.hasTimestamp() ? isoLocal(set.getTimestamp(), zone) : null;
        this.startedAt = set.hasStartTimestamp() ? isoLocal(set.getStartTimestamp(), zone) : null;
        this.date = set.getDate();
        this.exercise = set.getExerciseName();
        this.category = set.getCategory();
        this.weight = set.getWeight();
        this.reps = set.getReps();
        this.isCompleted = set.isCompleted();
        this.comment = set.hasNote() ? set.getComment() : null;
        this.planComment = set.hasPlanComment() ? set.getPlanComment() : null;
        this.plannedReps = set.getPlannedReps();
        this.plannedWeight = set.getPlannedWeight();
        this.restSeconds = restSeconds;
    }

    // Instant (epoch millis) en ISO 8601 a la seconde avec le decalage du fuseau a CET
    // instant (heure d'ete / d'hiver geree par TimeZone.getOffset). Decalage ecrit a la
    // main ("+00:00" et non "Z") pour un format unique, lisible par
    // datetime.fromisoformat cote Python quelle que soit sa version.
    static String isoLocal(long millis, TimeZone zone)
    {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        format.setTimeZone(zone);
        int offsetMinutes = zone.getOffset(millis) / 60000;
        char sign = offsetMinutes < 0 ? '-' : '+';
        int abs = Math.abs(offsetMinutes);
        return format.format(new Date(millis))
                + String.format(Locale.US, "%c%02d:%02d", sign, abs / 60, abs % 60);
    }
}
