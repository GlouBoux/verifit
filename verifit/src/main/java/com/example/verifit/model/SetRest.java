package com.example.verifit.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Repos reellement pris avant une serie (lot D, etape D2, 01/10/2026 ; regle revue le
 * 14/10/2026).
 *
 * Le repos d'une serie est l'ecart entre son horodatage de validation
 * (WorkoutSet.timestamp) et celui de la DERNIERE SERIE VALIDEE DU JOUR, TOUS EXERCICES
 * CONFONDUS (la serie du jour qui a l'horodatage le plus recent strictement anterieur).
 *
 * Retour Romain 14/10/2026 (seance du 12/10, Assisted Pelican alterne avec Assisted
 * HSPU FP) : l'ancienne regle mesurait l'ecart avec la serie precedente du MEME
 * exercice, ce qui, des que deux exercices sont alternes, compte la serie de l'autre
 * exercice dans le "repos" (12:17 affiche pour un vrai repos de 6:21). Decision : le
 * repos = temps depuis la derniere serie cochee, quel que soit l'exercice.
 *
 * Le precedent est cherche par HORODATAGE, pas par ordre de liste : les series d'un
 * WorkoutDay sont rangees par exercice, pas chronologiquement (le 12/10, les HSPU
 * 18:12 sont listees apres les Pelican 18:15). Recherche par valeur, jamais par identite
 * d'objet (WorkoutDay.Sets et WorkoutDay.Exercises[].Sets sont des instances
 * differentes apres un rechargement, voir DataStorage.getRepRangePRKeys()).
 *
 * Decisions de Romain conservees :
 * - la 1re serie d'un exercice n'a pas de repos (01/10/2026, reconfirme le 14/10/2026,
 *   option A : l'ecart avec l'exercice precedent melangerait repos et changement de
 *   machine, meme quand les exercices sont alternes) ;
 * - affichage "repos 2:15", champ optionnel "restSeconds" dans l'export Coaching.
 *
 * Seules les series COCHEES comptent (retour Romain 16/10/2026 : deux series ajoutees a
 * la main, sans cocher la case, avant meme de commencer la seance, affichaient
 * "repos 0:16"). Une serie non cochee n'a jamais de repos et ne sert jamais de
 * "derniere serie" aux autres, meme si elle porte un horodatage (series sauvegardees
 * avant ce correctif, quand Save et Update en posaient un). L'horodatage est desormais
 * pose uniquement par la case "serie faite" (WorkoutSet.markCompleted()).
 *
 * Limites assumees : l'horodatage est celui de la VALIDATION de la serie, donc l'ecart
 * inclut la duree d'execution de la serie (de l'ordre de 30 a 60 s). Un repos est
 * inconnu (null) si la serie n'est pas cochee ou n'a pas d'horodatage (import, CSV,
 * anciennes donnees), s'il n'existe aucune serie cochee avant elle ce jour-la, ou si
 * l'ecart depasse MAX_REST_SECONDS (pause longue : ce n'est plus un repos).
 *
 * Repos AFFICHE (retour Romain 02/12/2026, "le temps entre 2 clics compte aussi la duree
 * de la serie") : les fonctions restSeconds/restSecondsInDay/restSecondsForDay donnent
 * l'ECART BRUT entre deux coches (repos + duree de la serie). L'affichage passe par
 * restInDay()/labelAt(), qui corrigent :
 * - repos EXACT si le debut de la serie a ete marque (bouton Start, voir SetRun et
 *   WorkoutSet.startTimestamp) : debut de cette serie moins fin de la derniere serie
 *   cochee du jour. Affiche "repos 7:30" ;
 * - sinon repos ESTIME : ecart brut moins une duree de serie estimee (reps x
 *   ESTIMATED_SECONDS_PER_REP, ou les secondes elles-memes pour un maintien). Affiche
 *   "repos ~7:30".
 * Une serie demarree mais pas encore cochee affiche deja son repos exact, suivi de
 * " (fleche) en cours".
 *
 * Classe pure (aucune dependance Android) : testee par SetRestTest.
 */
public final class SetRest
{
    // Au dela de 30 minutes depuis la derniere serie, on considere que ce n'est plus un
    // repos mais une interruption.
    public static final long MAX_REST_SECONDS = 30 * 60;

    // Duree estimee d'une repetition quand le debut de la serie n'a pas ete marque.
    public static final long ESTIMATED_SECONDS_PER_REP = 4;

    // Au dela de 10 minutes entre le debut marque et la coche, le debut est considere
    // comme perime (Stop oublie, serie reportee) : on retombe sur l'estimation. Passe de
    // 5 a 10 min avec le bouton Start (03/12/2026) : une serie unilaterale filmee bras par
    // bras peut depasser 5 min.
    public static final long MAX_SET_SECONDS = 10 * 60;

    private SetRest() {}

    // Vrai si la serie compte pour le repos : cochee ET horodatee (retour Romain
    // 16/10/2026).
    static boolean isValidated(WorkoutSet set)
    {
        return set != null && set.isCompleted() && set.hasTimestamp();
    }

    // Repos (en secondes) de "current" par rapport a "previous", ou null si inconnu.
    public static Long restSeconds(WorkoutSet previous, WorkoutSet current)
    {
        if (!isValidated(previous) || !isValidated(current))
        {
            return null;
        }

        long seconds = (current.getTimestamp() - previous.getTimestamp()) / 1000L;
        if (seconds <= 0 || seconds > MAX_REST_SECONDS)
        {
            return null;
        }
        return seconds;
    }

    // Derniere serie cochee du jour avant "current" (horodatage le plus recent
    // strictement anterieur au sien), tous exercices confondus, ou null.
    public static WorkoutSet previousValidatedInDay(List<WorkoutSet> daySets, WorkoutSet current)
    {
        if (daySets == null || !isValidated(current))
        {
            return null;
        }

        long currentTs = current.getTimestamp();
        WorkoutSet best = null;
        for (WorkoutSet candidate : daySets)
        {
            if (!isValidated(candidate))
            {
                continue;
            }
            long ts = candidate.getTimestamp();
            if (ts < currentTs && (best == null || ts > best.getTimestamp()))
            {
                best = candidate;
            }
        }
        return best;
    }

    // Repos de "current" depuis la derniere serie validee du jour (null si inconnu).
    // Ne traite PAS la regle "1re serie de l'exercice" : c'est a l'appelant de la
    // connaitre (position affichee ou 1re occurrence dans le jour).
    public static Long restSecondsInDay(List<WorkoutSet> daySets, WorkoutSet current)
    {
        return restSeconds(previousValidatedInDay(daySets, current), current);
    }

    // Repos de chaque serie d'un JOUR entier, aligne sur la liste donnee. La 1re serie
    // de chaque exercice (1re occurrence de son nom dans la liste) vaut null. Sert a
    // l'export Coaching (lot D, D4).
    public static List<Long> restSecondsForDay(List<WorkoutSet> daySets)
    {
        List<Long> result = new ArrayList<>();
        if (daySets == null)
        {
            return result;
        }

        Set<String> seenExercises = new HashSet<>();
        for (WorkoutSet set : daySets)
        {
            String key = set.getExerciseName() == null ? "" : set.getExerciseName();
            boolean firstOfExercise = seenExercises.add(key);
            result.add(firstOfExercise ? null : restSecondsInDay(daySets, set));
        }
        return result;
    }

    // ---- Repos corrige de la duree de la serie (retour Romain 02/12/2026) ----

    // Repos d'une serie : duree en secondes, exacte (debut marque) ou estimee.
    public static final class Rest
    {
        public final long seconds;
        public final boolean estimated;

        public Rest(long seconds, boolean estimated)
        {
            this.seconds = seconds;
            this.estimated = estimated;
        }
    }

    // Duree estimee de la serie, en secondes : reps x ESTIMATED_SECONDS_PER_REP, ou les
    // reps tels quels pour un maintien (deja en secondes). 0 si reps inconnus.
    public static long estimatedSetSeconds(WorkoutSet set, boolean isHold)
    {
        Double reps = set == null ? null : set.getReps();
        if (reps == null || reps.isNaN() || reps.isInfinite() || reps <= 0)
        {
            return 0;
        }
        long r = Math.round(reps);
        return isHold ? r : r * ESTIMATED_SECONDS_PER_REP;
    }

    // Vrai si le debut marque de la serie est exploitable : present, et (si la serie est
    // cochee) anterieur a la coche d'au plus MAX_SET_SECONDS.
    static boolean hasUsableStart(WorkoutSet set)
    {
        if (set == null || !set.hasStartTimestamp())
        {
            return false;
        }
        if (!isValidated(set))
        {
            return true;
        }
        long duration = set.getTimestamp() - set.getStartTimestamp();
        return duration > 0 && duration <= MAX_SET_SECONDS * 1000L;
    }

    // Duree reelle de la serie (coche moins debut marque), en secondes, ou null.
    public static Long setDurationSeconds(WorkoutSet set)
    {
        if (!isValidated(set) || !hasUsableStart(set))
        {
            return null;
        }
        return (set.getTimestamp() - set.getStartTimestamp()) / 1000L;
    }

    // Derniere serie cochee du jour dont la coche precede strictement l'instant donne.
    static WorkoutSet lastValidatedBefore(List<WorkoutSet> daySets, long instant)
    {
        WorkoutSet best = null;
        for (WorkoutSet candidate : daySets)
        {
            if (!isValidated(candidate))
            {
                continue;
            }
            long ts = candidate.getTimestamp();
            if (ts < instant && (best == null || ts > best.getTimestamp()))
            {
                best = candidate;
            }
        }
        return best;
    }

    // Repos exact (debut marque), ou null si pas de debut exploitable ou pas de serie
    // cochee avant ce debut, ou pause longue.
    public static Long exactRestSecondsInDay(List<WorkoutSet> daySets, WorkoutSet current)
    {
        if (daySets == null || !hasUsableStart(current))
        {
            return null;
        }
        long start = current.getStartTimestamp();
        WorkoutSet previous = lastValidatedBefore(daySets, start);
        if (previous == null)
        {
            return null;
        }
        long seconds = (start - previous.getTimestamp()) / 1000L;
        if (seconds <= 0 || seconds > MAX_REST_SECONDS)
        {
            return null;
        }
        return seconds;
    }

    // Repos affiche d'une serie : exact si son debut a ete marque, sinon ecart brut moins
    // la duree de serie estimee. holdExercises : noms des exercices en maintien (peut
    // etre null). Ne traite PAS la regle "1re serie de l'exercice" (voir labelAt()).
    public static Rest restInDay(List<WorkoutSet> daySets, WorkoutSet current, Set<String> holdExercises)
    {
        if (daySets == null || current == null)
        {
            return null;
        }
        if (hasUsableStart(current))
        {
            Long exact = exactRestSecondsInDay(daySets, current);
            return exact == null ? null : new Rest(exact, false);
        }
        Long gap = restSecondsInDay(daySets, current);
        if (gap == null)
        {
            return null;
        }
        boolean isHold = holdExercises != null && current.getExerciseName() != null
                && holdExercises.contains(current.getExerciseName());
        long rest = gap - estimatedSetSeconds(current, isHold);
        return rest > 0 ? new Rest(rest, true) : null;
    }

    // Repos affiche de chaque serie d'un jour, aligne sur la liste ; null pour la 1re
    // serie de chaque exercice et quand il est inconnu.
    public static List<Rest> restsForDay(List<WorkoutSet> daySets, Set<String> holdExercises)
    {
        List<Rest> result = new ArrayList<>();
        if (daySets == null)
        {
            return result;
        }
        Set<String> seenExercises = new HashSet<>();
        for (WorkoutSet set : daySets)
        {
            String key = set.getExerciseName() == null ? "" : set.getExerciseName();
            boolean firstOfExercise = seenExercises.add(key);
            result.add(firstOfExercise ? null : restInDay(daySets, set, holdExercises));
        }
        return result;
    }

    // Texte du repos de la serie a la position donnee de la liste d'UN exercice d'UN jour
    // (ordre d'affichage), mesure contre toutes les series du jour (daySets) :
    // "repos 7:30" (exact), "repos ~7:30" (estime), suivi de " (fleche) en cours" pour une
    // serie demarree pas encore cochee. Chaine vide : 1re serie de l'exercice, position
    // hors liste, repos inconnu. Point d'entree des adaptateurs de series.
    public static String labelAt(List<WorkoutSet> exerciseSets, int position, List<WorkoutSet> daySets,
                                 Set<String> holdExercises)
    {
        return labelAt(exerciseSets, position, daySets, holdExercises, 0);
    }

    // Avec la duree reglee du minuteur de repos (secondes, 0 = inconnue) : un repos de plus
    // de PAUSE_FACTOR fois cette duree s'affiche "pause 10:00" / "pause ~10:00" au lieu de
    // "repos" (decision de Romain du 09/12/2026 : l'ecart entre deux coches contient alors
    // surtout des temps morts, pas du repos).
    public static String labelAt(List<WorkoutSet> exerciseSets, int position, List<WorkoutSet> daySets,
                                 Set<String> holdExercises, long restTimerSeconds)
    {
        if (exerciseSets == null || position < 0 || position >= exerciseSets.size())
        {
            return "";
        }
        WorkoutSet set = exerciseSets.get(position);
        boolean inProgress = !set.isCompleted() && hasUsableStart(set);
        String rest = position == 0 ? "" : restLabel(restInDay(daySets, set, holdExercises), restTimerSeconds);
        if (inProgress)
        {
            return rest.isEmpty() ? IN_PROGRESS : rest + " " + IN_PROGRESS;
        }
        // Duree reelle de la serie, connue si elle a ete faite avec Start/Stop (retour
        // Romain 03/12/2026) : "repos 2:00 · série 0:35", dans l'ordre chronologique.
        Long duration = setDurationSeconds(set);
        if (duration == null)
        {
            return rest;
        }
        String setLabel = "s\u00e9rie " + formatRest(duration);
        return rest.isEmpty() ? setLabel : rest + " \u00b7 " + setLabel;
    }

    // Sans connaissance des maintiens (tous estimes a ESTIMATED_SECONDS_PER_REP par rep).
    public static String labelAt(List<WorkoutSet> exerciseSets, int position, List<WorkoutSet> daySets)
    {
        return labelAt(exerciseSets, position, daySets, null);
    }

    static final String IN_PROGRESS = "\u25B6 en cours";

    // "repos 7:30" ou "repos ~7:30", chaine vide si inconnu.
    public static String restLabel(Rest rest)
    {
        return restLabel(rest, 0);
    }

    // Au-dela de PAUSE_FACTOR fois la duree du minuteur de repos, l'ecart est une pause
    // (discussion, telephone, machine prise...), pas un repos (09/12/2026).
    public static final long PAUSE_FACTOR = 2;

    // Vrai si ce repos depasse PAUSE_FACTOR fois la duree du minuteur (0 = inconnue : jamais).
    public static boolean isPause(Rest rest, long restTimerSeconds)
    {
        return rest != null && restTimerSeconds > 0 && rest.seconds > PAUSE_FACTOR * restTimerSeconds;
    }

    // "repos 7:30", "repos ~7:30", ou "pause 10:00" / "pause ~10:00" (voir isPause) ;
    // chaine vide si inconnu.
    public static String restLabel(Rest rest, long restTimerSeconds)
    {
        if (rest == null)
        {
            return "";
        }
        String word = isPause(rest, restTimerSeconds) ? "pause " : "repos ";
        return word + (rest.estimated ? "~" : "") + formatRest(rest.seconds);
    }

    // "2:15" (minutes:secondes). Jamais appele avec une valeur negative.
    public static String formatRest(long seconds)
    {
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    // Texte affiche a cote de la serie ("repos 2:15"), ou chaine vide si inconnu.
    public static String label(Long seconds)
    {
        return seconds == null ? "" : "repos " + formatRest(seconds);
    }
}
