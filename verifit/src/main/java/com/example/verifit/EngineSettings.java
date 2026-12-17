package com.example.verifit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reglages des donnees du moteur modifies dans l'app (lot M6b, 17/12/2026) : cycles, reglages
 * d'un exercice, groupes de remplacement, inventaire des disques. Classe pure : chaque methode
 * valide les valeurs (IllegalArgumentException au message affichable), ne modifie pas le
 * contenu recu et rend le contenu a ecrire. Aucun calcul du moteur ici.
 *
 * Chaque modification ajoute une ligne « reglage » a historique_pr.jsonl (la trace propre a
 * l'app, gardee par l'import) : c'est elle qui permet a l'import du PC de savoir ce qui a ete
 * change dans l'app (voir EngineAppChanges). L'ecran « Historique des PR » ne les affiche pas.
 */
public final class EngineSettings
{
    public static final String ORIGIN = "reglage";

    // Dernier RM du tableau d'un exercice cree dans l'app : celui de tous les onglets du classeur.
    public static final int NEW_RM_MAX = 301;

    static final String[] SETTING_FIELDS = {
            "is_hold", "e1rm_fenetre_reps", "charge_min_kg", "groupe_remplacement", "barre_base_kg" };

    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create();
    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    private EngineSettings() {}

    // ---------------------------------------------------------------- lecture

    // Entree du moteur d'un exercice de l'app (par nom_app, sinon par nom), ou null.
    public static JsonObject findExercise(JsonObject data, String appName)
    {
        JsonObject byName = null;
        for (JsonElement e : data.getAsJsonArray("exercices"))
        {
            JsonObject ex = e.getAsJsonObject();
            if (appName.equals(EngineJson.stringOrNull(ex, "nom_app")))
            {
                return ex;
            }
            if (byName == null && appName.equals(EngineJson.stringOrNull(ex, "nom")))
            {
                byName = ex;
            }
        }
        return byName;
    }

    public static List<String> exerciseNames(JsonObject data)
    {
        List<String> names = new ArrayList<String>();
        for (JsonElement e : data.getAsJsonArray("exercices"))
        {
            names.add(EngineJson.stringOrNull(e.getAsJsonObject(), "nom"));
        }
        return names;
    }

    public static List<String> cycle(JsonObject data, String key)
    {
        List<String> names = new ArrayList<String>();
        JsonElement list = data.getAsJsonObject("cycles").get(key);
        if (list != null)
        {
            for (JsonElement e : list.getAsJsonArray())
            {
                names.add(e.getAsString());
            }
        }
        return names;
    }

    // Groupes de remplacement existants, avec leurs membres, par ordre alphabetique.
    public static LinkedHashMap<String, List<String>> groups(JsonObject data)
    {
        TreeSet<String> keys = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (JsonElement e : data.getAsJsonArray("exercices"))
        {
            String g = EngineJson.stringOrNull(e.getAsJsonObject(), "groupe_remplacement");
            if (g != null && !g.trim().isEmpty())
            {
                keys.add(g);
            }
        }
        LinkedHashMap<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        for (String k : keys)
        {
            out.put(k, new ArrayList<String>());
        }
        for (JsonElement e : data.getAsJsonArray("exercices"))
        {
            JsonObject ex = e.getAsJsonObject();
            String g = EngineJson.stringOrNull(ex, "groupe_remplacement");
            if (g != null && out.containsKey(g))
            {
                out.get(g).add(EngineJson.stringOrNull(ex, "nom"));
            }
        }
        return out;
    }

    public static List<Double> plates(JsonObject data)
    {
        List<Double> out = new ArrayList<Double>();
        for (JsonElement e : data.getAsJsonArray("disques_par_cote"))
        {
            out.add(e.getAsDouble());
        }
        return out;
    }

    // Exercices de la liste qui n'ont aucun PR (ou pas d'entree) : le moteur les laisse de cote
    // a la generation.
    public static List<String> withoutPr(JsonObject data, List<String> names)
    {
        List<String> out = new ArrayList<String>();
        for (String name : names)
        {
            JsonObject ex = findExercise(data, name);
            if (ex == null || ex.getAsJsonArray("pr").size() == 0)
            {
                out.add(name);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- saisie des valeurs

    // « 12,5 » ou « 12.5 » -> 12.5 ; vide -> null ; autre chose -> exception.
    public static Double parseKg(String input, String label)
    {
        String s = input == null ? "" : input.trim().replace(',', '.');
        if (s.isEmpty())
        {
            return null;
        }
        double value;
        try
        {
            if (!s.matches("\\d+(\\.\\d+)?|\\.\\d+"))
            {
                throw new NumberFormatException();
            }
            value = Double.parseDouble(s);
        }
        catch (NumberFormatException e)
        {
            throw new IllegalArgumentException(label + " : « " + input.trim() + " » n'est pas un nombre de kg.");
        }
        return Math.round(value * 100) / 100.0;
    }

    public static Integer parseInt(String input, String label)
    {
        String s = input == null ? "" : input.trim();
        if (s.isEmpty())
        {
            return null;
        }
        if (!s.matches("\\d{1,4}"))
        {
            throw new IllegalArgumentException(label + " : un nombre entier est attendu.");
        }
        return Integer.valueOf(s);
    }

    public static String kg(double value)
    {
        String s = String.format(Locale.US, "%.2f", value);
        s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s.replace('.', ',') + " kg";
    }

    // ---------------------------------------------------------------- cycles

    // Cle d'un nouveau cycle a partir de la saisie (« c » -> « C »), meme normalisation que
    // cycle_key du moteur.
    public static String newCycleKey(JsonObject data, String input)
    {
        String key = input == null ? "" : input.trim().toUpperCase(Locale.ROOT);
        if (!key.matches("[A-Z0-9]{1,10}") || key.contains("CYCLE"))
        {
            throw new IllegalArgumentException("Le nom d'un cycle est fait de lettres et de chiffres, 10 au plus (C, D, E2...).");
        }
        if (data.getAsJsonObject("cycles").has(key))
        {
            throw new IllegalArgumentException("Le cycle " + key + " existe déjà.");
        }
        return key;
    }

    // Composition d'un cycle (nouveau ou existant), dans l'ordre donne. Un exercice de l'app
    // encore inconnu du moteur y est ajoute avec un tableau de PR vide.
    public static EngineContent setCycle(EngineContent content, String key, List<String> names, String timestamp)
    {
        if (names.isEmpty())
        {
            throw new IllegalArgumentException("Un cycle garde au moins un exercice.");
        }
        JsonObject data = content.data();
        List<String> lines = new ArrayList<String>();
        JsonArray list = new JsonArray();
        Set<String> seen = new HashSet<String>();
        for (String name : names)
        {
            JsonObject ex = findExercise(data, name);
            if (ex == null)
            {
                ex = newExercise(name);
                data.getAsJsonArray("exercices").add(ex);
                lines.add(exerciseLine(timestamp, name, Collections.singletonList("*")));
            }
            String nom = EngineJson.stringOrNull(ex, "nom");
            if (!seen.add(nom))
            {
                throw new IllegalArgumentException("« " + nom + " » est deux fois dans le cycle.");
            }
            list.add(nom);
        }
        JsonObject cycles = data.getAsJsonObject("cycles");
        if (list.equals(cycles.get(key)))
        {
            throw new IllegalArgumentException("Rien à enregistrer : ce cycle n'a pas changé.");
        }
        cycles.add(key, list);
        lines.add(cycleLine(timestamp, key));
        return result(content, data, lines);
    }

    public static EngineContent deleteCycle(EngineContent content, String key, String timestamp)
    {
        JsonObject data = content.data();
        JsonObject cycles = data.getAsJsonObject("cycles");
        if (!cycles.has(key))
        {
            throw new IllegalArgumentException("Le cycle " + key + " n'existe pas.");
        }
        if (cycles.size() < 2)
        {
            throw new IllegalArgumentException("C'est le dernier cycle, il ne peut pas être supprimé.");
        }
        cycles.remove(key);
        return result(content, data, Collections.singletonList(cycleLine(timestamp, key)));
    }

    // ---------------------------------------------------------------- reglages d'un exercice

    public static final class Form
    {
        public final boolean hold;
        public final Integer window;
        public final Double chargeMin;
        public final String group;
        public final Double bar;

        public Form(boolean hold, Integer window, Double chargeMin, String group, Double bar)
        {
            this.hold = hold;
            this.window = window;
            this.chargeMin = chargeMin;
            this.group = group == null || group.trim().isEmpty() ? null : group.trim();
            this.bar = bar;
        }
    }

    public static EngineContent setExercise(EngineContent content, String appName, Form form, String timestamp)
    {
        if (form.window != null && (form.window < 1 || form.window > NEW_RM_MAX))
        {
            throw new IllegalArgumentException("Fenêtre e1RM : un entier entre 1 et " + NEW_RM_MAX + ", ou rien.");
        }
        if (form.chargeMin != null && (form.chargeMin <= 0 || form.chargeMin > 2000))
        {
            throw new IllegalArgumentException("Charge mini : un nombre de kg entre 0 et 2000, ou rien.");
        }
        if (form.bar != null && (form.bar <= 0 || form.bar > 200))
        {
            throw new IllegalArgumentException("Barre : un nombre de kg entre 0 et 200, ou rien.");
        }
        JsonObject data = content.data();
        JsonObject ex = findExercise(data, appName);
        boolean created = ex == null;
        if (created)
        {
            ex = newExercise(appName);
            data.getAsJsonArray("exercices").add(ex);
        }
        if (ex.get("is_hold").getAsBoolean() != form.hold && ex.getAsJsonArray("pr").size() > 0)
        {
            throw new IllegalArgumentException("Reps ou secondes ne se change plus : cet exercice a déjà des PR, "
                    + "ils seraient lus de travers.");
        }
        JsonObject wanted = new JsonObject();
        wanted.addProperty("is_hold", form.hold);
        wanted.add("e1rm_fenetre_reps", form.window == null ? JsonNull.INSTANCE : new JsonPrimitive(form.window));
        wanted.add("charge_min_kg", number(form.chargeMin));
        wanted.add("groupe_remplacement", form.group == null ? JsonNull.INSTANCE : new JsonPrimitive(form.group));
        wanted.add("barre_base_kg", number(form.bar));
        List<String> changed = new ArrayList<String>();
        for (String field : SETTING_FIELDS)
        {
            if (!same(ex.get(field), wanted.get(field)))
            {
                ex.add(field, wanted.get(field));
                changed.add(field);
            }
        }
        if (created)
        {
            changed = Collections.singletonList("*");
        }
        else if (changed.isEmpty())
        {
            throw new IllegalArgumentException("Rien à enregistrer : aucun réglage n'a changé.");
        }
        return result(content, data, Collections.singletonList(
                exerciseLine(timestamp, EngineJson.stringOrNull(ex, "nom"), changed)));
    }

    // ---------------------------------------------------------------- groupes de remplacement

    // Le groupe `oldName` (null : nouveau groupe) s'appellera `newName` et aura exactement
    // `members` (noms du moteur). Liste vide : le groupe disparait. Un exercice coche qui etait
    // dans un autre groupe en change.
    public static EngineContent setGroup(EngineContent content, String oldName, String newName,
                                         Collection<String> members, String timestamp)
    {
        String name = newName == null ? "" : newName.trim();
        if (name.isEmpty())
        {
            throw new IllegalArgumentException("Donne un nom au groupe.");
        }
        JsonObject data = content.data();
        if (!name.equals(oldName) && groups(data).containsKey(name))
        {
            throw new IllegalArgumentException("Le groupe « " + name + " » existe déjà.");
        }
        if (oldName == null && members.isEmpty())
        {
            throw new IllegalArgumentException("Coche au moins un exercice.");
        }
        Set<String> wanted = new HashSet<String>(members);
        List<String> lines = new ArrayList<String>();
        for (JsonElement e : data.getAsJsonArray("exercices"))
        {
            JsonObject ex = e.getAsJsonObject();
            String nom = EngineJson.stringOrNull(ex, "nom");
            String before = EngineJson.stringOrNull(ex, "groupe_remplacement");
            String after = before;
            if (wanted.contains(nom))
            {
                after = name;
            }
            else if (before != null && before.equals(oldName))
            {
                after = null;
            }
            if (before == null ? after != null : !before.equals(after))
            {
                ex.add("groupe_remplacement", after == null ? JsonNull.INSTANCE : new JsonPrimitive(after));
                lines.add(exerciseLine(timestamp, nom, Collections.singletonList("groupe_remplacement")));
            }
        }
        if (lines.isEmpty())
        {
            throw new IllegalArgumentException("Rien à enregistrer : ce groupe n'a pas changé.");
        }
        return result(content, data, lines);
    }

    // ---------------------------------------------------------------- disques

    public static EngineContent setPlates(EngineContent content, List<Double> plates, String timestamp)
    {
        List<Double> sorted = new ArrayList<Double>(plates);
        Collections.sort(sorted, Comparator.reverseOrder());
        for (Double p : sorted)
        {
            checkPlate(p);
        }
        JsonObject data = content.data();
        JsonArray list = new JsonArray();
        for (Double p : sorted)
        {
            list.add(number(p));
        }
        if (sorted.equals(plates(data)))
        {
            throw new IllegalArgumentException("Rien à enregistrer : les disques n'ont pas changé.");
        }
        data.add("disques_par_cote", list);
        return result(content, data, Collections.singletonList(
                "{\"timestamp\": " + str(timestamp) + ", \"origine\": \"" + ORIGIN + "\", \"cible\": \"disques\"}\n"));
    }

    public static void checkPlate(Double p)
    {
        if (p == null || p <= 0 || p > 100 || Math.abs(p * 4 - Math.round(p * 4)) > 1e-9)
        {
            throw new IllegalArgumentException("Un disque pèse entre 0,25 et 100 kg, par pas de 0,25 kg.");
        }
    }

    // ---------------------------------------------------------------- interne

    static JsonObject newExercise(String name)
    {
        JsonObject ex = new JsonObject();
        for (String field : EngineContent.EXERCISE_FIELDS)
        {
            ex.add(field, JsonNull.INSTANCE);
        }
        for (String field : new String[] { "nom", "nom_app", "onglet", "onglet_excel" })
        {
            ex.addProperty(field, name);
        }
        ex.addProperty("is_hold", false);
        ex.addProperty("assist_par_cote", false);
        ex.add("pr", new JsonArray());
        ex.addProperty("rm_max", NEW_RM_MAX);
        return ex;
    }

    static JsonElement number(Double value)
    {
        return value == null ? JsonNull.INSTANCE : new JsonPrimitive(value);
    }

    // Egalite de deux valeurs JSON, les nombres compares par valeur (15 et 15.0 sont egaux).
    static boolean same(JsonElement a, JsonElement b)
    {
        if (a == null || a.isJsonNull() || b == null || b.isJsonNull())
        {
            return (a == null || a.isJsonNull()) && (b == null || b.isJsonNull());
        }
        if (EngineJson.isNumber(a) && EngineJson.isNumber(b))
        {
            return Math.abs(a.getAsDouble() - b.getAsDouble()) < 1e-9;
        }
        if (a.isJsonArray() && b.isJsonArray())
        {
            JsonArray x = a.getAsJsonArray();
            JsonArray y = b.getAsJsonArray();
            if (x.size() != y.size())
            {
                return false;
            }
            for (int i = 0; i < x.size(); i++)
            {
                if (!same(x.get(i), y.get(i)))
                {
                    return false;
                }
            }
            return true;
        }
        return a.equals(b);
    }

    static String dataText(JsonObject data)
    {
        return PRETTY.toJson(data) + "\n";
    }

    private static EngineContent result(EngineContent before, JsonObject data, List<String> traceLines)
    {
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>(before.texts());
        files.put(EngineContent.DATA, dataText(data));
        StringBuilder trace = new StringBuilder(before.text(EngineContent.PR_HISTORY));
        for (String line : traceLines)
        {
            trace.append(line);
        }
        files.put(EngineContent.PR_HISTORY, trace.toString());
        return EngineContent.of(files);
    }

    // Lignes de trace ecrites comme json.dumps de Python (« ": " » et « ", " ») : le renommage
    // d'un exercice (EngineRename) reconnait leur champ « exercice ».
    static String exerciseLine(String timestamp, String exercise, List<String> fields)
    {
        StringBuilder s = new StringBuilder("{\"timestamp\": ").append(str(timestamp))
                .append(", \"origine\": \"").append(ORIGIN).append("\", \"cible\": \"exercice\", \"exercice\": ")
                .append(str(exercise)).append(", \"champs\": [");
        for (int i = 0; i < fields.size(); i++)
        {
            s.append(i == 0 ? "" : ", ").append(str(fields.get(i)));
        }
        return s.append("]}\n").toString();
    }

    static String cycleLine(String timestamp, String key)
    {
        return "{\"timestamp\": " + str(timestamp) + ", \"origine\": \"" + ORIGIN
                + "\", \"cible\": \"cycle\", \"cycle\": " + str(key) + "}\n";
    }

    static String str(String value)
    {
        return GSON.toJson(value);
    }
}
