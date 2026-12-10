package app.smtgpm.doctolibalerts;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.io.Closeable;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Talks to the AvailabilityService that the "Allow Doctolib assistant" patch adds to Doctolib. The
 * service runs each request from the site of {@link #site} (www.doctolib.fr or www.doctolib.de)
 * inside the Doctolib app. Blocking: call it from a background thread.
 */
final class DoctolibClient implements Closeable {
    static final String DOCTOLIB_PACKAGE = "fr.doctolib.www";
    private static final String SERVICE = "app.smtgpm.extension.doctolib.AvailabilityService";
    private static final int MSG_REQUEST = 1;
    private static final int MSG_RESPONSE = 2;
    private static final long BIND_TIMEOUT_S = 20;
    private static final long REQUEST_TIMEOUT_S = 45;

    static final class Response {
        final int status;
        final String body;

        Response(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private final Context context;
    /** Country code of the Doctolib site the requests go to, see {@link Country}. */
    final String site;
    private final HandlerThread thread = new HandlerThread("doctolib-replies");
    private final Map<Integer, Slot> slots = new ConcurrentHashMap<>();
    private final AtomicInteger ids = new AtomicInteger();
    private final CountDownLatch connected = new CountDownLatch(1);
    private final Messenger replies;
    private volatile Messenger service;
    private boolean bound;

    private static final class Slot {
        final CountDownLatch done = new CountDownLatch(1);
        int status;
        String body;
        String error;
    }

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = new Messenger(binder);
            connected.countDown();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
            for (Slot slot : slots.values()) {
                slot.error = "Doctolib stopped";
                slot.done.countDown();
            }
        }
    };

    DoctolibClient(Context context, String site) {
        this.context = context.getApplicationContext();
        this.site = Country.valid(site);
        thread.start();
        replies = new Messenger(new Handler(thread.getLooper()) {
            @Override
            public void handleMessage(Message message) {
                if (message.what != MSG_RESPONSE) return;
                Bundle data = message.getData();
                Slot slot = slots.remove(data.getInt("id"));
                if (slot == null) return;
                slot.status = data.getInt("status");
                slot.body = data.getString("body");
                slot.error = data.getString("error");
                slot.done.countDown();
            }
        });
    }

    /** Whether the installed Doctolib has the service of the "Allow Doctolib assistant" patch. */
    static boolean hasService(Context context) {
        try {
            context.getPackageManager().getServiceInfo(new ComponentName(DOCTOLIB_PACKAGE, SERVICE), 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** A message for the user, in French, for a failed request. */
    static String explain(Context context, Exception e) {
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        if (m.startsWith("Doctolib is not installed")) return context.getString(R.string.error_not_installed);
        if (m.startsWith("Caller not allowed") || m.startsWith("Doctolib refused")) {
            return context.getString(R.string.error_refused);
        }
        if (m.startsWith("Request not allowed") || m.startsWith("Site not allowed")) return context.getString(R.string.error_old_patch);
        if (m.startsWith("Doctolib did not answer") || m.startsWith("Timeout") || m.startsWith("Service stopped")
                || m.startsWith("Doctolib stopped")) {
            return context.getString(R.string.error_no_answer);
        }
        if (m.startsWith("Address not located")) return context.getString(R.string.error_address);
        if (m.startsWith("HTTP ")) return context.getString(R.string.error_http, m);
        return context.getString(R.string.error_generic, m);
    }

    /** Doctolib refuses this app, or its patch is too old: no request can work until it is fixed. */
    static boolean isSetupError(Exception e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        return m.startsWith("Caller not allowed") || m.startsWith("Doctolib refused")
                || m.startsWith("Request not allowed") || m.startsWith("Site not allowed")
                || m.startsWith("Doctolib is not installed");
    }

    static boolean isDoctolibInstalled(Context context) {
        try {
            context.getPackageManager().getPackageInfo(DOCTOLIB_PACKAGE, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private synchronized void connect() throws IOException {
        if (service != null) return;
        if (!bound) {
            Intent intent = new Intent().setClassName(DOCTOLIB_PACKAGE, SERVICE);
            try {
                bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            } catch (SecurityException e) {
                throw new IOException("Doctolib refused the connection", e);
            }
            if (!bound) {
                throw new IOException("Doctolib is not installed or not patched with \"Allow Doctolib assistant\"");
            }
        }
        try {
            if (!connected.await(BIND_TIMEOUT_S, TimeUnit.SECONDS) || service == null) {
                throw new IOException("Doctolib did not answer");
            }
        } catch (InterruptedException e) {
            throw new IOException("Interrupted", e);
        }
    }

    Response get(String path) throws IOException {
        return request("GET", path, null);
    }

    Response post(String path, String body) throws IOException {
        return request("POST", path, body);
    }

    private Response request(String method, String path, String body) throws IOException {
        connect();
        int id = ids.incrementAndGet();
        Slot slot = new Slot();
        slots.put(id, slot);
        Message message = Message.obtain(null, MSG_REQUEST);
        Bundle data = new Bundle();
        data.putInt("id", id);
        data.putString("method", method);
        data.putString("path", path);
        // Older patches only know www.doctolib.fr and ignore the site.
        if (!site.equals(Country.CODES[0])) data.putString("site", site);
        if (body != null) data.putString("body", body);
        message.setData(data);
        message.replyTo = replies;
        try {
            Messenger target = service;
            if (target == null) throw new IOException("Doctolib stopped");
            target.send(message);
            if (!slot.done.await(REQUEST_TIMEOUT_S, TimeUnit.SECONDS)) {
                throw new IOException("Timeout: " + path);
            }
        } catch (RemoteException e) {
            throw new IOException("Doctolib stopped", e);
        } catch (InterruptedException e) {
            throw new IOException("Interrupted", e);
        } finally {
            slots.remove(id);
        }
        if (slot.error != null) throw new IOException(slot.error);
        if (slot.status < 200 || slot.status >= 300) {
            throw new IOException("HTTP " + slot.status + " for " + path);
        }
        return new Response(slot.status, slot.body);
    }

    @Override
    public void close() {
        if (bound) {
            try {
                context.unbindService(connection);
            } catch (Exception ignored) {
            }
            bound = false;
        }
        service = null;
        thread.quitSafely();
    }
}
