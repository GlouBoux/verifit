package com.example.verifit;

import android.content.Context;

/**
 * Duree reglee du minuteur de repos (secondes), lue hors de l'ecran d'exercice : sert aux
 * adaptateurs de series pour reconnaitre une pause ("pause ~10:00" au lieu de
 * "repos ~10:00", SetRest.isPause, 09/12/2026).
 *
 * Meme fichier et meme cle que AddExerciseActivity.readRestSeconds() (petit fichier
 * "rest_timer", cle "seconds", 180 s par defaut, retour UAT du 30/09/2026). La reprise de
 * l'ancienne cle reste faite par AddExerciseActivity ; tant qu'elle n'a pas eu lieu, ce
 * lecteur rend la duree par defaut.
 */
public final class RestTimerDuration
{
    public static final String PREFS = "rest_timer";
    public static final String SECONDS_KEY = "seconds";
    public static final int DEFAULT_SECONDS = 180;

    private RestTimerDuration() {}

    public static int seconds(Context context)
    {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(SECONDS_KEY, DEFAULT_SECONDS);
    }
}
