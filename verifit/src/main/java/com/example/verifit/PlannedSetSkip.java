package com.example.verifit;

import com.example.verifit.model.WorkoutSet;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Serie prevue sautee en seance (lot M6a.4, 17/12/2026, RULES.md §6.13 de Coaching) : sur une
 * serie de travail prevue non cochee, « Sauter » avec une raison de la liste fermee. La raison
 * est posee sur la serie du carnet (WorkoutSet.skipReason) et sur la serie de meme rang du plan
 * en attente (champ "sautee"), que le bilan lit : statut « sautee », raison dans le journal des
 * series, et une serie sautee compte comme traitee pour sortir le plan de l'attente (decision
 * de Romain du 17/12/2026). « Reprendre » retire la raison des deux cotes.
 *
 * Rang : les series prevues de l'exercice dans l'ordre du carnet et les series du bloc du plan
 * se correspondent position par position (meme hypothese que PlannedSetReplacement) ; la serie
 * du plan doit avoir les memes valeurs prevues, sinon refus (plan et carnet ne correspondent plus).
 *
 * Classe pure (testee en JUnit). L'ecran est dans ui.SkipSetFlow.
 */
public final class PlannedSetSkip
{
    // Memes valeurs et libelles que SKIP_REASONS de moteur/fin_de_seance.py.
    public static final List<String> REASONS = Collections.unmodifiableList(
            Arrays.asList("fatigue", "pas_le_jour", "douleur", "objectif_depasse"));
    public static final List<String> REASON_LABELS = Collections.unmodifiableList(
            Arrays.asList("Fatigue", "Pas le jour", "Douleur", "Objectif déjà dépassé"));

    private static final Gson GSON_PRETTY = new GsonBuilder().serializeNulls().disableHtmlEscaping()
            .setPrettyPrinting().create();

    private PlannedSetSkip() {}

    public static String label(String reason)
    {
        int i = REASONS.indexOf(reason);
        return i < 0 ? String.valueOf(reason) : REASON_LABELS.get(i);
    }

    // Series de travail prevues non cochees de l'exercice (sautees comprises), dans l'ordre du jour.
    public static List<WorkoutSet> candidates(List<WorkoutSet> daySets, String exercise)
    {
        List<WorkoutSet> out = new ArrayList<WorkoutSet>();
        for (WorkoutSet s : daySets)
        {
            if (exercise.equals(s.getExerciseName()) && s.hasPlannedValues() && !s.isCompleted()
                    && !NextPr.WARMUP.equals(s.getPlanComment().trim()))
            {
                out.add(s);
            }
        }
        return out;
    }

    // « 34.5 kg × 4 » (valeurs prevues).
    public static String setText(WorkoutSet s)
    {
        return NextPr.kg(s.getPlannedWeight()) + " kg × " + Math.round(s.getPlannedReps());
    }

    public static String candidateLabel(WorkoutSet s)
    {
        String text = setText(s);
        return s.isSkipped() ? text + " (sautée : " + label(s.getSkipReason()) + ")" : text;
    }

    // Texte du plan avec la raison posee (reason) ou retiree (null) sur la serie de meme rang.
    // IllegalArgumentException si l'exercice manque au plan ou si la serie n'y correspond pas.
    public static String planText(String planText, List<WorkoutSet> daySets, WorkoutSet target, String reason)
    {
        if (reason != null && !REASONS.contains(reason))
        {
            throw new IllegalArgumentException("raison inconnue : " + reason);
        }
        String exercise = target.getExerciseName();
        int rank = -1;
        int i = 0;
        for (WorkoutSet s : daySets)
        {
            if (exercise.equals(s.getExerciseName()) && s.hasPlannedValues())
            {
                if (s == target)
                {
                    rank = i;
                }
                i++;
            }
        }
        if (rank < 0)
        {
            throw new IllegalArgumentException("série absente des séries prévues du jour");
        }
        JsonObject plan = JsonParser.parseString(planText).getAsJsonObject();
        JsonObject block = null;
        for (JsonElement e : plan.getAsJsonArray("exercises"))
        {
            if (e.isJsonObject() && e.getAsJsonObject().has("name")
                    && exercise.equals(e.getAsJsonObject().get("name").getAsString().trim()))
            {
                block = e.getAsJsonObject();
                break;
            }
        }
        if (block == null)
        {
            throw new IllegalArgumentException("« " + exercise + " » absent du plan en attente");
        }
        JsonArray sets = block.getAsJsonArray("sets");
        // Correctif du 17/12/2026 (essai a l'ecran) : le carnet peut garder, avant les series du
        // plan, des series prevues d'un plan precedent du meme jour (seance annulee apres une
        // serie cochee, puis nouvelle seance generee). Le plan en attente correspond alors aux
        // DERNIERES series prevues du carnet : on decale le rang d'autant. Le controle des valeurs
        // ci-dessous reste le garde-fou.
        int offset = Math.max(0, i - sets.size());
        if (rank < offset)
        {
            throw new IllegalArgumentException("série d'un plan précédent, absente du plan en attente");
        }
        rank -= offset;
        if (rank >= sets.size())
        {
            throw new IllegalArgumentException("plan et carnet ne correspondent plus (série " + (rank + 1) + " absente du plan)");
        }
        JsonObject set = sets.get(rank).getAsJsonObject();
        if (Math.abs(set.get("weight").getAsDouble() - target.getPlannedWeight()) > 0.001
                || Math.abs(set.get("reps").getAsDouble() - target.getPlannedReps()) > 0.001)
        {
            throw new IllegalArgumentException("plan et carnet ne correspondent plus (série " + (rank + 1) + ")");
        }
        if (reason == null)
        {
            set.remove("sautee");
        }
        else
        {
            set.addProperty("sautee", reason);
        }
        return GSON_PRETTY.toJson(plan);
    }

    // Donnees du moteur apres le saut (ou la reprise) : plan en attente reecrit, rien d'autre.
    public static EngineContent apply(EngineContent content, String planFile, List<WorkoutSet> daySets, WorkoutSet target,
                                      String reason)
    {
        String plans = content.text(EngineContent.PLANS);
        String plan = NextPr.planContent(plans, planFile);
        if (plan == null)
        {
            throw new IllegalArgumentException("plan absent des plans en attente : " + planFile);
        }
        Map<String, String> files = new LinkedHashMap<String, String>(content.texts());
        files.put(EngineContent.PLANS, PlannedSetReplacement.withPlanContent(plans, planFile,
                planText(plan, daySets, target, reason)));
        return EngineContent.of(files);
    }
}
