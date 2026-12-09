package com.notibridge.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 应用过滤页：勾选 = 转发，取消勾选 = 不转发。
 * 默认全选，只记录被排除的包名，省得存一长串白名单。
 */
public class FilterActivity extends Activity {

    private final List<String> packages = new ArrayList<String>();
    private final List<String> labels = new ArrayList<String>();
    private final List<Drawable> icons = new ArrayList<Drawable>();

    private Set<String> excluded;
    private AppAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        excluded = new HashSet<String>(new Prefs(this).excluded());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        TextView header = new TextView(this);
        header.setText("勾选的应用，通知会被转发到备用机");
        header.setTextSize(12);
        header.setTextColor(Color.parseColor("#6B7280"));
        header.setPadding(dp(16), dp(14), dp(16), dp(10));
        root.addView(header);

        ListView list = new ListView(this);
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);

        adapter = new AppAdapter();
        list.setAdapter(adapter);

        new Thread(new Runnable() {
            @Override
            public void run() {
                loadApps();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN, null);
        main.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(main, 0);

        List<String[]> entries = new ArrayList<String[]>();
        for (ResolveInfo info : resolved) {
            if (info == null || info.activityInfo == null) {
                continue;
            }
            String pkg = info.activityInfo.packageName;
            if (pkg == null || pkg.equals(getPackageName())) {
                continue;
            }
            CharSequence label = info.loadLabel(pm);
            entries.add(new String[]{label == null ? pkg : label.toString(), pkg});
        }
        Collections.sort(entries, new Comparator<String[]>() {
            @Override
            public int compare(String[] left, String[] right) {
                return left[0].compareToIgnoreCase(right[0]);
            }
        });

        Set<String> seen = new HashSet<String>();
        for (String[] entry : entries) {
            if (!seen.add(entry[1])) {
                continue;
            }
            labels.add(entry[0]);
            packages.add(entry[1]);
            Drawable icon;
            try {
                icon = pm.getApplicationIcon(entry[1]);
            } catch (Exception e) {
                icon = null;
            }
            icons.add(icon);
        }
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private class AppAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return labels.size();
        }

        @Override
        public Object getItem(int position) {
            return labels.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
            } else {
                row = new LinearLayout(FilterActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(6), dp(12), dp(6));

                ImageView icon = new ImageView(FilterActivity.this);
                icon.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));

                TextView name = new TextView(FilterActivity.this);
                name.setTextSize(15);
                name.setTextColor(Color.parseColor("#111827"));
                name.setTypeface(Typeface.DEFAULT);
                name.setPadding(dp(12), 0, dp(8), 0);
                name.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                CheckBox box = new CheckBox(FilterActivity.this);

                row.addView(icon);
                row.addView(name);
                row.addView(box);
                row.setTag(new View[]{(View) icon, name, box});
            }

            View[] views = (View[]) row.getTag();
            ImageView icon = (ImageView) views[0];
            TextView name = (TextView) views[1];
            CheckBox box = (CheckBox) views[2];

            final String pkg = packages.get(position);
            name.setText(labels.get(position));
            icon.setImageDrawable(icons.get(position));

            box.setOnCheckedChangeListener(null);
            box.setChecked(!excluded.contains(pkg));
            box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton button, boolean checked) {
                    if (checked) {
                        excluded.remove(pkg);
                    } else {
                        excluded.add(pkg);
                    }
                    new Prefs(FilterActivity.this).setExcluded(excluded);
                }
            });

            return row;
        }
    }
}
