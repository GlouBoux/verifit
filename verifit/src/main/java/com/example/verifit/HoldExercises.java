package com.example.verifit;

import android.content.Context;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Noms des exercices en MAINTIEN (is_hold des donnees du moteur), pour l'estimation de la
 * duree d'une serie dans le repos affiche (SetRest, retour Romain 02/12/2026) : un
 * maintien de 30 s dure 30 s, pas 30 x 4 s.
 *
 * Lu depuis EngineRepository (charge une fois par process) ; garde le resultat tant que
 * le contenu du moteur ne change pas. Sans donnees moteur (vide, bloquees, illisibles) :
 * ensemble vide, tous les exercices sont alors estimes en repetitions. Les noms ajoutes
 * sont "nom" et "nom_app" (le nom de l'exercice dans l'app).
 */
public final class HoldExercises
{
    private static EngineContent cachedFor;
    private static Set<String> cached = Collections.emptySet();

    private HoldExercises() {}

    public static synchronized Set<String> names(Context context)
    {
        try
        {
            EngineStorage.Loaded loaded = EngineRepository.get(context);
            if (loaded == null || loaded.status != EngineStorage.Status.OK || loaded.content == null)
            {
                return Collections.emptySet();
            }
            if (loaded.content != cachedFor)
            {
                cached = fromData(loaded.content.data());
                cachedFor = loaded.content;
            }
            return cached;
        }
        catch (RuntimeException e)
        {
            return Collections.emptySet();
        }
    }

    // Logique pure (testee en JUnit) : exercices dont is_hold vaut vrai.
    static Set<String> fromData(JsonObject data)
    {
        Set<String> names = new HashSet<String>();
        JsonElement exercices = data == null ? null : data.get("exercices");
        if (exercices == null || !exercices.isJsonArray())
        {
            return names;
        }
        for (JsonElement element : (JsonArray) exercices)
        {
            if (!element.isJsonObject())
            {
                continue;
            }
            JsonObject ex = element.getAsJsonObject();
            JsonElement hold = ex.get("is_hold");
            if (hold == null || !hold.isJsonPrimitive() || !hold.getAsJsonPrimitive().isBoolean() || !hold.getAsBoolean())
            {
                continue;
            }
            addName(names, ex.get("nom"));
            addName(names, ex.get("nom_app"));
        }
        return Collections.unmodifiableSet(names);
    }

    private static void addName(Set<String> names, JsonElement value)
    {
        if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString())
        {
            String name = value.getAsString().trim();
            if (!name.isEmpty())
            {
                names.add(name);
            }
        }
    }
}
