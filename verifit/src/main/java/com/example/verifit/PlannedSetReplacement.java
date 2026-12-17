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
import java.util.List;

/**
 * Remplacer les series PREVUES NON COCHEES d'un exercice du jour (lot M6a.0, 10/12/2026) :
 * operation commune aux actions du moteur pendant la seance (Next PR, remplacement
 * d'exercice, annulation de seance, recalcul apres un gros depassement). Voir
 * claude/fitengine-moteur-lot-M6.md.
 *
 * Regle (validee par Romain le 10/12/2026) :
 * - series visees : celles de l'exercice qui ont des valeurs prevues (importees ou generees)
 *   ET ne sont pas cochees. Une serie cochee n'est jamais touchee, une serie ajoutee a la main
 *   (sans prevu) non plus. Une serie non cochee dont les valeurs ont ete tapees est remplacee.
 * - fusion position par position : les series prevues de l'exercice sont numerotees dans
 *   l'ordre du jour (echauffements, S1, S2...). Une position cochee garde l'ancienne serie ;
 *   une position non cochee prend la nouvelle serie de meme rang ; les nouvelles en trop sont
 *   ajoutees, les anciennes non cochees en trop sont retirees.
 * - remplacant (autre nom, lot M6a.2) : pas de fusion ; series cochees de l'ancien gardees,
 *   ses series prevues non cochees retirees, toutes les series du remplacant ajoutees.
 * - une serie sautee (lot M6a.4) est gardee comme une serie cochee, sauf pour une annulation ;
 * - le plan en attente est reecrit avec la MEME fusion (planText) : il reflete exactement les
 *   series prevues du carnet, et le bilan (lot M5) compare au bon plan.
 *
 * Classe pure (testee en JUnit). L'application au carnet est DataStorage.applyPlannedSetReplacement.
 */
public final class PlannedSetReplacement
{
    private static final Gson GSON_PRETTY = new GsonBuilder().serializeNulls().disableHtmlEscaping()
            .setPrettyPrinting().create();

    private PlannedSetReplacement() {}

    // Une position de la liste fusionnee : ancienne serie gardee (cochee) ou nouvelle serie.
    public static final class Slot
    {
        public final boolean kept;
        public final int index;   // kept : rang dans les anciennes series prevues ; sinon rang dans les nouvelles

        Slot(boolean kept, int index)
        {
            this.kept = kept;
            this.index = index;
        }
    }

    public static final class Result
    {
        public final String exercise;          // nom actuel de l'exercice dans le carnet
        public final String newExercise;       // nom des nouvelles series (le meme, ou le remplacant)
        public final List<WorkoutSet> planned; // anciennes series prevues de l'exercice, dans l'ordre du jour
        public final List<ImportedSet> newSets;
        public final List<Slot> slots;
        public final List<WorkoutSet> removed;
        public final List<ImportedSet> added;
        public final int kept;

        Result(String exercise, String newExercise, List<WorkoutSet> planned, List<ImportedSet> newSets,
               List<Slot> slots, List<WorkoutSet> removed, List<ImportedSet> added, int kept)
        {
            this.exercise = exercise;
            this.newExercise = newExercise;
            this.planned = Collections.unmodifiableList(planned);
            this.newSets = Collections.unmodifiableList(newSets);
            this.slots = Collections.unmodifiableList(slots);
            this.removed = Collections.unmodifiableList(removed);
            this.added = Collections.unmodifiableList(added);
            this.kept = kept;
        }
    }

    // daySets : toutes les series du jour, dans l'ordre du carnet. newSets : series prevues
    // rendues par le moteur (vide pour une annulation). newExercise : null = meme exercice.
    public static Result compute(List<WorkoutSet> daySets, String exercise, String newExercise, List<ImportedSet> newSets)
    {
        String target = newExercise == null ? exercise : newExercise;
        for (ImportedSet s : newSets)
        {
            if (s == null || s.getWeight() == null || s.getReps() == null)
            {
                throw new IllegalArgumentException("série prévue sans poids ou sans reps");
            }
        }
        List<WorkoutSet> planned = new ArrayList<WorkoutSet>();
        for (WorkoutSet s : daySets)
        {
            if (exercise.equals(s.getExerciseName()) && s.hasPlannedValues())
            {
                planned.add(s);
            }
        }
        List<Slot> slots = new ArrayList<Slot>();
        List<WorkoutSet> removed = new ArrayList<WorkoutSet>();
        List<ImportedSet> added = new ArrayList<ImportedSet>();
        int kept = 0;
        // Lot M6a.4 : une serie sautee compte comme gardee, sauf pour une annulation (aucune
        // nouvelle serie), qui retire tout ce qui n'est pas coche.
        final boolean keepSkipped = !newSets.isEmpty();
        if (!target.equals(exercise))
        {
            // Remplacant (lot M6a.2, 17/12/2026) : pas de fusion position par position, les
            // series du remplacant ne correspondent a aucune de l'ancien exercice. Les series
            // cochees de l'ancien restent, ses series prevues non cochees sortent, TOUTES les
            // series du remplacant entrent (avant, des echauffements coches de l'ancien
            // faisaient sauter les premieres series du remplacant dans le carnet, pas dans le plan).
            for (int i = 0; i < planned.size(); i++)
            {
                if (planned.get(i).isCompleted() || (keepSkipped && planned.get(i).isSkipped()))
                {
                    slots.add(new Slot(true, i));
                    kept++;
                }
                else
                {
                    removed.add(planned.get(i));
                }
            }
            for (int i = 0; i < newSets.size(); i++)
            {
                slots.add(new Slot(false, i));
                added.add(newSets.get(i));
            }
            return new Result(exercise, target, planned, new ArrayList<ImportedSet>(newSets), slots, removed, added, kept);
        }
        int size = Math.max(planned.size(), newSets.size());
        for (int i = 0; i < size; i++)
        {
            WorkoutSet old = i < planned.size() ? planned.get(i) : null;
            if (old != null && (old.isCompleted() || (keepSkipped && old.isSkipped())))
            {
                slots.add(new Slot(true, i));
                kept++;
                continue;
            }
            if (old != null)
            {
                removed.add(old);
            }
            if (i < newSets.size())
            {
                slots.add(new Slot(false, i));
                added.add(newSets.get(i));
            }
        }
        return new Result(exercise, target, planned, new ArrayList<ImportedSet>(newSets), slots, removed, added, kept);
    }

    // ---------------------------------------------------------------- plan en attente

    // Plan en attente de la seance de ce jour qui contient l'exercice : le plus recent (nom le
    // plus grand, horodatage dans le nom) dont "date" vaut date. null si aucun.
    public static String findPlan(String plansText, String date, String exercise)
    {
        String found = null;
        for (JsonElement element : JsonParser.parseString(plansText).getAsJsonObject().getAsJsonArray("plans"))
        {
            JsonObject plan = element.getAsJsonObject();
            String name = plan.get("fichier").getAsString();
            JsonObject content;
            try
            {
                content = JsonParser.parseString(plan.get("contenu").getAsString()).getAsJsonObject();
            }
            catch (RuntimeException e)
            {
                continue;
            }
            if (!date.equals(string(content, "date")) || exerciseIndex(content, exercise) < 0)
            {
                continue;
            }
            if (found == null || name.compareTo(found) > 0)
            {
                found = name;
            }
        }
        return found;
    }

    // Texte du plan (contenu) apres la meme fusion que le carnet. newBlock : bloc d'exercice
    // rendu par le moteur ({"name", "bodyPart"?, "sets": [...]}), null pour une annulation.
    public static String planText(String planText, Result r, JsonObject newBlock)
    {
        JsonObject plan = JsonParser.parseString(planText).getAsJsonObject();
        JsonArray exercises = plan.getAsJsonArray("exercises");
        int at = exerciseIndex(plan, r.exercise);
        if (at < 0)
        {
            throw new IllegalArgumentException("« " + r.exercise + " » absent du plan en attente");
        }
        JsonObject oldBlock = exercises.get(at).getAsJsonObject();
        JsonArray oldSets = oldBlock.has("sets") ? oldBlock.getAsJsonArray("sets") : new JsonArray();
        JsonArray newSets = newBlock != null && newBlock.has("sets") ? newBlock.getAsJsonArray("sets") : new JsonArray();
        if (newSets.size() != r.newSets.size())
        {
            throw new IllegalArgumentException("bloc du moteur différent des séries calculées");
        }

        JsonArray keptSets = new JsonArray();
        JsonArray mergedSets = new JsonArray();
        for (Slot slot : r.slots)
        {
            JsonElement set;
            if (slot.kept)
            {
                set = slot.index < oldSets.size() ? oldSets.get(slot.index).deepCopy() : fromCarnet(r.planned.get(slot.index));
                keptSets.add(set.deepCopy());
            }
            else
            {
                set = newSets.get(slot.index).deepCopy();
            }
            mergedSets.add(set);
        }

        JsonArray out = new JsonArray();
        for (int i = 0; i < exercises.size(); i++)
        {
            if (i != at)
            {
                out.add(exercises.get(i));
                continue;
            }
            if (r.newExercise.equals(r.exercise))
            {
                if (mergedSets.size() > 0)
                {
                    JsonObject block = oldBlock.deepCopy();
                    block.add("sets", mergedSets);
                    out.add(block);
                }
                continue;
            }
            // Remplacant : l'ancien exercice garde ses series cochees, le remplacant suit.
            if (keptSets.size() > 0)
            {
                JsonObject block = oldBlock.deepCopy();
                block.add("sets", keptSets);
                out.add(block);
            }
            if (newSets.size() > 0)
            {
                JsonObject block = newBlock.deepCopy();
                block.addProperty("name", r.newExercise);
                block.add("sets", newSets.deepCopy());
                out.add(block);
            }
        }
        plan.add("exercises", out);
        return GSON_PRETTY.toJson(plan);
    }

    // plans_en_attente.json avec le contenu de ce plan remplace (meme mise en forme qu'EngineSession).
    public static String withPlanContent(String plansText, String fileName, String content)
    {
        JsonObject plans = JsonParser.parseString(plansText).getAsJsonObject();
        boolean found = false;
        for (JsonElement element : plans.getAsJsonArray("plans"))
        {
            JsonObject plan = element.getAsJsonObject();
            if (plan.get("fichier").getAsString().equals(fileName))
            {
                plan.addProperty("contenu", content.replace("\r\n", "\n"));
                found = true;
            }
        }
        if (!found)
        {
            throw new IllegalArgumentException("plan absent des plans en attente : " + fileName);
        }
        return GSON_PRETTY.toJson(plans) + "\n";
    }

    private static JsonObject fromCarnet(WorkoutSet s)
    {
        JsonObject o = new JsonObject();
        o.addProperty("weight", s.getPlannedWeight());
        o.addProperty("reps", s.getPlannedReps());
        if (s.hasPlanComment())
        {
            o.addProperty("comment", s.getPlanComment());
        }
        return o;
    }

    private static int exerciseIndex(JsonObject plan, String exercise)
    {
        if (!plan.has("exercises") || !plan.get("exercises").isJsonArray())
        {
            return -1;
        }
        JsonArray exercises = plan.getAsJsonArray("exercises");
        for (int i = 0; i < exercises.size(); i++)
        {
            JsonElement e = exercises.get(i);
            if (e.isJsonObject() && exercise.equals(string(e.getAsJsonObject(), "name").trim()))
            {
                return i;
            }
        }
        return -1;
    }

    private static String string(JsonObject o, String key)
    {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }
}
