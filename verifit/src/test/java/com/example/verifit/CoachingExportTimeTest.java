package com.example.verifit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.verifit.model.WorkoutDay;
import com.example.verifit.model.WorkoutSet;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.TimeZone;

// Horodatages de l'export Coaching (09/12/2026) : completedAt / startedAt par serie,
// sessionStartedAt par jour. ISO 8601 a la seconde avec le decalage local, champs absents
// quand inconnus, contrat existant inchange. Fuseau toujours passe explicitement : le
// resultat ne depend pas du fuseau de la machine qui lance les tests.
public class CoachingExportTimeTest
{
    private static final TimeZone PARIS = TimeZone.getTimeZone("Europe/Paris");
    private static final String DATE = "2026-12-08";

    private static long utc(String instant)
    {
        return Instant.parse(instant).toEpochMilli();
    }

    // Serie cochee a l'instant donne (null = jamais cochee).
    private static WorkoutSet set(String exercise, Long completedMillis)
    {
        WorkoutSet s = new WorkoutSet(DATE, exercise, "Legs", 5.0, 100.0);
        if (completedMillis != null)
        {
            s.markCompleted(true, completedMillis);
        }
        return s;
    }

    private static JsonArray setsOf(WorkoutSet... sets)
    {
        CoachingExportDay day = CoachingExportDay.fromWorkoutSets(DATE, Arrays.asList(sets), null, PARIS);
        return dayJson(day).getAsJsonArray("sets");
    }

    private static JsonObject dayJson(CoachingExportDay day)
    {
        return JsonParser.parseString(new Gson().toJson(day)).getAsJsonObject();
    }

    // ---- Format ----

    @Test
    public void formatIsoAvecDecalage_hiver()
    {
        // Exemple de Romain : coche a 21:39:16 heure de Paris le 08/12/2026.
        assertEquals("2026-12-08T21:39:16+01:00",
                CoachingExportSet.isoLocal(utc("2026-12-08T20:39:16Z"), PARIS));
    }

    @Test
    public void formatIso_millisecondesTronquees()
    {
        assertEquals("2026-12-08T21:39:16+01:00",
                CoachingExportSet.isoLocal(utc("2026-12-08T20:39:16.987Z"), PARIS));
    }

    @Test
    public void formatIso_utcEcritPlusZeroEtDecalageNegatif()
    {
        assertEquals("2026-12-08T20:39:16+00:00",
                CoachingExportSet.isoLocal(utc("2026-12-08T20:39:16Z"), TimeZone.getTimeZone("UTC")));
        assertEquals("2026-12-08T15:39:16-05:00",
                CoachingExportSet.isoLocal(utc("2026-12-08T20:39:16Z"), TimeZone.getTimeZone("America/New_York")));
        // Decalage non entier en heures.
        assertEquals("2026-12-09T02:09:16+05:30",
                CoachingExportSet.isoLocal(utc("2026-12-08T20:39:16Z"), TimeZone.getTimeZone("Asia/Kolkata")));
    }

    @Test
    public void changementHeure_printemps()
    {
        // 29/03/2026 : 02:00 CET devient 03:00 CEST. Une seconde d'ecart, une heure sur
        // l'horloge, et le decalage suit l'instant.
        assertEquals("2026-03-29T01:59:59+01:00",
                CoachingExportSet.isoLocal(utc("2026-03-29T00:59:59Z"), PARIS));
        assertEquals("2026-03-29T03:00:00+02:00",
                CoachingExportSet.isoLocal(utc("2026-03-29T01:00:00Z"), PARIS));
    }

    @Test
    public void changementHeure_automne_heureDoubleLeveeParLeDecalage()
    {
        // 25/10/2026 : 03:00 CEST redevient 02:00 CET. 02:30 existe deux fois ; seul le
        // decalage distingue les deux instants, separes d'une heure.
        assertEquals("2026-10-25T02:30:00+02:00",
                CoachingExportSet.isoLocal(utc("2026-10-25T00:30:00Z"), PARIS));
        assertEquals("2026-10-25T02:30:00+01:00",
                CoachingExportSet.isoLocal(utc("2026-10-25T01:30:00Z"), PARIS));
    }

    @Test
    public void seanceAChevalSurLeChangementDHeure_coches()
    {
        // Deux series cochees a 1 h 10 d'ecart reel, de part et d'autre du passage a
        // l'heure d'hiver : chacune porte son propre decalage.
        JsonArray sets = setsOf(
                set("Squat", utc("2026-10-25T00:50:00Z")),
                set("Squat", utc("2026-10-25T02:00:00Z")));
        assertEquals("2026-10-25T02:50:00+02:00", sets.get(0).getAsJsonObject().get("completedAt").getAsString());
        assertEquals("2026-10-25T03:00:00+01:00", sets.get(1).getAsJsonObject().get("completedAt").getAsString());
    }

    // ---- completedAt ----

    @Test
    public void serieCocheeAvecCompletedAt_nonCocheeSans()
    {
        JsonArray sets = setsOf(set("Squat", utc("2026-12-08T20:39:16Z")), set("Squat", null));

        assertEquals("2026-12-08T21:39:16+01:00", sets.get(0).getAsJsonObject().get("completedAt").getAsString());
        assertFalse(sets.get(1).getAsJsonObject().has("completedAt"));
    }

    @Test
    public void serieHorodateeMaisDecochee_sansCompletedAt()
    {
        // Ancien horodatage pose par Save/Update avant le 16/10/2026, case jamais
        // cochee : meme regle que le repos (SetRest), pas de completedAt.
        WorkoutSet s = set("Squat", null);
        s.setTimestamp(utc("2026-12-08T20:39:16Z"));
        assertFalse(setsOf(s).get(0).getAsJsonObject().has("completedAt"));
    }

    @Test
    public void echauffementCocheInclus()
    {
        WorkoutSet warmup = set("Squat", utc("2026-12-08T20:30:00Z"));
        warmup.setPlanComment("Échauffement");
        WorkoutSet work = set("Squat", utc("2026-12-08T20:35:00Z"));
        JsonArray sets = setsOf(warmup, work);

        JsonObject w = sets.get(0).getAsJsonObject();
        assertEquals("Échauffement", w.get("planComment").getAsString());
        assertEquals("2026-12-08T21:30:00+01:00", w.get("completedAt").getAsString());
        assertEquals("2026-12-08T21:35:00+01:00", sets.get(1).getAsJsonObject().get("completedAt").getAsString());
    }

    // ---- startedAt ----

    @Test
    public void startedAtAbsentSansStart()
    {
        JsonObject s = setsOf(set("Squat", utc("2026-12-08T20:39:16Z"))).get(0).getAsJsonObject();
        assertFalse(s.has("startedAt"));
    }

    @Test
    public void startedAtPresentAvecStart()
    {
        WorkoutSet s = new WorkoutSet(DATE, "Squat", "Legs", 5.0, 100.0);
        s.markStarted(utc("2026-12-08T20:38:31Z"));
        s.markCompleted(true, utc("2026-12-08T20:39:16Z"));
        JsonObject j = setsOf(s).get(0).getAsJsonObject();

        assertEquals("2026-12-08T21:38:31+01:00", j.get("startedAt").getAsString());
        assertEquals("2026-12-08T21:39:16+01:00", j.get("completedAt").getAsString());
        assertEquals(45, j.get("setSeconds").getAsInt());
    }

    @Test
    public void startedAtBrut_memeSiPerimeOuSerieEnCours()
    {
        // Start 15 min avant la coche : l'app juge le debut perime (pas de setSeconds),
        // mais l'heure brute du Start est exportee.
        WorkoutSet stale = new WorkoutSet(DATE, "Squat", "Legs", 5.0, 100.0);
        stale.markStarted(utc("2026-12-08T20:00:00Z"));
        stale.markCompleted(true, utc("2026-12-08T20:15:00Z"));
        // Serie demarree, pas encore cochee.
        WorkoutSet running = new WorkoutSet(DATE, "Squat", "Legs", 5.0, 100.0);
        running.markStarted(utc("2026-12-08T20:20:00Z"));
        JsonArray sets = setsOf(stale, running);

        JsonObject j0 = sets.get(0).getAsJsonObject();
        assertEquals("2026-12-08T21:00:00+01:00", j0.get("startedAt").getAsString());
        assertFalse(j0.has("setSeconds"));
        JsonObject j1 = sets.get(1).getAsJsonObject();
        assertEquals("2026-12-08T21:20:00+01:00", j1.get("startedAt").getAsString());
        assertFalse(j1.has("completedAt"));
    }

    // ---- sessionStartedAt ----

    @Test
    public void sessionStartedAtDepuisLeChronoDeSeance()
    {
        WorkoutDay day = new WorkoutDay();
        day.setDate(DATE);
        day.addSet(set("Squat", utc("2026-12-08T20:39:16Z")));
        day.setSessionStartTimestamp(utc("2026-12-08T20:05:02Z"));

        JsonObject j = dayJson(CoachingExportDay.fromWorkoutDay(day, PARIS));
        assertEquals("2026-12-08T21:05:02+01:00", j.get("sessionStartedAt").getAsString());
        assertEquals(DATE, j.get("date").getAsString());
        assertEquals(1, j.getAsJsonArray("sets").size());
    }

    @Test
    public void sessionStartedAtAbsentSansChrono()
    {
        WorkoutDay day = new WorkoutDay();
        day.setDate(DATE);
        day.addSet(set("Squat", utc("2026-12-08T20:39:16Z")));

        assertFalse(dayJson(CoachingExportDay.fromWorkoutDay(day, PARIS)).has("sessionStartedAt"));
        // Ancien point d'entree : jamais de sessionStartedAt.
        assertFalse(dayJson(CoachingExportDay.fromWorkoutSets(DATE, day.getSets())).has("sessionStartedAt"));
    }

    // ---- Contrat ----

    @Test
    public void contratInchange_schemaVersionEtChampsExistants()
    {
        WorkoutDay day = new WorkoutDay();
        day.setDate(DATE);
        day.addSet(set("Squat", utc("2026-12-08T20:37:00Z")));
        day.addSet(set("Squat", utc("2026-12-08T20:39:16Z")));
        day.setSessionStartTimestamp(utc("2026-12-08T20:05:02Z"));
        CoachingExport export = new CoachingExport("2026-12-08T22:00:00");
        export.addDay(CoachingExportDay.fromWorkoutDay(day, PARIS));
        JsonObject json = JsonParser.parseString(new Gson().toJson(export)).getAsJsonObject();

        assertEquals(1, json.get("schemaVersion").getAsInt());
        assertEquals("2026-12-08T22:00:00", json.get("exportedAt").getAsString());
        JsonObject s = json.getAsJsonArray("days").get(0).getAsJsonObject()
                .getAsJsonArray("sets").get(1).getAsJsonObject();
        for (String key : new String[]{"date", "exercise", "category", "weight", "reps", "isCompleted", "restSeconds"})
        {
            assertTrue("cle manquante : " + key, s.has(key));
        }
        assertEquals(136, s.get("restSeconds").getAsInt());
        assertEquals(DATE, s.get("date").getAsString());
    }
}
