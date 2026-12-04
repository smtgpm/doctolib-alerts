package app.smtgpm.doctolibalerts;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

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

    private Thread worker;
    private Checker checker;

    /** Schedules (or reschedules) the periodic check. */
    static void schedule(Context context) {
        int minutes = new Alert.Store(context).intervalMinutes();
        JobInfo job = new JobInfo.Builder(PERIODIC_JOB, new ComponentName(context, CheckJobService.class))
                .setPeriodic(TimeUnit.MINUTES.toMillis(minutes), TimeUnit.MINUTES.toMillis(5))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build();
        context.getSystemService(JobScheduler.class).schedule(job);
    }

    /** One check as soon as the network allows. */
    static void runNow(Context context) {
        JobInfo job = new JobInfo.Builder(NOW_JOB, new ComponentName(context, CheckJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setOverrideDeadline(TimeUnit.SECONDS.toMillis(5))
                .build();
        context.getSystemService(JobScheduler.class).schedule(job);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        checker = new Checker(this);
        running = true;
        sendBroadcast(new android.content.Intent(MainActivity.ACTION_CHECKED).setPackage(getPackageName()));
        worker = new Thread(() -> {
            boolean ok = checker.checkAll();
            running = false;
            sendBroadcast(new android.content.Intent(MainActivity.ACTION_CHECKED).setPackage(getPackageName()));
            jobFinished(params, !ok && params.getJobId() == NOW_JOB);
        }, "doctolib-check");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (checker != null) checker.stop();
        running = false;
        return true;
    }
}
