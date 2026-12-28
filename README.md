# Notch

An Android app for one full-body workout, repeated every week, to hold on to strength while losing weight. For personal use on one phone. Android 14 or later.

## How it works

- **Weekly workout.** Start Workout always loads the plan's lifts at the plan's set counts, filled with the weights and reps from the last time each lift was done, however long ago. Last time's numbers are grey until a set is ticked or its reps are changed.
- **Finish workout** saves the ticked sets and leaves out the rest.
- **Extras.** Exercises from the library can be added to any workout, or done as a separate workout. They save in the same file and don't change what the weekly workout loads.
- **Progress** charts estimated one-rep max (Epley, best set of the day) per lift, and bodyweight.

## Data

One CSV, one row per set. The phone's copy is the real one and works offline. The Drive file is an exact copy, rewritten after each change, so edits made to it in Drive are overwritten. It is reached through Android's file picker, so the app has access to that one file and no Google sign-in of its own. "Use a file I already have" adds that file's workouts to the phone first, which is how to move to a new phone.

## Build

    gradle :app:testDebugUnitTest
    gradle :app:assembleDebug
    adb install -r app/build/outputs/apk/debug/app-debug.apk

Updates only install over the old version if they are signed with the same key. Put it at `signing.keystore`; it is not in the repository.

## Exercise library

Text from [Free Exercise DB](https://github.com/yuhonas/free-exercise-db) (public domain), converted by `tools/make_library.py`. Its pictures are left out because their rights are unclear.
