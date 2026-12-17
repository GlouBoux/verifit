package com.example.verifit;

import com.example.verifit.model.ImportedSet;
import com.example.verifit.model.WorkoutSet;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * « Proposer un autre RM » pendant la seance (lot M6a.1, 17/12/2026, RULES.md §6.4 de Coaching) :
 * l'utilisateur rejette le RM d'une serie de travail prevue non cochee, le moteur
 * (moteur_app.next_pr) recalcule l'exercice sans ce RM (ni ceux deja rejetes ce jour-la), avec le
 * filet du mode « jour faible » et la memoire d'echec, comme a la generation.
 *
 * Classe pure (testee en JUnit, NextPrTest). Le calcul est dans PythonEngine.nextPr, l'ecran dans
 * ui.NextPrFlow. L'application reprend l'operation commune du lot M6a.0 (PlannedSetReplacement) :
 * series cochees jamais touchees, plan en attente reecrit avec la meme fusion. Ecriture : journal
 * next_pr_rejections.jsonl puis plan en attente (EngineContent.WRITE_ORDER), puis le carnet.
 */
public final class NextPr
{
    public static final String WARMUP = "\u00c9chauffement";

    private NextPr() {}

    // Serie de travail prevue non cochee : seules celles-ci peuvent etre rejetees.
    public static final class Candidate
    {
        public final WorkoutSet set;
        public final int rm;          // reps prevues (secondes pour un hold)
        public final double weight;   // charge prevue

        Candidate(WorkoutSet set)
        {
            this.set = set;
            this.rm = (int) Math.round(set.getPlannedReps());
            this.weight = set.getPlannedWeight();
        }

        public String label()
        {
            return kg(weight) + " kg × " + rm + (set.hasDiscrepancy() ? " (modifiée)" : "");
        }
    }

    // Series de travail prevues non cochees de l'exercice, dans l'ordre du jour.
    public static List<Candidate> candidates(List<WorkoutSet> daySets, String exercise)
    {
        List<Candidate> out = new ArrayList<Candidate>();
        for (WorkoutSet s : daySets)
        {
            if (exercise.equals(s.getExerciseName()) && s.hasPlannedValues() && !s.isCompleted() && !s.isSkipped()
                    && !WARMUP.equals(s.getPlanComment().trim()))
            {
                out.add(new Candidate(s));
            }
        }
        return out;
    }

    public static final class Result
    {
        public final String exercise;
        public final String cycle;
        public final String type;
        public final List<Integer> excluded;
        public final JsonObject block;            // null : aucune serie calculable, rien a ecrire
        public final List<ImportedSet> newSets;    // series du bloc, echauffement compris
        public final List<String> warnings;
        public final String journalLine;          // null avec block null

        Result(String exercise, String cycle, String type, List<Integer> excluded, JsonObject block,
               List<ImportedSet> newSets, List<String> warnings, String journalLine)
        {
            this.exercise = exercise;
            this.cycle = cycle;
            this.type = type;
            this.excluded = Collections.unmodifiableList(excluded);
            this.block = block;
            this.newSets = Collections.unmodifiableList(newSets);
            this.warnings = Collections.unmodifiableList(warnings);
            this.journalLine = journalLine;
        }
    }

    // Texte rendu par moteur_app.next_pr. IllegalArgumentException si illisible.
    public static Result parse(String raw)
    {
        JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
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
        String line = null;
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
            line = o.get("journal").getAsString();
            if (!line.endsWith("\n"))
            {
                throw new IllegalArgumentException("ligne de journal sans fin de ligne");
            }
        }
        return new Result(o.get("exercice").getAsString(), o.get("cycle").getAsString(),
                o.get("type_seance").getAsString(), excluded, block, sets, warnings, line);
    }

    // Contenu (texte du plan) d'un plan en attente, null s'il est absent.
    public static String planContent(String plansText, String fileName)
    {
        for (JsonElement element : JsonParser.parseString(plansText).getAsJsonObject().getAsJsonArray("plans"))
        {
            JsonObject plan = element.getAsJsonObject();
            if (plan.get("fichier").getAsString().equals(fileName))
            {
                return plan.get("contenu").getAsString();
            }
        }
        return null;
    }

    // Donnees du moteur apres le Next PR : ligne ajoutee au journal des rejets, plan en attente
    // reecrit avec la fusion de PlannedSetReplacement.
    public static EngineContent apply(EngineContent content, String planFile, PlannedSetReplacement.Result r, Result res)
    {
        if (res.block == null)
        {
            throw new IllegalArgumentException("rien à appliquer : aucune série calculée");
        }
        String plans = content.text(EngineContent.PLANS);
        String plan = planContent(plans, planFile);
        if (plan == null)
        {
            throw new IllegalArgumentException("plan absent des plans en attente : " + planFile);
        }
        Map<String, String> files = new LinkedHashMap<String, String>(content.texts());
        String journal = files.get(EngineContent.NEXT_PR);
        journal = journal == null ? "" : journal;
        if (!journal.isEmpty() && !journal.endsWith("\n"))
        {
            journal += "\n";
        }
        files.put(EngineContent.NEXT_PR, journal + res.journalLine);
        files.put(EngineContent.PLANS, PlannedSetReplacement.withPlanContent(plans, planFile,
                PlannedSetReplacement.planText(plan, r, res.block)));
        return EngineContent.of(files);
    }

    // Texte de confirmation : series remplacees, series gardees, nouvelles series.
    public static String describe(PlannedSetReplacement.Result r, Result res)
    {
        StringBuilder s = new StringBuilder();
        s.append("RM exclus aujourd'hui : ").append(join(res.excluded)).append("\n\n");
        s.append("Avant (non cochées) :\n");
        boolean modified = false;
        for (WorkoutSet w : r.removed)
        {
            s.append("  ").append(setText(w.getPlannedWeight(), w.getPlannedReps(), w.getPlanComment()));
            if (w.hasDiscrepancy())
            {
                s.append(" (modifiée : ").append(kg(w.getWeight())).append(" kg × ").append(reps(w.getReps())).append(")");
                modified = true;
            }
            s.append("\n");
        }
        if (r.removed.isEmpty())
        {
            s.append("  aucune\n");
        }
        s.append("\nAprès :\n");
        for (ImportedSet n : r.added)
        {
            s.append("  ").append(setText(n.getWeight(), n.getReps(), n.getComment())).append("\n");
        }
        if (r.kept > 0)
        {
            s.append("\n").append(r.kept).append(" série(s) déjà cochée(s) gardée(s) telle(s) quelle(s).\n");
        }
        if (modified)
        {
            s.append("\nAttention : une série non cochée que tu avais modifiée sera remplacée.\n");
        }
        for (String w : res.warnings)
        {
            s.append("\n").append(w).append("\n");
        }
        return s.toString().trim();
    }

    private static String setText(Double weight, Double reps, String comment)
    {
        String text = kg(weight) + " kg × " + reps(reps);
        return WARMUP.equals(comment == null ? "" : comment.trim()) ? text + " (échauffement)" : text;
    }

    static String kg(Double v)
    {
        if (v == null)
        {
            return "?";
        }
        return v == Math.rint(v) ? String.valueOf(v.longValue()) : String.format(Locale.US, "%s", v);
    }

    private static String reps(Double v)
    {
        return v == null ? "?" : String.valueOf(Math.round(v));
    }

    private static String join(List<Integer> values)
    {
        StringBuilder s = new StringBuilder();
        for (Integer v : values)
        {
            if (s.length() > 0)
            {
                s.append(", ");
            }
            s.append(v);
        }
        return s.toString();
    }
}
