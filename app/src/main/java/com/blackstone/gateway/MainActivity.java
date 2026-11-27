package com.blackstone.gateway;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class MainActivity extends AppCompatActivity {
    private static MainActivity instance;

    private EditText etUrl, etToken, etTestPhone;
    private Spinner spSimSelector, spLauncherStyle;
    private SwitchCompat vpnSwitch;
    private TextView tvSwitchTitle, tvSwitchSub, tvServerBadge, tvLiveTicker, tvSentCount, tvPayCount, tvConsole, tvBatteryStatus;
    private Button btnSaveTest, btnBatteryFix, btnApplyIcon, btnTestSms;
    private ImageView ivLauncherPreview;
    private LinearLayout vpnCard, batteryCard;
    private ScrollView consoleScrollView;

    private final List<SubscriptionInfo> availableSims = new ArrayList<>();
    private final Deque<String> consoleLines = new ArrayDeque<>();
    private static final int MAX_CONSOLE_LINES = 60;

    private int selectedSubId = -1;
    private int sentCount = 0;
    private int payCount = 0;

    private final String[] aliasNames = {
            "com.blackstone.gateway.AliasGateway",
            "com.blackstone.gateway.AliasSmsHub",
            "com.blackstone.gateway.AliasPaySync",
            "com.blackstone.gateway.AliasNode"
    };
    private final String[] aliasLabels = {
            "OTP & Pay Gateway",
            "SMS OTP Hub",
            "PaySync Node",
            "Gateway Service"
    };
    private final int[] aliasIcons = {
            R.drawable.ic_brand_gateway,
            R.drawable.ic_brand_sms,
            R.drawable.ic_brand_pay,
            R.drawable.ic_brand_node
    };

    private final OkHttpClient testClient = new OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build();

    public static MainActivity getInstance() {
        return instance;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        instance = this;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(Color.parseColor("#050811"));
        }

        ScrollView rootScrollView = new ScrollView(this);
        rootScrollView.setBackgroundColor(Color.parseColor("#070C18"));
        rootScrollView.setFillViewport(true);
        rootScrollView.setFitsSystemWindows(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(28));
        rootScrollView.addView(root);

        // HEADER
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView tvTitle = new TextView(this);
        tvTitle.setText("OTP & PAY GATEWAY");
        tvTitle.setTextSize(21);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTitle.setLetterSpacing(0.06f);
        header.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText("24/7 SMS OTP & Payment Sync Engine");
        tvSub.setTextSize(11.5f);
        tvSub.setTextColor(Color.parseColor("#64748B"));
        tvSub.setPadding(0, dp(4), 0, dp(10));
        header.addView(tvSub);

        tvServerBadge = new TextView(this);
        tvServerBadge.setText("⚪ SERVER: WAITING");
        tvServerBadge.setTextSize(11);
        tvServerBadge.setTypeface(Typeface.DEFAULT_BOLD);
        tvServerBadge.setTextColor(Color.parseColor("#CBD5E1"));
        tvServerBadge.setPadding(dp(12), dp(5), dp(12), dp(5));
        tvServerBadge.setBackground(createPillDrawable("#0F172A", "#334155"));
        header.addView(tvServerBadge);

        View topSpace = new View(this);
        topSpace.setLayoutParams(new LinearLayout.LayoutParams(1, dp(14)));
        header.addView(topSpace);

        root.addView(header);

        // MASTER GATEWAY SWITCH CARD
        vpnCard = new LinearLayout(this);
        vpnCard.setOrientation(LinearLayout.HORIZONTAL);
        vpnCard.setGravity(Gravity.CENTER_VERTICAL);
        vpnCard.setPadding(dp(18), dp(16), dp(18), dp(16));
        vpnCard.setBackground(createCardDrawable("#0E1626", "#1E293B"));

        LinearLayout switchMeta = new LinearLayout(this);
        switchMeta.setOrientation(LinearLayout.VERTICAL);
        switchMeta.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvSwitchTitle = new TextView(this);
        tvSwitchTitle.setText("GATEWAY DISCONNECTED 🔴");
        tvSwitchTitle.setTextSize(14);
        tvSwitchTitle.setTextColor(Color.parseColor("#94A3B8"));
        tvSwitchTitle.setTypeface(Typeface.DEFAULT_BOLD);
        switchMeta.addView(tvSwitchTitle);

        tvSwitchSub = new TextView(this);
        tvSwitchSub.setText("Turn ON to send OTP SMS 24/7");
        tvSwitchSub.setTextSize(11);
        tvSwitchSub.setTextColor(Color.parseColor("#64748B"));
        tvSwitchSub.setPadding(0, dp(3), 0, 0);
        switchMeta.addView(tvSwitchSub);

        vpnCard.addView(switchMeta);

        vpnSwitch = new SwitchCompat(this);
        vpnSwitch.setShowText(false);
        setSwitchColors(false);
        vpnCard.addView(vpnSwitch);

        root.addView(vpnCard);

        // BATTERY CARD
        batteryCard = new LinearLayout(this);
        batteryCard.setOrientation(LinearLayout.HORIZONTAL);
        batteryCard.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams batParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        batParams.topMargin = dp(12);
        batteryCard.setLayoutParams(batParams);
        batteryCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        batteryCard.setBackground(createCardDrawable("#1E1B10", "#F59E0B"));

        tvBatteryStatus = new TextView(this);
        tvBatteryStatus.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvBatteryStatus.setText("⚡ Allow 24/7 Background (Lock Screen Mode)");
        tvBatteryStatus.setTextColor(Color.parseColor("#FDE68A"));
        tvBatteryStatus.setTextSize(11.5f);
        tvBatteryStatus.setTypeface(Typeface.DEFAULT_BOLD);
        batteryCard.addView(tvBatteryStatus);

        btnBatteryFix = new Button(this);
        btnBatteryFix.setText("ALLOW");
        btnBatteryFix.setTextSize(11);
        btnBatteryFix.setTypeface(Typeface.DEFAULT_BOLD);
        btnBatteryFix.setTextColor(Color.BLACK);
        btnBatteryFix.setBackground(createPillDrawable("#F59E0B", "#F59E0B"));
        btnBatteryFix.setPadding(dp(12), dp(4), dp(12), dp(4));
        btnBatteryFix.setOnClickListener(v -> requestBatteryExemption());
        batteryCard.addView(btnBatteryFix);

        root.addView(batteryCard);

        // STATS ROW
        LinearLayout statsRow = new LinearLayout(this);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setPadding(0, dp(14), 0, dp(14));
        statsRow.setWeightSum(2f);

        LinearLayout cardSms = createStatCard("OTP / SMS SENT", "0", "#00D2FF");
        tvSentCount = (TextView) cardSms.getChildAt(1);
        statsRow.addView(cardSms);

        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(dp(12), ViewGroup.LayoutParams.MATCH_PARENT));
        statsRow.addView(spacer);

        LinearLayout cardPay = createStatCard("PAYMENTS CAPTURED", "0", "#00E676");
        tvPayCount = (TextView) cardPay.getChildAt(1);
        statsRow.addView(cardPay);

        root.addView(statsRow);

        // SITE & GATEWAY CONFIGURATION
        LinearLayout configBox = new LinearLayout(this);
        configBox.setOrientation(LinearLayout.VERTICAL);
        configBox.setPadding(dp(16), dp(16), dp(16), dp(16));
        configBox.setBackground(createCardDrawable("#0D1629", "#1E293B"));

        TextView tvCfgTitle = new TextView(this);
        tvCfgTitle.setText("SITE & GATEWAY CONFIGURATION");
        tvCfgTitle.setTextSize(11);
        tvCfgTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvCfgTitle.setTextColor(Color.parseColor("#38BDF8"));
        tvCfgTitle.setPadding(0, 0, 0, dp(8));
        configBox.addView(tvCfgTitle);

        configBox.addView(createInputLabel("SELECT OUTGOING SIM CARD"));
        spSimSelector = new Spinner(this);
        spSimSelector.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
        spSimSelector.setBackground(createCardDrawable("#050A14", "#00D2FF"));
        spSimSelector.setPadding(dp(12), 0, dp(12), 0);
        configBox.addView(spSimSelector);

        configBox.addView(createInputLabel("SITE ENDPOINT URL"));
        etUrl = createStyledInput("https://blackstonetype.com");
        configBox.addView(etUrl);

        configBox.addView(createInputLabel("SECRET ACCESS TOKEN"));
        etToken = createStyledInput("WELLINGTON_MY_SECRET_KEY_9988");
        configBox.addView(etToken);

        btnSaveTest = new Button(this);
        btnSaveTest.setText("SAVE & TEST CONNECTION");
        btnSaveTest.setTextColor(Color.WHITE);
        btnSaveTest.setTextSize(13);
        btnSaveTest.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        btnParams.topMargin = dp(14);
        btnSaveTest.setLayoutParams(btnParams);
        btnSaveTest.setBackground(createPillDrawable("#2563EB", "#38BDF8"));
        configBox.addView(btnSaveTest);

        root.addView(configBox);

        // DIRECT SIM TEST SMS CARD
        LinearLayout testSmsBox = new LinearLayout(this);
        testSmsBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams testParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        testParams.topMargin = dp(14);
        testSmsBox.setLayoutParams(testParams);
        testSmsBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        testSmsBox.setBackground(createCardDrawable("#0D1629", "#1E293B"));

        TextView tvTestTitle = new TextView(this);
        tvTestTitle.setText("DIRECT SIM SMS TEST (CHECK IF SIM CAN SEND)");
        tvTestTitle.setTextSize(10.5f);
        tvTestTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvTestTitle.setTextColor(Color.parseColor("#FBBF24"));
        tvTestTitle.setPadding(0, 0, 0, dp(8));
        testSmsBox.addView(tvTestTitle);

        LinearLayout testRow = new LinearLayout(this);
        testRow.setOrientation(LinearLayout.HORIZONTAL);
        testRow.setGravity(Gravity.CENTER_VERTICAL);

        etTestPhone = createStyledInput("01XXXXXXXXX");
        LinearLayout.LayoutParams tpParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        tpParams.rightMargin = dp(8);
        etTestPhone.setLayoutParams(tpParams);
        testRow.addView(etTestPhone);

        btnTestSms = new Button(this);
        btnTestSms.setText("SEND TEST");
        btnTestSms.setTextColor(Color.BLACK);
        btnTestSms.setTextSize(12);
        btnTestSms.setTypeface(Typeface.DEFAULT_BOLD);
        btnTestSms.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        btnTestSms.setPadding(dp(16), 0, dp(16), 0);
        btnTestSms.setBackground(createPillDrawable("#F59E0B", "#FBBF24"));
        testRow.addView(btnTestSms);

        testSmsBox.addView(testRow);
        root.addView(testSmsBox);

        // LAUNCHER ICON & NAME CUSTOMIZER CARD
        LinearLayout iconBox = new LinearLayout(this);
        iconBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams iconBoxParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iconBoxParams.topMargin = dp(14);
        iconBox.setLayoutParams(iconBoxParams);
        iconBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        iconBox.setBackground(createCardDrawable("#0D1629", "#1E293B"));

        TextView tvIconTitle = new TextView(this);
        tvIconTitle.setText("APP LAUNCHER ICON & NAME");
        tvIconTitle.setTextSize(11);
        tvIconTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvIconTitle.setTextColor(Color.parseColor("#34D399"));
        tvIconTitle.setPadding(0, 0, 0, dp(10));
        iconBox.addView(tvIconTitle);

        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.HORIZONTAL);
        iconRow.setGravity(Gravity.CENTER_VERTICAL);

        ivLauncherPreview = new ImageView(this);
        LinearLayout.LayoutParams imgParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        imgParams.rightMargin = dp(12);
        ivLauncherPreview.setLayoutParams(imgParams);
        ivLauncherPreview.setImageResource(aliasIcons[0]);
        iconRow.addView(ivLauncherPreview);

        spLauncherStyle = new Spinner(this);
        spLauncherStyle.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1f));
        spLauncherStyle.setBackground(createCardDrawable("#050A14", "#10B981"));
        spLauncherStyle.setPadding(dp(12), 0, dp(12), 0);
        ArrayAdapter<String> iconAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, aliasLabels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView v = (TextView) super.getView(position, convertView, parent);
                v.setTextColor(Color.WHITE);
                v.setTextSize(13);
                v.setTypeface(Typeface.DEFAULT_BOLD);
                return v;
            }
        };
        spLauncherStyle.setAdapter(iconAdapter);
        iconRow.addView(spLauncherStyle);
        iconBox.addView(iconRow);

        btnApplyIcon = new Button(this);
        btnApplyIcon.setText("APPLY LAUNCHER ICON & NAME");
        btnApplyIcon.setTextColor(Color.WHITE);
        btnApplyIcon.setTextSize(12);
        btnApplyIcon.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams applyParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        applyParams.topMargin = dp(10);
        btnApplyIcon.setLayoutParams(applyParams);
        btnApplyIcon.setBackground(createPillDrawable("#059669", "#10B981"));
        iconBox.addView(btnApplyIcon);

        root.addView(iconBox);

        // DEDICATED 1-SECOND LIVE TICKER BAR
        TextView tvConsoleTitle = new TextView(this);
        tvConsoleTitle.setText("SMS & ERROR LOGS (PERSISTENT)");
        tvConsoleTitle.setTextSize(11);
        tvConsoleTitle.setTypeface(Typeface.DEFAULT_BOLD);
        tvConsoleTitle.setTextColor(Color.parseColor("#94A3B8"));
        tvConsoleTitle.setPadding(dp(4), dp(16), 0, dp(6));
        root.addView(tvConsoleTitle);

        tvLiveTicker = new TextView(this);
        tvLiveTicker.setText("[LIVE] Waiting for switch ON...");
        tvLiveTicker.setTextSize(11);
        tvLiveTicker.setTypeface(Typeface.MONOSPACE);
        tvLiveTicker.setTextColor(Color.parseColor("#34D399"));
        tvLiveTicker.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams tickerParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tickerParams.bottomMargin = dp(8);
        tvLiveTicker.setLayoutParams(tickerParams);
        tvLiveTicker.setBackground(createCardDrawable("#061B16", "#059669"));
        root.addView(tvLiveTicker);

        // PERSISTENT EVENT CONSOLE
        consoleScrollView = new ScrollView(this);
        consoleScrollView.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(175)));
        consoleScrollView.setBackground(createCardDrawable("#030712", "#0F172A"));
        consoleScrollView.setPadding(dp(12), dp(12), dp(12), dp(12));

        tvConsole = new TextView(this);
        tvConsole.setTextSize(10.5f);
        tvConsole.setTypeface(Typeface.MONOSPACE);
        tvConsole.setTextColor(Color.parseColor("#38BDF8"));
        tvConsole.setLineSpacing(dp(3), 1f);
        consoleScrollView.addView(tvConsole);
        addLog("[SYSTEM] Node ready. Logs stay visible here.");

        root.addView(consoleScrollView);

        setContentView(rootScrollView);

        // PREFERENCES
        SharedPreferences pref = getSharedPreferences("GatewayPrefs", Context.MODE_PRIVATE);
        etUrl.setText(pref.getString("server_url", "https://blackstonetype.com"));
        etToken.setText(pref.getString("secret_token", "WELLINGTON_MY_SECRET_KEY_9988"));
        selectedSubId = pref.getInt("selected_sub_id", -1);

        int savedAliasIdx = pref.getInt("launcher_style_idx", 0);
        if (savedAliasIdx >= 0 && savedAliasIdx < aliasLabels.length) {
            spLauncherStyle.setSelection(savedAliasIdx);
            ivLauncherPreview.setImageResource(aliasIcons[savedAliasIdx]);
        }

        spLauncherStyle.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                ivLauncherPreview.setImageResource(aliasIcons[position]);
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        btnApplyIcon.setOnClickListener(v -> applyLauncherStyle(spLauncherStyle.getSelectedItemPosition(), pref));
        btnSaveTest.setOnClickListener(v -> saveAndTestConnection(pref));
        btnTestSms.setOnClickListener(v -> sendDirectTestSms());

        requestAllPermissions();
        loadSimCards();
        refreshBatteryBanner();

        spSimSelector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position < availableSims.size()) {
                    SubscriptionInfo info = availableSims.get(position);
                    selectedSubId = info.getSubscriptionId();
                    pref.edit().putInt("selected_sub_id", selectedSubId).apply();
                    addLog("[SIM] Selected: " + info.getDisplayName() + " (Slot " + (info.getSimSlotIndex() + 1) + ", SubID=" + selectedSubId + ")");
                }
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        vpnSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            String url = etUrl.getText().toString().trim().replaceAll("/+$", "");
            String token = etToken.getText().toString().trim();

            pref.edit()
                .putString("server_url", url)
                .putString("secret_token", token)
                .putBoolean("service_running", isChecked)
                .putInt("selected_sub_id", selectedSubId)
                .apply();

            Intent serviceIntent = new Intent(this, GatewayService.class);

            if (isChecked) {
                ContextCompat.startForegroundService(this, serviceIntent);
                updateVpnUi(true);
                addLog("[ENGINE] Master Switch ON • Polling every 4s.");
            } else {
                stopService(serviceIntent);
                updateVpnUi(false);
                updateConnectionBadge(false, "Stopped", 0);
                updateLiveTicker("Gateway stopped.");
                addLog("[ENGINE] Master Switch OFF.");
            }
        });

        if (pref.getBoolean("service_running", false)) {
            vpnSwitch.setChecked(true);
        }
    }

    private void sendDirectTestSms() {
        String phone = etTestPhone.getText().toString().trim().replaceAll("[^0-9+]", "");
        if (phone.length() < 11) {
            Toast.makeText(this, "Enter 11-digit number like 01955069524", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            addLog("[TEST-SMS] SEND_SMS permission denied! Requesting...");
            requestAllPermissions();
            return;
        }

        String action = "com.blackstone.gateway.TEST_SMS_ACTION";
        BroadcastReceiver testReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int code = getResultCode();
                if (code == Activity.RESULT_OK) {
                    addLog("[TEST-SMS] DELIVERED to " + phone + " ✅");
                    Toast.makeText(MainActivity.this, "Test SMS Sent!", Toast.LENGTH_SHORT).show();
                } else {
                    addLog("[TEST-SMS] FAILED! ErrorCode=" + code);
                    Toast.makeText(MainActivity.this, "Test SMS Failed! Code=" + code, Toast.LENGTH_LONG).show();
                }
                try { unregisterReceiver(this); } catch (Exception ignored) {}
            }
        };

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(testReceiver, new IntentFilter(action), Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(testReceiver, new IntentFilter(action));
        }

        try {
            SmsManager mgr = null;
            if (selectedSubId != -1) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SmsManager def = getSystemService(SmsManager.class);
                    if (def != null) mgr = def.createForSubscriptionId(selectedSubId);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                    mgr = SmsManager.getSmsManagerForSubscriptionId(selectedSubId);
                }
            }
            if (mgr == null) {
                mgr = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? getSystemService(SmsManager.class)
                        : SmsManager.getDefault();
            }

            Intent i = new Intent(action);
            i.setPackage(getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getBroadcast(this, 9999, i, flags);

            addLog("[TEST-SMS] Sending test SMS to " + phone + " (SubID=" + selectedSubId + ")...");
            mgr.sendTextMessage(phone, null, "Test OTP SMS from Gateway SIM.", pi, null);
        } catch (Exception e) {
            addLog("[TEST-SMS] EXCEPTION: " + e.getMessage());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshBatteryBanner();
    }

    private void saveAndTestConnection(SharedPreferences pref) {
        String url = etUrl.getText().toString().trim().replaceAll("/+$", "");
        String token = etToken.getText().toString().trim();

        if (url.isEmpty() || !url.startsWith("http")) {
            Toast.makeText(this, "Enter valid URL starting with https://", Toast.LENGTH_SHORT).show();
            return;
        }

        pref.edit()
            .putString("server_url", url)
            .putString("secret_token", token)
            .putInt("selected_sub_id", selectedSubId)
            .apply();

        btnSaveTest.setEnabled(false);
        btnSaveTest.setText("TESTING CONNECTION...");
        setBadgeUi("🟡 TESTING CONNECTION...", "#1E293B", "#F59E0B", "#FDE68A");
        addLog("[TEST] Connecting to " + url + "/api/device/sms/pending");

        new Thread(() -> {
            long startMs = System.currentTimeMillis();
            Request req = new Request.Builder()
                    .url(url + "/api/device/sms/pending")
                    .addHeader("X-SECRET-TOKEN", token)
                    .addHeader("Accept", "application/json")
                    .get()
                    .build();

            try (Response res = testClient.newCall(req).execute()) {
                long ping = System.currentTimeMillis() - startMs;
                int code = res.code();
                String body = res.body() != null ? res.body().string() : "";

                runOnUiThread(() -> {
                    btnSaveTest.setEnabled(true);
                    btnSaveTest.setText("SAVE & TEST CONNECTION");

                    if (code == 200) {
                        int qCount = 0;
                        try { qCount = new JSONArray(body).length(); } catch (Exception ignored) {}
                        setBadgeUi("🟢 CONNECTED • 200 OK (" + ping + "ms)", "#064E3B", "#10B981", "#6EE7B7");
                        addLog("[TEST-OK] Saved & Connected! Queue: " + qCount + " (" + ping + "ms)");
                        Toast.makeText(this, "Connected to server successfully!", Toast.LENGTH_SHORT).show();
                    } else if (code == 401) {
                        setBadgeUi("🔴 TOKEN MISMATCH (HTTP 401)", "#450A0A", "#EF4444", "#FCA5A5");
                        addLog("[TEST-FAIL] HTTP 401: Secret Access Token mismatch!");
                    } else {
                        setBadgeUi("🔴 SERVER ERROR (HTTP " + code + ")", "#450A0A", "#EF4444", "#FCA5A5");
                        addLog("[TEST-FAIL] HTTP " + code);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnSaveTest.setEnabled(true);
                    btnSaveTest.setText("SAVE & TEST CONNECTION");
                    setBadgeUi("🔴 CANNOT REACH SERVER", "#450A0A", "#EF4444", "#FCA5A5");
                    addLog("[TEST-ERR] " + e.getMessage());
                });
            }
        }).start();
    }

    private void applyLauncherStyle(int chosenIdx, SharedPreferences pref) {
        PackageManager pm = getPackageManager();
        for (int i = 0; i < aliasNames.length; i++) {
            int state = (i == chosenIdx)
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            pm.setComponentEnabledSetting(
                    new ComponentName(this, aliasNames[i]),
                    state,
                    PackageManager.DONT_KILL_APP
            );
        }
        pref.edit().putInt("launcher_style_idx", chosenIdx).apply();
        addLog("[ICON] Launcher changed to: " + aliasLabels[chosenIdx]);
        Toast.makeText(this, "Launcher updated to \"" + aliasLabels[chosenIdx] + "\"!", Toast.LENGTH_LONG).show();
    }

    private void refreshBatteryBanner() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            boolean ignoring = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
            if (ignoring) {
                tvBatteryStatus.setText("🛡️ 24/7 Lock-Screen Mode: ACTIVE");
                tvBatteryStatus.setTextColor(Color.parseColor("#6EE7B7"));
                batteryCard.setBackground(createCardDrawable("#06291E", "#10B981"));
                btnBatteryFix.setVisibility(View.GONE);
            } else {
                tvBatteryStatus.setText("⚡ Tap ALLOW so SMS works when locked/closed");
                tvBatteryStatus.setTextColor(Color.parseColor("#FDE68A"));
                batteryCard.setBackground(createCardDrawable("#1E1B10", "#F59E0B"));
                btnBatteryFix.setVisibility(View.VISIBLE);
            }
        } else {
            batteryCard.setVisibility(View.GONE);
        }
    }

    private void requestBatteryExemption() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        }
    }

    private void loadSimCards() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            addLog("[PERM] Waiting for READ_PHONE_STATE permission...");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            SubscriptionManager sm = (SubscriptionManager) getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            if (sm != null) {
                List<SubscriptionInfo> list = sm.getActiveSubscriptionInfoList();
                if (list != null && !list.isEmpty()) {
                    availableSims.clear();
                    availableSims.addAll(list);

                    List<String> simLabels = new ArrayList<>();
                    int selectIndex = 0;
                    for (int i = 0; i < list.size(); i++) {
                        SubscriptionInfo info = list.get(i);
                        simLabels.add("[SIM " + (info.getSimSlotIndex() + 1) + "] " + info.getDisplayName());
                        if (info.getSubscriptionId() == selectedSubId) {
                            selectIndex = i;
                        }
                    }

                    ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, simLabels) {
                        @Override
                        public View getView(int position, View convertView, ViewGroup parent) {
                            TextView v = (TextView) super.getView(position, convertView, parent);
                            v.setTextColor(Color.WHITE);
                            v.setTextSize(13);
                            v.setTypeface(Typeface.DEFAULT_BOLD);
                            return v;
                        }
                    };
                    spSimSelector.setAdapter(adapter);
                    spSimSelector.setSelection(selectIndex);
                } else {
                    addLog("[SIM-WARN] No active SIM cards detected!");
                }
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        loadSimCards();
        boolean smsGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED;
        addLog(smsGranted ? "[PERM] SEND_SMS Granted ✅" : "[PERM-ERR] SEND_SMS Denied ❌");
    }

    private void updateVpnUi(boolean isConnected) {
        setSwitchColors(isConnected);
        if (isConnected) {
            tvSwitchTitle.setText("GATEWAY CONNECTED 🟢");
            tvSwitchTitle.setTextColor(Color.parseColor("#00E676"));
            tvSwitchSub.setText("Active 24/7 • Works even if locked or closed");
            vpnCard.setBackground(createCardDrawable("#08221B", "#00E676"));
        } else {
            tvSwitchTitle.setText("GATEWAY DISCONNECTED 🔴");
            tvSwitchTitle.setTextColor(Color.parseColor("#94A3B8"));
            tvSwitchSub.setText("Turn ON to send OTP SMS 24/7");
            vpnCard.setBackground(createCardDrawable("#0E1626", "#1E293B"));
        }
    }

    private void setSwitchColors(boolean active) {
        int thumbColor = active ? Color.parseColor("#00E676") : Color.parseColor("#64748B");
        int trackColor = active ? Color.parseColor("#0B3D2E") : Color.parseColor("#1E293B");
        vpnSwitch.setThumbTintList(ColorStateList.valueOf(thumbColor));
        vpnSwitch.setTrackTintList(ColorStateList.valueOf(trackColor));
    }

    public static void updateLiveTicker(String text) {
        if (instance != null) {
            new Handler(Looper.getMainLooper()).post(() -> {
                String time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
                instance.tvLiveTicker.setText("[" + time + "] " + text);
            });
        }
    }

    public static void updateConnectionBadge(boolean ok, String label, long pingMs) {
        if (instance != null) {
            new Handler(Looper.getMainLooper()).post(() -> {
                if (ok) {
                    instance.setBadgeUi("🟢 SERVER: " + label.toUpperCase(Locale.ROOT), "#064E3B", "#10B981", "#6EE7B7");
                } else {
                    instance.setBadgeUi("🔴 SERVER: " + label.toUpperCase(Locale.ROOT), "#450A0A", "#EF4444", "#FCA5A5");
                }
            });
        }
    }

    private void setBadgeUi(String text, String bg, String stroke, String textColor) {
        tvServerBadge.setText(text);
        tvServerBadge.setTextColor(Color.parseColor(textColor));
        tvServerBadge.setBackground(createPillDrawable(bg, stroke));
    }

    public static void log(String message) {
        if (instance != null) {
            new Handler(Looper.getMainLooper()).post(() -> instance.addLog(message));
        }
    }

    public static void countSent() {
        if (instance != null) {
            new Handler(Looper.getMainLooper()).post(() -> {
                instance.sentCount++;
                instance.tvSentCount.setText(String.valueOf(instance.sentCount));
            });
        }
    }

    public static void countPayment() {
        if (instance != null) {
            new Handler(Looper.getMainLooper()).post(() -> {
                instance.payCount++;
                instance.tvPayCount.setText(String.valueOf(instance.payCount));
            });
        }
    }

    private void addLog(String text) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        consoleLines.addLast("[" + time + "] " + text);
        while (consoleLines.size() > MAX_CONSOLE_LINES) {
            consoleLines.removeFirst();
        }
        StringBuilder sb = new StringBuilder();
        for (String line : consoleLines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        tvConsole.setText(sb.toString());
        consoleScrollView.post(() -> consoleScrollView.fullScroll(View.FOCUS_DOWN));
    }

    private LinearLayout createStatCard(String label, String value, String accentColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(createCardDrawable("#0D1629", "#1E293B"));

        TextView tvLabel = new TextView(this);
        tvLabel.setText(label);
        tvLabel.setTextSize(9.5f);
        tvLabel.setTextColor(Color.parseColor("#64748B"));
        tvLabel.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(tvLabel);

        TextView tvVal = new TextView(this);
        tvVal.setText(value);
        tvVal.setTextSize(23);
        tvVal.setTextColor(Color.parseColor(accentColor));
        tvVal.setTypeface(Typeface.DEFAULT_BOLD);
        tvVal.setPadding(0, dp(3), 0, 0);
        card.addView(tvVal);

        return card;
    }

    private TextView createInputLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(10);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor("#94A3B8"));
        tv.setPadding(0, dp(10), 0, dp(5));
        return tv;
    }

    private EditText createStyledInput(String hint) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor("#475569"));
        et.setTextColor(Color.WHITE);
        et.setTextSize(13);
        et.setTypeface(Typeface.MONOSPACE);
        et.setSingleLine(true);
        et.setPadding(dp(14), dp(12), dp(14), dp(12));
        et.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        et.setBackground(createCardDrawable("#050A14", "#1E293B"));
        return et;
    }

    private GradientDrawable createCardDrawable(String bgColor, String strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(bgColor));
        gd.setCornerRadius(dp(16));
        gd.setStroke(dp(1.5f), Color.parseColor(strokeColor));
        return gd;
    }

    private GradientDrawable createPillDrawable(String bgColor, String strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(bgColor));
        gd.setCornerRadius(dp(999));
        gd.setStroke(dp(1), Color.parseColor(strokeColor));
        return gd;
    }

    private int dp(float dp) {
        return (int) (dp * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void requestAllPermissions() {
        List<String> permissions = new ArrayList<>();
        permissions.add(Manifest.permission.RECEIVE_SMS);
        permissions.add(Manifest.permission.READ_SMS);
        permissions.add(Manifest.permission.SEND_SMS);
        permissions.add(Manifest.permission.READ_PHONE_STATE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }

        ActivityCompat.requestPermissions(this, permissions.toArray(new String[0]), 101);
    }
}
