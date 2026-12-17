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
import java.util.Map;

/**
 * « Remplacer par… » pendant la seance (lot M6a.2, 17/12/2026, RULES.md §6.5 de Coaching) :
 * l'utilisateur remplace un exercice du jour par un autre ; le moteur (moteur_app.remplacer)
 * calcule le remplacant sur SON historique, avec le filet du mode « jour faible » et la memoire
 * d'echec, comme a la generation.
 *
 * Liste proposee (moteur_app.remplacants, decisions de Romain du 17/12/2026) : tout exercice
 * des donnees du moteur, dans un cycle ou non, de meme nature (reps ou hold), avec au moins un
 * PR, ni deja dans la seance du jour ni sans nom dans l'app ; seulement le groupe de
 * remplacement de l'exercice s'il en a un, sinon tous.
 *
 * Classe pure (testee en JUnit, ExerciseSubstitutionTest). Le calcul est dans PythonEngine,
 * l'ecran dans ui.ExerciseSubstitutionFlow. L'application reprend l'operation commune du lot
 * M6a.0 (PlannedSetReplacement avec newExercise) : les series cochees restent sous l'ancien
 * exercice, ses series prevues non cochees sont retirees, le remplacant prend leur place ; le
 * plan en attente est reecrit avec la meme fusion. Ecriture : journal
 * exercise_substitutions.jsonl puis plan en attente (EngineContent.WRITE_ORDER), puis le carnet.
 */
public final class ExerciseSubstitution
{
    private ExerciseSubstitution() {}

    public static final class Candidate
    {
        public final String name;
        public final String group;          // null sans groupe
        public final List<String> cycles;   // cles de cycle (« A »), vide hors cycle

        Candidate(String name, String group, List<String> cycles)
        {
            this.name = name;
            this.group = group;
            this.cycles = Collections.unmodifiableList(cycles);
        }

        public String label()
        {
            String where = cycles.isEmpty() ? "hors cycle" : "cycle " + String.join(", ", cycles);
            return name + " (" + where + ")";
        }
    }

    public static final class Candidates
    {
        public final String exercise;
        public final String group;          // groupe de l'exercice remplace, null sans groupe
        public final List<Candidate> list;

        Candidates(String exercise, String group, List<Candidate> list)
        {
            this.exercise = exercise;
            this.group = group;
            this.list = Collections.unmodifiableList(list);
        }

        // Ligne d'explication affichee au-dessus de la liste.
        public String scope()
        {
            return group == null
                    ? "Aucun groupe de remplacement pour cet exercice : tous les exercices de même nature avec un PR."
                    : "Groupe de remplacement « " + group + " ».";
        }
    }

    // Texte rendu par moteur_app.remplacants. IllegalArgumentException si illisible.
    public static Candidates parseCandidates(String raw)
    {
        JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
        List<Candidate> list = new ArrayList<Candidate>();
        for (JsonElement e : o.getAsJsonArray("remplacants"))
        {
            JsonObject c = e.getAsJsonObject();
            List<String> cycles = new ArrayList<String>();
            for (JsonElement k : c.getAsJsonArray("cycles"))
            {
                cycles.add(k.getAsString());
            }
            list.add(new Candidate(c.get("nom").getAsString(), optString(c, "groupe"), cycles));
        }
        return new Candidates(o.get("exercice").getAsString(), optString(o, "groupe"), list);
    }

    public static final class Result
    {
        public final String exercise;
        public final String substitute;
        public final String cycle;
        public final String type;
        public final JsonObject block;            // null : aucune serie calculable, rien a ecrire
        public final List<ImportedSet> newSets;    // series du bloc, echauffement compris
        public final List<String> warnings;
        public final String journalLine;          // null avec block null

        Result(String exercise, String substitute, String cycle, String type, JsonObject block,
               List<ImportedSet> newSets, List<String> warnings, String journalLine)
        {
            this.exercise = exercise;
            this.substitute = substitute;
            this.cycle = cycle;
            this.type = type;
            this.block = block;
            this.newSets = Collections.unmodifiableList(newSets);
            this.warnings = Collections.unmodifiableList(warnings);
            this.journalLine = journalLine;
        }
    }

    // Texte rendu par moteur_app.remplacer. IllegalArgumentException si illisible.
    public static Result parse(String raw)
    {
        JsonObject o = JsonParser.parseString(raw).getAsJsonObject();
        List<String> warnings = new ArrayList<String>();
        for (JsonElement e : o.getAsJsonArray("avertissements"))
        {
            warnings.add(e.getAsString());
        }
        JsonObject block = o.get("bloc") == null || o.get("bloc").isJsonNull() ? null : o.getAsJsonObject("bloc");
        List<ImportedSet> sets = new ArrayList<ImportedSet>();
        String line = null;
        String substitute = o.get("remplacant").getAsString();
        if (block != null)
        {
            if (!substitute.equals(block.get("name").getAsString()))
            {
                throw new IllegalArgumentException("bloc du moteur au nom d'un autre exercice");
            }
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
        return new Result(o.get("exercice").getAsString(), substitute, o.get("cycle").getAsString(),
                o.get("type_seance").getAsString(), block, sets, warnings, line);
    }

    // Donnees du moteur apres le remplacement : ligne ajoutee a exercise_substitutions.jsonl,
    // plan en attente reecrit avec la fusion de PlannedSetReplacement (remplacant a la place).
    public static EngineContent apply(EngineContent content, String planFile, PlannedSetReplacement.Result r, Result res)
    {
        if (res.block == null)
        {
            throw new IllegalArgumentException("rien à appliquer : aucune série calculée");
        }
        if (!res.substitute.equals(r.newExercise))
        {
            throw new IllegalArgumentException("remplaçant différent du calcul du carnet");
        }
        String plans = content.text(EngineContent.PLANS);
        String plan = NextPr.planContent(plans, planFile);
        if (plan == null)
        {
            throw new IllegalArgumentException("plan absent des plans en attente : " + planFile);
        }
        Map<String, String> files = new LinkedHashMap<String, String>(content.texts());
        String journal = files.get(EngineContent.SUBSTITUTIONS);
        journal = journal == null ? "" : journal;
        if (!journal.isEmpty() && !journal.endsWith("\n"))
        {
            journal += "\n";
        }
        files.put(EngineContent.SUBSTITUTIONS, journal + res.journalLine);
        files.put(EngineContent.PLANS, PlannedSetReplacement.withPlanContent(plans, planFile,
                PlannedSetReplacement.planText(plan, r, res.block)));
        return EngineContent.of(files);
    }

    // Texte de confirmation : series retirees, gardees sous l'ancien exercice, nouvelles series.
    public static String describe(PlannedSetReplacement.Result r, Result res)
    {
        StringBuilder s = new StringBuilder();
        s.append("« ").append(r.exercise).append(" » → « ").append(res.substitute).append(" »\n\n");
        s.append("Retirées de ").append(r.exercise).append(" (non cochées) :\n");
        boolean modified = false;
        for (WorkoutSet w : r.removed)
        {
            s.append("  ").append(setText(w.getPlannedWeight(), w.getPlannedReps(), w.getPlanComment()));
            if (w.hasDiscrepancy())
            {
                s.append(" (modifiée : ").append(NextPr.kg(w.getWeight())).append(" kg × ")
                        .append(reps(w.getReps())).append(")");
                modified = true;
            }
            s.append("\n");
        }
        if (r.removed.isEmpty())
        {
            s.append("  aucune\n");
        }
        s.append("\n").append(res.substitute).append(" :\n");
        for (ImportedSet n : res.newSets)
        {
            s.append("  ").append(setText(n.getWeight(), n.getReps(), n.getComment())).append("\n");
        }
        if (r.kept > 0)
        {
            s.append("\n").append(r.kept).append(" série(s) déjà cochée(s) gardée(s) sous ").append(r.exercise).append(".\n");
        }
        if (modified)
        {
            s.append("\nAttention : une série non cochée que tu avais modifiée sera retirée.\n");
        }
        for (String w : res.warnings)
        {
            s.append("\n").append(w).append("\n");
        }
        return s.toString().trim();
    }

    private static String setText(Double weight, Double reps, String comment)
    {
        String text = NextPr.kg(weight) + " kg × " + reps(reps);
        return NextPr.WARMUP.equals(comment == null ? "" : comment.trim()) ? text + " (échauffement)" : text;
    }

    private static String reps(Double v)
    {
        return v == null ? "?" : String.valueOf(Math.round(v));
    }

    private static String optString(JsonObject o, String key)
    {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }
}
