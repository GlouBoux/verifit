package com.example.verifit;

import static com.example.verifit.EngineSettingsTest.TS;
import static com.example.verifit.EngineSettingsTest.content;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;

/** Modifications de l'app gardees ou non a l'import du PC (lot M6b). */
public class EngineAppChangesTest
{
    private static JsonObject merged(EngineAppChanges.Plan plan)
    {
        return JsonParser.parseString(plan.mergedData).getAsJsonObject();
    }

    private static String manual(String id, int rm)
    {
        return "{\"timestamp\": \"" + id + "\", \"bilan\": \"" + id + "\", \"origine\": \"manuel\", \"exercice\": \"Row\", \"rm\": " + rm
                + ", \"ancien_kg\": 80.0, \"nouveau_kg\": 85.0, \"saisi\": true}\n";
    }

    // Contenu de l'app : celui du PC avec le RM 3 de Row a `kg` et la trace donnee.
    private static EngineContent withRm3(double kg, String trace)
    {
        EngineContent base = content(trace);
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>(base.texts());
        files.put(EngineContent.DATA, base.text(EngineContent.DATA).replace("[3,80.0]", "[3," + kg + "]"));
        return EngineContent.of(files);
    }

    @Test
    public void rienDeToucheRienAProposer()
    {
        assertTrue(EngineAppChanges.plan(content(), content()).isEmpty());
    }

    @Test
    public void unPrChangeParLeBilanNEstPasProtege()
    {
        String bilan = "{\"timestamp\": \"" + TS + "\", \"bilan\": \"" + TS + "\", \"origine\": \"bilan\", \"exercice\": \"Row\", \"rm\": 3}\n";
        assertTrue(EngineAppChanges.plan(withRm3(85.0, bilan), content()).isEmpty());
    }

    @Test
    public void prSaisiALaMainGarde()
    {
        EngineAppChanges.Plan plan = EngineAppChanges.plan(withRm3(85.0, manual(TS, 3)), content());
        assertEquals(Collections.singletonList("Row, RM 3 : 85 kg (PC : 80 kg)"), plan.items);
        assertEquals(85.0, EngineSettings.findExercise(merged(plan), "Row").getAsJsonArray("pr").get(0).getAsJsonArray().get(1).getAsDouble(), 0);
    }

    @Test
    public void prAjouteALaMainInsereDansLOrdre()
    {
        EngineContent base = content(manual(TS, 5));
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>(base.texts());
        files.put(EngineContent.DATA, base.text(EngineContent.DATA).replace("[3,80.0]", "[3,80.0],[5,70.0]"));
        EngineAppChanges.Plan plan = EngineAppChanges.plan(EngineContent.of(files), content());
        assertEquals(Collections.singletonList("Row, RM 5 : 70 kg (PC : vide)"), plan.items);
        assertEquals("[[3,80.0],[5,70.0],[8,60.0]]", EngineSettings.findExercise(merged(plan), "Row").getAsJsonArray("pr").toString());
    }

    @Test
    public void prVideALaMainReste()
    {
        EngineContent base = content(manual(TS, 8));
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>(base.texts());
        files.put(EngineContent.DATA, base.text(EngineContent.DATA).replace("[[3,80.0],[8,60.0]]", "[[3,80.0]]"));
        EngineAppChanges.Plan plan = EngineAppChanges.plan(EngineContent.of(files), content());
        assertEquals(Collections.singletonList("Row, RM 8 : vide (PC : 60 kg)"), plan.items);
        assertEquals(1, EngineSettings.findExercise(merged(plan), "Row").getAsJsonArray("pr").size());
    }

    @Test
    public void saisieAnnuleePlusProposee()
    {
        String cancel = "{\"timestamp\": \"2026-12-17T17:00:00\", \"bilan\": \"2026-12-17T17:00:00\", \"origine\": \"annulation\", "
                + "\"annule\": \"" + TS + "\", \"exercice\": \"Row\", \"rm\": 3}\n";
        assertTrue(EngineAppChanges.plan(withRm3(85.0, manual(TS, 3) + cancel), content()).isEmpty());
    }

    @Test
    public void memeValeurSurLePcRienAProposer()
    {
        assertTrue(EngineAppChanges.plan(withRm3(85.0, manual(TS, 3)), withRm3(85.0, "")).isEmpty());
    }

    @Test
    public void cycleModifieGarde()
    {
        EngineContent app = EngineSettings.setCycle(content(), "A", Arrays.asList("Curl"), TS);
        EngineAppChanges.Plan plan = EngineAppChanges.plan(app, content());
        assertEquals(Collections.singletonList("Cycle A : composition de l'app (1 exercices, 2 sur le PC)"), plan.items);
        assertEquals(Collections.singletonList("Curl"), EngineSettings.cycle(merged(plan), "A"));
    }

    @Test
    public void cycleCreeAvecSonExercice()
    {
        EngineContent app = EngineSettings.setCycle(content(), "C", Arrays.asList("Nordic Curl"), TS);
        EngineAppChanges.Plan plan = EngineAppChanges.plan(app, content());
        assertTrue(plan.items.toString(), plan.items.contains("Nordic Curl : exercice ajouté dans l'app"));
        assertTrue(plan.items.toString(), plan.items.contains("Cycle C : créé dans l'app"));
        assertEquals(4, merged(plan).getAsJsonArray("exercices").size());
    }

    @Test
    public void cycleSupprimeResteSupprime()
    {
        EngineAppChanges.Plan plan = EngineAppChanges.plan(EngineSettings.deleteCycle(content(), "B", TS), content());
        assertEquals(Collections.singletonList("Cycle B : supprimé dans l'app"), plan.items);
        assertTrue(!merged(plan).getAsJsonObject("cycles").has("B"));
    }

    @Test
    public void seulLeReglageToucheEstGarde()
    {
        EngineContent app = EngineSettings.setExercise(content(), "Row", new EngineSettings.Form(false, null, 12.5, null, null), TS);
        // Le PC a, lui, change la fenetre e1RM : elle doit venir du PC.
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>(content().texts());
        files.put(EngineContent.DATA, content().text(EngineContent.DATA).replaceFirst("\"e1rm_fenetre_reps\":null", "\"e1rm_fenetre_reps\":3"));
        EngineAppChanges.Plan plan = EngineAppChanges.plan(app, EngineContent.of(files));
        assertEquals(Collections.singletonList("Row : charge mini 12,5 kg (PC : aucun)"), plan.items);
        JsonObject row = EngineSettings.findExercise(merged(plan), "Row");
        assertEquals(12.5, row.get("charge_min_kg").getAsDouble(), 0);
        assertEquals(3, row.get("e1rm_fenetre_reps").getAsInt());
    }

    @Test
    public void disquesGardes()
    {
        EngineContent app = EngineSettings.setPlates(content(), Arrays.asList(15.0), TS);
        EngineAppChanges.Plan plan = EngineAppChanges.plan(app, content());
        assertEquals(Collections.singletonList("Disques : inventaire de l'app"), plan.items);
        assertEquals(Collections.singletonList(15.0), EngineSettings.plates(merged(plan)));
    }

    @Test
    public void retirerFaitOublierCeQuiPrecede()
    {
        EngineContent app = EngineSettings.setPlates(content(), Arrays.asList(15.0), TS);
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>(app.texts());
        files.put(EngineContent.PR_HISTORY, app.text(EngineContent.PR_HISTORY) + EngineAppChanges.dropLine("2026-12-18T09:00:00"));
        assertTrue(EngineAppChanges.plan(EngineContent.of(files), content()).isEmpty());
    }

    @Test
    public void leResumeDitLesDeuxIssues()
    {
        String s = EngineAppChanges.summary(EngineAppChanges.plan(withRm3(85.0, manual(TS, 3)), content()));
        assertTrue(s, s.contains("• Row, RM 3 : 85 kg (PC : 80 kg)"));
        assertTrue(s, s.contains("Garder :") && s.contains("Retirer :"));
    }
}
