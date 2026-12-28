package app.smtgpm.doctolibalerts;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;

import java.util.concurrent.TimeUnit;

/** Periodic check, run by the system even when neither app is open. */
public final class CheckJobService extends JobService {
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Language.wrap(base));
    }

    private static final int PERIODIC_JOB = 1;
    private static final int NOW_JOB = 2;

    /** True while a check runs, for the screens. */
    static volatile boolean running;
    /** When the running check started, the alert it is on and its progress, for the screens. */
    static volatile long runStarted;
    static volatile String currentAlert;
    static volatile int currentDone;
    static volatile int currentTotal;

    static void broadcast(Context context) {
        context.sendBroadcast(new android.content.Intent(MainActivity.ACTION_CHECKED).setPackage(context.getPackageName()));
    }

    // A new or edited alert may arrive after the current run took its snapshot.
    // Scheduling and job callbacks all run on the main thread.
    private static boolean checkAgain;
    private int activeJob;
    private Checker checker;

    /*
     * No "network available" condition: this app has no network access of its own (Doctolib
     * makes the requests), and GrapheneOS reports the network as down to such an app, so a job
     * waiting for it never ran there. A check without network fails and shows in the history.
     */

    /** Schedules (or reschedules) the periodic check. */
    static void schedule(Context context) {
        int minutes = Alert.Store.getInstance(context).intervalMinutes();
        JobInfo job = new JobInfo.Builder(PERIODIC_JOB, new ComponentName(context, CheckJobService.class))
                .setPeriodic(TimeUnit.MINUTES.toMillis(minutes), TimeUnit.MINUTES.toMillis(5))
                .setPersisted(true)
                .build();
        context.getSystemService(JobScheduler.class).schedule(job);
    }

    /** One check right away (an expedited job: Android may otherwise wait a while). */
    static void runNow(Context context) {
        if (running) {
            checkAgain = true;
            return;
        }
        JobInfo.Builder job = new JobInfo.Builder(NOW_JOB, new ComponentName(context, CheckJobService.class));
        if (Build.VERSION.SDK_INT >= 31) job.setExpedited(true);
        else job.setOverrideDeadline(TimeUnit.SECONDS.toMillis(5));
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler.schedule(job.build()) != JobScheduler.RESULT_SUCCESS && Build.VERSION.SDK_INT >= 31) {
            // Out of expedited quota: a regular job.
            scheduler.schedule(job.setExpedited(false).setOverrideDeadline(TimeUnit.SECONDS.toMillis(5)).build());
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        // Periodic and manual jobs check the same alerts. One run covers both.
        if (checker != null) {
            if (params.getJobId() == NOW_JOB) checkAgain = true;
            return false;
        }
        checkAgain = false;
        Checker run = new Checker(this);
        checker = run;
        activeJob = params.getJobId();
        long started = System.currentTimeMillis();
        runStarted = started;
        currentAlert = null;
        running = true;
        broadcast(this);
        boolean manual = params.getJobId() == NOW_JOB;
        Thread worker = new Thread(() -> {
            boolean ok = run.checkAll();
            if (run.isStopped()) return;
            if (run.checked > 0 || !ok || run.offline) {
                History.Entry entry = new History.Entry();
                entry.time = started;
                entry.manual = manual;
                entry.practitioners = run.checked;
                entry.slots = run.slots;
                entry.failures = run.failures;
                entry.unreachable = !ok;
                entry.offline = run.offline;
                History.add(this, entry);
                android.util.Log.i("DoctolibAlerts", "Check took " + (System.currentTimeMillis() - started)
                        + " ms for " + entry.practitioners + " practitioners");
            }
            new android.os.Handler(getMainLooper()).post(() -> {
                if (checker != run) return;
                clearRun();
                jobFinished(params, !ok && manual);
                if (checkAgain) runNow(this);
            });
        }, "doctolib-check");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (checker == null || activeJob != params.getJobId()) return false;
        checker.stop();
        clearRun();
        return true;
    }

    private void clearRun() {
        checker = null;
        running = false;
        currentAlert = null;
        broadcast(this);
    }
}
