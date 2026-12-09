# Export Coaching (`fitengine_coaching_latest.json`)

Export JSON de l'app vers le pipeline Coaching du PC (lu par `fitengine_export_reader.py`, dépôt Coaching). Écrit dans `Documents/FitEngine/` (Syncthing vers `fitengine_sync/` du PC) à l'arrêt du chrono de séance, puis réécrit si une séance terminée est corrigée (`CoachingReexportTracker`).

Code : `CoachingExport` (racine), `CoachingExportDay` (jour), `CoachingExportSet` (série), construits par `DataStorage.buildCoachingExportJson()`. Tests : `CoachingExportTest`, `CoachingExportRestTest`, `CoachingExportTimeTest`.

## Règles du contrat

- `schemaVersion` vaut 1. Il ne monte que pour un changement non rétrocompatible ; ajouter un champ optionnel ne le justifie pas.
- Un champ optionnel inconnu est **absent** du JSON (Gson n'écrit pas les `null`), jamais `null`, `""` ni `0`.
- Aucun champ existant n'est renommé ni change de sens. Un lecteur doit ignorer les clés qu'il ne connaît pas.

## Structure

```json
{
  "schemaVersion": 1,
  "exportedAt": "2026-12-08T22:01:40",
  "days": [
    {
      "date": "2026-12-08",
      "sessionStartedAt": "2026-12-08T21:05:02+01:00",
      "sets": [
        {
          "date": "2026-12-08", "exercise": "Squat", "category": "Legs",
          "weight": 100.0, "reps": 5.0, "isCompleted": true,
          "planComment": "...", "plannedReps": 5.0, "plannedWeight": 100.0,
          "restSeconds": 245, "restExactSeconds": 180, "setSeconds": 45,
          "completedAt": "2026-12-08T21:39:16+01:00",
          "startedAt": "2026-12-08T21:38:31+01:00"
        }
      ]
    }
  ]
}
```

`exportedAt` reste au format historique, heure locale **sans** décalage.

## Champs de série

| Champ | Présence | Sens |
|---|---|---|
| `date`, `exercise`, `category`, `weight`, `reps`, `isCompleted` | toujours | série telle que saisie |
| `comment` | note perso | note libre de la série |
| `planComment` | série importée | commentaire du plan (« Échauffement », méthode, charge…) |
| `plannedReps`, `plannedWeight` | série importée | prévu au moment de l'import |
| `restSeconds` | voir ci-dessous | **écart brut entre deux coches, PAS un repos** |
| `restExactSeconds` | Start pressé | **seul repos fiable** |
| `setSeconds` | Start pressé | durée réelle de la série |
| `completedAt` | série cochée | heure de la coche (09/12/2026) |
| `startedAt` | Start pressé | heure du Start (09/12/2026) |

### `restSeconds` n'est pas un repos

`restSeconds` = coche de cette série moins coche de la dernière série cochée du jour, **tous exercices confondus**. Il contient donc : le repos, plus la durée d'exécution de la série, plus le 2e côté en unilatéral, plus tout temps mort (réglage de machine, téléphone, discussion). Un `restSeconds` de 600 avec un minuteur réglé sur 180 s ne veut **pas** dire 10 min de repos. Absent pour la 1re série de chaque exercice, pour une série non cochée, et au-delà de 30 min (`SetRest.MAX_REST_SECONDS`).

Le seul repos fiable est `restExactSeconds` = Start de cette série moins coche de la dernière série cochée du jour. Présent seulement si Start a été pressé, si ce début est exploitable (au plus 10 min avant la coche, `SetRest.MAX_SET_SECONDS`) et jamais pour la 1re série d'un exercice. `setSeconds` = coche moins Start, mêmes conditions sauf la 1re série.

L'estimation affichée dans l'app (« repos ~7:30 », écart moins reps × 4 s) n'est pas exportée. Depuis le 09/12/2026, l'app affiche « pause » au lieu de « repos » quand le repos dépasse 2 fois la durée du minuteur (`SetRest.PAUSE_FACTOR`) ; ce classement n'est pas exporté non plus (le PC peut le refaire à partir des heures).

### Horodatages (`completedAt`, `startedAt`, `sessionStartedAt`)

Ajoutés le 09/12/2026 pour que le PC reconstruise la chronologie de la séance.

- Format : ISO 8601 à la seconde (millisecondes tronquées), avec le décalage du fuseau du téléphone **à cet instant** : `+01:00` en hiver, `+02:00` en été, `+00:00` (jamais `Z`) en UTC. Lisible tel quel par `datetime.fromisoformat()`. Autour du changement d'heure d'automne, deux heures locales identiques se distinguent par leur décalage.
- `completedAt` : heure de la coche « série faite » (`WorkoutSet.timestamp`), pour toute série cochée, **échauffements compris**. Absent si la série n'est pas cochée (même si elle porte un vieil horodatage d'avant le 16/10/2026) ou si l'heure est inconnue (import CSV, données anciennes).
- `startedAt` : heure du Start (`WorkoutSet.startTimestamp`), seulement si le début a été marqué. Valeur **brute** : exportée même si l'app juge le début périmé (pas de `setSeconds`) ou si la série n'est pas encore cochée.
- `sessionStartedAt` (niveau du jour) : démarrage du chrono de séance (`WorkoutDay.SessionStartTimestamp`). Depuis le 09/12/2026, le chrono ne démarre qu'à la 1re série cochée du jour (Auto Start actif) ou au bouton Start du dialogue Workout Time ; l'import de séance n'y touche plus. Stop puis Resume (pause) ne le change pas : c'est le début de la séance, pas de sa dernière reprise. Absent si le chrono n'a jamais démarré, a été annulé (Cancel Timer) ou pour un jour antérieur au chrono. Attention : un jour importé avant le 09/12/2026 peut encore porter l'heure de l'import (parfois avant l'arrivée en salle).

Reconstruire les temps d'une série *n* (précédente cochée = *p*) : repos réel = `startedAt(n) − completedAt(p)` (= `restExactSeconds`), exécution = `completedAt(n) − startedAt(n)` (= `setSeconds`). Sans Start, seul l'écart `completedAt(n) − completedAt(p)` est connu, et il mélange repos, exécution et temps morts.
