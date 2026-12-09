package com.notibridge.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** 极简的本地配置：模式、启停状态、目标地址、被排除的应用。 */
public final class Prefs {

    public static final String MODE_SENDER = "sender";
    public static final String MODE_RECEIVER = "receiver";

    private static final String FILE = "notibridge_prefs";

    private final SharedPreferences sp;

    public Prefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public String mode() {
        return sp.getString("mode", MODE_SENDER);
    }

    public void setMode(String mode) {
        sp.edit().putString("mode", mode).apply();
    }

    public boolean enabled() {
        return sp.getBoolean("enabled", false);
    }

    public void setEnabled(boolean enabled) {
        sp.edit().putBoolean("enabled", enabled).apply();
    }

    public String senderIp() {
        return sp.getString("sender_ip", "");
    }

    public void setSenderIp(String ip) {
        sp.edit().putString("sender_ip", ip == null ? "" : ip.trim()).apply();
    }

    public Set<String> excluded() {
        Set<String> raw = sp.getStringSet("excluded", null);
        if (raw == null) {
            return new HashSet<String>();
        }
        return new HashSet<String>(raw);
    }

    public void setExcluded(Set<String> packages) {
        sp.edit().putStringSet("excluded", new HashSet<String>(packages)).apply();
    }

    public boolean isExcluded(String pkg) {
        return pkg != null && excluded().contains(pkg);
    }
}
