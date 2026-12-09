# FitEngine

*[Version française](README.md)*

A personal strength-training programming system: it computes each session from my history of personal records, serves it on my phone at the gym, and takes back what I actually did to compute the next one.

## At a glance

- **Two building blocks**: a computation engine in Python (`Coaching` repository) and an Android app in Java (this repository, a fork of [verifit](https://github.com/MakisChristou/verifit)).
- **A closed loop**: planned session, performed session, measured gap, next session adjusted.
- **A migration in progress**: the engine, which used to run on a PC, is now embedded as is in the app (Python inside Android through Chaquopy), so the app becomes standalone without rewriting a single line of the algorithm.
- **Quality**: 563 Python tests, 44 JUnit test classes, and regression tests that replay real sessions and a real sync byte for byte.
- **Method**: built in pair with Claude, in short testable batches, with a `CLAUDE.md` and a decision log in each repository.

## The problem

I train by chasing records on precise rep counts (best weight for 3 reps, for 8 reps, for 12 reps...) and on isometric holds (best weight held for 15 s, 40 s...). Before this project:

- the history lived in an Excel workbook of about sixty tabs, one per exercise;
- picking the load of each set meant cross-checking records, fatigue and gaps between sets by hand;
- the training log was a closed app (FitNotes), whose behavior could not be changed.

I wanted the session to arrive fully computed on my phone, and what I did to flow back into the history on its own to compute the next one.

## Overview

### Version 1: engine on the PC, app at the gym

```mermaid
flowchart LR
    X[(PR tables<br/>Excel)] --> E[Engine<br/>session computation]
    E --> J[Session JSON]
    J -->|Syncthing| A[FitEngine app<br/>run at the gym]
    A -->|JSON export<br/>Syncthing| S[PC sync]
    S -->|candidate then promotion| X
    S --> H[(Append-only<br/>logs)]
    H -->|failure memory| E
```

This loop has been running daily since September 2026. It has one drawback: it depends on the PC (generate before the session, sync after).

### Version 2 (in progress): the engine inside the app

```mermaid
flowchart LR
    D[(Engine data<br/>JSON, in the app)] --> P[Python engine<br/>embedded with Chaquopy]
    P -->|Generate a session| A[FitEngine app]
    A -->|end of session| P
    P -->|new PRs, tracking,<br/>log lines| A
    A -->|Confirm: only the app writes| D
```

The same Python code runs on the PC and in the app. During the transition, the PC is only used for tests and for a one-time export of the existing history to the app.

## The engine

### Principles

- **"Profitable PR" guarantee.** Every set kept proposes a load strictly above the historical record for the targeted rep count. If no option allows it, the set is dropped rather than filled with useless volume.
- **Two exercise families.** For reps, the "RM" is a rep count; for holds, it is a duration in seconds. The same algorithm applies to both, with a single conversion convention (1 rep equals 3 seconds of hold), from which every threshold is derived.

### The computation, step by step

1. **Estimated capacity.** For reps, an e1RM (estimated 1RM) is extrapolated from the history with the Wathan curve: `W(RM) = e1RM × (48.8 + 53.8 × e^(−0.075 × RM)) / 100`. For holds, the load/duration relationship is estimated by linear regression on the exercise's own history.
2. **Target selection.** The rep counts of the three sets are not fixed. A combinatorial search, bounded by a window specific to the session mode (Strength: 1 to 10 reps; Volume: 7 to 15), keeps the triplet that first maximizes the number of never-attempted targets, then the progression margin, while enforcing a minimum gap between sets.
3. **Anchoring the first set.** S1 sets the day's capacity (`max(W(RM₁), record + 0.5 kg)`) and is never changed by the following sets.
4. **Fatigue.** S2 and S3 are derived from S1 with intra-exercise fatigue factors (0.96 then 0.93, plus an extra factor when S1 is very heavy).
5. **Minimum gap.** Two consecutive sets are at least `max(2.5 kg, 7.5 %)` apart, rounded down to the half kilo.
6. **Pivot or drop.** If a capped set no longer beats the record, the engine looks for a higher target in the window, otherwise it drops the set.

### Added through real use

- **Safety net.** For each set, the engine computes how many reps can be missed while still beating a record (e.g. "2-rep net"). Since 25/09/2026, selection favors targets that have a net. This decision is based on a simulation using the real variability measured in my history: from 9.8 to 11.3 records per exercise per cycle, for a cost of about 1 % on cumulative gain.
- **Failure memory.** A missed set is never proposed again as is: the next load is capped at a step between the record and the missed load, including on a rep count that has no record yet.
- **Rejecting a target and swapping an exercise on the fly**, with logging, when a proposal does not fit during the session.
- **Off-plan sets** added by hand during the session: logged, and a failure there also feeds the failure memory.
- **Barbell loading**: for barbell exercises, the engine shows which plates to put on each side, based on the gym's actual inventory.
- **End-of-cycle analysis**: success rates per group with 90 % Wilson intervals, and an explicit rule of proof (disjoint intervals, at least 20 attempts per group) before concluding that one setting works better than another.

The full specification, with its decision log, is in `docs/RULES.md` (`Coaching` repository, in French).

## The app

Base: [MakisChristou/verifit](https://github.com/MakisChristou/verifit), a native Java/Android app, picked among several open source alternatives (opengym, Flexify, Lotti, OpenScale, Fast N Fitness) because it was the closest to a FitNotes-style training log. It is a personal fork, with no planned contribution back to the original repository.

### Embedded engine (version 2, in progress)

- **Generate a session** directly in the app, with a preview before adding it to the day. The plan's fingerprint is the same as the one shown by the PC, which makes it possible to check that both computations are identical.
- **End-of-session review**: when the timer stops, the engine computes the new records (cascade included), the planned/performed gap and the log lines. Nothing is written until I tap "Confirm".
- **Record history and cancellation** of a mistyped record, with a safety copy before every change.
- **Plan tracking**: the planned/performed gap, viewable in the app.
- **Engine data import** from the PC, once, to bring over the existing history.

### Logging features

- **Session import**: the plan generated on the PC arrives through Syncthing; the import is additive (it never touches the history already logged) and idempotent (an already imported plan is recognized by a fingerprint of its content).
- **Planned and performed side by side**: each imported set keeps its plan comment (read only) separate from the personal note.
- **Export for the engine**: a versioned JSON export (`schemaVersion`), synced to the PC.
- **Actual rest taken** between two sets, computed from timestamps.
- Record history per rep count, record badge, comments per set and per session, calendar with filters, supersets, rest timer that stays reliable with the phone locked and starts by itself when a working set is ticked, session timer, one-tap deletion of a whole session, goals, statistics per period, chart per exercise, full JSON backup.
- **Removed**: the original app's online backend and WebDAV sync, useless for offline use.

## Architecture choices

### 1. One source of computation, several outputs

A single place computes a session. The Markdown roadmap, the JSON for the app and the planned/performed comparison all consume this same result. Two outputs therefore cannot diverge.

### 2. Integrate through a file contract

The app and the engine only share documented, versioned JSON formats: the session import, the app export, and since version 2 the "engine data" (exercises, record lines, cycles, plates). Computation rules change without touching the Android code; an unknown field from an older version is simply ignored.

### 3. Embed the engine instead of rewriting it

To make the app standalone, the obvious solution was to rewrite the algorithm in Java. I chose to embed the existing Python with Chaquopy:

- a single codebase to maintain, already covered by several hundred tests;
- the `moteur/` folder only uses the Python standard library (pandas, numpy and openpyxl were moved out of it); a test checks that no dependency comes back;
- the app build points directly at this folder, without copying it, and refuses to continue if it contains compiled files;
- the cost: about 20 MB more on the APK, judged acceptable.

### 4. Separate computation from reads and writes

The end-of-session computation is a pure function: it takes text in, it returns text out (new records, tracking, log lines to append), without reading or writing any file. On the PC, separate modules read and write the workbook; in the app, Java is the only writer. This is what lets the same computation serve both.

### 5. Never write silently to the source of truth

An Excel update always goes through a candidate file, read back from disk and validated, then promoted, with the previous version archived. This safeguard comes from a real bug: on save, the Excel library wiped the values of formula-computed columns, which broke the engine downstream. In the app, same principle: safety copy before every write, data read back and compared before applying.

### 6. Append-only logs as memory

Rejections, swaps, failures, cancelled sessions and the set-by-set history are append-only JSON Lines files, versioned with git. The binary Excel workbook is not versioned; a text changelog traces its updates so that `git log` stays readable.

### 7. Names as the only keys, one mapping table

The original app has no stable exercise identifier: everything relies on exact names. This is the most fragile point of the system. It is contained in a single Excel ↔ app mapping table, used both ways, and an exercise with no mapping is skipped with a warning rather than guessed.

### 8. Migrate in batches, without ever breaking the everyday app

The migration is split into batches (M0 to M7), each one deliverable and testable on its own. Two variants of the app are installed side by side on the phone: "FitEngine", for real sessions, and "FitEngine Test", for trials. A batch first ships on the test variant, behind a build flag; the everyday app is only updated after validation, with a full backup and a copy of the previous APK as a rollback point.

### 9. Prefer a question to a silent behavior

A session imported without a date landed on the day shown in the app, with no warning. An import made by mistake on a day two weeks old revealed it. Since then, the engine always asks for the date and writes it in the file. Same logic for the data source: the first import went through the FitNotes CSV export, which silently lost 10.7 % of rows (unescaped commas in exercise names); it was replaced by reading the SQLite database directly.

### 10. Decide on measurement, not on intuition

Algorithm changes that affect selection (safety net, failure memory) were preceded by a measurement on the real history and a simulation, with their limits written down. The end-of-cycle analysis formalizes a rule of proof to avoid concluding on three sessions.

## Built with Claude

This project was built in pair with Claude. My role: define the need and the business rules, make the architecture calls, review, and test on the phone. A few practices that made this work reliable:

- each repository has its `CLAUDE.md`, `decisions.md` and `architecture.md`, which act as memory between sessions;
- each migration batch is handled in a fresh conversation, with a scope written in advance;
- on the app side, changes are made in small steps tested one by one on the device, never through large unverifiable changes;
- tests check values computed independently from the engine code, so that an error in the formula itself can be caught;
- a full architecture review of the app (28/09/2026) produced a batch roadmap (data safety, cleanup, tests, features, structure), handled in that order.

## Quality

- **Engine**: 563 Python tests (as of 21/11/2026), run in one go by `6_Tests.bat`.
- **App**: 44 JUnit test classes on logic isolated from Android (records per rep count, session import, backups, export, end-of-session review, record history...).
- **Migration regression tests**:
  - 4 real sessions recomputed and compared byte for byte with frozen references;
  - a real sync (04/11/2026) replayed identically;
  - JUnit fixtures produced by the real Python code, and a Python-side test that checks they are up to date: the contract between Java and Python is tested from both sides.

## Known limitations

- A forced re-import of a plan ("Re-import anyway") adds its sets a second time: sets have no import identifier.
- The app history inherited from the original repository is stored in `SharedPreferences`; file or database persistence will be needed if the history grows a lot.
- Old Android versions and dependencies inherited from the original repository (minSdk 24, targetSdk 31, Android plugin 7.4); the build requires JDK 17.
- During the transition, the app build fetches the engine from the neighboring `Coaching` repository folder.
- The PC engine still depends on a personal Excel workbook and a mapping table maintained by hand.
- Tool designed for a single user.
- The code, comments and detailed docs are in French.

## Running it

App: open the repository in Android Studio (Gradle JDK = 17), with the `Coaching` repository cloned next to it, then `Run`.

Engine (`Coaching` repository, from its root, or through the matching `.bat` launchers):

```
py -m pip install -r requirements.txt
python scripts\generate_workout.py           generates the session (Markdown + JSON for the app)
python scripts\sync_fitengine_to_excel.py    updates records from the app export
python scripts\export_moteur_app.py          exports the engine data to the app
python scripts\analyse_cycle.py              end-of-cycle analysis
python scripts\generate_workout.py --test    runs every test suite
```

## Credits and license

Fork of [verifit](https://github.com/MakisChristou/verifit) (MakisChristou), under the GPL-3.0 license, kept for this fork. The engine, embedded in the app, is distributed with it under the same license. Libraries: [Chaquopy](https://chaquo.com/chaquopy/), [MPAndroidChart](https://github.com/PhilJay/MPAndroidChart), [Gson](https://github.com/google/gson).
