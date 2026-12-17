package com.example.verifit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Saisie ou correction d'un PR a la main (lot M6b, 17/12/2026). Tout le calcul (cascade,
 * plancher, avertissements, lignes de trace) est fait par Python (moteur_app.saisir_pr) ; ici :
 * lecture de sa reponse, texte de la confirmation et contenu a ecrire. Classe pure.
 */
public final class EnginePrEntry
{
    public static final int VERSION = 1;

    public final String exercise;
    public final List<EnginePrHistory.Change> changes;
    public final String dataAfter;
    public final List<String> prHistory;
    public final List<String> warnings;

    private EnginePrEntry(String exercise, List<EnginePrHistory.Change> changes, String dataAfter,
                          List<String> prHistory, List<String> warnings)
    {
        this.exercise = exercise;
        this.changes = Collections.unmodifiableList(changes);
        this.dataAfter = dataAfter;
        this.prHistory = Collections.unmodifiableList(prHistory);
        this.warnings = Collections.unmodifiableList(warnings);
    }

    public static EnginePrEntry parse(String raw)
    {
        JsonObject o = EngineJson.parseStrictObject(raw);
        JsonElement version = o.get("version");
        if (!EngineJson.isInteger(version) || version.getAsInt() != VERSION)
        {
            throw new IllegalArgumentException("saisie du moteur : version " + version + " non prise en charge");
        }
        try
        {
            List<EnginePrHistory.Change> changes = new ArrayList<EnginePrHistory.Change>();
            for (JsonElement e : o.getAsJsonArray("changements"))
            {
                JsonObject c = e.getAsJsonObject();
                changes.add(new EnginePrHistory.Change(c.get("rm").getAsInt(), number(c.get("ancien")), number(c.get("nouveau")), null));
            }
            List<String> prHistory = new ArrayList<String>();
            for (JsonElement e : o.getAsJsonArray("historique_pr"))
            {
                String line = e.getAsString();
                JsonObject ev = EngineJson.parseStrictObject(line.trim());
                if (!line.endsWith("\n") || !"manuel".equals(EngineJson.stringOrNull(ev, "origine")))
                {
                    throw new IllegalArgumentException("ligne de trace inattendue");
                }
                prHistory.add(line);
            }
            if (changes.isEmpty() || prHistory.size() != changes.size())
            {
                throw new IllegalArgumentException("saisie du moteur : trace incomplète");
            }
            List<String> warnings = new ArrayList<String>();
            for (JsonElement e : o.getAsJsonArray("avertissements"))
            {
                warnings.add(e.getAsString());
            }
            return new EnginePrEntry(o.get("exercice").getAsString(), changes, o.get("donnees_apres").getAsString(),
                    prHistory, warnings);
        }
        catch (NullPointerException | IllegalStateException | ClassCastException | UnsupportedOperationException e)
        {
            throw new IllegalArgumentException("saisie du moteur illisible (" + e + ")");
        }
    }

    private static Double number(JsonElement e)
    {
        return e == null || e.isJsonNull() ? null : e.getAsDouble();
    }

    // « RM 5 » ou « 30 s » (exercice tenu).
    public static String rmLabel(int rm, boolean hold)
    {
        return hold ? rm + " s" : "RM " + rm;
    }

    // Texte de la confirmation : chaque case qui change, puis les avertissements du moteur.
    public String confirmationText(boolean hold)
    {
        StringBuilder s = new StringBuilder(exercise).append('\n');
        for (EnginePrHistory.Change c : changes)
        {
            s.append("\n").append(rmLabel(c.rm, hold)).append(" : ").append(value(c.before)).append(" → ").append(value(c.after));
        }
        if (changes.size() > 1)
        {
            s.append("\n\nUn PR vaut aussi pour moins de ").append(hold ? "secondes" : "reps").append(" : les cases plus basses montent avec lui.");
        }
        for (String w : warnings)
        {
            s.append("\n\n⚠ ").append(w);
        }
        return s.append("\n\nAnnulable ensuite dans Réglages > Moteur > Historique des PR.").toString();
    }

    private static String value(Double v)
    {
        return v == null ? "vide" : EngineSettings.kg(v);
    }

    // Contenu du moteur apres la saisie : donnees remplacees, trace completee.
    public EngineContent apply(EngineContent before)
    {
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>(before.texts());
        files.put(EngineContent.DATA, dataAfter);
        StringBuilder trace = new StringBuilder(before.text(EngineContent.PR_HISTORY));
        for (String line : prHistory)
        {
            trace.append(line);
        }
        files.put(EngineContent.PR_HISTORY, trace.toString());
        return EngineContent.of(files);
    }
}
