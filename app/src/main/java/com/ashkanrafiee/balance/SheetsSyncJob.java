package com.ashkanrafiee.balance;

import android.app.job.JobParameters;
import android.app.job.JobService;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Content-triggered offline scan and network-constrained sync; periodic work is a fallback. */
public final class SheetsSyncJob extends JobService {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ConcurrentHashMap<Integer,FutureTask<Void>> active = new ConcurrentHashMap<>();
    @Override public boolean onStartJob(JobParameters params) {
        int id = params.getJobId();
        FutureTask<Void> task = new FutureTask<>(() -> {
            boolean retry = true;
            boolean watcher = id == SheetsSync.SMS_WATCH_JOB;
            try {
                if (watcher) retry = !SheetsSync.scanOffline(getApplicationContext());
                else retry = !SheetsSync.run(getApplicationContext());
            } catch (Exception e) {
                getSharedPreferences("sheets_sync",MODE_PRIVATE).edit().putString("status","Retry pending").apply();
            }
            if (!Thread.currentThread().isInterrupted()) {
                active.remove(id);
                jobFinished(params,retry);
                if (watcher && !retry) SheetsSync.armSmsWatch(getApplicationContext(),true);
            }
            return null;
        });
        active.put(id,task);
        executor.execute(task);
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        FutureTask<Void> task=active.remove(params.getJobId());
        if (task!=null) task.cancel(true);
        return SheetsSync.enabled(this);
    }
    @Override public void onDestroy() { executor.shutdownNow(); super.onDestroy(); }
}
