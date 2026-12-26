package com.ashkanrafiee.balance;

import android.app.job.JobParameters;
import android.app.job.JobService;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Network-constrained background sync; Android may delay jobs when the device is idle. */
public final class SheetsSyncJob extends JobService {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ConcurrentHashMap<Integer,Future<?>> active = new ConcurrentHashMap<>();
    @Override public boolean onStartJob(JobParameters params) {
        Future<?> task = executor.submit(() -> {
            boolean retry = true;
            try {
                for (int i=0;i<10 && !Thread.currentThread().isInterrupted();i++) {
                    if (SheetsSync.run(getApplicationContext())) { retry=false; break; }
                }
            } catch (Exception e) {
                getSharedPreferences("sheets_sync",MODE_PRIVATE).edit().putString("status","Retry pending").apply();
            }
            if (!Thread.currentThread().isInterrupted()) jobFinished(params,retry);
            active.remove(params.getJobId());
        });
        active.put(params.getJobId(),task);
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        Future<?> task=active.remove(params.getJobId());
        if (task!=null) task.cancel(true);
        return SheetsSync.enabled(this);
    }
    @Override public void onDestroy() { executor.shutdownNow(); super.onDestroy(); }
}
