package app.smtgpm.doctolibalerts;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.util.List;

final class Notifier {
    private static final String CHANNEL = "slots";

    private Notifier() {
    }

    static void createChannel(Context context) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, context.getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription(context.getString(R.string.channel_description));
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    /** Opens the practitioner page in Doctolib, or in the browser if the app cannot. */
    static Intent openInDoctolib(Context context, String site, String link) {
        Uri uri = Uri.parse(Country.origin(site) + (link == null ? "/" : link));
        Intent intent = new Intent(Intent.ACTION_VIEW, uri).setPackage(DoctolibClient.DOCTOLIB_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (intent.resolveActivity(context.getPackageManager()) == null) intent.setPackage(null);
        return intent;
    }

    static void notifySlots(Context context, Alert alert, List<Checker.Found> found) {
        createChannel(context);
        Checker.Found first = found.get(0);
        String title = found.size() == 1
                ? context.getString(R.string.slot_on, first.slot.format(Checker.day()))
                : context.getResources().getQuantityString(R.plurals.have_slot, found.size(), found.size());
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < Math.min(found.size(), 6); i++) {
            Checker.Found f = found.get(i);
            if (text.length() > 0) text.append('\n');
            text.append(f.slot.format(Checker.day())).append(" — ").append(f.practitioner.name);
        }
        if (found.size() > 6) text.append("\n…");
        int id = alert.id.hashCode();
        PendingIntent open = PendingIntent.getActivity(context, id,
                openInDoctolib(context, first.practitioner.site, first.practitioner.link),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent show = PendingIntent.getActivity(context, id + 1,
                new Intent(context, AlertActivity.class).putExtra(AlertActivity.EXTRA_ID, alert.id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setSubText(alert.name)
                .setContentText(text.toString().split("\n")[0])
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, context.getString(R.string.view_alert), show).build())
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .build();
        context.getSystemService(NotificationManager.class).notify(id, notification);
    }
}
