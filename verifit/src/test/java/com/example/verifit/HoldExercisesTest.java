package com.example.verifit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class HoldExercisesTest
{
    private static JsonObject data(String json)
    {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    @Test
    public void garderSeulementLesMaintiens_nomEtNomApp()
    {
        Set<String> names = HoldExercises.fromData(data("{\"exercices\": ["
                + "{\"nom\": \"Plank\", \"nom_app\": \"Plank FP\", \"is_hold\": true},"
                + "{\"nom\": \"Pendulum Squat\", \"nom_app\": \"Pendulum Squat\", \"is_hold\": false},"
                + "{\"nom\": \"L-Sit\", \"nom_app\": null, \"is_hold\": true}"
                + "]}"));

        assertEquals(new HashSet<String>(Arrays.asList("Plank", "Plank FP", "L-Sit")), names);
    }

    @Test
    public void donneesAbsentesOuMalFormees_ensembleVide()
    {
        assertTrue(HoldExercises.fromData(null).isEmpty());
        assertTrue(HoldExercises.fromData(data("{}")).isEmpty());
        assertTrue(HoldExercises.fromData(data("{\"exercices\": 3}")).isEmpty());
        assertTrue(HoldExercises.fromData(data("{\"exercices\": [1, {\"nom\": \"X\", \"is_hold\": \"oui\"}]}")).isEmpty());
    }
}
