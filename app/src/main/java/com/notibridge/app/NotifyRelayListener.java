package com.notibridge.app;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * 系统会在用户授予"通知使用权"后自动绑定本服务。
 * 它只负责把事件交给 RelayService，真正的转发逻辑集中在一个地方。
 */
public class NotifyRelayListener extends NotificationListenerService {

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        RelayService.offerPosted(sbn);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        RelayService.offerRemoved(sbn);
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        RelayService.logConn("通知监听已连接");
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        RelayService.logConn("通知监听已断开");
    }
}
