package com.blackstone.gateway;

import android.Manifest;
import android.app.*;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telephony.SmsManager;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import okhttp3.*;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class GatewayService extends Service {
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();

    private ScheduledExecutorService scheduler;
    private PowerManager.WakeLock wakeLock;
    private BroadcastReceiver smsSentReceiver;
    private static final String ACTION_SMS_SENT = "com.blackstone.gateway.SMS_SENT_ACTION";
    private static final Set<Integer> activeSmsIds = Collections.synchronizedSet(new HashSet<>());
    private static final Set<Integer> pendingAckIds = Collections.synchronizedSet(new HashSet<>());

    private volatile int tickCounter = 0;
    private volatile String lastTickerText = "Initializing gateway...";
    private volatile boolean lastErrorLogged = false;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        registerSmsDeliveryReceiver();

        try {
            PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (powerManager != null) {
                wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Blackstone::WakeLock");
                wakeLock.acquire();
            }
        } catch (Exception ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, notificationIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0
        );

        Notification notification = new NotificationCompat.Builder(this, "gateway_channel")
                .setContentTitle("OTP & Pay Gateway Active 🟢")
                .setContentText("Running 24/7 even when locked or closed")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build();

        startForeground(1, notification);
        startLiveLoop();
        return START_STICKY;
    }

    private synchronized void startLiveLoop() {
        if (scheduler != null && !scheduler.isShutdown()) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor();
        // Live UI ticker runs every 1s; Server poll runs every 4s (firewall-safe)
        scheduler.scheduleWithFixedDelay(() -> {
            tickCounter++;
            if (tickCounter % 4 == 1) {
                fetchAndSendPendingSms();
            } else {
                int secLeft = 4 - ((tickCounter - 1) % 4);
                MainActivity.updateLiveTicker(lastTickerText + " • Next poll " + secLeft + "s");
            }
        }, 200, 1000, TimeUnit.MILLISECONDS);
    }

    private void fetchAndSendPendingSms() {
        SharedPreferences pref = getSharedPreferences("GatewayPrefs", Context.MODE_PRIVATE);
        String serverUrl = pref.getString("server_url", "");
        String token = pref.getString("secret_token", "");
        int selectedSubId = pref.getInt("selected_sub_id", -1);

        if (serverUrl == null || serverUrl.trim().isEmpty()) {
            lastTickerText = "CONFIG ERROR: Endpoint URL empty";
            MainActivity.updateLiveTicker(lastTickerText);
            MainActivity.updateConnectionBadge(false, "URL Empty", 0);
            return;
        }
        serverUrl = serverUrl.trim().replaceAll("/+$", "");

        long startMs = System.currentTimeMillis();
        Request request = new Request.Builder()
                .url(serverUrl + "/api/device/sms/pending")
                .addHeader("X-SECRET-TOKEN", token)
                .addHeader("Accept", "application/json")
                .get()
                .build();

        try (Response response = client.newCall(request).execute()) {
            long pingMs = System.currentTimeMillis() - startMs;
            int code = response.code();

            if (code == 401) {
                lastTickerText = "AUTH ERROR (401): Token Mismatch";
                MainActivity.updateLiveTicker(lastTickerText);
                MainActivity.updateConnectionBadge(false, "Token Mismatch (401)", pingMs);
                if (!lastErrorLogged) {
                    MainActivity.log("[API-401] Secret Token Mismatch!");
                    lastErrorLogged = true;
                }
                return;
            } else if (code != 200) {
                lastTickerText = "SERVER ERROR (HTTP " + code + ")";
                MainActivity.updateLiveTicker(lastTickerText);
                MainActivity.updateConnectionBadge(false, "HTTP " + code, pingMs);
                if (!lastErrorLogged) {
                    MainActivity.log("[API-ERROR] Server HTTP " + code);
                    lastErrorLogged = true;
                }
                return;
            }

            if (response.body() != null) {
                String jsonData = response.body().string();
                JSONArray array = new JSONArray(jsonData);

                if (lastErrorLogged) {
                    MainActivity.log("[RECOVERED] Server back online (200 OK)");
                    lastErrorLogged = false;
                }

                lastTickerText = "Connected (200 OK • " + pingMs + "ms) • Queue: " + array.length();
                MainActivity.updateLiveTicker(lastTickerText);
                MainActivity.updateConnectionBadge(true, "Connected (" + pingMs + "ms)", pingMs);

                if (array.length() > 0) {
                    MainActivity.log("[QUEUE] Found " + array.length() + " SMS to send!");
                }

                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    int id = obj.getInt("id");
                    String phone = obj.getString("phone").trim();
                    String message = obj.getString("message");

                    if (activeSmsIds.contains(id)) continue;
                    activeSmsIds.add(id);

                    phone = normalizePhoneForSim(phone);
                    MainActivity.log("[SENDING] SMS #" + id + " -> " + phone + " (SIM SubID: " + selectedSubId + ")");
                    sendPhysicalSms(id, phone, message, serverUrl, token, selectedSubId);

                    if (i < array.length() - 1) {
                        Thread.sleep(650);
                    }
                }
            }
        } catch (Exception e) {
            lastTickerText = "OFFLINE: " + e.getClass().getSimpleName();
            MainActivity.updateLiveTicker(lastTickerText);
            MainActivity.updateConnectionBadge(false, "Offline / Network Error", 0);
            if (!lastErrorLogged) {
                MainActivity.log("[NET-ERROR] " + e.getMessage());
                lastErrorLogged = true;
            }
        }
    }

    private String normalizePhoneForSim(String raw) {
        String cleaned = raw.replaceAll("[^0-9+]", "");
        if (cleaned.startsWith("8801") && cleaned.length() == 13) {
            return "0" + cleaned.substring(2);
        }
        if (cleaned.startsWith("+8801") && cleaned.length() == 14) {
            return "0" + cleaned.substring(3);
        }
        return cleaned;
    }

    private void sendPhysicalSms(int id, String phone, String message, String serverUrl, String token, int subId) {
        try {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                activeSmsIds.remove(id);
                markSent(serverUrl, token, id, "failed");
                MainActivity.log("[PERM-ERROR] SEND_SMS permission NOT granted! Allow in App Settings.");
                return;
            }

            SmsManager smsManager = null;

            if (subId != -1) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SmsManager defaultMgr = getSystemService(SmsManager.class);
                    if (defaultMgr != null) {
                        smsManager = defaultMgr.createForSubscriptionId(subId);
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                    smsManager = SmsManager.getSmsManagerForSubscriptionId(subId);
                }
            }

            if (smsManager == null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    smsManager = getSystemService(SmsManager.class);
                } else {
                    smsManager = SmsManager.getDefault();
                }
            }

            if (smsManager == null) {
                activeSmsIds.remove(id);
                markSent(serverUrl, token, id, "failed");
                MainActivity.log("[SMS-ERROR] SmsManager unavailable on device");
                return;
            }

            Intent sentIntent = new Intent(ACTION_SMS_SENT);
            sentIntent.setPackage(getPackageName());
            sentIntent.putExtra("sms_id", id);
            sentIntent.putExtra("server_url", serverUrl);
            sentIntent.putExtra("secret_token", token);
            sentIntent.putExtra("phone", phone);

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }

            PendingIntent pi = PendingIntent.getBroadcast(this, id, sentIntent, flags);
            pendingAckIds.add(id);

            // 20-second watchdog if SIM/ROM blocks background broadcast
            scheduler.schedule(() -> {
                if (pendingAckIds.remove(id)) {
                    activeSmsIds.remove(id);
                    markSent(serverUrl, token, id, "failed");
                    MainActivity.log("[TIMEOUT] SMS #" + id + " got no SIM response! Check Background SMS permission or SIM balance.");
                }
            }, 20, TimeUnit.SECONDS);

            ArrayList<String> parts = smsManager.divideMessage(message);
            if (parts.size() > 1) {
                ArrayList<PendingIntent> sentPIs = new ArrayList<>();
                sentPIs.add(pi);
                for (int p = 1; p < parts.size(); p++) {
                    sentPIs.add(null);
                }
                smsManager.sendMultipartTextMessage(phone, null, parts, sentPIs, null);
            } else {
                smsManager.sendTextMessage(phone, null, message, pi, null);
            }

        } catch (Exception e) {
            pendingAckIds.remove(id);
            activeSmsIds.remove(id);
            markSent(serverUrl, token, id, "failed");
            MainActivity.log("[SMS-ERROR] " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void registerSmsDeliveryReceiver() {
        smsSentReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int id = intent.getIntExtra("sms_id", 0);
                String serverUrl = intent.getStringExtra("server_url");
                String token = intent.getStringExtra("secret_token");
                String phone = intent.getStringExtra("phone");

                pendingAckIds.remove(id);

                int resultCode = getResultCode();
                if (resultCode == Activity.RESULT_OK) {
                    markSent(serverUrl, token, id, "sent");
                    MainActivity.log("[DELIVERED] SMS #" + id + " sent to " + phone + " ✅");
                    MainActivity.countSent();
                } else {
                    activeSmsIds.remove(id);
                    markSent(serverUrl, token, id, "failed");
                    MainActivity.log("[DELIVERY-FAILED] SMS #" + id + " ErrorCode=" + resultCode + " (" + explainSmsError(resultCode) + ")");
                }
            }
        };

        // RECEIVER_EXPORTED is needed on Android 13/14 so System Telephony can deliver ACTION_SMS_SENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(smsSentReceiver, new IntentFilter(ACTION_SMS_SENT), Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(smsSentReceiver, new IntentFilter(ACTION_SMS_SENT));
        }
    }

    private String explainSmsError(int code) {
        switch (code) {
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE: return "No balance / Blocked by MIUI / Carrier reject";
            case SmsManager.RESULT_ERROR_RADIO_OFF: return "SIM Radio / Airplane Mode";
            case SmsManager.RESULT_ERROR_NULL_PDU: return "Invalid PDU";
            case SmsManager.RESULT_ERROR_NO_SERVICE: return "No SIM Signal";
            case SmsManager.RESULT_ERROR_LIMIT_EXCEEDED: return "SMS Limit Exceeded";
            default: return "Code " + code;
        }
    }

    private void markSent(String serverUrl, String token, int id, String status) {
        new Thread(() -> {
            try {
                JSONObject json = new JSONObject();
                json.put("id", id);
                json.put("status", status);

                RequestBody body = RequestBody.create(
                        json.toString(), MediaType.parse("application/json; charset=utf-8")
                );
                Request req = new Request.Builder()
                        .url(serverUrl + "/api/device/sms/mark-sent")
                        .addHeader("X-SECRET-TOKEN", token)
                        .post(body)
                        .build();

                try (Response res = client.newCall(req).execute()) {
                    if (res.isSuccessful()) {
                    
                        activeSmsIds.remove(id);
                        pendingAckIds.remove(id);
                    
                        MainActivity.log(
                            "[SERVER-SYNC] SMS #" + id +
                            " marked as '" + status + "'"
                        );
                    
                    } else {
                    
                        activeSmsIds.remove(id);
                    
                        MainActivity.log(
                            "[SYNC-FAIL] mark-sent HTTP " + res.code()
                        );
                    }
                }
            } catch (Exception e) {
                activeSmsIds.remove(id);
                MainActivity.log("[SYNC-ERR] " + e.getMessage());
            }
        }).start();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        SharedPreferences pref = getSharedPreferences("GatewayPrefs", Context.MODE_PRIVATE);
        if (pref.getBoolean("service_running", false)) {
            Intent restartIntent = new Intent(getApplicationContext(), GatewayService.class);
            int flags = PendingIntent.FLAG_ONE_SHOT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent restartPendingIntent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                restartPendingIntent = PendingIntent.getForegroundService(getApplicationContext(), 99, restartIntent, flags);
            } else {
                restartPendingIntent = PendingIntent.getService(getApplicationContext(), 99, restartIntent, flags);
            }
            AlarmManager alarmManager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (alarmManager != null) {
                alarmManager.setAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + 1500,
                        restartPendingIntent
                );
            }
        }
        super.onTaskRemoved(rootIntent);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    "gateway_channel",
                    "OTP & Pay Gateway Service",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Running Gateway 24/7 background service");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onDestroy() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        if (smsSentReceiver != null) {
            try {
                unregisterReceiver(smsSentReceiver);
            } catch (Exception ignored) {}
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
