package com.example.verifit;

import com.example.verifit.model.WorkoutSet;

import android.content.Context;

/**
 * Demarrage automatique du minuteur de repos a la COCHE d'une serie de travail (decision
 * de Romain du 09/12/2026 : "c'est pas cense m'ajouter une contrainte").
 *
 * Avant, l'Auto Start du minuteur ne se declenchait qu'a l'ajout d'une serie (Save). Or
 * Romain importe ses seances : il ne fait jamais Save, il coche. Le minuteur ne partait
 * donc jamais tout seul. Desormais :
 * - cocher une serie de TRAVAIL lance (ou relance) le minuteur avec la duree reglee ;
 * - cocher un echauffement ne le lance pas (FailedRmCalculator.isWarmup : commentaire du
 *   plan ou note commencant par "Echauffement") ;
 * - decocher ne fait rien ;
 * - seulement si la serie est du jour (corriger une ancienne seance ne lance rien, meme
 *   regle que le chrono de seance, WorkoutDay.startSessionOnFirstLog()) ;
 * - Save ne lance plus le minuteur (une serie ajoutee n'est pas encore faite).
 * Le reglage "Auto Start" de la boite de dialogue Timer reste l'interrupteur, actif par
 * defaut depuis le 09/12/2026 (un choix deja enregistre est respecte).
 *
 * shouldStartOnCheck est pure (testee par RestTimerAutoStartTest) ; isEnabled lit le
 * reglage.
 */
public final class RestTimerAutoStart
{
    // Memes SharedPreferences et meme cle que depuis le 07/09/2026.
    public static final String PREF_KEY = "rest_timer_auto_start";
    public static final boolean DEFAULT_ENABLED = true;

    private RestTimerAutoStart() {}

    // Vrai si cocher (completed = true) cette serie doit lancer le minuteur de repos.
    // today : jour local "AAAA-MM-JJ" (WorkoutDay.dateKey).
    public static boolean shouldStartOnCheck(WorkoutSet set, boolean completed, String today)
    {
        return completed
                && set != null
                && today != null
                && today.equals(set.getDate())
                && !FailedRmCalculator.isWarmup(set);
    }

    public static boolean isEnabled(Context context)
    {
        return context.getSharedPreferences("shared preferences", Context.MODE_PRIVATE)
                .getBoolean(PREF_KEY, DEFAULT_ENABLED);
    }

    public static void setEnabled(Context context, boolean enabled)
    {
        context.getSharedPreferences("shared preferences", Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_KEY, enabled).apply();
    }
}
