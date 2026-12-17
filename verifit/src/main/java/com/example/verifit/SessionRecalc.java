package com.example.verifit;

import com.example.verifit.model.ImportedSet;
import com.example.verifit.model.WorkoutSet;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * « Recalculer avec les séries faites » pendant la seance (lot M6a.5, 17/12/2026, RULES.md §10
 * point 15 de Coaching ; cas reel : Jefferson curl, 15 reps faites pour 8 prevues). Les series
 * cochees du jour de l'exercice deviennent des records provisoires pour le moteur
 * (moteur_app.recalculer), qui recalcule l'exercice comme a la generation ; les series prevues
 * non cochees (ni sautees) sont remplacees par l'operation commune PlannedSetReplacement. Le vrai
 * PR n'arrive qu'au bilan. Pas de journal : la trace du recalcul ({"timestamp", "series"}) est
 * ajoutee au bloc de l'exercice dans le plan en attente (champ "recalcul_en_seance", une liste).
 *
 * Classe pure (testee en JUnit, SessionRecalcTest). L'ecran est dans ui.SessionRecalcFlow.
 */
public final class SessionRecalc
{
    public static final String TRACE_FIELD = "recalcul_en_seance";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Gson GSON_PRETTY = new GsonBuilder().serializeNulls().disableHtmlEscaping()
            .setPrettyPrinting().create();

    private SessionRecalc() {}

    // Series cochees du jour de l'exercice, poids et reps > 0, dans l'ordre : [[reps, poids], ...].
    public static List<double[]> doneSets(List<WorkoutSet> daySets, String exercise)
    {
        List<double[]> out = new ArrayList<double[]>();
        for (WorkoutSet s : daySets)
        {
            if (exercise.equals(s.getExerciseName()) && s.isCompleted() && s.getReps() != null && s.getWeight() != null
                    && s.getReps() > 0 && s.getWeight() > 0)
            {
                out.add(new double[] {s.getReps(), s.getWeight()});
            }
        }
        return out;
    }

    public static String doneSetsJson(List<double[]> sets)
    {
        JsonArray a = new JsonArray();
        for (double[] s : sets)
        {
            JsonArray pair = new JsonArray();
            pair.add(s[0]);
            pair.add(s[1]);
            a.add(pair);
        }
        return GSON.toJson(a);
    }

    // Vrai s'il reste une serie prevue a remplacer (non cochee, non sautee).
    public static boolean hasOpenPlannedSet(List<WorkoutSet> daySets, String exercise)
    {
        for (WorkoutSet s : daySets)
        {
            if (exercise.equals(s.getExerciseName()) && s.hasPlannedValues() && !s.isCompleted() && !s.isSkipped())
            {
                return true;
            }
        }
        return false;
    }

    public static final class Record
    {
        public final int rm;
        public final double weight;
        public final Double previous;   // null : aucun record a au moins ces reps

        Record(int rm, double weight, Double previous)
        {
            this.rm = rm;
            this.weight = weight;
            this.previous = previous;
        }
    }

    public static final class Result
    {
        public final String exercise;
        public final String cycle;
        public final String type;
        public final List<Record> records;
        public final List<Integer> excluded;
        public final JsonObject block;            // null : aucune serie calculable
        public final List<ImportedSet> newSets;
        public final List<String> warnings;
        public final JsonObject trace;            // null avec block null

        Result(String exercise, String cycle, String type, List<Record> records, List<Integer> excluded, JsonObject block,
               List<ImportedSet> newSets, List<String> warnings, JsonObject trace)
        {
            this.exercise = exercise;
            this.cycle = cycle;
            this.type = type;
            this.records = Collections.unmodifiableList(records);
            this.excluded = Collections.unmodifiableList(excluded);
            this.block = block;
            this.newSets = Collections.unmodifiableList(newSets);
            this.warnings = Collections.unmodifiableList(warnings);
            this.trace = trace;
        }
    }

    // Texte rendu par moteur_app.recalculer. IllegalArgumentException si illisible.
    public static Result parse(String raw)
    {
        JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
        List<Record> records = new ArrayList<Record>();
        for (JsonElement e : o.getAsJsonArray("records_battus"))
        {
            JsonObject r = e.getAsJsonObject();
            records.add(new Record(r.get("rm").getAsInt(), r.get("poids").getAsDouble(),
                    r.get("ancien").isJsonNull() ? null : r.get("ancien").getAsDouble()));
        }
        List<Integer> excluded = new ArrayList<Integer>();
        for (JsonElement e : o.getAsJsonArray("rm_exclus"))
        {
            excluded.add(e.getAsInt());
        }
        List<String> warnings = new ArrayList<String>();
        for (JsonElement e : o.getAsJsonArray("avertissements"))
        {
            warnings.add(e.getAsString());
        }
        JsonObject block = o.get("bloc") == null || o.get("bloc").isJsonNull() ? null : o.getAsJsonObject("bloc");
        List<ImportedSet> sets = new ArrayList<ImportedSet>();
        JsonObject trace = null;
        if (block != null)
        {
            for (JsonElement e : block.getAsJsonArray("sets"))
            {
                JsonObject s = e.getAsJsonObject();
                sets.add(new ImportedSet(s.get("weight").getAsDouble(), s.get("reps").getAsDouble(),
                        s.has("comment") ? s.get("comment").getAsString() : null));
            }
            if (sets.isEmpty())
            {
                throw new IllegalArgumentException("bloc du moteur sans série");
            }
            trace = o.getAsJsonObject("trace");
        }
        return new Result(o.get("exercice").getAsString(), o.get("cycle").getAsString(), o.get("type_seance").getAsString(),
                records, excluded, block, sets, warnings, trace);
    }

    // Donnees du moteur apres le recalcul : plan en attente reecrit par la fusion de
    // PlannedSetReplacement, trace ajoutee au bloc de l'exercice.
    public static EngineContent apply(EngineContent content, String planFile, PlannedSetReplacement.Result r, Result res)
    {
        if (res.block == null)
        {
            throw new IllegalArgumentException("rien à appliquer : aucune série calculée");
        }
        String plans = content.text(EngineContent.PLANS);
        String plan = NextPr.planContent(plans, planFile);
        if (plan == null)
        {
            throw new IllegalArgumentException("plan absent des plans en attente : " + planFile);
        }
        JsonObject merged = JsonParser.parseString(PlannedSetReplacement.planText(plan, r, res.block)).getAsJsonObject();
        for (JsonElement e : merged.getAsJsonArray("exercises"))
        {
            JsonObject b = e.getAsJsonObject();
            if (b.has("name") && r.exercise.equals(b.get("name").getAsString().trim()))
            {
                JsonArray traces = b.has(TRACE_FIELD) && b.get(TRACE_FIELD).isJsonArray() ? b.getAsJsonArray(TRACE_FIELD) : new JsonArray();
                traces.add(res.trace.deepCopy());
                b.add(TRACE_FIELD, traces);
                break;
            }
        }
        Map<String, String> files = new LinkedHashMap<String, String>(content.texts());
        files.put(EngineContent.PLANS, PlannedSetReplacement.withPlanContent(plans, planFile, GSON_PRETTY.toJson(merged)));
        return EngineContent.of(files);
    }

    // Texte de confirmation.
    public static String describe(PlannedSetReplacement.Result r, Result res)
    {
        StringBuilder s = new StringBuilder();
        if (res.records.isEmpty())
        {
            s.append("Aucune série d'aujourd'hui ne bat le record en vigueur : le recalcul repart des PR habituels.\n\n");
        }
        else
        {
            s.append("Records provisoires d'aujourd'hui :\n");
            for (Record rec : res.records)
            {
                s.append("  ").append(NextPr.kg(rec.weight)).append(" kg × ").append(rec.rm)
                        .append(rec.previous == null ? " (aucun record à ces reps)" : " (avant : " + NextPr.kg(rec.previous) + " kg)")
                        .append("\n");
            }
            s.append("\n");
        }
        if (!res.excluded.isEmpty())
        {
            s.append("RM rejetés aujourd'hui, toujours exclus : ").append(res.excluded).append("\n\n");
        }
        s.append("Avant (non cochées) :\n");
        for (WorkoutSet w : r.removed)
        {
            s.append("  ").append(NextPr.kg(w.getPlannedWeight())).append(" kg × ").append(Math.round(w.getPlannedReps()))
                    .append(w.hasDiscrepancy() ? " (modifiée)" : "").append("\n");
        }
        if (r.removed.isEmpty())
        {
            s.append("  aucune\n");
        }
        s.append("\nAprès :\n");
        for (ImportedSet n : r.added)
        {
            s.append("  ").append(NextPr.kg(n.getWeight())).append(" kg × ").append(Math.round(n.getReps()))
                    .append(NextPr.WARMUP.equals(n.getComment() == null ? "" : n.getComment().trim()) ? " (échauffement)" : "")
                    .append("\n");
        }
        if (r.kept > 0)
        {
            s.append("\n").append(r.kept).append(" série(s) cochée(s) ou sautée(s) gardée(s).\n");
        }
        s.append("\nLe record n'est enregistré qu'au bilan de fin de séance.");
        for (String w : res.warnings)
        {
            s.append("\n").append(w);
        }
        return s.toString().trim();
    }
}
