# FitEngine

*[English version](README.en.md)*

Un système personnel de programmation de musculation : il calcule chaque séance à partir de mon historique de records, me la sert sur le téléphone en salle, et récupère ce que j'ai réellement fait pour calculer la suivante.

## En bref

- **Deux briques** : un moteur de calcul en Python (dépôt `Coaching`) et une app Android en Java (ce dépôt, fork de [verifit](https://github.com/MakisChristou/verifit)).
- **Une boucle fermée** : plan prévu, séance réalisée, écart mesuré, séance suivante ajustée.
- **Une migration en cours** : le moteur, qui tournait sur PC, est désormais embarqué tel quel dans l'app (Python dans Android via Chaquopy), pour que l'app devienne autonome sans réécrire une ligne de l'algorithme.
- **Qualité** : 563 tests Python, 44 classes de tests JUnit, et des tests de non-régression sur des séances et une synchronisation réelles rejouées à l'identique.
- **Méthode** : construit en binôme avec Claude, par lots courts et testables, avec un `CLAUDE.md` et un journal de décisions par dépôt.

## Le problème

Je m'entraîne en cherchant des records sur des nombres de répétitions précis (le meilleur poids à 3 reps, à 8 reps, à 12 reps...) et sur des maintiens isométriques (le meilleur poids tenu 15 s, 40 s...). Avant ce projet :

- l'historique vivait dans un classeur Excel d'une soixantaine d'onglets, un par exercice ;
- choisir les charges de chaque série demandait de croiser à la main records, fatigue et écarts entre séries ;
- le journal de séance était une app fermée (FitNotes), dont on ne pouvait pas faire évoluer le comportement.

Je voulais que la séance arrive toute calculée sur le téléphone, et que ce qui a été fait revienne tout seul dans l'historique pour calculer la suivante.

## Vue d'ensemble

### Version 1 : le moteur sur PC, l'app en salle

```mermaid
flowchart LR
    X[(Tableaux de PR<br/>Excel)] --> E[Moteur<br/>calcul de la séance]
    E --> J[Séance JSON]
    J -->|Syncthing| A[App FitEngine<br/>exécution en salle]
    A -->|export JSON<br/>Syncthing| S[Sync PC]
    S -->|candidat puis promotion| X
    S --> H[(Journaux<br/>append-only)]
    H -->|mémoire d'échec| E
```

Cette boucle tourne au quotidien depuis septembre 2026. Elle a un défaut : elle dépend du PC (générer avant la séance, synchroniser après).

### Version 2 (en cours) : le moteur dans l'app

```mermaid
flowchart LR
    D[(Données moteur<br/>JSON, dans l'app)] --> P[Moteur Python<br/>embarqué Chaquopy]
    P -->|Générer une séance| A[App FitEngine]
    A -->|fin de séance| P
    P -->|nouveaux PR, suivi,<br/>lignes de journal| A
    A -->|Valider : seule l'app écrit| D
```

Le même code Python tourne sur le PC et dans l'app. Le PC ne sert plus qu'aux tests pendant la transition, et à exporter une fois l'historique existant vers l'app.

## Le moteur

### Principes

- **Garantie « PR rentable ».** Toute série conservée propose une charge strictement supérieure au record historique sur le nombre de répétitions visé. Si aucune option ne le permet, la série est supprimée plutôt que remplie avec du volume inutile.
- **Deux familles d'exercices.** En répétitions, le « RM » est un nombre de reps ; en maintien (hold), c'est une durée en secondes. Le même algorithme s'applique aux deux, avec une seule convention de conversion (1 répétition équivaut à 3 secondes de maintien), d'où dérivent tous les seuils.

### Le calcul, étape par étape

1. **Capacité estimée.** Pour les répétitions, un e1RM (1RM estimé) est extrapolé depuis l'historique avec la courbe de Wathan : `W(RM) = e1RM × (48,8 + 53,8 × e^(−0,075 × RM)) / 100`. Pour les maintiens, la relation charge/durée est estimée par régression linéaire sur l'historique propre à l'exercice.
2. **Choix des cibles.** Les nombres de reps des trois séries ne sont pas fixes. Une recherche combinatoire, bornée par une fenêtre propre au mode de séance (Force : 1 à 10 reps ; Volume : 7 à 15), retient le triplet qui maximise d'abord le nombre de cibles jamais tentées, puis la marge de progression, en imposant un écart minimal entre séries.
3. **Ancrage de la première série.** S1 fixe la capacité du jour (`max(W(RM₁), record + 0,5 kg)`) et n'est jamais modifiée par les séries suivantes.
4. **Fatigue.** S2 et S3 sont dérivées de S1 avec des facteurs de fatigue intra-exercice (0,96 puis 0,93, plus un facteur supplémentaire quand S1 est très lourde).
5. **Écart minimal.** Deux séries consécutives sont séparées d'au moins `max(2,5 kg, 7,5 %)`, arrondi au demi-kilo inférieur.
6. **Pivot ou suppression.** Si une série plafonnée ne bat plus le record, le moteur cherche une cible plus haute dans la fenêtre, sinon il supprime la série.

### Ce qui a été ajouté à l'usage

- **Filet de sécurité.** Pour chaque série, le moteur calcule combien de reps on peut rater tout en restant au-dessus d'un record (ex. « filet 2 reps »). Depuis le 25/09/2026, la sélection favorise les cibles qui ont un filet. Cette décision s'appuie sur une simulation à partir de la variabilité réelle mesurée dans mon historique : de 9,8 à 11,3 records par exercice et par cycle, pour un coût d'environ 1 % sur le gain cumulé.
- **Mémoire d'échec.** Une série ratée n'est plus reproposée à l'identique : la charge suivante est plafonnée à un palier entre le record et la charge ratée, y compris sur un nombre de reps qui n'a pas encore de record.
- **Rejet d'une cible et remplacement d'exercice à la volée**, avec journalisation, quand une proposition ne convient pas en séance.
- **Séries hors plan** ajoutées à la main en séance : journalisées, et un échec y alimente aussi la mémoire d'échec.
- **Chargement de la barre** : pour les exercices à la barre, le moteur indique les disques à mettre de chaque côté, selon l'inventaire réel de la salle.
- **Analyse de fin de cycle** : taux de réussite par groupe avec intervalles de Wilson à 90 %, et une règle de preuve explicite (intervalles disjoints, au moins 20 tentatives par groupe) avant de conclure qu'un réglage marche mieux qu'un autre.

La spécification complète, avec son journal de décisions, est dans `docs/RULES.md` (dépôt `Coaching`).

## L'app

Base : [MakisChristou/verifit](https://github.com/MakisChristou/verifit), une app Java/Android native, retenue parmi plusieurs alternatives open source (opengym, Flexify, Lotti, OpenScale, Fast N Fitness) parce que c'était la plus proche d'un journal de musculation type FitNotes. C'est un fork personnel, sans contribution prévue vers le dépôt d'origine.

### Moteur embarqué (version 2, en cours)

- **Générer une séance** directement dans l'app, avec un aperçu avant de l'ajouter à la journée. L'empreinte du plan est la même que celle affichée par le PC, ce qui permet de vérifier que les deux calculs sont identiques.
- **Bilan de fin de séance** : à l'arrêt du chrono, le moteur calcule les nouveaux records (cascade comprise), l'écart prévu/réalisé et les lignes de journal. Rien n'est écrit tant que je n'ai pas appuyé sur « Valider ».
- **Historique des records et annulation** d'un record mal saisi, avec copie de sécurité avant chaque changement.
- **Suivi des plans** : l'écart prévu/réalisé consultable dans l'app.
- **Import des données du moteur** depuis le PC, une seule fois, pour reprendre l'historique existant.

### Fonctions de journal

- **Import de séance** : le plan généré sur le PC arrive par Syncthing ; l'import est additif (il ne touche jamais à l'historique déjà logué) et idempotent (un plan déjà importé est reconnu à l'empreinte de son contenu).
- **Prévu et réalisé côte à côte** : chaque série importée garde son commentaire de plan (lecture seule) séparé de la note personnelle.
- **Export pour le moteur** : un export JSON versionné (`schemaVersion`), synchronisé vers le PC.
- **Repos réellement pris** entre deux séries, calculé à partir des horodatages.
- Historique des records par nombre de reps, badge de record, commentaires par série et par séance, calendrier avec filtres, supersets, minuteur de repos fiable téléphone verrouillé et lancé tout seul quand on coche une série de travail, chrono de séance, suppression d'une séance entière en un geste, objectifs, statistiques par période, graphique par exercice, sauvegarde JSON complète.
- **Retraits** : le backend en ligne et la synchronisation WebDAV de l'app d'origine, inutiles pour un usage hors ligne.

## Choix d'architecture

### 1. Une seule source de calcul, plusieurs sorties

Un seul endroit calcule une séance. La feuille de route Markdown, le JSON pour l'app et la comparaison prévu/réalisé consomment tous ce même résultat. Deux sorties ne peuvent donc pas diverger.

### 2. Intégrer par contrat de fichier

L'app et le moteur ne partagent que des formats JSON documentés et versionnés : l'import de séance, l'export de l'app, et depuis la version 2 les « données moteur » (exercices, lignes de records, cycles, disques). Les règles de calcul changent sans toucher au code Android ; un champ inconnu d'une ancienne version est simplement ignoré.

### 3. Embarquer le moteur sans le réécrire

Pour rendre l'app autonome, la solution évidente était de réécrire l'algorithme en Java. J'ai préféré embarquer le Python existant avec Chaquopy :

- un seul code à maintenir, déjà couvert par plusieurs centaines de tests ;
- le dossier `moteur/` n'utilise que la bibliothèque standard Python (pandas, numpy et openpyxl en ont été sortis) ; un test vérifie qu'aucune dépendance n'y revient ;
- le build de l'app pointe directement sur ce dossier, sans copie, et refuse de continuer s'il contient des fichiers compilés ;
- le prix : environ 20 Mo de plus sur l'APK, jugé acceptable.

### 4. Séparer le calcul des lectures et des écritures

Le calcul de fin de séance est une fonction pure : il reçoit des textes, il rend des textes (nouveaux records, suivi, lignes de journal à ajouter), sans lire ni écrire aucun fichier. Sur le PC, des modules à part lisent et écrivent le classeur ; dans l'app, Java est le seul à écrire. C'est ce qui permet au même calcul de servir aux deux.

### 5. Jamais d'écriture silencieuse sur la source de vérité

Une mise à jour de l'Excel passe toujours par un fichier candidat, relu depuis le disque et validé, puis promu, l'ancienne version partant en archive. Ce garde-fou vient d'un vrai bug : à la sauvegarde, la bibliothèque Excel effaçait les valeurs de colonnes calculées par formule, ce qui cassait le moteur en aval. Dans l'app, même principe : copie de sécurité avant chaque écriture, données relues et comparées avant d'appliquer.

### 6. Des journaux append-only comme mémoire

Les rejets, remplacements, échecs, séances annulées et l'historique série par série sont des fichiers JSON Lines en ajout seul, versionnés par git. Le classeur Excel, binaire, n'est pas versionné ; un changelog texte trace ses mises à jour pour que `git log` reste lisible.

### 7. Les noms comme seules clés, une seule table de correspondance

L'app d'origine n'a pas d'identifiant stable d'exercice : tout se fait par nom exact. C'est le point le plus fragile du système. Il est contenu dans une seule table de correspondance Excel ↔ app, utilisée dans les deux sens, et un exercice sans correspondance est ignoré avec un avertissement plutôt que deviné.

### 8. Migrer par lots, sans jamais casser l'app du quotidien

La migration est découpée en lots (M0 à M7), chacun livrable et testable seul. Deux variantes de l'app sont installées côte à côte sur le téléphone : « FitEngine », pour les vraies séances, et « FitEngine Test », pour les essais. Un lot passe d'abord sur la variante de test, derrière un indicateur de build ; l'app du quotidien n'est mise à jour qu'après validation, avec sauvegarde complète et copie de l'APK précédent comme point de retour.

### 9. Préférer une question à un comportement silencieux

Une séance importée sans date atterrissait sur le jour affiché dans l'app, sans avertissement. Un import fait par erreur sur un jour vieux de deux semaines l'a révélé. Depuis, le moteur demande toujours la date et l'écrit dans le fichier. Même logique pour la source de données : le premier import passait par l'export CSV de FitNotes, qui perdait silencieusement 10,7 % des lignes (virgules non échappées dans les noms d'exercice) ; il a été remplacé par la lecture directe de la base SQLite.

### 10. Décider sur mesure, pas sur intuition

Les changements d'algorithme qui touchent la sélection (filet, mémoire d'échec) ont été précédés d'une mesure sur l'historique réel et d'une simulation, avec leurs limites écrites. L'analyse de fin de cycle formalise une règle de preuve pour éviter de conclure sur trois séances.

## Développé avec Claude

Ce projet a été construit en binôme avec Claude. Mon rôle : définir le besoin et les règles métier, trancher les choix d'architecture, relire, et tester sur le téléphone. Quelques pratiques qui ont rendu ce travail fiable :

- chaque dépôt a son `CLAUDE.md`, ses `decisions.md` et `architecture.md`, qui servent de mémoire entre les sessions ;
- chaque lot de la migration est traité dans une conversation neuve, avec un périmètre écrit à l'avance ;
- côté app, les changements se font par petites étapes testables une par une sur l'appareil, jamais par grosses modifications invérifiables ;
- les tests valident des valeurs calculées indépendamment du code du moteur, pour pouvoir détecter une erreur dans la formule elle-même ;
- une revue d'architecture complète de l'app (28/09/2026) a produit une feuille de route par lots (sécurité des données, nettoyage, tests, fonctionnel, structure), traitée dans cet ordre.

## Qualité

- **Moteur** : 563 tests Python (au 21/11/2026), lancés d'un coup par `6_Tests.bat`.
- **App** : 44 classes de tests JUnit sur la logique isolée d'Android (records par nombre de reps, import de séance, sauvegardes, export, bilan de fin de séance, historique des records...).
- **Non-régression de la migration** :
  - 4 séances réelles recalculées et comparées octet par octet à des références figées ;
  - une vraie synchronisation (04/11/2026) rejouée à l'identique ;
  - des fixtures JUnit produites par le vrai code Python, et un test côté Python qui vérifie qu'elles sont à jour : le contrat entre Java et Python est testé des deux côtés.

## Limites connues

- Un réimport forcé d'un plan (« Réimporter quand même ») ajoute ses séries une seconde fois : les séries n'ont pas d'identifiant d'import.
- L'historique de l'app hérité du dépôt d'origine est stocké dans les `SharedPreferences` ; une persistance fichier ou base de données sera nécessaire si l'historique grossit beaucoup.
- Versions Android et dépendances anciennes héritées du dépôt d'origine (minSdk 24, targetSdk 31, plugin Android 7.4) ; le build demande un JDK 17.
- Pendant la transition, le build de l'app va chercher le moteur dans le dossier voisin du dépôt `Coaching`.
- Le moteur sur PC dépend encore d'un classeur Excel personnel et d'une table de correspondance tenue à la main.
- Outil conçu pour un seul utilisateur.

## Lancer

App : ouvrir le dépôt dans Android Studio (Gradle JDK = 17), avec le dépôt `Coaching` cloné à côté, puis `Run`.

Moteur (dépôt `Coaching`, depuis la racine, ou par les lanceurs `.bat` correspondants) :

```
py -m pip install -r requirements.txt
python scripts\generate_workout.py           génère la séance (Markdown + JSON pour l'app)
python scripts\sync_fitengine_to_excel.py    met à jour les records depuis l'export de l'app
python scripts\export_moteur_app.py          exporte les données du moteur vers l'app
python scripts\analyse_cycle.py              analyse de fin de cycle
python scripts\generate_workout.py --test    lance toutes les suites de tests
```

## Crédits et licence

Fork de [verifit](https://github.com/MakisChristou/verifit) (MakisChristou), sous licence GPL-3.0, conservée pour ce fork. Le moteur, embarqué dans l'app, est distribué avec elle sous la même licence. Bibliothèques : [Chaquopy](https://chaquo.com/chaquopy/), [MPAndroidChart](https://github.com/PhilJay/MPAndroidChart), [Gson](https://github.com/google/gson).
