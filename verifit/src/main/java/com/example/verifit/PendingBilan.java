package com.example.verifit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bilan de fin de seance a valider apres la review (lot M5b.5, 07/12/2026, version simple
 * choisie par Romain).
 *
 * Romain review sa seance (videos, comptage des reps) APRES l'avoir faite. Un bilan valide
 * avant la review peut poser un PR qu'une serie corrigee ne justifie plus, et un nouveau
 * bilan ne fait jamais baisser un PR. Donc : a l'arret du chrono, aucun bilan n'est
 * propose, le jour est seulement marque « bilan a valider » (bandeau dans l'onglet Workout).
 * Apres la review, un appui sur le bandeau ouvre le bilan ; « Valider » (ou « OK » quand il
 * n'y a rien de nouveau) efface toutes les marques, puisque le bilan porte sur tout le carnet.
 *
 * Marques gardees dans les preferences de l'app (jamais dans les fichiers du moteur : l'import
 * du PC ne les efface pas). Dates au format du carnet (AAAA-MM-JJ).
 */
public final class PendingBilan
{
    private static final String PREFS_NAME = "shared preferences";
    private static final String KEY = "bilan_a_valider";

    private PendingBilan() {}

    public static void mark(Context context, String day)
    {
        Set<String> days = new HashSet<String>(stored(context));
        days.add(day);
        prefs(context).edit().putStringSet(KEY, days).apply();
    }

    public static boolean isPending(Context context, String day)
    {
        return stored(context).contains(day);
    }

    // Jours en attente, du plus ancien au plus recent.
    public static List<String> days(Context context)
    {
        return sorted(stored(context));
    }

    public static void clearAll(Context context)
    {
        prefs(context).edit().remove(KEY).apply();
    }

    // « du 04/12 », « du 04/12 et du 06/12 », « du 02/12, du 04/12 et du 06/12 ».
    public static String label(Collection<String> days)
    {
        List<String> list = sorted(days);
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < list.size(); i++)
        {
            if (i > 0)
            {
                s.append(i == list.size() - 1 ? " et " : ", ");
            }
            s.append("du ").append(shortDate(list.get(i)));
        }
        return s.toString();
    }

    static List<String> sorted(Collection<String> days)
    {
        List<String> list = new ArrayList<String>(days);
        Collections.sort(list); // AAAA-MM-JJ : l'ordre alphabetique est l'ordre des dates
        return list;
    }

    // « 2026-12-04 » -> « 04/12 » ; une date d'un autre format est rendue telle quelle.
    static String shortDate(String day)
    {
        if (day != null && day.length() == 10 && day.charAt(4) == '-' && day.charAt(7) == '-')
        {
            return day.substring(8, 10) + "/" + day.substring(5, 7);
        }
        return day;
    }

    private static Set<String> stored(Context context)
    {
        // Copie : l'ensemble rendu par SharedPreferences ne doit jamais etre modifie.
        Set<String> days = prefs(context).getStringSet(KEY, null);
        return days == null ? new HashSet<String>() : new HashSet<String>(days);
    }

    private static SharedPreferences prefs(Context context)
    {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
