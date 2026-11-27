package com.blackstone.gateway;

import android.app.*;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.telephony.SmsManager;
import androidx.core.app.NotificationCompat;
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
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();

    private ScheduledExecutorService scheduler;
    private PowerManager.WakeLock wakeLock;
    private BroadcastReceiver smsSentReceiver;
    private static final String ACTION_SMS_SENT = "com.blackstone.gateway.SMS_SENT_ACTION";
    private static final Set<Integer> activeSmsIds = Collections.synchronizedSet(new HashSet<>());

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
                .setContentTitle("Blackstone OTP & SMS Gateway 🟢")
                .setContentText("Fast 24/7 OTP Engine Running • Tap to open")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build();

        startForeground(1, notification);
        startPolling();
        return START_STICKY;
    }

    private synchronized void startPolling() {
        if (scheduler != null && !scheduler.isShutdown()) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor();
        // Fast 2.5 second polling for instant OTP delivery
        scheduler.scheduleWithFixedDelay(this::fetchAndSendPendingSms, 500, 2500, TimeUnit.MILLISECONDS);
    }

    private void fetchAndSendPendingSms() {
        SharedPreferences pref = getSharedPreferences("GatewayPrefs", Context.MODE_PRIVATE);
        String serverUrl = pref.getString("server_url", "");
        String token = pref.getString("secret_token", "");
        int selectedSubId = pref.getInt("selected_sub_id", -1);

        if (serverUrl == null || serverUrl.trim().isEmpty()) {
            MainActivity.log("[CONFIG-ERROR] Endpoint URL is empty!");
            return;
        }
        serverUrl = serverUrl.trim().replaceAll("/+$", "");

        Request request = new Request.Builder()
                .url(serverUrl + "/api/device/sms/pending")
                .addHeader("X-SECRET-TOKEN", token)
                .addHeader("Accept", "application/json")
                .get()
                .build();

        try (Response response = client.newCall(request).execute()) {
            int code = response.code();

            if (code == 401) {
                MainActivity.log("[API-401] Secret Token Mismatch!");
                return;
            } else if (code == 404) {
                MainActivity.log("[API-404] Route /api/device/sms/pending not found!");
                return;
            } else if (code != 200) {
                MainActivity.log("[API-ERROR] Server HTTP " + code);
                return;
            }

            if (response.body() != null) {
                String jsonData = response.body().string();
                JSONArray array = new JSONArray(jsonData);

                if (array.length() > 0) {
                    MainActivity.log("[OTP-QUEUE] Dispatching " + array.length() + " SMS...");
                }

                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.getJSONObject(i);
                    int id = obj.getInt("id");
                    String phone = obj.getString("phone").trim();
                    String message = obj.getString("message");

                    if (activeSmsIds.contains(id)) continue;
                    activeSmsIds.add(id);

                    phone = normalizePhoneForSim(phone);
                    MainActivity.log("[SENDING] SMS #" + id + " -> " + phone);
                    sendPhysicalSms(id, phone, message, serverUrl, token, selectedSubId);

                    // Small 650ms spacing prevents Android/carrier rate-limit drops
                    if (i < array.length() - 1) {
                        Thread.sleep(650);
                    }
                }
            }
        } catch (Exception e) {
            MainActivity.log("[NET-ERROR] " + e.getMessage());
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
                MainActivity.log("[SMS-ERROR] SmsManager unavailable");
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
            activeSmsIds.remove(id);
            markSent(serverUrl, token, id, "failed");
            MainActivity.log("[SMS-ERROR] " + e.getMessage());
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

                if (getResultCode() == Activity.RESULT_OK) {
                    markSent(serverUrl, token, id, "sent");
                    MainActivity.log("[DELIVERED] SMS #" + id + " sent to " + phone);
                    MainActivity.countSent();
                } else {
                    activeSmsIds.remove(id);
                    markSent(serverUrl, token, id, "failed");
                    MainActivity.log("[DELIVERY-FAILED] SMS #" + id + " Code: " + getResultCode());
                }
            }
        };

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(smsSentReceiver, new IntentFilter(ACTION_SMS_SENT), Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(smsSentReceiver, new IntentFilter(ACTION_SMS_SENT));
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
                    if (!res.isSuccessful()) {
                        MainActivity.log("[MARK-WARN] HTTP " + res.code() + " for SMS #" + id);
                        activeSmsIds.remove(id);
                    }
                }
            } catch (Exception e) {
                activeSmsIds.remove(id);
                MainActivity.log("[MARK-ERR] " + e.getMessage());
            }
        }).start();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    "gateway_channel",
                    "Blackstone Gateway Service",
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
