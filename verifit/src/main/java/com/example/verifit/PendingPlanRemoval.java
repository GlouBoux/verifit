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
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Retrait d'un plan en attente de l'app (plans_en_attente.json), retour Romain du 10/12/2026 :
 * une seance generee sur le mauvais cycle restait en attente (aucun plan ne la remplace, le
 * remplacement exige le meme type ET le meme cycle) et aurait ete comparee a chaque bilan.
 *
 * Deux motifs, choisis par Romain au moment du retrait :
 * - erreur de generation : le plan est retire, rien n'est journalise (ce n'est pas une
 *   seance annulee, c'est un plan qui n'aurait jamais du exister) ;
 * - seance annulee : meme evenement que generate_workout.py --annuler sur le PC (categorie
 *   fermee + note, exercices du plan gardes dans l'evenement), ajoute a
 *   seances_annulees.jsonl, puis le plan est retire.
 *
 * Lot M6a.3 (17/12/2026, decision de Romain) : pour les DEUX motifs, les series prevues non
 * cochees du jour du plan sont aussi retirees du carnet, pour les exercices du plan
 * (carnetRemovals, operation commune PlannedSetReplacement avec une liste vide). Les series
 * cochees et celles ajoutees a la main ne bougent pas. Seulement la ou les actions du moteur
 * en seance sont actives (BuildConfig.ENGINE_IN_SESSION) ; ailleurs, le carnet ne change pas.
 *
 * Classe pure (testee en JUnit), sans Android. L'ecran est dans ui.PlanRemovalFlow (ouvert
 * depuis Suivi des plans et depuis le menu de l'onglet Workout).
 */
public final class PendingPlanRemoval
{
    // Memes valeurs et libelles que CANCEL_CATEGORIES / CANCEL_LABELS de generate_workout.py.
    public static final List<String> CATEGORIES = Collections.unmodifiableList(
            Arrays.asList("maladie", "fatigue", "imprevu", "autre"));
    public static final List<String> CATEGORY_LABELS = Collections.unmodifiableList(
            Arrays.asList("Maladie", "Fatigue / surmenage", "Imprévu (agenda, salle fermée...)", "Autre"));

    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    private static final Gson GSON_PRETTY = new GsonBuilder().serializeNulls().disableHtmlEscaping()
            .setPrettyPrinting().create();

    private PendingPlanRemoval() {}

    // Un plan en attente, pour la liste de choix.
    public static final class Entry
    {
        public final String fileName;
        public final String label;        // champ "comment" du plan, ex. "Cycle A - Volume"
        public final String sessionDate;  // champ "date" du plan, "" si absent
        public final int exercises;
        public final List<String> exerciseNames;  // noms des blocs du plan, dans l'ordre

        Entry(String fileName, String label, String sessionDate, List<String> exerciseNames)
        {
            this.fileName = fileName;
            this.label = label;
            this.sessionDate = sessionDate;
            this.exercises = exerciseNames.size();
            this.exerciseNames = Collections.unmodifiableList(exerciseNames);
        }

        // "Cycle A - Volume · séance du 2026-12-11 · 9 exercice(s)\nSeance_Volume_CycleA_....json"
        public String describe()
        {
            return (label.isEmpty() ? fileName : label)
                    + (sessionDate.isEmpty() ? "" : " · séance du " + sessionDate)
                    + " · " + exercises + " exercice(s)\n" + fileName;
        }
    }

    public static List<Entry> list(String plansText)
    {
        List<Entry> out = new ArrayList<Entry>();
        for (JsonElement element : plansArray(plansText))
        {
            JsonObject plan = element.getAsJsonObject();
            String name = plan.get("fichier").getAsString();
            String label = "";
            String date = "";
            List<String> names = new ArrayList<String>();
            try
            {
                JsonObject content = JsonParser.parseString(plan.get("contenu").getAsString()).getAsJsonObject();
                label = string(content, "comment");
                date = string(content, "date");
                if (content.has("exercises") && content.get("exercises").isJsonArray())
                {
                    for (JsonElement e : content.getAsJsonArray("exercises"))
                    {
                        names.add(e.isJsonObject() ? string(e.getAsJsonObject(), "name") : "");
                    }
                }
            }
            catch (RuntimeException ignored)
            {
                // Contenu illisible : le plan reste retirable, on montre seulement son nom.
                names.clear();
            }
            out.add(new Entry(name, label, date, names));
        }
        return out;
    }

    // Plans en attente de la seance de ce jour (champ "date"), du plus recent au plus ancien.
    public static List<Entry> forDate(String plansText, String date)
    {
        List<Entry> out = new ArrayList<Entry>();
        for (Entry e : list(plansText))
        {
            if (date.equals(e.sessionDate))
            {
                out.add(0, e);
            }
        }
        return out;
    }

    // Lot M6a.3 : retraits du carnet pour ce plan, un par exercice du plan qui a des series
    // prevues ce jour-la (daySets = series du jour du plan, sessionDate), avec ou sans serie a
    // retirer (les series cochees gardees comptent dans le resume). Plan sans date ou
    // illisible : aucun retrait.
    public static List<PlannedSetReplacement.Result> carnetRemovals(List<WorkoutSet> daySets, Entry entry)
    {
        List<PlannedSetReplacement.Result> out = new ArrayList<PlannedSetReplacement.Result>();
        if (entry.sessionDate.isEmpty())
        {
            return out;
        }
        List<String> seen = new ArrayList<String>();
        for (String name : entry.exerciseNames)
        {
            if (name.isEmpty() || seen.contains(name))
            {
                continue;
            }
            seen.add(name);
            PlannedSetReplacement.Result r = PlannedSetReplacement.compute(daySets, name, null, new ArrayList<ImportedSet>());
            if (!r.planned.isEmpty())
            {
                out.add(r);
            }
        }
        return out;
    }

    // Phrase de la confirmation pour le carnet.
    public static String carnetSummary(List<PlannedSetReplacement.Result> removals, String date)
    {
        int removed = 0;
        int kept = 0;
        int exercises = 0;
        for (PlannedSetReplacement.Result r : removals)
        {
            removed += r.removed.size();
            kept += r.kept;
            exercises += r.removed.isEmpty() ? 0 : 1;
        }
        if (removed == 0)
        {
            return "Carnet du " + date + " : aucune série prévue non cochée à retirer.";
        }
        return "Carnet du " + date + " : " + removed + " série(s) prévue(s) non cochée(s) retirée(s) ("
                + exercises + " exercice(s))" + (kept > 0 ? ", " + kept + " série(s) cochée(s) gardée(s)" : "")
                + ". Les séries ajoutées à la main restent.";
    }

    // Texte de plans_en_attente.json sans ce plan (meme mise en forme qu'EngineSession).
    public static String without(String plansText, String fileName)
    {
        JsonObject plans = JsonParser.parseString(plansText).getAsJsonObject();
        JsonArray kept = new JsonArray();
        boolean found = false;
        for (JsonElement element : plans.getAsJsonArray("plans"))
        {
            if (element.getAsJsonObject().get("fichier").getAsString().equals(fileName))
            {
                found = true;
            }
            else
            {
                kept.add(element);
            }
        }
        if (!found)
        {
            throw new IllegalArgumentException("plan absent des plans en attente : " + fileName);
        }
        plans.add("plans", kept);
        return GSON_PRETTY.toJson(plans) + "\n";
    }

    // Ligne de seances_annulees.jsonl, identique a celle de cancel_pending_session (PC) :
    // json.dumps(event, ensure_ascii=False) + "\n", cles dans le meme ordre.
    public static String cancellationLine(String plansText, String fileName, String category, String note,
                                          String timestamp)
    {
        if (!CATEGORIES.contains(category))
        {
            throw new IllegalArgumentException("catégorie inconnue : " + category);
        }
        JsonElement exercises = null;
        for (JsonElement element : plansArray(plansText))
        {
            JsonObject plan = element.getAsJsonObject();
            if (plan.get("fichier").getAsString().equals(fileName))
            {
                JsonObject content = JsonParser.parseString(plan.get("contenu").getAsString()).getAsJsonObject();
                exercises = content.has("exercises") ? content.get("exercises") : new JsonArray();
            }
        }
        if (exercises == null)
        {
            throw new IllegalArgumentException("plan absent des plans en attente : " + fileName);
        }
        String label = fileName.endsWith(".json") ? fileName.substring(0, fileName.length() - 5) : fileName;
        return "{\"timestamp\": " + GSON.toJson(timestamp)
                + ", \"plan\": " + GSON.toJson(label)
                + ", \"categorie\": " + GSON.toJson(category)
                + ", \"note\": " + GSON.toJson(note == null ? "" : note)
                + ", \"exercises\": " + pythonDumps(exercises) + "}\n";
    }

    // Contenu du moteur apres le retrait. category null = erreur de generation (rien journalise).
    public static EngineContent apply(EngineContent content, String fileName, String category, String note,
                                      String timestamp)
    {
        String plans = content.text(EngineContent.PLANS);
        Map<String, String> files = new LinkedHashMap<String, String>(content.texts());
        if (category != null)
        {
            String journal = files.get(EngineContent.CANCELLED);
            journal = journal == null ? "" : journal;
            if (!journal.isEmpty() && !journal.endsWith("\n"))
            {
                journal += "\n";
            }
            files.put(EngineContent.CANCELLED, journal + cancellationLine(plans, fileName, category, note, timestamp));
        }
        files.put(EngineContent.PLANS, without(plans, fileName));
        return EngineContent.of(files);
    }

    // JSON au format json.dumps de Python : ", " et ": " comme separateurs, nombres gardes
    // tels qu'ecrits dans le plan (Python les a deja ecrits, ex. 52.5, 3).
    static String pythonDumps(JsonElement e)
    {
        if (e == null || e.isJsonNull())
        {
            return "null";
        }
        if (e.isJsonArray())
        {
            StringBuilder s = new StringBuilder("[");
            boolean first = true;
            for (JsonElement item : e.getAsJsonArray())
            {
                if (!first) s.append(", ");
                first = false;
                s.append(pythonDumps(item));
            }
            return s.append(']').toString();
        }
        if (e.isJsonObject())
        {
            StringBuilder s = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<String, JsonElement> item : e.getAsJsonObject().entrySet())
            {
                if (!first) s.append(", ");
                first = false;
                s.append(GSON.toJson(item.getKey())).append(": ").append(pythonDumps(item.getValue()));
            }
            return s.append('}').toString();
        }
        if (e.getAsJsonPrimitive().isString())
        {
            return GSON.toJson(e.getAsString());
        }
        if (e.getAsJsonPrimitive().isBoolean())
        {
            return e.getAsBoolean() ? "true" : "false";
        }
        // Nombre : texte d'origine (LazilyParsedNumber de JsonParser).
        return e.getAsJsonPrimitive().getAsNumber().toString();
    }

    private static JsonArray plansArray(String plansText)
    {
        return JsonParser.parseString(plansText).getAsJsonObject().getAsJsonArray("plans");
    }

    private static String string(JsonObject o, String key)
    {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString().trim() : "";
    }
}
