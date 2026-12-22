package de.drohnenradar;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;

/** Aktualisiert die Zonen am letzten Standort etwa zweimal am Tag, auch wenn die App zu ist. */
public class ZoneJob extends JobService {
    static void schedule(Context c) {
        JobScheduler s = c.getSystemService(JobScheduler.class);
        if (s.getPendingJob(1) == null) s.schedule(new JobInfo.Builder(1, new ComponentName(c, ZoneJob.class))
                .setPeriodic(12 * 3_600_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        SharedPreferences s = Here.prefs(this);
        if (!s.contains("lat")) return false;
        Zones.keepFresh(this, Collections.singletonList(new double[]{s.getFloat("lat", 0), s.getFloat("lon", 0)}), false, () -> jobFinished(p, false));
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return false; }
}
