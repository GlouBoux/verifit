package com.example.verifit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Textes de l'ecran de bilan de fin de seance (lot M5b.2, 21/11/2026) : PR proposes avec la
 * serie qui les justifie, objectifs du ou des plans compares, echecs, series hors plan, ce qui
 * sera ecrit au « Valider ». Classe pure (testee en JUnit), sans Android.
 */
public final class EngineEndOfSessionView
{
    private static final Pattern PLAN_LABEL =
            Pattern.compile("^Seance_(Force|Volume)_Cycle([A-Za-z0-9]+)_(\\d{4})-(\\d{2})-(\\d{2})_.*$");

    private EngineEndOfSessionView() {}

    // Poids a la francaise : « 52,5 kg », « 60 kg ».
    public static String kg(double value)
    {
        long rounded = Math.round(value);
        String text = Math.abs(value - rounded) < 1e-9
                ? String.valueOf(rounded)
                : String.format(Locale.FRANCE, "%.2f", value).replaceAll("0+$", "").replaceAll(",$", "");
        return text + " kg";
    }

    // « 2026-11-20 » -> « 20/11 », ou « 03/01/2026 » si l'annee n'est pas celle du bilan
    // (une serie ancienne du carnet peut justifier un PR : retour Romain du 21/11/2026).
    static String shortDate(String isoDate, String currentYear)
    {
        if (isoDate == null || isoDate.length() < 10)
        {
            return isoDate == null ? "?" : isoDate;
        }
        String day = isoDate.substring(8, 10) + "/" + isoDate.substring(5, 7);
        return isoDate.startsWith(currentYear) ? day : day + "/" + isoDate.substring(0, 4);
    }

    // « Seance_Force_CycleA_2026-11-19_10-00-00 » -> « Force, cycle A (plan du 19/11) ».
    public static String planTitle(String label)
    {
        Matcher m = PLAN_LABEL.matcher(label == null ? "" : label);
        if (!m.matches())
        {
            return label;
        }
        return m.group(1) + ", cycle " + m.group(2) + " (plan du " + m.group(5) + "/" + m.group(4) + ")";
    }

    public static String title(EngineEndOfSession.Result r)
    {
        return r.hasChanges() ? "Bilan de fin de séance" : "Bilan : rien de nouveau";
    }

    // timestamp : horodatage du bilan (« 2026-11-21T15:08:11 »), dont l'annee sert a dater
    // les series qui justifient les PR.
    public static String text(EngineEndOfSession.Result r, String timestamp)
    {
        StringBuilder s = new StringBuilder();
        prs(s, r, timestamp == null || timestamp.length() < 4 ? "" : timestamp.substring(0, 4));
        tracking(s, r);
        footer(s, r);
        return s.toString().trim();
    }

    // Format proche de la sync du PC (2_Sync_FitEngine.bat), affiche en police a chasse fixe
    // (retour Romain du 16/12/2026 : bilan peu lisible). Une ligne courte par RM, colonnes
    // alignees ; la serie qui justifie les PR n'est ecrite qu'une fois par exercice (« d'apres »),
    // au lieu d'etre repetee sur chaque RM de la cascade, ce qui faisait passer les lignes a la
    // ligne sur le telephone.
    private static void prs(StringBuilder s, EngineEndOfSession.Result r, String currentYear)
    {
        if (r.prs.isEmpty())
        {
            s.append("Aucun nouveau PR.\n\n");
            return;
        }
        s.append("NOUVEAUX PR (").append(r.prCount()).append(" RM, ")
                .append(r.prs.size()).append(r.prs.size() > 1 ? " exercices" : " exercice").append(")\n");
        // Une ligne vide avant chaque exercice (retour Romain du 10/12/2026).
        for (EngineEndOfSession.ExercisePr p : r.prs)
        {
            s.append('\n').append(p.exercise).append('\n');
            int rmWidth = 1;
            int beforeWidth = 1;
            for (EngineEndOfSession.Change c : p.changes)
            {
                rmWidth = Math.max(rmWidth, String.valueOf(c.rm).length());
                beforeWidth = Math.max(beforeWidth, before(c).length());
            }
            boolean filledFromAbove = false;
            Set<String> sources = new LinkedHashSet<>();
            for (EngineEndOfSession.Change c : p.changes)
            {
                s.append("  RM ").append(padLeft(String.valueOf(c.rm), rmWidth)).append(" : ")
                        .append(padRight(before(c), beforeWidth)).append(" → ").append(kg(c.after));
                if (c.justification == null)
                {
                    s.append(" *");
                    filledFromAbove = true;
                }
                else
                {
                    sources.add(kg(c.justification.weight).replace(" kg", "") + " × " + c.justification.reps
                            + " le " + shortDate(c.justification.date, currentYear));
                }
                s.append('\n');
            }
            for (String source : sources)
            {
                s.append("  d'après ").append(source).append('\n');
            }
            if (filledFromAbove)
            {
                s.append("  * case vide remplie par les RM au-dessus\n");
            }
        }
        s.append('\n');
    }

    private static String before(EngineEndOfSession.Change c)
    {
        return c.before == null ? "vide" : kg(c.before).replace(" kg", "");
    }

    static String padLeft(String text, int width)
    {
        StringBuilder b = new StringBuilder();
        for (int i = text.length(); i < width; i++)
        {
            b.append(' ');
        }
        return b.append(text).toString();
    }

    static String padRight(String text, int width)
    {
        StringBuilder b = new StringBuilder(text);
        while (b.length() < width)
        {
            b.append(' ');
        }
        return b.toString();
    }

    private static void tracking(StringBuilder s, EngineEndOfSession.Result r)
    {
        String status = r.summaryStatus();
        if ("no_plan".equals(status))
        {
            s.append("Aucun plan en attente : seuls les PR sont vérifiés.\n\n");
            return;
        }
        if ("error".equals(status))
        {
            s.append("⚠ Suivi impossible : ").append(r.summaryError()).append("\n\n");
            return;
        }
        for (EngineEndOfSession.PlanReport plan : r.plans)
        {
            s.append(planTitle(plan.label).toUpperCase(Locale.FRANCE)).append('\n');
            int done = 0;
            int filet = 0;
            for (JsonObject row : plan.rows)
            {
                if ("battu".equals(str(row, "statut")))
                {
                    done++;
                    if (bool(row, "battu_par_filet"))
                    {
                        filet++;
                    }
                }
            }
            s.append("Objectifs atteints : ").append(done).append('/').append(plan.rows.size());
            if (filet > 0)
            {
                s.append(" (dont ").append(filet).append(" par le filet)");
            }
            s.append(plan.complete ? ", plan terminé" : "").append('\n');
            // Le nom de l'exercice en titre, une fois, puis une ligne courte par serie (16/12/2026) ;
            // une ligne vide a chaque changement d'exercice et avant les series hors plan (10/12/2026).
            String previous = null;
            for (JsonObject row : plan.rows)
            {
                String exercise = str(row, "exercice");
                if (!exercise.equals(previous))
                {
                    s.append('\n').append(exercise).append('\n');
                    previous = exercise;
                }
                s.append("  ").append(rowLine(row)).append('\n');
            }
            if (!plan.unplanned.isEmpty())
            {
                s.append("\nHors plan\n");
            }
            for (JsonObject hp : plan.unplanned)
            {
                s.append("  ").append(unplannedLine(hp)).append('\n');
            }
            for (String w : plan.warnings)
            {
                s.append("  ⚠ ").append(w).append('\n');
            }
            for (String w : plan.unplannedWarnings)
            {
                s.append("  ⚠ ").append(w).append('\n');
            }
            s.append('\n');
        }
    }

    // Sous le titre de l'exercice (16/12/2026) : « S1 ✓ 90 kg × 8 », « S2 ✗ 80 kg × 10, tenu 7 »,
    // « S1 ✓ 31 kg × 7, filet (tenu 6) », « S3 · 60 kg × 15, pas tenté ». Une serie tentee et
    // ratee est un echec meme sans PR a ce RM (statut « aucune_donnee » avec tentative_reps).
    static String rowLine(JsonObject row)
    {
        String unit = "sec".equals(str(row, "unite")) ? " s" : "";
        String target = kg(num(row, "charge_prevue")) + " × " + row.get("rm").getAsInt() + unit;
        String serie = str(row, "serie");
        String statut = str(row, "statut");
        JsonElement attempt = row.get("tentative_reps");
        boolean tried = attempt != null && !attempt.isJsonNull();
        if ("battu".equals(statut))
        {
            return serie + " ✓ " + target + (bool(row, "battu_par_filet") && tried ? ", filet (tenu " + attempt.getAsInt() + ")" : "");
        }
        if ("sautee".equals(statut))
        {
            return serie + " ↷ " + target + ", sautée (" + PlannedSetSkip.label(str(row, "sautee")) + ")";
        }
        if (tried)
        {
            return serie + " ✗ " + target + ", tenu " + attempt.getAsInt() + unit;
        }
        if ("aucune_donnee".equals(statut))
        {
            return serie + " · " + target + ", pas tenté (aucun PR)";
        }
        return serie + " · " + target + ", pas tenté";
    }

    // Sous « Hors plan » : « + Squat 60 kg × 15, record ».
    static String unplannedLine(JsonObject row)
    {
        String unit = "sec".equals(str(row, "unite")) ? " s" : "";
        String statut = str(row, "statut");
        String verdict = "battu".equals(statut) ? "record" : "echec".equals(statut) ? "échec" : "sans record";
        return "+ " + str(row, "exercice") + " " + kg(num(row, "charge_prevue")) + " × "
                + row.get("tentative_reps").getAsInt() + unit + ", " + verdict;
    }

    private static void footer(StringBuilder s, EngineEndOfSession.Result r)
    {
        if (!r.hasChanges())
        {
            s.append("Rien de nouveau à enregistrer");
            s.append(r.alreadyWritten > 0 ? " : ce bilan a déjà été validé." : ".");
            return;
        }
        s.append("AU « VALIDER »\n");
        if (!r.prs.isEmpty())
        {
            s.append("  ").append(r.prCount()).append(" PR écrits (historique des PR)\n");
        }
        s.append("  ").append(r.journal.size()).append(" ligne(s) au journal des séries");
        if (r.alreadyWritten > 0)
        {
            s.append("\n  (").append(r.alreadyWritten).append(" déjà écrite(s), ignorée(s))");
        }
        s.append('\n');
        List<String> removed = r.plansToRemove;
        if (!removed.isEmpty())
        {
            s.append("  Plan(s) qui sortent de l'attente :");
            for (String name : removed)
            {
                String label = name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
                s.append("\n  ").append(planTitle(label)).append(r.superseded.contains(name) ? ", remplacé" : ", terminé");
            }
            s.append('\n');
        }
        s.append("  Copie automatique avant écriture.\n  Rien n'est écrit si tu fermes.");
    }

    private static String str(JsonObject o, String key)
    {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString();
    }

    private static double num(JsonObject o, String key)
    {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? 0 : e.getAsDouble();
    }

    private static boolean bool(JsonObject o, String key)
    {
        JsonElement e = o.get(key);
        return e != null && !e.isJsonNull() && e.getAsBoolean();
    }
}
