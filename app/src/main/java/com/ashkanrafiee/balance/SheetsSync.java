package com.ashkanrafiee.balance;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.TimeZone;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import android.util.Base64;

/** Opt-in expense export. No changes to the upstream parser or transaction database. */
final class SheetsSync {
    private static final String PREFS = "sheets_sync";
    private static final int PERIODIC_JOB = 583021;
    private static final int NOW_JOB = 583022;
    static final int SMS_WATCH_JOB = 583023;
    private static final int BATCH = 50;
    private static final String[] MONTHS = {"فروردین","اردیبهشت","خرداد","تیر","مرداد","شهریور",
            "مهر","آبان","آذر","دی","بهمن","اسفند"};
    private SheetsSync() {}
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    static boolean validEndpoint(String url) {
        return url.matches("https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]+/exec");
    }
    static void schedule(Context c, boolean now) {
        if (!enabled(c)) return;
        JobScheduler scheduler = c.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        try {
            if(SheetsSelection.read(c).isEmpty()){
                scheduler.cancel(PERIODIC_JOB); scheduler.cancel(NOW_JOB); scheduler.cancel(SMS_WATCH_JOB);
                prefs(c).edit().putString("status","No accounts selected").apply();
                return;
            }
        } catch(Exception e){
            prefs(c).edit().putString("status","Selection unavailable").apply();
            return;
        }
        ComponentName service = new ComponentName(c, SheetsSyncJob.class);
        if (scheduler.getPendingJob(PERIODIC_JOB) == null)
            scheduler.schedule(new JobInfo.Builder(PERIODIC_JOB, service)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true).setPeriodic(15 * 60 * 1000L).build());
        armSmsWatch(c, false);
        if (now && scheduler.getPendingJob(NOW_JOB) == null)
            scheduler.schedule(new JobInfo.Builder(NOW_JOB, service)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true).setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
    }
    /** Content-triggered scan works without connectivity, then the pending network job syncs on reconnection. */
    static void armSmsWatch(Context c, boolean replace) {
        if (!enabled(c) || c.checkSelfPermission(android.Manifest.permission.READ_SMS)!=PackageManager.PERMISSION_GRANTED) return;
        try { if(SheetsSelection.read(c).isEmpty())return; } catch(Exception e){return;}
        JobScheduler scheduler = c.getSystemService(JobScheduler.class);
        if (scheduler==null || (!replace && scheduler.getPendingJob(SMS_WATCH_JOB)!=null)) return;
        scheduler.schedule(new JobInfo.Builder(SMS_WATCH_JOB,new ComponentName(c,SheetsSyncJob.class))
            .addTriggerContentUri(new JobInfo.TriggerContentUri(android.provider.Telephony.Sms.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
            .setTriggerContentUpdateDelay(1000).setTriggerContentMaxDelay(10000).build());
    }
    static boolean scanOffline(Context c) {
        if (!enabled(c)) return true;
        boolean ok = BalanceData.scanHistoryOutcome(c,null).succeeded();
        // Queue network-constrained work even if offline or the scan needs another attempt.
        schedule(c,true);
        return ok;
    }
    static void disable(Context c) {
        prefs(c).edit().putBoolean("enabled", false).commit();
        JobScheduler scheduler = c.getSystemService(JobScheduler.class);
        if (scheduler != null) { scheduler.cancel(PERIODIC_JOB); scheduler.cancel(NOW_JOB); scheduler.cancel(SMS_WATCH_JOB); }
    }
    static void show(Activity a) {
        android.content.SharedPreferences p = prefs(a);
        LinearLayout form = new LinearLayout(a);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(20 * a.getResources().getDisplayMetrics().density);
        form.setPadding(pad, pad/2, pad, pad/2);
        TextView info = new TextView(a);
        String lastStatus=p.getString("status","—");
        if("No accounts selected".equals(lastStatus))lastStatus=a.getString(R.string.sheets_no_accounts);
        if("Selection unavailable".equals(lastStatus))lastStatus=a.getString(R.string.sheets_account_sync_error);
        info.setText(a.getString(R.string.sheets_explanation) + "\n" +
            a.getString(R.string.sheets_last_status,lastStatus));
        form.addView(info);
        EditText url = new EditText(a);
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint(R.string.sheets_url);
        url.setText(p.getString("url", ""));
        form.addView(url);
        EditText token = new EditText(a);
        token.setSingleLine(true);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setHint(R.string.sheets_token);
        form.addView(token);
        Button testConnection = new Button(a);
        testConnection.setText(R.string.sheets_test_connection);
        form.addView(testConnection);
        Button testTransaction = new Button(a);
        testTransaction.setText(R.string.sheets_test_transaction);
        form.addView(testTransaction);
        TextView testStatus = new TextView(a);
        testStatus.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(testStatus);
        ScrollView scroll = new ScrollView(a);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle(R.string.sheets_sync)
            .setView(scroll).setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.sheets_disable, (d,w) -> disable(a))
            .setPositiveButton(R.string.sheets_save, null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setOnClickListener(v -> {
                String endpoint = url.getText().toString().trim();
                String secret = token.getText().toString().trim();
                try {
                    if (!validEndpoint(endpoint)) { url.setError(a.getString(R.string.sheets_invalid)); return; }
                    if (!endpoint.equals(p.getString("url","")) && secret.isEmpty()) {
                        token.setError(a.getString(R.string.sheets_invalid)); return;
                    }
                    String sealed = secret.isEmpty() ? p.getString("token", "") :
                        BalanceData.encryptStorePayload(secret);
                    if (sealed.isEmpty() || (!secret.isEmpty() && secret.length() < 32)) {
                        token.setError(a.getString(R.string.sheets_invalid)); return;
                    }
                    if (!p.edit().putString("url",endpoint).putString("token",sealed)
                        .putBoolean("enabled",true).putString("status","Pending").commit())
                        throw new IllegalStateException();
                    schedule(a,true);
                    dialog.dismiss();
                } catch (Exception ex) { Toast.makeText(a,R.string.sheets_invalid,Toast.LENGTH_LONG).show(); }
            }));
        testConnection.setOnClickListener(v -> runTest(a,dialog,p,url,token,testConnection,
            testTransaction,testStatus,false));
        testTransaction.setOnClickListener(v -> runTest(a,dialog,p,url,token,testConnection,
            testTransaction,testStatus,true));
        if (dialog.getWindow() != null)
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }
    /** Tests never scan SMS or change saved configuration. A blank token reuses the saved encrypted one. */
    private static void runTest(Activity a, AlertDialog dialog, SharedPreferences p, EditText url,
            EditText token, Button connection, Button transaction, TextView status, boolean write) {
        final String endpoint = url.getText().toString().trim();
        final String entered = token.getText().toString().trim();
        if (!validEndpoint(endpoint)) { url.setError(a.getString(R.string.sheets_invalid)); return; }
        if (entered.isEmpty() && (!endpoint.equals(p.getString("url","")) || p.getString("token","").isEmpty())) {
            token.setError(a.getString(R.string.sheets_invalid)); return;
        }
        if (!entered.isEmpty() && entered.length()<32) {
            token.setError(a.getString(R.string.sheets_invalid)); return;
        }
        connection.setEnabled(false); transaction.setEnabled(false);
        status.setText(R.string.sheets_testing);
        new Thread(() -> {
            int message = R.string.sheets_test_failed;
            try {
                String secret = entered.isEmpty() ? BalanceData.decryptStorePayload(p.getString("token","")) : entered;
                JSONObject request = new JSONObject().put("token",secret);
                String id = null;
                if (write) {
                    // Reuse a pending test identifier after a timeout so retry cannot duplicate a row.
                    JSONObject row;
                    String previous = p.getString("pending_test_row","");
                    if (endpoint.equals(p.getString("pending_test_url","")) && !previous.isEmpty()) row = new JSONObject(previous);
                    else row = testRow(System.currentTimeMillis());
                    if (!p.edit().putString("pending_test_url",endpoint).putString("pending_test_row",row.toString()).commit())
                        throw new IllegalStateException();
                    id = row.getString("id");
                    request.put("mode","test").put("rows",new JSONArray().put(row));
                } else request.put("rows",new JSONArray());
                JSONObject response = post(endpoint,request);
                if (response.optBoolean("ok")) {
                    JSONArray ids = response.getJSONArray("ids");
                    if (write && ids.length()==1 && id.equals(ids.getString(0))) {
                        // Acknowledged by server: the next deliberate test click makes a fresh row.
                        if (!p.edit().remove("pending_test_url").remove("pending_test_row").commit())
                            throw new IllegalStateException();
                        message = R.string.sheets_test_written;
                    } else if (!write && ids.length()==0) message = R.string.sheets_connected;
                }
            } catch (Exception ignored) { /* Never log credentials, request data, or response bodies. */ }
            final int result = message;
            a.runOnUiThread(() -> {
                if (!a.isFinishing() && dialog.isShowing()) {
                    status.setText(result);
                    connection.setEnabled(true); transaction.setEnabled(true);
                }
            });
        },"sheets-connection-test").start();
    }

    static JSONObject testRow(long date) throws Exception {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"));
        c.setTimeInMillis(date);
        JalaliCalendar j = JalaliCalendar.fromGregorian(c.get(Calendar.YEAR),
            c.get(Calendar.MONTH)+1,c.get(Calendar.DAY_OF_MONTH));
        byte[] nonce = new byte[32]; new SecureRandom().nextBytes(nonce);
        String id = Base64.encodeToString(nonce, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return new JSONObject().put("id",id).put("day",j.day).put("month",MONTHS[j.month-1])
            .put("amount",0).put("fullDate",SheetsDetails.fullDate(j)).put("time",SheetsDetails.timeAt(date,true));
    }
    static JSONObject row(Transaction t, long installed, byte[] key) throws Exception {
        if (t.date < installed || t.amount >= 0 || t.sig == null || t.sig.isEmpty()) return null;
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"));
        c.setTimeInMillis(t.date);
        JalaliCalendar j = JalaliCalendar.fromGregorian(c.get(Calendar.YEAR),
            c.get(Calendar.MONTH)+1,c.get(Calendar.DAY_OF_MONTH));
        String id = transactionId(t,key);
        return new JSONObject().put("id",id).put("day",j.day).put("month",MONTHS[j.month-1])
            .put("amount",java.math.BigDecimal.valueOf(t.amount).negate().movePointLeft(1))
            .put("fullDate",SheetsDetails.fullDate(j));
    }
    private static String transactionId(Transaction t,byte[] key) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key,"HmacSHA256"));
        return Base64.encodeToString(mac.doFinal(t.sig.getBytes(StandardCharsets.UTF_8)),
            Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
    static synchronized boolean run(Context c) throws Exception {
        if (!enabled(c)) return true;
        SharedPreferences p = prefs(c);
        java.util.Map<String,Long> selected=SheetsSelection.read(c);
        if(selected.isEmpty()){
            p.edit().putString("status","No accounts selected").apply();
            return true;
        }
        String url = p.getString("url","");
        String token = BalanceData.decryptStorePayload(p.getString("token",""));
        if (!validEndpoint(url)) throw new IllegalStateException();
        if (c.checkSelfPermission(android.Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED)
            throw new IllegalStateException();
        long installed = c.getPackageManager().getPackageInfo(c.getPackageName(),0).firstInstallTime;
        if (!BalanceData.scanHistoryOutcome(c,null).succeeded()) throw new IllegalStateException();
        String keyValue = p.getString("key",null);
        byte[] key;
        if (keyValue == null) {
            key = new byte[32]; new SecureRandom().nextBytes(key);
            if (!p.edit().putString("key",BalanceData.encryptStorePayload(Base64.encodeToString(key,Base64.NO_WRAP))).commit())
                throw new IllegalStateException();
        } else key = Base64.decode(BalanceData.decryptStorePayload(keyValue),Base64.NO_WRAP);
        java.util.Map<String,SheetsDetails> details;
        try { details=SheetsDetails.read(c,installed,t->{
            try{return SheetsSelection.allows(selected,t) && !p.getBoolean("sent."+transactionId(t,key),false);}
            catch(Exception e){return false;}
        }); } catch(Exception e){details=new java.util.HashMap<>();}
        // Page a stable store snapshot; bounded memory and batches, with no total transaction cap.
        // On interruption, revision change or timeout the next job starts at the beginning and skips
        // acknowledged IDs. A missed acknowledgment is replay-safe on the server.
        long deadline=android.os.SystemClock.elapsedRealtime()+240_000L;
        ArrayList<PendingRow> rows = new ArrayList<>(BATCH);
        TransactionStore.Page page = TransactionStore.page(c,-1,256);
        while (page!=null) {
            for (Transaction t:page.rows) {
                if (Thread.currentThread().isInterrupted() || android.os.SystemClock.elapsedRealtime()>=deadline)
                    return false;
                if(!SheetsSelection.allows(selected,t))continue;
                JSONObject r=row(t,installed,key);
                if (r==null || p.getBoolean("sent."+r.getString("id"),false)) continue;
                SheetsDetails d=details.get(BalanceData.noteKey(t));
                String time=d==null||d.time==null?SheetsDetails.timeAt(t.date,false)+" (زمان ثبت‌شده)":d.time;
                if(!time.isEmpty())r.put("time",time);
                if(d!=null&&d.destination!=null)r.put("destination",d.destination);
                // The original local ID and sent flags stay unchanged across upgrades.
                // Only attach cross-device evidence when the source establishes an event clock.
                String shared=SheetsIdentity.shared(token,t,d==null?null:d.time);
                if(shared!=null) {
                    r.put("fingerprint",shared);
                    r.put("device",SheetsIdentity.device(key));
                }
                rows.add(new PendingRow(t,r));
                if (rows.size()==BATCH) {
                    if (!sendBatch(c,p,url,token,rows)) return false;
                    rows.clear();
                }
            }
            if (!page.hasMore) break;
            page=TransactionStore.page(c,page,256);
        }
        if (!rows.isEmpty() && !sendBatch(c,p,url,token,rows)) return false;
        p.edit().putString("status",SheetsSelection.read(c).isEmpty()?"No accounts selected":"OK").apply();
        return true;
    }
    private static final class PendingRow {
        final Transaction transaction;
        final JSONObject payload;
        PendingRow(Transaction transaction,JSONObject payload){this.transaction=transaction;this.payload=payload;}
    }
    private static boolean sendBatch(Context c,SharedPreferences p,String url,String token,
            ArrayList<PendingRow> pending) throws Exception {
        if (!enabled(c) || !url.equals(p.getString("url","")) || Thread.currentThread().isInterrupted())
            return false;
        // Recheck local opt-in immediately before dispatch. Never put account keys into the payload.
        java.util.Map<String,Long> selected=SheetsSelection.read(c);
        ArrayList<JSONObject> rows=new ArrayList<>(pending.size());
        for(PendingRow entry:pending)
            if(SheetsSelection.allows(selected,entry.transaction))rows.add(entry.payload);
        if(rows.isEmpty())return true;
        if(!enabled(c)||!url.equals(p.getString("url",""))||Thread.currentThread().isInterrupted())return false;
        JSONObject request=new JSONObject().put("token",token).put("rows",new JSONArray(rows));
        JSONObject response=post(url,request);
        if (!response.optBoolean("ok")) throw new IllegalStateException();
        JSONArray ack=response.getJSONArray("ids");
        java.util.HashSet<String> ids=new java.util.HashSet<>();
        for (int i=0;i<ack.length();i++) ids.add(ack.getString(i));
        SharedPreferences.Editor edit=p.edit();
        for (JSONObject r:rows) {
            String id=r.getString("id");
            if (!ids.contains(id)) throw new IllegalStateException();
            edit.putBoolean("sent."+id,true);
        }
        if (!edit.putString("status","Pending").commit()) throw new IllegalStateException();
        return true;
    }
    private static JSONObject post(String endpoint,JSONObject body) throws Exception {
        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection)url.openConnection();
        try {
            conn.setInstanceFollowRedirects(false); conn.setConnectTimeout(15000); conn.setReadTimeout(30000);
            conn.setRequestMethod("POST"); conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type","application/json; charset=utf-8");
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(data.length);
            try (java.io.OutputStream out = conn.getOutputStream()) { out.write(data); }
            int code = conn.getResponseCode();
            if (code == 302 || code == 303) {
                URL next = new URL(url,conn.getHeaderField("Location"));
                if (!"https".equals(next.getProtocol()) || !"script.googleusercontent.com".equals(next.getHost()))
                    throw new IllegalStateException();
                conn.disconnect();
                conn = (HttpURLConnection)next.openConnection();
                conn.setInstanceFollowRedirects(false); conn.setConnectTimeout(15000); conn.setReadTimeout(30000);
                code = conn.getResponseCode();
            }
            if (code != 200) throw new IllegalStateException();
            try (InputStream in = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096]; int n;
                while ((n=in.read(buf))!=-1) { if (out.size()+n>65536) throw new IllegalStateException(); out.write(buf,0,n); }
                return new JSONObject(out.toString("UTF-8"));
            }
        } finally { conn.disconnect(); }
    }
}
