# CLAUDE.md : FitEngine (dépôt `verifit`, dossier FitNotes_Fork_Migration)

Contexte à lire en premier pour toute session Claude sur ce dossier.

L'app s'appelle **FitEngine** (ex-verifit). Le dépôt (`GlouBoux/verifit`), le module Gradle `verifit` et le package Java `com.example.verifit` gardent l'ancien nom.

**Où trouver l'état réel du travail (revu le 07/12/2026)** : ce `CLAUDE.md` pour tout ce qu'une session doit savoir avant de toucher au code, et les docs du Projet claude.ai « FitNotes_Fork » pour le détail de chaque chantier (lots du moteur : `claude/fitengine-moteur-lot-*.md`). `fitnotes-migration-plan.md` (même Projet) est l'historique détaillé des Vagues 1 à IHM (septembre 2026).

## Ce qu'est ce projet

Fork personnel (`GlouBoux/verifit`, branche active `feature/fitnotes-parity`) de **verifit**, une app Android native (Java) de suivi de musculation open-source, dont l'UI est déjà "heavily inspired by FitNotes" à la base, et non un fork du code source de FitNotes lui-même. Dépôt de base : `MakisChristou/verifit` (archivé depuis juin 2025, choisi après comparaison avec opengym/Flexify/Lotti/OpenScale/Fast N Fitness : aucun n'était aussi proche d'un journal de musculation Android natif). **Décision actée le 05/09/2026 : on reste définitivement sur ce fork perso, pas de PR vers l'amont.**

**Emplacement** : `C:\Users\Brutus\Desktop\01_Projects\FitNotes_Fork\FitNotes_Fork_Migration` (Bureau de Romain réorganisé selon la méthode PARA le 11/09/2026), imbriqué dans le dossier projet `01_Projects\FitNotes_Fork`.

## Objectif produit

Faire converger l'app vers les habitudes de suivi que Romain avait sur FitNotes (commentaire par série, historique de PR par nombre de reps précis, timer de repos fiable, etc.), plus l'intégration du générateur de séances `workout_engine.py` (projet **Coaching**, voir son propre `CLAUDE.md`).

- **Fait** : parité fonctionnelle Vagues 1 à 4 ; reskin visuel Light vers FitNotes (Vague IHM, IHM-1 à IHM-6, septembre 2026, sans tiroir de navigation latéral : un écran par exercice, choix de Romain) ; Dark mode entamé ensuite (thème `DayNight`, voir `fitnotes-migration-plan.md`) ; suppression du mode en ligne (lots B.1 et B.2, 29/09/2026).
- **Chantier actuel** : le moteur Coaching embarqué dans l'app (Chaquopy), lots M0 à M7. Au 14/12/2026 : M5 validé en double et clos (trois séances comparées du 04/12 au 11/12, aucun écart de calcul), lot M6a (actions du moteur en séance) commencé sur 🧪 TEST (M6a.0 opération commune, M6a.1 « Proposer un autre RM » codé et essayé sur 🧪 TEST le 17/12/2026, reste l'usage en séance réelle). Détail et statut : docs `claude/fitengine-moteur-lot-*.md` du Projet, et la section « Moteur dans l'app » plus bas.

## Stack

- Java, Android natif, GPL-3.0, minSdk 24 / target 31 (minSdk relevé de 16 à 24 au lot M0.4, 15/11/2026, pour Chaquopy), Gradle 7.4.2 (AGP), module principal `verifit`.
- Bibliothèques : MPAndroidChart (graphiques), Gson (JSON), Chaquopy (Python embarqué, exécute le dossier `moteur/` du dépôt Coaching).
- Plus de mode en ligne : le backend `verifit_rs` (lot B.1) puis WebDAV et Sardine (lot B.2) ont été retirés du code le 29/09/2026. `VerifitApplication` purge seulement les anciennes préférences qu'ils avaient laissées.

## Documents de référence existants (ne pas dupliquer)

- Projet claude.ai « FitNotes_Fork » : `claude/fitengine-moteur-lot-*.md` (chantier actuel), le doc « FitEngine : guide utilisateur » (process d'une séance de bout en bout, voir plus bas ; `claude/fitengine-cycle-de-vie-entrainement.md` et la page « Cycle de vie FitEngine » sont archivés depuis le 10/12/2026), `fitnotes-migration-plan.md` (historique Vagues 1 à IHM).
- `docs/fitnotes-fork-workflow.md` : **comment on travaille ensemble sur ce projet** (résumé ci-dessous), toujours valable.
- `docs/session-import-format.md` : format d'échange avec le générateur de séances Coaching.
- `docs/coaching-export-format.md` : format de l'export Coaching de l'app (`fitengine_coaching_latest.json`, lu par le PC), dont le sens exact des temps (`restSeconds` n'est pas un repos) et les horodatages `completedAt` / `startedAt` / `sessionStartedAt` (09/12/2026).
- `docs/archive/` : `fitnotes-fork-plan.md` et `fitnotes-fork-todo.md`, figés au 07/09/2026 (archivés le 07/12/2026), à ne plus utiliser pour connaître l'état du projet.

`plan.md`, `todo.md`, `architecture.md`, `decisions.md` à la racine sont des résumés de vue d'ensemble **figés au 11/09/2026** : ils ne décrivent ni la suppression du mode en ligne ni le moteur embarqué.

## Workflow à respecter (résumé de docs/fitnotes-fork-workflow.md)

1. Cadrage avant de coder (comportement voulu, priorité, périmètre).
2. Claude modifie le code directement sur la machine de Romain (pont device), livre aussi un patch git pour traçabilité (jamais besoin de l'appliquer manuellement).
3. Romain relit le diff, build + teste sur un vrai téléphone via Android Studio (pas d'émulateur pour les bugs de cycle de vie).
4. Si validé, Romain committe — **Claude fournit toujours le message de commit prêt à copier-coller** (Romain trouve leur rédaction pénible).
5. Claude ne push jamais vers GitHub, ne fait jamais de changement large et difficile à vérifier sans build en un seul coup.
6. **Point de vigilance** : plusieurs dépôts ouverts en parallèle (verifit + Coaching) → toujours vérifier sur quel dépôt on committe avant de coller un message préparé (incident déjà survenu le 05/09/2026, rattrapé par `git commit --amend`).
7. **Point de vigilance** : plusieurs sessions Claude peuvent travailler sur ce même dossier à des moments différents. Toujours relire ce `CLAUDE.md` et le doc du lot en cours (Projet claude.ai) avant de se fier à un autre fichier, et les tenir à jour tous les deux (voir « Mise à jour automatique de la documentation »).

## Mise à jour automatique de la documentation (obligatoire, demande de Romain du 07/12/2026)

Toute session qui change le comportement de l'app, un écran, un format, le build ou la façon de travailler met à jour la documentation concernée **dans la même session, sans attendre qu'on le lui demande**. Un lot n'est pas terminé tant que la doc qui le décrit est fausse.

- **Ce qui déclenche une mise à jour** : une fonctionnalité ou un écran ajouté, retiré ou modifié, un parcours utilisateur qui change (par exemple quand et où le bilan s'ouvre), un format d'échange avec le PC (export, import de séance, données du moteur, fixtures JUnit), le build (JDK, variantes, indicateurs `BuildConfig`), le workflow de test ou de validation (🧪 TEST puis 🟢 TOUS LES JOURS), un nom de dossier ou d'app. Pas pour une correction interne sans effet visible.
- **Où écrire** :
  - ce `CLAUDE.md` : tout ce qu'une session suivante doit savoir avant de toucher au code (section du lot concerné, Build, Limite connue) ;
  - `docs/session-import-format.md` si le format d'import change (et `docs/SYNC_FITNOTES_APP.md` côté Coaching) ;
  - `README.md` et `README.en.md` si une fonctionnalité visible par l'utilisateur change ;
  - `plan.md`, `todo.md`, `decisions.md`, `architecture.md` pour la vue d'ensemble ;
  - le doc du lot dans le Projet claude.ai « FitNotes_Fork » (`claude/fitengine-moteur-lot-*.md`...) : statut, décisions, écart avec ce qui était prévu ;
  - **le guide utilisateur** (demande de Romain du 10/12/2026) : doc « FitEngine : guide utilisateur » (https://claude.ai/artifact/HgwvBnznvWHz87jrhbUEuM, outil Claude Docs). Il décrit chaque process tel que Romain le vit (séance de bout en bout, écrans du moteur, cas particuliers, copies automatiques), avec des captures de 🧪 TEST quand c'est utile (prises par adb). Toute fonction ou étape visible qui change le met à jour dans la même session ; une fonction encore sur 🧪 TEST reste dans sa section « Bientôt » jusqu'à son passage sur 🟢 TOUS LES JOURS. Il remplace le doc « routine de séance pendant la validation en double (M5) », archivé le 10/12/2026.
- **Documents qui décrivent le process** (cycle de vie de l'entraînement, workflow, artefacts du Projet claude.ai, skills) : si le changement modifie le process qu'ils décrivent, les mettre à jour aussi (pour une skill : proposer la modification à Romain).
- **Doc devenue fausse ou périmée** : la corriger ou la marquer clairement comme archive, jamais la laisser contredire le code (les notes « non mis à jour depuis le… » ne suffisent pas).
- **En fin de réponse**, lister les docs mises à jour (ou écrire « aucune doc à mettre à jour » et pourquoi) ; elles entrent dans le message de commit proposé.

## Report vers ou depuis Coaching (obligatoire, demande de Romain du 07/12/2026)

Le moteur de l'app vit dans le dépôt Coaching (`C:\Users\Brutus\Desktop\01_Projects\Coaching`, dossier `moteur/`), et le PC garde ses propres scripts (`scripts/`). Les deux dépôts doivent rester d'accord. Le `CLAUDE.md` de Coaching impose déjà à ses sessions de dire, à chaque changement, s'il faut le reporter ici. Dans l'autre sens, toute session de ce dépôt dit **en fin de réponse, sans attendre qu'on le lui demande** :

- si elle a besoin d'un changement de règle de calcul : il se fait dans `moteur/` du dépôt Coaching (jamais une copie ou une réécriture en Java), avec ses tests Python et la doc de Coaching (`docs/RULES.md` §9) ;
- si elle change un format d'échange avec le PC (export de l'app, import de séance, données du moteur, journaux) : proposer d'adapter les lecteurs du PC (`scripts/` de Coaching) et `docs/SYNC_FITNOTES_APP.md` ;
- si elle reproduit dans l'app une fonction qui existe sur le PC (ou l'inverse) : le noter des deux côtés, pour que la prochaine modification de l'une propose de reporter l'autre ;
- sinon : « rien à reporter dans Coaching ».

Au 07/12/2026, l'analyse de fin de cycle (`scripts/analyse_cycle.py` de Coaching) n'a **pas** d'équivalent dans l'app ; seuls `README.md` et `README.en.md` la décrivent.

## Dossiers à connecter à une session Claude (15/10/2026)

Le transfert de fichiers vers la machine de Romain ne descend qu'à 7 niveaux sous un
dossier connecté : depuis `FitNotes_Fork`, ni `verifit\src\main\java\com\example\verifit\ui`
ni les tests ne sont accessibles. Demander à Romain de connecter ces 3 dossiers
(« Add folder » dans Claude Desktop) au début de la session :

- `C:\Users\Brutus\Desktop\01_Projects\FitNotes_Fork` (docs, README, ce fichier) ;
- `C:\Users\Brutus\Desktop\01_Projects\FitNotes_Fork\FitNotes_Fork_Migration\verifit\src`
  (code, ressources ET tests, tous à 7 niveaux au plus) ;
- `C:\Users\Brutus\Desktop\01_Projects\Coaching` (générateur, `SYNC_FITNOTES_APP.md`).

## Deux apps sur le téléphone de Romain : toujours dire laquelle (demande de Romain, 18/11/2026)

Les deux apps se ressemblent presque entièrement, seul le nom change. Toute instruction donnée à Romain qui concerne le téléphone commence par une étiquette, à chaque fois, sans exception :

- 🟢 **TOUS LES JOURS** : « FitEngine », vraies séances, lue par la sync du PC. Build `debug`, applicationId `com.whatever.verifit`, dossier `Documents/FitEngine`.
- 🧪 **TEST** : « FitEngine Test », essais seulement. Build `dev`, applicationId `com.whatever.verifit.dev`, dossier `Documents/FitEngine_dev`.

Un nouveau lot s'essaie d'abord dans 🧪 TEST ; 🟢 TOUS LES JOURS n'est mis à jour qu'après validation, backup complet fait par Romain et copie de l'APK installé dans `FitNotes_Fork\sauvegarde_apk\` (point de retour).

## Moteur dans l'app : fin de séance (lot M5b, depuis le 21/11/2026)

- Le bilan de fin de séance appelle `moteur_app.fin_de_seance` (dépôt Coaching, `moteur/`) par `PythonEngine.endOfSession` ; le texte rendu est lu par `EngineEndOfSession` (classe pure, JUnit). Rien n'est écrit au calcul : PR, journal et plans ne changent qu'au « Valider » du bilan.
- Les données moteur doivent porter `rm_max` (champ facultatif de la version 1, ajouté par le PC le 21/11/2026) : `EngineContent.hasRmMax()`, sinon le bilan demande de refaire l'import.
- Fixture JUnit `src/test/resources/moteur/bilan_synthetique.json` : sortie réelle de Python sur un cas synthétique. Un test du dépôt Coaching (`test_fin_de_seance_app.TestContratApp`) vérifie qu'elle est à jour ; régénérer avec `python scripts\test_fin_de_seance_app.py --fixture-app` (dans Coaching) après un changement voulu du format.
- Développé en parallèle de la validation de M4, sur 🧪 TEST ; M4 validé le 04/12/2026, validation en double de M5b lancée le même jour sur 🟢 TOUS LES JOURS (APK d'avant : `sauvegarde_apk\fitengine-avant-M5b-double.apk`).
- **Indicateur `BuildConfig.ENGINE_END_OF_SESSION`** (`build.gradle`) : vrai pour `debug` (🟢 TOUS LES JOURS) et `dev` depuis le 04/12/2026 (début de la validation en double de M5b, M4 validé), faux pour `release` (non utilisé). Le bilan (bandeau « Bilan à valider », Réglages > Moteur > « Bilan de fin de séance »), l'historique des PR et le suivi des plans n'existent que là où il est vrai.
- **Bilan après la review (lot M5b.5, 07/12/2026, version simple voulue par Romain)** : l'arrêt du chrono ne propose plus le bilan (un bilan validé avant la review peut poser un PR qu'une série corrigée ne justifie plus, et un bilan ne fait jamais baisser un PR). Il marque seulement le jour (`PendingBilan`, préférence `bilan_a_valider`, hors des fichiers du moteur donc gardée par l'import du PC) : bandeau « Bilan à valider » sur ce jour dans l'onglet Workout (`item_view_pager.xml`, `ViewPagerWorkoutDayAdapter`), qui ouvre le bilan. « Valider », ou « OK » quand il n'y a rien de nouveau, efface toutes les marques (le bilan porte sur tout le carnet) ; « Plus tard » les laisse. « Générer une séance » rappelle un bilan en attente (« Ouvrir le bilan », « Générer quand même »). Une validation trop tôt se rattrape par l'Historique des PR (annulation M5b.3).
- **Copies « après » (lot M5b.5)** : `BackupManager.snapshotAfter` après chaque écriture du moteur réussie (`apres_bilan`, `apres_annulation_pr`, `apres_import_moteur`), envoyées au PC par Syncthing pour comparer sans adb ; rotation portée à 25 copies.
- Écran : `ui/EndOfSessionFlow` (calcul hors du fil principal, « Valider » / « Plus tard »), texte : `EngineEndOfSessionView` (pur). **Rendu (16/12/2026, retour Romain : bilan peu lisible à côté de la sync du PC)** : proche du `.bat`, en chasse fixe 13 sp dans une fenêtre plein écran ; une ligne courte par RM (`RM  8 : 85   → 90 kg`, colonnes alignées), la série qui justifie écrite une seule fois par exercice (« d'après 90 × 8 le 20/11 ») au lieu d'être répétée sur chaque RM de la cascade, `*` pour une case vide remplie par les RM au-dessus ; suivi des plans avec l'exercice en titre et une ligne par série (`S1 ✓ 31 kg × 7, filet (tenu 6)`, `S3 ✗ 23,5 kg × 15, tenu 10`, `S3 · … pas tenté`), séries hors plan sous « Hors plan ». JUnit `EngineEndOfSessionViewTest` (dont aucune ligne de plus de 42 caractères sur la fixture). Au « Valider » : export reconstruit et comparé (séance modifiée : bilan recalculé), copie automatique `avant_bilan` (arrêt si impossible), données du moteur relues et comparées, `EngineEndOfSession.apply`, puis `EngineRepository.rewrite`.
- **`historique_pr.jsonl`** (trace des PR de l'app, `EngineContent.PR_HISTORY`) : journal propre à l'app, jamais fourni par le PC (`EngineContent.IMPORTED_FILES`) ; l'import le garde (`EngineImport.contentKeeping`) et y ajoute une ligne « import » par valeur de PR qu'il change (`EnginePrHistory.importLines`) ; suivi par le renommage ; écrit en premier (`EngineContent.WRITE_ORDER` : trace, journal, données, plans). Toutes ses lignes sont au format `json.dumps` de Python (le renommage cherche `"exercice": "…"`) : les lignes faites en Java (import) imitent ce format.
- **Historique des PR et annulation (lot M5b.3)** : Réglages > Moteur > « Historique des PR » (`ui/PrHistoryActivity`, visible avec l'indicateur) ; textes et lecture : `EnginePrHistory` (pur). « Annuler ces PR » (PR d'un exercice écrits par un même bilan) : calcul par `moteur_app.annuler_pr` (`PythonEngine.cancelPr`), confirmation, copie `avant_annulation_pr`, données relues et comparées, `EnginePrHistory.apply`, `EngineRepository.rewrite`. Fixture JUnit `moteur/annulation_synthetique.json` (même régénération que la fixture du bilan).
- **Suivi des plans (lot M5b.4)** : Réglages > Moteur > « Suivi des plans » (`ui/PlanTrackingActivity`, visible avec l'indicateur), équivalent de l'onglet `Suivi_PR` du PC. Calcul par `moteur_app.suivi` (`PythonEngine.planTracking`) avec les PR enregistrés de l'app, texte `EnginePlanTracking` (pur). Le calcul n'écrit rien. Fixture JUnit `moteur/suivi_synthetique.json` (même régénération).
- **Retrait d'un plan en attente (retour Romain 10/12/2026)** : bouton « Retirer un plan en attente… » en haut de « Suivi des plans », seule écriture de cet écran. Cas d'origine : une séance générée sur le mauvais cycle restait dans `plans_en_attente.json` (un plan n'en remplace un autre que s'il a le même type ET le même cycle) et aurait été comparée à chaque bilan. Motif demandé : « Erreur de génération » (retiré, rien journalisé) ou « Séance annulée » (catégorie fermée + note, ligne de `seances_annulees.jsonl` identique à celle de `generate_workout.py --annuler` du PC, exercices du plan compris). Calcul pur `PendingPlanRemoval` (JUnit `PendingPlanRemovalTest`, ligne comparée à une vraie sortie de `json.dumps`), contenu relu avant écriture comme l'annulation de PR, copies `avant_retrait_plan` / `apres_retrait_plan`. Les séries du carnet ne changent pas : supprimer la séance du jour reste « Delete Workout ».
- **Bandeau « Bilan à valider » jamais sur un jour vide (10/12/2026)** : la marque restait sur un jour vidé ou supprimé. « Delete Workout » et la suppression des derniers exercices d'un jour retirent la marque de ce jour (`PendingBilan.unmark`) ; le bandeau ne s'affiche que si le jour a des séries, et le rappel de « Générer une séance » ne compte que les jours marqués qui ont encore des séries (`PendingBilan.daysWithSets`, JUnit `keepDaysWithSets`).
- **Commentaire de séance limité à 3 lignes (10/12/2026)** : un long « Comment Workout » prenait tout l'écran du jour et empêchait d'atteindre les exercices. `tv_workout_comment` (`item_view_pager.xml`) : `maxLines=3`, points de suspension ; un appui ouvre le texte complet dans une fenêtre qui défile (`ViewPagerWorkoutDayAdapter`).
- **Fenêtre « Séance en attente » (nuage), plans déjà faits masqués (10/12/2026)** : depuis que les séances se génèrent dans l'app, le PC ne purge plus `fitengine_plans/` et la fenêtre proposait des plans déjà faits. Un plan est masqué s'il est déjà importé (registre `ImportedPlans`) ou si le carnet a déjà, à la date du plan, un jour avec séries dont une ligne du commentaire est son libellé (« Cycle B - Force ») : `PendingPlans.alreadyDone` (JUnit). Dernière ligne « Afficher aussi les N plans déjà faits… » ; tout masqué : « Aucune séance en attente » avec « Afficher quand même ». L'app ne touche toujours à aucun fichier du dossier.

## Moteur dans l'app : actions en séance (lot M6a, depuis le 10/12/2026)

Développé sur 🧪 TEST seulement ; 🟢 TOUS LES JOURS ne bouge pas tant que le lot n'est pas validé. Détail et décisions : `claude/fitengine-moteur-lot-M6.md` du Projet.

- **Opération commune « remplacer les séries prévues non cochées » (M6a.0)**, pour Next PR, remplacement d'exercice, annulation de séance et recalcul après un gros dépassement. Calcul pur `PlannedSetReplacement` (JUnit `PlannedSetReplacementTest`), application `DataStorage.applyPlannedSetReplacement`. Règles validées par Romain le 10/12/2026 :
  - séries visées : celles de l'exercice qui ont des valeurs prévues ET ne sont pas cochées ; une série cochée ou ajoutée à la main n'est jamais touchée ; une série non cochée dont les valeurs ont été tapées est remplacée (la confirmation devra le dire) ;
  - fusion position par position (échauffements, S1, S2...) : position cochée gardée, position non cochée remplacée par la nouvelle de même rang ; possible même après une série de travail cochée ;
  - le plan en attente (`plans_en_attente.json`) est réécrit avec la même fusion (`PlannedSetReplacement.planText`, `findPlan`, `withPlanContent`) : il reflète exactement les séries prévues du carnet, le bilan compare donc au bon plan. Sans plan en attente pour ce jour et cet exercice, l'action est refusée ;
  - carnet : nouvelles séries à la place de la première retirée ; un remplaçant prend la place de l'ancien exercice dans l'ordre et le superset s'il ne lui reste aucune série ; jour vidé retiré ; rien n'est sauvegardé par la méthode (l'appelant écrit d'abord les fichiers du moteur, puis le carnet, entre deux copies `avant_` / `apres_`). `DataStorage.plannedSet` est partagé avec `mergeImportedSession`.
  - Premier écran qui s'en sert : Next PR (M6a.1, ci-dessous).
- **Indicateur `BuildConfig.ENGINE_IN_SESSION`** (`build.gradle`, 17/12/2026) : vrai pour `dev` (🧪 TEST) seulement, faux pour `debug` (🟢 TOUS LES JOURS) et `release`. Les actions du moteur en séance n'apparaissent que là où il est vrai.
- **« Proposer un autre RM » (Next PR, M6a.1, 17/12/2026)** : écran d'un exercice > menu « ... » > « Proposer un autre RM » (`ui/NextPrFlow`, item `next_pr` de `add_exercise_activity_menu.xml`, caché sans l'indicateur). Choix de la série de travail prévue non cochée dont le RM est rejeté (échauffements jamais proposés, série modifiée signalée « (modifiée) »), raison libre facultative, calcul par `moteur_app.next_pr` (`PythonEngine.nextPr`, données avec l'assistance de l'app remise comme la génération, journal des séries pour la mémoire d'échec, `next_pr_rejections.jsonl` pour garder exclus les RM rejetés le même jour pour cet exercice, ce cycle et ce type), filet du mode « jour faible » comme à la génération (décision de Romain du 10/12/2026). Refus sans plan en attente du jour contenant l'exercice, ou si le moteur ne trouve plus aucun RM (rien écrit). Confirmation : RM exclus, séries avant et après, séries cochées gardées, avertissement si une série non cochée modifiée va être remplacée. Écriture : carnet vérifié inchangé, copie `avant_next_pr`, données du moteur relues et comparées, `NextPr.apply` (ligne de journal puis plan en attente réécrit par la fusion de `PlannedSetReplacement`), `EngineRepository.rewrite`, puis `DataStorage.applyPlannedSetReplacement` et sauvegarde du carnet, copie `apres_next_pr`. Classe pure `NextPr`, JUnit `NextPrTest` sur la fixture `moteur/next_pr_synthetique.json` (régénération côté Coaching : `python scripts\test_next_pr_app.py --fixture-app`). Après le remplacement, l'écran sort du mode édition (`cancelEditSet`) avant de rafraîchir la liste : sinon les champs gardaient les valeurs de l'ancienne série sélectionnée et « Update » les aurait réécrites (défaut trouvé à l'essai du 17/12/2026). Essayé sur 🧪 TEST le 17/12/2026 (4 rejets successifs sur Shoulder Press TG Widest, Cycle B Force) : RM exclus cumulés, série cochée gardée, plan en attente et journal conformes au carnet, résultats identiques au même calcul sur le PC.
- **Import des données du moteur : plans de l'app gardés (M6a.0, incident du 10/12/2026)**. L'import remplaçait `plans_en_attente.json` sans un mot : un plan généré dans l'app après le dernier import disparaissait et l'ancien plan du PC revenait. `EngineImport.droppedPlans` liste les plans de l'app absents du fichier ; la confirmation les affiche (« ATTENTION, plan(s) en attente de l'app absent(s) de ce fichier ») avec « Garder » (défaut, choix de Romain), « Retirer » (comportement d'avant) et « Annuler » (libellés courts : trois boutons longs étaient empilés par Android et sortaient de l'écran, essai du 10/12/2026). Garder (`EngineImport.withAppPlans`) remet les plans de l'app plus récents que le plan du PC du même type et du même cycle, par la règle de `EngineSession.withPendingPlan` ; le total des plans suit, `verify` reste exact. JUnit `EngineImportPlansTest`. Pendant la validation en double, un plan gardé de cette façon n'existe pas sur le PC (il ne le comparera pas).

## Limite connue

Une session Claude sans shell sur le PC ne peut ni builder ni tester. Depuis le lot M3 (17/11/2026), une session avec shell sur le PC (Desktop Commander) builde, lance les tests JUnit et installe par adb (voir Build ci-dessous) ; l'essai à l'écran reste à Romain (téléphone verrouillé).

## Build

```
scripts\build_and_log.bat   # build assembleDebug --info, écrit build_log.txt à la racine (stdout+stderr)
```

**JDK (constat du 18/11/2026)** : le JDK livré avec Android Studio (`jbr`) est passé en version 25, trop récente pour le plugin Android 7.4.2 : la compilation passe mais D8 plante au dexage (`NullPointerException` sur `AddExerciseWorkoutSetAdapter$1.class`). Le JDK 11 installé (AdoptOpenJDK 11.0.11) ne lit pas la clé de signature debug. Celui qui marche : `C:\Users\Brutus\.jdks\jbr-17.0.14`. En ligne de commande (session Claude avec shell sur le PC) :

```
$env:JAVA_HOME="C:\Users\Brutus\.jdks\jbr-17.0.14"; .\gradlew.bat --stop; .\gradlew.bat :verifit:testDebugUnitTest :verifit:assembleDev
```

Dans Android Studio : Settings > Build, Execution, Deployment > Build Tools > Gradle > Gradle JDK = jbr-17.

`./gradlew build` (tâche générique) échoue systématiquement sur `:verifit:processDebugAndroidTestManifest` (espresso-core 3.2.0 trop ancien pour l'API 31) — sans rapport avec les changements du fork, ne bloque ni le bouton Run d'Android Studio ni `assembleDebug`.
