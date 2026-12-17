package com.example.verifit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.gson.JsonObject;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;

/** Reglages du moteur modifies dans l'app (lot M6b) : validation et contenu a ecrire. */
public class EngineSettingsTest
{
    static final String TS = "2026-12-17T16:00:00";

    static String exercise(String name, String pr)
    {
        return "{\"nom\":\"" + name + "\",\"nom_app\":\"" + name + "\",\"onglet\":\"" + name + "\",\"onglet_excel\":\"" + name
                + "\",\"is_hold\":false,\"e1rm_fenetre_reps\":null,\"charge_min_kg\":null,\"groupe_remplacement\":null,"
                + "\"charge_ref_kg\":null,\"assist_par_cote\":false,\"barre_base_kg\":null,\"rm_max\":301,\"pr\":" + pr + "}";
    }

    static EngineContent content(String trace)
    {
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>();
        for (String name : EngineContent.FILES)
        {
            files.put(name, "");
        }
        files.put(EngineContent.DATA, "{\"version\":1,\"exercices\":[" + exercise("Row", "[[3,80.0],[8,60.0]]") + ","
                + exercise("Curl", "[[10,20.0]]") + "," + exercise("Press", "[]")
                + "],\"cycles\":{\"A\":[\"Row\",\"Curl\"],\"B\":[\"Press\"]},\"disques_par_cote\":[20,10,2.5]}");
        files.put(EngineContent.PLANS, "{\"version\":1,\"plans\":[]}");
        files.put(EngineContent.PR_HISTORY, trace);
        return EngineContent.of(files);
    }

    static EngineContent content()
    {
        return content("");
    }

    private static JsonObject ex(EngineContent c, String name)
    {
        return EngineSettings.findExercise(c.data(), name);
    }

    private static void refused(String expected, Runnable action)
    {
        try
        {
            action.run();
            fail("refus attendu : " + expected);
        }
        catch (IllegalArgumentException e)
        {
            assertTrue(e.getMessage(), e.getMessage().contains(expected));
        }
    }

    // ---------------------------------------------------------------- cycles

    @Test
    public void reordonneUnCycle()
    {
        EngineContent next = EngineSettings.setCycle(content(), "A", Arrays.asList("Curl", "Row"), TS);
        assertEquals(Arrays.asList("Curl", "Row"), EngineSettings.cycle(next.data(), "A"));
        assertEquals(Collections.singletonList("Press"), EngineSettings.cycle(next.data(), "B"));
    }

    @Test
    public void creeUnCycleAvecUnExerciceInconnuDuMoteur()
    {
        EngineContent next = EngineSettings.setCycle(content(), "C", Arrays.asList("Row", "Nordic Curl"), TS);
        assertEquals(Arrays.asList("Row", "Nordic Curl"), EngineSettings.cycle(next.data(), "C"));
        JsonObject created = ex(next, "Nordic Curl");
        assertEquals(0, created.getAsJsonArray("pr").size());
        assertEquals(301, created.get("rm_max").getAsInt());
        String trace = next.text(EngineContent.PR_HISTORY);
        assertTrue(trace, trace.contains("\"cible\": \"exercice\", \"exercice\": \"Nordic Curl\", \"champs\": [\"*\"]"));
        assertTrue(trace, trace.contains("\"cible\": \"cycle\", \"cycle\": \"C\""));
    }

    @Test
    public void neModifiePasLeContenuRecu()
    {
        EngineContent before = content();
        String data = before.text(EngineContent.DATA);
        EngineSettings.setCycle(before, "C", Arrays.asList("Nordic Curl"), TS);
        assertEquals(data, before.text(EngineContent.DATA));
    }

    @Test
    public void refusDeCycle()
    {
        refused("au moins un exercice", () -> EngineSettings.setCycle(content(), "A", Collections.<String>emptyList(), TS));
        refused("deux fois", () -> EngineSettings.setCycle(content(), "A", Arrays.asList("Row", "Row"), TS));
        refused("n'a pas changé", () -> EngineSettings.setCycle(content(), "A", Arrays.asList("Row", "Curl"), TS));
    }

    @Test
    public void nomDeCycle()
    {
        JsonObject data = content().data();
        assertEquals("C", EngineSettings.newCycleKey(data, " c "));
        assertEquals("E2", EngineSettings.newCycleKey(data, "e2"));
        refused("existe déjà", () -> EngineSettings.newCycleKey(data, "a"));
        refused("lettres et de chiffres", () -> EngineSettings.newCycleKey(data, "jambes !"));
        refused("lettres et de chiffres", () -> EngineSettings.newCycleKey(data, ""));
        refused("lettres et de chiffres", () -> EngineSettings.newCycleKey(data, "cycle"));
    }

    @Test
    public void supprimeUnCycleSaufLeDernier()
    {
        EngineContent next = EngineSettings.deleteCycle(content(), "B", TS);
        assertFalse(next.data().getAsJsonObject("cycles").has("B"));
        assertEquals(3, next.count(EngineContent.DATA));
        refused("dernier cycle", () -> EngineSettings.deleteCycle(next, "A", TS));
        refused("n'existe pas", () -> EngineSettings.deleteCycle(content(), "Z", TS));
    }

    // ---------------------------------------------------------------- reglages d'un exercice

    @Test
    public void enregistreLesReglages()
    {
        EngineContent next = EngineSettings.setExercise(content(), "Row",
                new EngineSettings.Form(false, 3, 12.5, " Tirages ", 20.0), TS);
        JsonObject row = ex(next, "Row");
        assertEquals(3, row.get("e1rm_fenetre_reps").getAsInt());
        assertEquals(12.5, row.get("charge_min_kg").getAsDouble(), 0);
        assertEquals("Tirages", row.get("groupe_remplacement").getAsString());
        assertEquals(20.0, row.get("barre_base_kg").getAsDouble(), 0);
        assertEquals(2, row.getAsJsonArray("pr").size());
    }

    @Test
    public void laTraceNeCiteQueLesChampsChanges()
    {
        EngineContent next = EngineSettings.setExercise(content(), "Row",
                new EngineSettings.Form(false, null, 12.5, null, null), TS);
        assertEquals("{\"timestamp\": \"" + TS + "\", \"origine\": \"reglage\", \"cible\": \"exercice\", \"exercice\": \"Row\", "
                + "\"champs\": [\"charge_min_kg\"]}\n", next.text(EngineContent.PR_HISTORY));
    }

    @Test
    public void unChampVideRedevientNull()
    {
        EngineContent set = EngineSettings.setExercise(content(), "Row", new EngineSettings.Form(false, 3, null, null, null), TS);
        EngineContent cleared = EngineSettings.setExercise(set, "Row", new EngineSettings.Form(false, null, null, "  ", null), TS);
        assertTrue(ex(cleared, "Row").get("e1rm_fenetre_reps").isJsonNull());
        assertTrue(ex(cleared, "Row").get("groupe_remplacement").isJsonNull());
    }

    @Test
    public void holdVerrouilleDesQuIlYADesPr()
    {
        refused("déjà des PR", () -> EngineSettings.setExercise(content(), "Row", new EngineSettings.Form(true, null, null, null, null), TS));
        EngineContent next = EngineSettings.setExercise(content(), "Press", new EngineSettings.Form(true, null, null, null, null), TS);
        assertTrue(ex(next, "Press").get("is_hold").getAsBoolean());
    }

    @Test
    public void ajouteUnExerciceDeLApp()
    {
        EngineContent next = EngineSettings.setExercise(content(), "L-sit", new EngineSettings.Form(true, null, null, null, null), TS);
        assertEquals(4, next.count(EngineContent.DATA));
        assertTrue(ex(next, "L-sit").get("is_hold").getAsBoolean());
        assertTrue(next.text(EngineContent.PR_HISTORY).contains("\"champs\": [\"*\"]"));
    }

    @Test
    public void refusDeReglages()
    {
        refused("Rien à enregistrer", () -> EngineSettings.setExercise(content(), "Row", new EngineSettings.Form(false, null, null, null, null), TS));
        refused("Fenêtre e1RM", () -> EngineSettings.setExercise(content(), "Row", new EngineSettings.Form(false, 0, null, null, null), TS));
        refused("Charge mini", () -> EngineSettings.setExercise(content(), "Row", new EngineSettings.Form(false, null, 0.0, null, null), TS));
        refused("Charge mini", () -> EngineSettings.setExercise(content(), "Row", new EngineSettings.Form(false, null, 3000.0, null, null), TS));
        refused("Barre", () -> EngineSettings.setExercise(content(), "Row", new EngineSettings.Form(false, null, null, null, 500.0), TS));
    }

    @Test
    public void lectureDesNombres()
    {
        assertEquals(12.5, EngineSettings.parseKg(" 12,5 ", "x"), 0);
        assertEquals(12.5, EngineSettings.parseKg("12.5", "x"), 0);
        assertNull(EngineSettings.parseKg("  ", "x"));
        refused("n'est pas un nombre", () -> EngineSettings.parseKg("1,2,5", "x"));
        refused("n'est pas un nombre", () -> EngineSettings.parseKg("NaN", "x"));
        assertEquals(Integer.valueOf(5), EngineSettings.parseInt("5", "x"));
        assertNull(EngineSettings.parseInt("", "x"));
        refused("nombre entier", () -> EngineSettings.parseInt("5,5", "x"));
        assertEquals("12,5 kg", EngineSettings.kg(12.5));
        assertEquals("80 kg", EngineSettings.kg(80.0));
        assertEquals("0,25 kg", EngineSettings.kg(0.25));
    }

    // ---------------------------------------------------------------- groupes

    @Test
    public void creeRenommeEtSupprimeUnGroupe()
    {
        EngineContent created = EngineSettings.setGroup(content(), null, "Tirages", Arrays.asList("Row", "Curl"), TS);
        assertEquals(Arrays.asList("Row", "Curl"), EngineSettings.groups(created.data()).get("Tirages"));
        EngineContent renamed = EngineSettings.setGroup(created, "Tirages", "Dos", Arrays.asList("Row"), TS);
        assertEquals(Collections.singleton("Dos"), EngineSettings.groups(renamed.data()).keySet());
        assertTrue(ex(renamed, "Curl").get("groupe_remplacement").isJsonNull());
        EngineContent deleted = EngineSettings.setGroup(renamed, "Dos", "Dos", Collections.<String>emptyList(), TS);
        assertTrue(EngineSettings.groups(deleted.data()).isEmpty());
    }

    @Test
    public void unExerciceCocheChangeDeGroupe()
    {
        EngineContent one = EngineSettings.setGroup(content(), null, "Tirages", Arrays.asList("Row", "Curl"), TS);
        EngineContent two = EngineSettings.setGroup(one, null, "Bras", Arrays.asList("Curl"), TS);
        assertEquals(Collections.singletonList("Row"), EngineSettings.groups(two.data()).get("Tirages"));
        assertEquals(Collections.singletonList("Curl"), EngineSettings.groups(two.data()).get("Bras"));
    }

    @Test
    public void refusDeGroupe()
    {
        EngineContent one = EngineSettings.setGroup(content(), null, "Tirages", Arrays.asList("Row"), TS);
        refused("existe déjà", () -> EngineSettings.setGroup(one, null, "Tirages", Arrays.asList("Curl"), TS));
        refused("Donne un nom", () -> EngineSettings.setGroup(one, null, "  ", Arrays.asList("Curl"), TS));
        refused("Coche au moins", () -> EngineSettings.setGroup(one, null, "Bras", Collections.<String>emptyList(), TS));
        refused("n'a pas changé", () -> EngineSettings.setGroup(one, "Tirages", "Tirages", Arrays.asList("Row"), TS));
    }

    // ---------------------------------------------------------------- disques

    @Test
    public void enregistreLesDisquesDuPlusLourdAuPlusLeger()
    {
        EngineContent next = EngineSettings.setPlates(content(), Arrays.asList(2.5, 15.0, 2.5, 0.25), TS);
        assertEquals(Arrays.asList(15.0, 2.5, 2.5, 0.25), EngineSettings.plates(next.data()));
        assertTrue(next.text(EngineContent.PR_HISTORY).contains("\"cible\": \"disques\""));
    }

    @Test
    public void inventaireVidePermis()
    {
        EngineContent next = EngineSettings.setPlates(content(), Collections.<Double>emptyList(), TS);
        assertTrue(EngineSettings.plates(next.data()).isEmpty());
    }

    @Test
    public void refusDeDisques()
    {
        refused("0,25", () -> EngineSettings.setPlates(content(), Arrays.asList(1.1), TS));
        refused("0,25", () -> EngineSettings.setPlates(content(), Arrays.asList(0.0), TS));
        refused("0,25", () -> EngineSettings.setPlates(content(), Arrays.asList(150.0), TS));
        refused("n'ont pas changé", () -> EngineSettings.setPlates(content(), Arrays.asList(2.5, 20.0, 10.0), TS));
    }

    @Test
    public void exercicesSansPr()
    {
        assertEquals(Arrays.asList("Press", "Inconnu"), EngineSettings.withoutPr(content().data(), Arrays.asList("Row", "Press", "Inconnu")));
    }
}
