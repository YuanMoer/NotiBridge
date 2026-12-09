package com.notibridge.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 日志页：连接日志 / 消息日志分开看，可滚动、可导出 txt、可清空。
 */
public class LogActivity extends Activity {

    private static final int REQ_EXPORT = 21;

    private boolean showConn = true;
    private TextView textView;
    private ScrollView scrollView;
    private Button connTab;
    private Button msgTab;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, 1500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildContent());
        render();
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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#FFFFFF"));

        TextView header = new TextView(this);
        header.setText("日志");
        header.setTextSize(20);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setTextColor(Color.parseColor("#111827"));
        header.setPadding(dp(16), dp(16), dp(16), dp(8));
        root.addView(header);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(12), 0, dp(12), 0);

        connTab = new Button(this);
        connTab.setAllCaps(false);
        connTab.setText("连接日志");
        connTab.setTextSize(13);
        connTab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showConn = true;
                render();
            }
        });
        connTab.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1f));

        msgTab = new Button(this);
        msgTab.setAllCaps(false);
        msgTab.setText("消息日志");
        msgTab.setTextSize(13);
        msgTab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showConn = false;
                render();
            }
        });
        msgTab.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1f));

        tabs.addView(connTab);
        tabs.addView(msgTab);
        root.addView(tabs);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(12), dp(4), dp(12), dp(8));

        Button exportBtn = new Button(this);
        exportBtn.setAllCaps(false);
        exportBtn.setText("导出 TXT");
        exportBtn.setTextSize(13);
        exportBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1f));
        exportBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportLogs();
            }
        });

        Button clearBtn = new Button(this);
        clearBtn.setAllCaps(false);
        clearBtn.setText("清空");
        clearBtn.setTextSize(13);
        clearBtn.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1f));
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmClear();
            }
        });

        actions.addView(exportBtn);
        actions.addView(clearBtn);
        root.addView(actions);

        scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(Color.parseColor("#F9FAFB"));
        scrollView.setPadding(dp(12), dp(10), dp(12), dp(10));

        textView = new TextView(this);
        textView.setTextSize(11);
        textView.setTypeface(Typeface.MONOSPACE);
        textView.setTextColor(Color.parseColor("#374151"));
        textView.setTextIsSelectable(true);
        textView.setText("（暂无记录）");
        scrollView.addView(textView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(scrollView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView footer = new TextView(this);
        footer.setText("日志只保存在本机内存，最多各 400 条，App 重启后清空");
        footer.setTextSize(10);
        footer.setTextColor(Color.parseColor("#9CA3AF"));
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(6), 0, dp(12));
        root.addView(footer);

        return root;
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    // ---------------------------------------------------------------- 渲染

    private void render() {
        List<String> connLines = RelayService.connLogs();
        List<String> msgLines = RelayService.msgLogs();

        connTab.setText("连接日志 " + connLines.size());
        msgTab.setText("消息日志 " + msgLines.size());

        connTab.setTextColor(Color.parseColor(showConn ? "#FFFFFF" : "#374151"));
        connTab.setBackgroundColor(Color.parseColor(showConn ? "#0B5FFF" : "#E5E7EB"));
        msgTab.setTextColor(Color.parseColor(showConn ? "#374151" : "#FFFFFF"));
        msgTab.setBackgroundColor(Color.parseColor(showConn ? "#E5E7EB" : "#0B5FFF"));

        List<String> lines = showConn ? connLines : msgLines;
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            builder.append(line).append('\n');
        }

        boolean atBottom = isAtBottom();
        textView.setText(lines.isEmpty()
                ? (showConn ? "（暂无连接记录）" : "（暂无消息记录）")
                : builder.toString());

        if (atBottom) {
            scrollView.post(new Runnable() {
                @Override
                public void run() {
                    scrollView.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    /** 仅当用户已经滑到底部时才自动跟随，避免看历史时被拽走。 */
    private boolean isAtBottom() {
        View child = scrollView.getChildAt(0);
        if (child == null) {
            return true;
        }
        return scrollView.getScrollY() + scrollView.getHeight() >= child.getBottom() - 24;
    }

    // ---------------------------------------------------------------- 导出 / 清空

    private void exportLogs() {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "notibridge-log-" + stamp + ".txt");
        try {
            startActivityForResult(intent, REQ_EXPORT);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开保存对话框", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_EXPORT || resultCode != RESULT_OK) {
            return;
        }
        if (data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        OutputStream stream = null;
        try {
            stream = getContentResolver().openOutputStream(uri);
            if (stream == null) {
                throw new IllegalStateException("无法写入该位置");
            }
            OutputStreamWriter writer = new OutputStreamWriter(stream, "UTF-8");
            writer.write(buildExportText());
            writer.flush();
            writer.close();
            Toast.makeText(this, "已导出", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private String buildExportText() {
        List<String> connLines = RelayService.connLogs();
        List<String> msgLines = RelayService.msgLogs();

        StringBuilder builder = new StringBuilder();
        builder.append("NotiBridge 日志导出\n");
        builder.append("时间：")
                .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date()))
                .append('\n');
        builder.append("设备：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append("（Android ").append(Build.VERSION.RELEASE).append("）\n");

        builder.append("\n===== 连接日志（").append(connLines.size()).append(" 条）=====\n");
        for (String line : connLines) {
            builder.append(line).append('\n');
        }

        builder.append("\n===== 消息日志（").append(msgLines.size()).append(" 条）=====\n");
        for (String line : msgLines) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle("清空日志")
                .setMessage("连接日志和消息日志都会被清空，无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        RelayService.clearLogs();
                        render();
                    }
                })
                .show();
    }
}
