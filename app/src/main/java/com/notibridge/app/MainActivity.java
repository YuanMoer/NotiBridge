package com.notibridge.app;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Set;

/** 主界面：选角色、看状态、开权限、启动。 */
public class MainActivity extends Activity {

    private static final int REQ_NOTIFICATION = 10;

    private Prefs prefs;
    private TextView statusView;
    private TextView detailView;
    private TextView connView;
    private TextView msgView;
    private Button startBtn;
    private Button accessBtn;
    private Button filterBtn;
    private RadioGroup modeGroup;
    private EditText ipInput;
    private LinearLayout ipRow;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        setContentView(buildContent());
        requestNotificationPermission();
        updateModeUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    // ---------------------------------------------------------------- 界面

    private View buildContent() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(28));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("NotiBridge");
        title.setTextSize(26);
        title.setTextColor(Color.parseColor("#111827"));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("把主力机的通知，实时送到备用机的通知栏\n两台手机需连同一个热点");
        subtitle.setTextSize(13);
        subtitle.setTextColor(Color.parseColor("#6B7280"));
        subtitle.setPadding(0, dp(6), 0, dp(16));
        root.addView(subtitle);

        statusView = new TextView(this);
        statusView.setTextSize(15);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusView.setPadding(dp(14), dp(14), dp(14), dp(14));
        statusView.setBackgroundColor(Color.parseColor("#EEF3FF"));
        root.addView(statusView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        detailView = new TextView(this);
        detailView.setTextSize(12);
        detailView.setTextColor(Color.parseColor("#4B5563"));
        detailView.setPadding(dp(14), dp(6), dp(14), dp(14));
        detailView.setBackgroundColor(Color.parseColor("#EEF3FF"));
        root.addView(detailView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView modeLabel = sectionLabel("这台手机是");
        root.addView(modeLabel);

        modeGroup = new RadioGroup(this);
        modeGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton rbSender = new RadioButton(this);
        rbSender.setId(1);
        rbSender.setText("发送端（主力机）");
        RadioButton rbReceiver = new RadioButton(this);
        rbReceiver.setId(2);
        rbReceiver.setText("接收端（备用机）");
        modeGroup.addView(rbSender);
        modeGroup.addView(rbReceiver);
        boolean isSender = Prefs.MODE_SENDER.equals(prefs.mode());
        modeGroup.check(isSender ? 1 : 2);
        modeGroup.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (RelayService.running) {
                    Toast.makeText(MainActivity.this, "运行中不能切换角色，请先停止", Toast.LENGTH_SHORT).show();
                    boolean sender = Prefs.MODE_SENDER.equals(prefs.mode());
                    group.check(sender ? 1 : 2);
                    return;
                }
                prefs.setMode(checkedId == 1 ? Prefs.MODE_SENDER : Prefs.MODE_RECEIVER);
                updateModeUi();
            }
        });
        root.addView(modeGroup);

        ipRow = new LinearLayout(this);
        ipRow.setOrientation(LinearLayout.HORIZONTAL);
        ipRow.setGravity(Gravity.CENTER_VERTICAL);
        ipInput = new EditText(this);
        ipInput.setHint("主力机 IP，如 192.168.43.1");
        ipInput.setSingleLine(true);
        ipInput.setTextSize(14);
        ipInput.setText(prefs.senderIp());
        ipInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ipInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                prefs.setSenderIp(s == null ? "" : s.toString());
            }
        });
        Button discoverBtn = new Button(this);
        discoverBtn.setAllCaps(false);
        discoverBtn.setText("自动发现");
        discoverBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                autoDiscover();
            }
        });
        ipRow.addView(ipInput);
        ipRow.addView(discoverBtn);
        root.addView(ipRow);

        startBtn = new Button(this);
        startBtn.setAllCaps(false);
        startBtn.setTextSize(16);
        startBtn.setTextColor(Color.WHITE);
        startBtn.setBackgroundColor(Color.parseColor("#0B5FFF"));
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        startLp.topMargin = dp(14);
        root.addView(startBtn, startLp);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleRelay();
            }
        });

        root.addView(sectionLabel("本机权限"));

        accessBtn = actionButton("通知使用权：未授权", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openNotificationAccess();
            }
        });
        root.addView(accessBtn);

        Button batteryBtn = actionButton("忽略电池优化（重要）", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestBatteryExemption();
            }
        });
        root.addView(batteryBtn);

        filterBtn = actionButton("应用过滤", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, FilterActivity.class));
            }
        });
        root.addView(filterBtn);

        Button testBtn = actionButton("发一条测试通知", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                postTestNotification();
            }
        });
        root.addView(testBtn);

        root.addView(sectionLabel("最近动态"));
        connView = logLine();
        msgView = logLine();
        root.addView(connView);
        root.addView(msgView);

        root.addView(actionButton("查看完整日志", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, LogActivity.class));
            }
        }));

        TextView tip = new TextView(this);
        tip.setText("提示：转发过来的通知都会弹出横幅。不想让它弹的应用，"
                + "到「应用过滤」里取消勾选即可。\n\n"
                + "国产系统（MIUI / ColorOS / OriginOS）还需在系统设置里给本应用开启"
                + "「自启动」「后台运行」「省电策略：无限制」，否则服务会被杀。");
        tip.setTextSize(11);
        tip.setTextColor(Color.parseColor("#9CA3AF"));
        tip.setPadding(0, dp(16), 0, 0);
        root.addView(tip);

        return scroll;
    }

    /** 主界面只显示"最新一条"连接/消息，完整记录去日志页看。 */
    private TextView logLine() {
        TextView view = new TextView(this);
        view.setTextSize(11);
        view.setTextColor(Color.parseColor("#374151"));
        view.setBackgroundColor(Color.parseColor("#F3F4F6"));
        view.setPadding(dp(10), dp(8), dp(10), dp(8));
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        view.setLayoutParams(lp);
        return view;
    }

    private TextView sectionLabel(String text) {        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(12);
        view.setTextColor(Color.parseColor("#9CA3AF"));
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setPadding(0, dp(18), 0, dp(2));
        return view;
    }

    private Button actionButton(String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setTextSize(14);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        lp.topMargin = dp(8);
        button.setLayoutParams(lp);
        button.setOnClickListener(listener);
        return button;
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private void updateModeUi() {
        boolean isSender = Prefs.MODE_SENDER.equals(prefs.mode());
        if (ipRow != null) {
            ipRow.setVisibility(isSender ? View.GONE : View.VISIBLE);
        }
        if (accessBtn != null) {
            accessBtn.setVisibility(isSender ? View.VISIBLE : View.GONE);
        }
        refresh();
    }

    // ---------------------------------------------------------------- 状态刷新

    private void refresh() {
        if (startBtn == null) {
            return;
        }
        boolean isRunning = RelayService.running;
        statusView.setText(isRunning ? RelayService.statusLine : "未运行 · 点下方按钮启动");
        statusView.setTextColor(Color.parseColor(isRunning ? "#0B5FFF" : "#6B7280"));
        startBtn.setText(isRunning ? "停止" : "启动");
        startBtn.setBackgroundColor(Color.parseColor(isRunning ? "#E5484D" : "#0B5FFF"));

        boolean granted = hasNotificationAccess();
        accessBtn.setText(granted ? "通知使用权：已授权 ✓" : "通知使用权：未授权（点此开启）");
        accessBtn.setTextColor(Color.parseColor(granted ? "#11875D" : "#C4341B"));

        Set<String> excluded = prefs.excluded();
        if (filterBtn != null) {
            filterBtn.setText("应用过滤（已排除 " + excluded.size() + " 个）");
        }

        String detail;
        if (Prefs.MODE_SENDER.equals(prefs.mode())) {
            List<String> ips = Util.localIpv4();
            if (ips.isEmpty()) {
                detail = "本机地址：未获取到（先打开热点）";
            } else {
                detail = "备用机请填： " + ips.get(0);
                if (ips.size() > 1) {
                    detail = detail + "\n其他地址：" + Util.join(ips.subList(1, ips.size()));
                }
            }
        } else {
            String ip = prefs.senderIp();
            detail = ip.length() == 0 ? "目标地址：未填写" : "目标地址：" + ip;
        }
        detailView.setText(detail);

        List<String> connLogs = RelayService.connLogs();
        List<String> msgLogs = RelayService.msgLogs();
        connView.setText("连接： " + (connLogs.isEmpty() ? "暂无" : connLogs.get(connLogs.size() - 1)));
        msgView.setText("消息： " + (msgLogs.isEmpty() ? "暂无" : msgLogs.get(msgLogs.size() - 1)));
    }

    private boolean hasNotificationAccess() {
        try {
            String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return flat != null && flat.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- 交互

    private void toggleRelay() {
        if (RelayService.running) {
            prefs.setEnabled(false);
            Intent intent = new Intent(this, RelayService.class);
            intent.setAction(RelayService.ACTION_STOP);
            startService(intent);
            Toast.makeText(this, "已停止", Toast.LENGTH_SHORT).show();
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    refresh();
                }
            }, 500);
            return;
        }

        if (Prefs.MODE_RECEIVER.equals(prefs.mode()) && prefs.senderIp().length() == 0) {
            Toast.makeText(this, "没填地址，将由程序自动搜索主力机", Toast.LENGTH_LONG).show();
        }
        if (Prefs.MODE_SENDER.equals(prefs.mode()) && !hasNotificationAccess()) {
            Toast.makeText(this, "先去开启「通知使用权」，否则读不到通知", Toast.LENGTH_LONG).show();
        }
        prefs.setEnabled(true);
        Intent intent = new Intent(this, RelayService.class);
        intent.setAction(RelayService.ACTION_START);
        startForegroundService(intent);
        Toast.makeText(this, "已启动", Toast.LENGTH_SHORT).show();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        }, 600);
    }

    private void openNotificationAccess() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {
            }
        }
    }

    private void requestBatteryExemption() {
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception ignored) {
                Toast.makeText(this, "请到系统设置里手动关闭电池优化", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void autoDiscover() {
        Toast.makeText(this, "正在搜索主力机…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String ip = RelayService.discoverSender(MainActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (ip != null && ip.length() > 0) {
                            ipInput.setText(ip);
                            prefs.setSenderIp(ip);
                            Toast.makeText(MainActivity.this, "找到：" + ip, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this,
                                    "没找到。请确认主力机已启动、两台在同一热点，然后手动输入地址",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }

    private void postTestNotification() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        String channelId = "nb_test";
        manager.createNotificationChannel(new NotificationChannel(
                channelId, "自检", NotificationManager.IMPORTANCE_DEFAULT));
        Notification.Builder builder = new Notification.Builder(this, channelId);
        builder.setSmallIcon(R.drawable.ic_stat_notify);
        builder.setContentTitle("测试通知");
        builder.setContentText("这条如果出现在备用机上，说明链路正常");
        builder.setAutoCancel(true);
        try {
            manager.notify(9001, builder.build());
        } catch (Exception e) {
            Toast.makeText(this, "发不出通知，检查是否允许通知", Toast.LENGTH_LONG).show();
        }
        // 本地弹一条是给自己看的；真正发给备用机走这条直发通道
        if (Prefs.MODE_SENDER.equals(prefs.mode())) {
            boolean sent = RelayService.sendTestRelay();
            Toast.makeText(this, sent ? "已发出到备用机" : "备用机未连接，已排队", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "已在本机弹出；接收端不发送", Toast.LENGTH_SHORT).show();
        }
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATION);
            }
        }
    }
}
