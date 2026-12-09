package com.notibridge.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机 / 更新后自动恢复上次的运行状态。 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        Prefs prefs = new Prefs(context);
        if (!prefs.enabled()) {
            return;
        }
        try {
            Intent service = new Intent(context, RelayService.class);
            service.setAction(RelayService.ACTION_START);
            context.startForegroundService(service);
        } catch (Exception ignored) {
            // 部分 ROM 会拦截后台启动前台服务，失败就算了
        }
    }
}
