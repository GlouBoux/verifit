package com.example.verifit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Modifications des donnees du moteur faites dans l'app, face a un import du PC (lot M6b,
 * 17/12/2026, decision de Romain : « lister, garder par defaut »). L'import remplace les
 * donnees : sans ca, un cycle compose ou un PR saisi dans l'app partirait sans un mot.
 *
 * Ce qui a ete touche dans l'app est lu dans historique_pr.jsonl (lignes « reglage » et
 * « manuel », moins les saisies annulees et ce qui precede un « reglage_abandon »). Ne sont
 * listees que les valeurs touchees qui DIFFERENT entre l'app et le fichier du PC. Classe pure.
 */
public final class EngineAppChanges
{
    static final String ORIGIN_DROP = "reglage_abandon";

    private EngineAppChanges() {}

    // Ce qui a ete touche dans l'app, d'apres la trace.
    static final class Touched
    {
        final Set<String> cycles = new LinkedHashSet<String>();
        boolean plates;
        final Map<String, Set<String>> fields = new LinkedHashMap<String, Set<String>>();
        // exercice -> saisie (horodatage) -> RM
        final Map<String, Map<String, Set<Integer>>> rms = new LinkedHashMap<String, Map<String, Set<Integer>>>();
    }

    static Touched touched(String trace)
    {
        Touched t = new Touched();
        for (String line : EngineContent.journalLines(trace))
        {
            JsonObject ev = EngineJson.parseStrictObject(line.trim());
            String origin = EngineJson.stringOrNull(ev, "origine");
            String exercise = EngineJson.stringOrNull(ev, "exercice");
            if (ORIGIN_DROP.equals(origin))
            {
                t = new Touched();
            }
            else if (EngineSettings.ORIGIN.equals(origin))
            {
                String target = EngineJson.stringOrNull(ev, "cible");
                if ("cycle".equals(target))
                {
                    t.cycles.add(EngineJson.stringOrNull(ev, "cycle"));
                }
                else if ("disques".equals(target))
                {
                    t.plates = true;
                }
                else if ("exercice".equals(target) && exercise != null && ev.get("champs") != null)
                {
                    Set<String> set = t.fields.get(exercise);
                    if (set == null)
                    {
                        set = new LinkedHashSet<String>();
                        t.fields.put(exercise, set);
                    }
                    for (JsonElement f : ev.getAsJsonArray("champs"))
                    {
                        set.add(f.getAsString());
                    }
                }
            }
            else if ("manuel".equals(origin) && exercise != null)
            {
                Map<String, Set<Integer>> byEntry = t.rms.get(exercise);
                if (byEntry == null)
                {
                    byEntry = new LinkedHashMap<String, Set<Integer>>();
                    t.rms.put(exercise, byEntry);
                }
                String id = EngineJson.stringOrNull(ev, "bilan");
                Set<Integer> set = byEntry.get(id);
                if (set == null)
                {
                    set = new TreeSet<Integer>();
                    byEntry.put(id, set);
                }
                set.add(ev.get("rm").getAsInt());
            }
            else if ("annulation".equals(origin) && exercise != null && t.rms.containsKey(exercise))
            {
                t.rms.get(exercise).remove(EngineJson.stringOrNull(ev, "annule"));
            }
        }
        return t;
    }

    // Ce que garder les modifications de l'app changerait aux donnees du PC.
    public static final class Plan
    {
        public final List<String> items;      // lignes affichees, vide : rien a garder
        public final String mergedData;       // donnees du PC avec les modifications de l'app

        Plan(List<String> items, String mergedData)
        {
            this.items = Collections.unmodifiableList(items);
            this.mergedData = mergedData;
        }

        public boolean isEmpty()
        {
            return items.isEmpty();
        }
    }

    public static Plan plan(EngineContent current, EngineContent incoming)
    {
        Touched t = touched(current.text(EngineContent.PR_HISTORY));
        JsonObject app = current.data();
        JsonObject out = incoming.data();
        List<String> items = new ArrayList<String>();

        for (Map.Entry<String, Set<String>> e : t.fields.entrySet())
        {
            JsonObject mine = byNom(app, e.getKey());
            if (mine == null)
            {
                continue; // supprime ou renomme dans l'app depuis
            }
            JsonObject theirs = byNom(out, e.getKey());
            if (theirs == null)
            {
                if (e.getValue().contains("*"))
                {
                    out.getAsJsonArray("exercices").add(mine.deepCopy());
                    items.add(e.getKey() + " : exercice ajouté dans l'app");
                }
                continue;
            }
            for (String field : EngineSettings.SETTING_FIELDS)
            {
                if ((e.getValue().contains(field) || e.getValue().contains("*"))
                        && !EngineSettings.same(mine.get(field), theirs.get(field)))
                {
                    items.add(e.getKey() + " : " + label(field) + " " + value(field, mine.get(field))
                            + " (PC : " + value(field, theirs.get(field)) + ")");
                    theirs.add(field, mine.get(field).deepCopy());
                }
            }
        }

        for (Map.Entry<String, Map<String, Set<Integer>>> e : t.rms.entrySet())
        {
            JsonObject mine = byNom(app, e.getKey());
            JsonObject theirs = byNom(out, e.getKey());
            if (mine == null || theirs == null)
            {
                continue;
            }
            TreeSet<Integer> rms = new TreeSet<Integer>();
            for (Set<Integer> set : e.getValue().values())
            {
                rms.addAll(set);
            }
            boolean hold = mine.get("is_hold").getAsBoolean();
            for (Integer rm : rms)
            {
                JsonArray a = row(mine, rm);
                JsonArray b = row(theirs, rm);
                Double x = a == null ? null : a.get(1).getAsDouble();
                Double y = b == null ? null : b.get(1).getAsDouble();
                if (x == null ? y == null : (y != null && Math.abs(x - y) < 1e-9))
                {
                    continue;
                }
                items.add(e.getKey() + ", " + (hold ? rm + " s" : "RM " + rm) + " : " + kg(x) + " (PC : " + kg(y) + ")");
                setRow(theirs, rm, x);
            }
        }

        JsonObject myCycles = app.getAsJsonObject("cycles");
        JsonObject theirCycles = out.getAsJsonObject("cycles");
        for (String key : t.cycles)
        {
            JsonElement mine = myCycles.get(key);
            JsonElement theirs = theirCycles.get(key);
            if (mine == null)
            {
                if (theirs != null)
                {
                    theirCycles.remove(key);
                    items.add("Cycle " + key + " : supprimé dans l'app");
                }
                continue;
            }
            if (EngineSettings.same(mine, theirs))
            {
                continue;
            }
            // Un exercice du cycle de l'app inconnu du PC vient avec lui.
            for (JsonElement n : mine.getAsJsonArray())
            {
                JsonObject ex = byNom(app, n.getAsString());
                if (byNom(out, n.getAsString()) == null && ex != null)
                {
                    out.getAsJsonArray("exercices").add(ex.deepCopy());
                }
            }
            theirCycles.add(key, mine.deepCopy());
            items.add("Cycle " + key + " : " + (theirs == null ? "créé dans l'app"
                    : "composition de l'app (" + mine.getAsJsonArray().size() + " exercices, "
                            + theirs.getAsJsonArray().size() + " sur le PC)"));
        }

        if (t.plates && !EngineSettings.same(app.get("disques_par_cote"), out.get("disques_par_cote")))
        {
            out.add("disques_par_cote", app.get("disques_par_cote").deepCopy());
            items.add("Disques : inventaire de l'app");
        }
        return new Plan(items, EngineSettings.dataText(out));
    }

    // Ligne ecrite quand Romain choisit « Retirer » : ce qui precede n'est plus propose.
    public static String dropLine(String timestamp)
    {
        return "{\"timestamp\": " + EngineSettings.str(timestamp) + ", \"origine\": \"" + ORIGIN_DROP + "\"}\n";
    }

    public static String summary(Plan plan)
    {
        StringBuilder s = new StringBuilder("Tu as changé ceci dans l'app, et le fichier du PC dit autre chose :\n");
        for (String item : plan.items)
        {
            s.append("\n• ").append(item);
        }
        return s.append("\n\nGarder : ces valeurs restent celles de l'app.\nRetirer : elles sont remplacées par celles du PC.").toString();
    }

    private static JsonObject byNom(JsonObject data, String nom)
    {
        for (JsonElement e : data.getAsJsonArray("exercices"))
        {
            if (nom.equals(EngineJson.stringOrNull(e.getAsJsonObject(), "nom")))
            {
                return e.getAsJsonObject();
            }
        }
        return null;
    }

    private static JsonArray row(JsonObject exercise, int rm)
    {
        for (JsonElement r : exercise.getAsJsonArray("pr"))
        {
            if (r.getAsJsonArray().get(0).getAsInt() == rm)
            {
                return r.getAsJsonArray();
            }
        }
        return null;
    }

    private static void setRow(JsonObject exercise, int rm, Double weight)
    {
        JsonArray rows = exercise.getAsJsonArray("pr");
        JsonArray out = new JsonArray();
        boolean withE1rm = false;
        boolean done = weight == null;
        for (JsonElement r : rows)
        {
            withE1rm |= r.getAsJsonArray().size() == 3;
        }
        for (JsonElement element : rows)
        {
            JsonArray r = element.getAsJsonArray();
            int current = r.get(0).getAsInt();
            if (current == rm)
            {
                if (weight != null)
                {
                    JsonArray changed = r.deepCopy();
                    changed.set(1, EngineSettings.number(weight));
                    out.add(changed);
                    done = true;
                }
                continue;
            }
            if (!done && current > rm)
            {
                out.add(newRow(rm, weight, withE1rm));
                done = true;
            }
            out.add(r);
        }
        if (!done)
        {
            out.add(newRow(rm, weight, withE1rm));
        }
        exercise.add("pr", out);
    }

    private static JsonArray newRow(int rm, Double weight, boolean withE1rm)
    {
        JsonArray r = new JsonArray();
        r.add(rm);
        r.add(weight);
        if (withE1rm)
        {
            r.add(com.google.gson.JsonNull.INSTANCE);
        }
        return r;
    }

    private static String kg(Double value)
    {
        return value == null ? "vide" : EngineSettings.kg(value);
    }

    private static String label(String field)
    {
        switch (field)
        {
            case "is_hold": return "mesuré en";
            case "e1rm_fenetre_reps": return "fenêtre e1RM";
            case "charge_min_kg": return "charge mini";
            case "groupe_remplacement": return "groupe";
            default: return "barre";
        }
    }

    private static String value(String field, JsonElement v)
    {
        if (v == null || v.isJsonNull())
        {
            return "aucun";
        }
        if ("is_hold".equals(field))
        {
            return v.getAsBoolean() ? "secondes" : "reps";
        }
        if ("charge_min_kg".equals(field) || "barre_base_kg".equals(field))
        {
            return EngineSettings.kg(v.getAsDouble());
        }
        return v.getAsString();
    }
}
