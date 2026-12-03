package com.example.verifit.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.example.verifit.adapters.AddExerciseWorkoutSetAdapter;
import com.example.verifit.model.SetRun;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.List;

/**
 * Barre "serie en cours" de l'ecran d'un exercice (retour Romain 03/12/2026, remplace
 * l'appui long sur la case "serie faite", sans retour visible). Deux gestes par serie :
 * - taper la ligne d'une serie pas encore faite, puis "Start" : debut de la serie
 *   (WorkoutSet.markStarted()), le minuteur de repos s'arrete (il sonnerait pendant la
 *   serie) ;
 * - "Stop" : la serie est cochee, exactement comme la case (voir
 *   AddExerciseWorkoutSetAdapter.markCompleted()). Duree de la serie et repos exact en
 *   decoulent (SetRest).
 * Placee en haut de l'ecran, loin de Delete. Le temps affiche part de l'heure de debut
 * enregistree : il reste juste apres un passage par la camera ou une mise en veille.
 * Un Start sur une autre serie alors qu'une serie tourne arrete et coche la premiere.
 * La logique (serie en cours, numero, temps ecoule) est dans SetRun, classe pure testee.
 */
final class SetRunBar
{
    private static final long TICK_MILLIS = 500;

    private final Context context;
    private final View bar;
    private final TextView label;
    private final Button button;
    private final Runnable onStart;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean ticking = false;

    private final Runnable tick = new Runnable()
    {
        @Override
        public void run()
        {
            refresh();
            if (ticking)
            {
                handler.postDelayed(this, TICK_MILLIS);
            }
        }
    };

    // onStart : appele apres un Start (arret du minuteur de repos par l'ecran).
    SetRunBar(Context context, View bar, TextView label, Button button, Runnable onStart)
    {
        this.context = context;
        this.bar = bar;
        this.label = label;
        this.button = button;
        this.onStart = onStart;
    }

    void start()
    {
        ticking = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    void stop()
    {
        ticking = false;
        handler.removeCallbacks(tick);
    }

    void refresh()
    {
        long now = System.currentTimeMillis();
        List<WorkoutSet> daySets = daySets();
        WorkoutSet running = SetRun.findRunning(daySets, now);
        WorkoutSet edited = editedSet();

        if (edited != null && !edited.isCompleted() && edited != running)
        {
            showStart(daySets, edited, running);
        }
        else if (running != null)
        {
            showRunning(daySets, running, now);
        }
        else
        {
            bar.setVisibility(View.GONE);
        }
    }

    private void showStart(List<WorkoutSet> daySets, WorkoutSet edited, WorkoutSet running)
    {
        String text = "S" + SetRun.setNumber(daySets, edited);
        if (running != null)
        {
            text += "  (arrête " + shortName(daySets, running) + ")";
        }
        label.setText(text);
        button.setText("▶ Start");
        button.setOnClickListener(v -> startSet(edited));
        bar.setVisibility(View.VISIBLE);
    }

    private void showRunning(List<WorkoutSet> daySets, WorkoutSet running, long now)
    {
        label.setText("● " + shortName(daySets, running) + " en cours · "
                + SetRun.elapsedLabel(running, now));
        button.setText("■ Stop");
        button.setOnClickListener(v -> stopSet(running));
        bar.setVisibility(View.VISIBLE);
    }

    // "S2", precede du nom de l'exercice s'il n'est pas celui de l'ecran.
    private static String shortName(List<WorkoutSet> daySets, WorkoutSet set)
    {
        String number = "S" + SetRun.setNumber(daySets, set);
        String name = set.getExerciseName();
        if (name == null || name.equals(AddExerciseActivity.exercise_name))
        {
            return number;
        }
        return name + " " + number;
    }

    private void startSet(WorkoutSet target)
    {
        long now = System.currentTimeMillis();
        WorkoutSet running = SetRun.findRunning(daySets(), now);
        if (running != null && running != target)
        {
            AddExerciseWorkoutSetAdapter.markCompleted(context, running, true, now);
        }
        target.markStarted(now);
        MainActivity.dataStorage.saveWorkoutData(context);
        onStart.run();
        // Sort du mode edition (rafraichit aussi la liste : la ligne passe "en cours").
        AddExerciseActivity.cancelEditSet();
        refresh();
    }

    private void stopSet(WorkoutSet running)
    {
        AddExerciseWorkoutSetAdapter.markCompleted(context, running, true, System.currentTimeMillis());
        if (AddExerciseActivity.workoutSetAdapter2 != null)
        {
            AddExerciseActivity.workoutSetAdapter2.notifyDataSetChanged();
        }
        refresh();
    }

    // Serie selectionnee pour edition (tap sur sa ligne), ou null.
    private static WorkoutSet editedSet()
    {
        if (!Boolean.TRUE.equals(AddExerciseActivity.isEditMode))
        {
            return null;
        }
        int position = AddExerciseActivity.Clicked_Set;
        List<WorkoutSet> sets = AddExerciseActivity.Todays_Exercise_Sets;
        return position >= 0 && position < sets.size() ? sets.get(position) : null;
    }

    // Toutes les series du jour affiche, tous exercices confondus.
    private static List<WorkoutSet> daySets()
    {
        int dayPosition = MainActivity.dataStorage.getDayPosition(MainActivity.dateSelected);
        if (dayPosition < 0)
        {
            return new ArrayList<>();
        }
        return MainActivity.dataStorage.getWorkoutDays().get(dayPosition).getSets();
    }
}
