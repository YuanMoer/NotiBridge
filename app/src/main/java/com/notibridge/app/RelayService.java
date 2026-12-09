package com.notibridge.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PowerManager;
import android.service.notification.StatusBarNotification;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 核心服务。两种角色共用一个 Service：
 * <p>
 * - 发送端（主力机）：开 ServerSocket 等备用机连上来，把通知逐行写过去。
 * - 接收端（备用机）：主动连主力机，读到的每一行都变成一条本地通知。
 * <p>
 * 协议很简单：一行一个 JSON，\n 结尾。
 * {"t":"post","id":..,"pkg":..,"app":..,"title":..,"text":..,"when":..,"ongoing":..}
 * {"t":"remove","id":..}
 * {"t":"ping"} / {"t":"hello"} / {"t":"ok"}
 */
public class RelayService extends Service {

    public static final String ACTION_START = "com.notibridge.app.action.START";
    public static final String ACTION_STOP = "com.notibridge.app.action.STOP";

    /** 通知转发端口。 */
    public static final int PORT = 18765;
    /** UDP 自动发现端口。 */
    public static final int DISCOVER_PORT = 18766;

    private static final String CH_SERVICE = "nb_service";
    /**
     * 注意：通道重要性创建后就不能由代码改，老通道（nb_inbox）是 DEFAULT，
     * 所以必须用这个新 id 才能拿到 HIGH（会弹横幅）。
     * 本应用只保留"会弹窗"一个通道：转发即弹出，不想弹的应用在发送端过滤掉。
     */
    private static final String CH_INBOX_LOUD = "nb_inbox_loud";
    private static final int SVC_NOTIFICATION_ID = 1001;

    /** 供界面轮询的静态状态，跨进程内共享。 */
    public static volatile RelayService instance;
    public static volatile boolean running = false;
    public static volatile boolean senderMode = false;
    public static volatile String statusLine = "未运行";
    public static volatile String detailLine = "";

    /** 连接类与消息类日志分开存，各自保留最近 400 条，供日志页浏览/导出。 */
    private static final int LOG_MAX = 400;
    private static final ArrayDeque<String> CONN_LOG = new ArrayDeque<String>();
    private static final ArrayDeque<String> MSG_LOG = new ArrayDeque<String>();

    private static void appendLog(ArrayDeque<String> target, String line) {
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        synchronized (target) {
            target.addLast(stamp + "  " + line);
            while (target.size() > LOG_MAX) {
                target.removeFirst();
            }
        }
    }

    /** 连接、握手、断开、地址变化这类。 */
    public static void logConn(String line) {
        if (line != null) {
            appendLog(CONN_LOG, line);
        }
    }

    /** 转发、收到、通知发出失败这类。 */
    public static void logMsg(String line) {
        if (line != null) {
            appendLog(MSG_LOG, line);
        }
    }

    public static List<String> connLogs() {
        synchronized (CONN_LOG) {
            return new ArrayList<String>(CONN_LOG);
        }
    }

    public static List<String> msgLogs() {
        synchronized (MSG_LOG) {
            return new ArrayList<String>(MSG_LOG);
        }
    }

    public static void clearLogs() {
        synchronized (CONN_LOG) {
            CONN_LOG.clear();
        }
        synchronized (MSG_LOG) {
            MSG_LOG.clear();
        }
    }

    private volatile boolean stopFlag = true;

    /** 断线期间缓存的消息，重连后补发，避免"一来消息就丢"。 */
    private final ArrayDeque<String> pending = new ArrayDeque<String>();
    private static final int PENDING_MAX = 50;

    /** 发送端：最近一次收到对方数据（pong）的时间，用来判断链路是否真的活着。 */
    private volatile long lastPeerSeen = 0;
    /** 接收端：连上以后拿到的写通道，用于回 pong。 */
    private volatile BufferedWriter receiveWriter;

    private ServerSocket serverSocket;
    private volatile Socket clientSocket;
    private volatile BufferedWriter clientWriter;

    private Socket receiveSocket;
    private volatile DatagramSocket discoverySocket;
    private volatile String targetIp = "";

    private PowerManager.WakeLock wakeLock;
    private NotificationManager nm;

    private Thread acceptThread;
    private Thread discoveryThread;
    private Thread heartbeatThread;
    private Thread receiveThread;

    // ---------------------------------------------------------------- 生命周期

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        createChannels();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NotiBridge:relay");
            wakeLock.setReferenceCounted(false);
            try {
                wakeLock.acquire();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            shutdown();
            stopSelf();
            return START_NOT_STICKY;
        }
        Prefs prefs = new Prefs(this);
        senderMode = Prefs.MODE_SENDER.equals(prefs.mode());
        try {
            startForeground(SVC_NOTIFICATION_ID, serviceNotification());
        } catch (Exception e) {
            logConn("前台服务启动失败：" + e.getMessage());
        }
        if (!running) {
            running = true;
            begin();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        shutdown();
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void begin() {
        Prefs prefs = new Prefs(this);
        senderMode = Prefs.MODE_SENDER.equals(prefs.mode());
        logConn(senderMode ? "启动发送端" : "启动接收端");
        if (senderMode) {
            startSender();
        } else {
            startReceiver(prefs.senderIp());
        }
    }

    private void shutdown() {
        stopFlag = true;
        running = false;
        closeClient("服务停止");
        synchronized (this) {
            pending.clear();
        }
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (Exception ignored) {
            }
            serverSocket = null;
        }
        if (receiveSocket != null) {
            try {
                receiveSocket.close();
            } catch (Exception ignored) {
            }
            receiveSocket = null;
        }
        if (discoverySocket != null) {
            try {
                discoverySocket.close();
            } catch (Exception ignored) {
            }
            discoverySocket = null;
        }
        acceptThread = null;
        discoveryThread = null;
        heartbeatThread = null;
        receiveThread = null;
        statusLine = "已停止";
        detailLine = "";
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Exception ignored) {
        }
        try {
            stopForeground(true);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- 发送端

    private void startSender() {
        stopFlag = false;
        if (!openServerSocket()) {
            statusLine = "无法监听端口 " + PORT + "（可能被其他程序占用）";
            return;
        }
        statusLine = "发送端已就绪，等待备用机连接";
        logConn("开始监听端口 " + PORT);
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "nb-accept");
        acceptThread.start();
        startDiscoveryResponder();
        startHeartbeat();
    }

    /**
     * 绑定监听端口。抽出来是因为热点关掉再打开后，原来的 socket 可能失效，
     * 需要原地重建，而不是让发送端"假活着但不再监听"。
     */
    private boolean openServerSocket() {
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (Exception ignored) {
        }
        serverSocket = null;
        try {
            ServerSocket fresh = new ServerSocket();
            fresh.setReuseAddress(true);
            fresh.bind(new InetSocketAddress(PORT));
            serverSocket = fresh;
            return true;
        } catch (Exception e) {
            logConn("监听失败：" + e.getMessage());
            return false;
        }
    }

    private void acceptLoop() {
        while (!stopFlag) {
            if (serverSocket == null) {
                sleep(2000);
                continue;
            }
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (Exception e) {
                if (stopFlag) {
                    break;
                }
                logConn("监听中断，正在重建");
                if (!openServerSocket()) {
                    sleep(3000);
                } else {
                    statusLine = "已重新监听端口 " + PORT;
                }
                continue;
            }
            // 先握手：读到的第一行必须是 hello，否则当成探测/误连直接丢弃。
            // 这样"自动发现"的试探连接就不会把真正的备用机踢掉（之前正是这个 bug）。
            String hello;
            try {
                hello = readHello(socket);
            } catch (Exception e) {
                hello = "";
            }
            if (hello == null || hello.indexOf("\"hello\"") < 0) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
                continue;
            }
            closeClient("新连接接入");
            try {
                socket.setSoTimeout(0);
                socket.setTcpNoDelay(true);
                socket.setKeepAlive(true);
                clientSocket = socket;
                clientWriter = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"));
                String address = socket.getInetAddress() == null ? "未知地址" : socket.getInetAddress().getHostAddress();
                statusLine = "备用机已连接：" + address;
                detailLine = "正在转发本机通知";
                logConn("备用机接入 " + address);
                JSONObject welcome = new JSONObject();
                welcome.put("t", "ok");
                welcome.put("dev", Build.MODEL == null ? "发送端" : Build.MODEL);
                writeNow(welcome.toString());
                lastPeerSeen = System.currentTimeMillis();
                flushPending();
                startClientReader(socket);
            } catch (Exception e) {
                logConn("连接建立失败：" + e.getMessage());
                closeClient("连接建立失败");
            }
        }
    }

    /** 立刻写，不排队。返回是否真的写成功。 */
    private synchronized boolean writeNow(String line) {
        BufferedWriter writer = clientWriter;
        if (writer == null) {
            return false;
        }
        try {
            writer.write(line);
            writer.write("\n");
            writer.flush();
            return true;
        } catch (Exception e) {
            closeClient("写入失败");
            return false;
        }
    }

    /** 写通知用：没连接或写失败时入队，等重连后补发。 */
    private synchronized boolean writeOrQueue(String line) {
        if (clientWriter != null && writeNow(line)) {
            return true;
        }
        pending.addLast(line);
        while (pending.size() > PENDING_MAX) {
            pending.removeFirst();
        }
        return false;
    }

    /** 连上以后把攒着的消息补发出去。 */
    private synchronized void flushPending() {
        while (clientWriter != null && !pending.isEmpty()) {
            String line = pending.pollFirst();
            if (!writeNow(line)) {
                pending.addFirst(line);
                break;
            }
        }
    }

    private synchronized void closeClient(String reason) {
        BufferedWriter writer = clientWriter;
        clientWriter = null;
        if (writer != null) {
            try {
                writer.close();
            } catch (Exception ignored) {
            }
        }
        Socket socket = clientSocket;
        clientSocket = null;
        if (socket != null) {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
            if (running) {
                // 打印断开原因，排查"莫名断开"时能直接看出是谁关的
                logConn("备用机断开（" + reason + "）");
            }
        }
        if (running && senderMode) {
            statusLine = "等待备用机连接";
            detailLine = "备用机断开后会自动重连";
        }
    }

    /**
     * 发送端读对方发来的数据（目前只有 pong）。
     * 没有它，发送端只能"写"，而写成功不代表对方收到。
     */
    private void startClientReader(final Socket socket) {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                BufferedReader reader = null;
                try {
                    reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
                    String line;
                    while (!stopFlag && (line = reader.readLine()) != null) {
                        if (line.indexOf("pong") >= 0) {
                            lastPeerSeen = System.currentTimeMillis();
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (reader != null) {
                        try {
                            reader.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
                closeClientIfCurrent(socket, "对方关闭");
            }
        }, "nb-client-read");
        thread.start();
    }

    /** 只关"当前"这条连接，避免旧连接的读线程把新连接误杀。 */
    private synchronized void closeClientIfCurrent(Socket socket, String reason) {
        if (clientSocket != null && clientSocket == socket) {
            closeClient(reason);
        }
    }

    private void startDiscoveryResponder() {
        discoveryThread = new Thread(new Runnable() {
            @Override
            public void run() {
                DatagramSocket socket = null;
                try {
                    socket = new DatagramSocket(DISCOVER_PORT);
                    discoverySocket = socket;
                    byte[] buffer = new byte[64];
                    while (!stopFlag) {
                        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                        socket.receive(packet);
                        String message = new String(packet.getData(), 0, packet.getLength(), "UTF-8");
                        if (message.startsWith("NB_DISCOVER")) {
                            byte[] reply = "NB_HERE".getBytes("UTF-8");
                            socket.send(new DatagramPacket(reply, reply.length, packet.getAddress(), packet.getPort()));
                        }
                    }
                } catch (Exception e) {
                    logConn("自动发现不可用：" + e.getMessage());
                } finally {
                    if (socket != null) {
                        socket.close();
                    }
                }
            }
        }, "nb-discovery");
        discoveryThread.start();
    }

    private void startHeartbeat() {
        heartbeatThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!stopFlag) {
                    sleep(5000);
                    if (stopFlag) {
                        break;
                    }
                    if (clientWriter == null) {
                        continue;
                    }
                    // 只有"对方真的回过话"才算活着。TCP 写入成功可能只是进了缓冲区，
                    // 之前的 bug 就是靠写入结果判断，结果连接早死了还以为正常。
                    long silence = System.currentTimeMillis() - lastPeerSeen;
                    if (silence > 20000L) {
                        logConn("心跳超时 " + (silence / 1000) + " 秒，主动重连");
                        closeClient("心跳超时");
                        continue;
                    }
                    writeNow("{\"t\":\"ping\"}");
                }
            }
        }, "nb-heartbeat");
        heartbeatThread.start();
    }

    // ---------------------------------------------------------------- 接收端

    private void startReceiver(String ip) {
        stopFlag = false;
        targetIp = ip == null ? "" : ip.trim();
        statusLine = targetIp.length() == 0 ? "正在搜索主力机…" : "正在连接 " + targetIp;
        receiveThread = new Thread(new Runnable() {
            @Override
            public void run() {
                receiveLoop();
            }
        }, "nb-receive");
        receiveThread.start();
    }

    private void receiveLoop() {
        int failures = 0;
        while (!stopFlag) {
            // 地址为空（刚换过网络、或从没配过）时先自己找一次
            if (targetIp.length() == 0) {
                tryDiscover();
                if (targetIp.length() == 0) {
                    statusLine = "未找到主力机，稍后重试";
                    detailLine = "请确认主力机已启动，且两台在同一热点";
                    sleep(4000);
                    continue;
                }
            }

            long startedAt = System.currentTimeMillis();
            Socket socket = null;
            BufferedReader reader = null;
            try {
                socket = new Socket();
                socket.connect(new InetSocketAddress(targetIp, PORT), 5000);
                socket.setTcpNoDelay(true);
                // 45 秒收不到任何数据就认为链路死了（发送端每 15 秒发一次 ping）
                socket.setSoTimeout(45000);
                receiveSocket = socket;
                try {
                    receiveWriter = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), "UTF-8"));
                    receiveWriter.write("{\"t\":\"hello\",\"v\":1}");
                    receiveWriter.write("\n");
                    receiveWriter.flush();
                } catch (Exception ignored) {
                }
                statusLine = "已连接主力机 " + targetIp;
                detailLine = "正在接收并显示通知";
                logConn("已连接 " + targetIp);
                reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8"));
                while (!stopFlag) {
                    String line = reader.readLine();
                    if (line == null) {
                        logConn("连接结束：对方关闭");
                        break;
                    }
                    handleLine(line);
                }
            } catch (Exception e) {
                if (!stopFlag) {
                    logConn("连接异常：" + e.getClass().getSimpleName());
                }
            } finally {
                receiveSocket = null;
                receiveWriter = null;
                if (reader != null) {
                    try {
                        reader.close();
                    } catch (Exception ignored) {
                    }
                }
                if (socket != null) {
                    try {
                        socket.close();
                    } catch (Exception ignored) {
                    }
                }
            }

            if (stopFlag) {
                break;
            }

            long lasted = System.currentTimeMillis() - startedAt;
            if (lasted > 30000L) {
                // 稳稳连了半分钟以上，说明地址是对的，断开只是网络抖动
                failures = 0;
                statusLine = "连接已断开，正在重连";
                detailLine = "目标 " + targetIp;
            } else {
                failures++;
                statusLine = "连接中断，正在重试（" + failures + "）";
                detailLine = "目标 " + targetIp;
                // 连续失败说明地址可能变了：每 5 次尝试重新发现一次
                if (failures % 5 == 0) {
                    tryDiscover();
                }
            }
            sleep(1000);
        }
    }

    /**
     * 重新搜索主力机。热点重开后 IP 变了、或者从热点换成家用路由，
     * 都靠这一步把地址纠正回来，并写回配置供下次启动使用。
     */
    private void tryDiscover() {
        String found = discoverSender(this);
        if (found == null || found.length() == 0) {
            logConn("自动发现没找到主力机");
            return;
        }
        if (!found.equals(targetIp)) {
            logConn("主力机地址更新为 " + found);
        }
        targetIp = found;
        new Prefs(this).setSenderIp(found);
        statusLine = "已找到主力机 " + found;
    }


    /** 接收端回话给发送端（pong），让发送端知道这条链路真的活着。 */
    private void writeToSender(String line) {
        BufferedWriter writer = receiveWriter;
        if (writer == null) {
            return;
        }
        try {
            writer.write(line);
            writer.write("\n");
            writer.flush();
        } catch (Exception ignored) {
        }
    }

    private void handleLine(String line) {
        if (line == null || line.length() == 0) {
            return;
        }
        try {
            JSONObject object = new JSONObject(line);
            String type = object.optString("t", "");
            if ("post".equals(type)) {
                postNotification(object);
                logMsg("收到：" + object.optString("app", "?")
                        + (object.optString("title", "").length() == 0 ? "" : " · " + object.optString("title", "")));
            } else if ("ping".equals(type)) {
                writeToSender("{\"t\":\"pong\"}");
            } else if ("ok".equals(type)) {
                String device = object.optString("dev", "");
                if (device.length() > 0) {
                    detailLine = "已连接：" + device;
                    logConn("对方设备：" + device);
                }
            } else if ("remove".equals(type)) {
                String id = object.optString("id", "");
                if (id.length() > 0) {
                    nm.cancel(Math.abs(id.hashCode()));
                }
            }
        } catch (Exception ignored) {
            // 半包或脏数据，丢掉即可
        }
    }

    private void postNotification(JSONObject object) {
        String id = object.optString("id", "");
        if (id.length() == 0) {
            return;
        }
        String pkg = object.optString("pkg", "");
        String app = object.optString("app", pkg);
        String title = object.optString("title", "");
        String text = object.optString("text", "");
        long when = object.optLong("when", System.currentTimeMillis());
        boolean ongoing = object.optBoolean("ongoing", false);
        int notificationId = Math.abs(id.hashCode());

        // 只要转发就一定要弹；不想弹的应用请到发送端的「应用过滤」里关掉
        Notification.Builder builder = new Notification.Builder(this, CH_INBOX_LOUD);
        builder.setSmallIcon(R.drawable.ic_stat_notify);
        // 标记成"消息"类，部分 ROM 会因此给横幅
        builder.setCategory(Notification.CATEGORY_MESSAGE);
        builder.setContentTitle(title.length() == 0 ? app : title);
        if (text.length() > 0) {
            builder.setContentText(text);
            builder.setStyle(new Notification.BigTextStyle().bigText(text));
        }
        builder.setSubText(app);
        builder.setWhen(when);
        builder.setShowWhen(true);
        builder.setContentIntent(openAppIntent(notificationId));
        builder.setAutoCancel(!ongoing);
        builder.setOngoing(ongoing);
        builder.setGroup("nb_relay");
        builder.setOnlyAlertOnce(false);
        Bitmap icon = appIcon(pkg);
        if (icon != null) {
            builder.setLargeIcon(icon);
        }
        try {
            nm.notify(notificationId, builder.build());
        } catch (Exception e) {
            logMsg("通知发出失败：" + e.getMessage());
        }
    }

    private Bitmap appIcon(String pkg) {
        if (pkg == null || pkg.length() == 0) {
            return null;
        }
        try {
            Drawable drawable = getPackageManager().getApplicationIcon(pkg);
            if (drawable instanceof BitmapDrawable) {
                Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
                if (bitmap != null) {
                    return bitmap;
                }
            }
            int width = drawable.getIntrinsicWidth();
            int height = drawable.getIntrinsicHeight();
            if (width <= 0 || height <= 0) {
                width = 96;
                height = 96;
            }
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, width, height);
            drawable.draw(canvas);
            return bitmap;
        } catch (Exception e) {
            return null;
        }
    }

    private PendingIntent openAppIntent(int requestCode) {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, requestCode, intent, flags);
    }

    // ---------------------------------------------------------------- 通知构建

    private void createChannels() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel service = new NotificationChannel(
                CH_SERVICE, "NotiBridge 运行状态", NotificationManager.IMPORTANCE_MIN);
        service.setShowBadge(false);
        manager.createNotificationChannel(service);

        NotificationChannel loud = new NotificationChannel(
                CH_INBOX_LOUD, "来自主力机的通知", NotificationManager.IMPORTANCE_HIGH);
        loud.setDescription("转发过来的通知，会像微信一样弹出横幅");
        loud.setShowBadge(true);
        loud.enableVibration(true);
        manager.createNotificationChannel(loud);
    }

    private Notification serviceNotification() {
        Notification.Builder builder = new Notification.Builder(this, CH_SERVICE);
        builder.setSmallIcon(R.drawable.ic_stat_notify);
        builder.setContentTitle("NotiBridge 运行中");
        builder.setContentText(senderMode ? "发送端：转发本机通知" : "接收端：接收主力机通知");
        builder.setOngoing(true);
        builder.setShowWhen(false);
        builder.setContentIntent(openAppIntent(0));
        return builder.build();
    }

    // ---------------------------------------------------------------- 供监听器调用的入口

    public static void offerPosted(StatusBarNotification sbn) {
        final RelayService service = instance;
        if (service == null || !running || !senderMode || sbn == null) {
            return;
        }
        try {
            String pkg = sbn.getPackageName();
            if (pkg == null) {
                return;
            }
            // 没连上备用机也照样处理，进队列等重连后补发
            Notification notification = sbn.getNotification();
            if (notification == null) {
                return;
            }
            Bundle extras = notification.extras == null ? new Bundle() : notification.extras;
            // 本应用自己的通知一律不转发（防自己转自己）。
            // 测试通知改走 sendTestRelay()，不再依赖通知监听。
            if (pkg.equals(service.getPackageName())) {
                return;
            }
            Prefs prefs = new Prefs(service);
            if (prefs.isExcluded(pkg)) {
                return;
            }
            // 汇总通知会造成重复推送，直接跳过
            if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                return;
            }
            String title = text(extras.getCharSequence(Notification.EXTRA_TITLE));
            String body = text(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (body.length() == 0) {
                body = text(extras.getCharSequence(Notification.EXTRA_TEXT));
            }
            if (body.length() == 0) {
                body = text(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT));
            }
            if (body.length() > 600) {
                body = body.substring(0, 600);
            }
            String app = appLabel(service, pkg);

            JSONObject object = new JSONObject();
            object.put("t", "post");
            object.put("id", sbn.getKey());
            object.put("pkg", pkg);
            object.put("app", app);
            object.put("title", title);
            object.put("text", body);
            object.put("when", sbn.getPostTime());
            object.put("ongoing", (notification.flags & Notification.FLAG_ONGOING_EVENT) != 0);
            boolean sent = service.writeOrQueue(object.toString());
            logMsg((sent ? "已发出：" : "已排队：") + app + (title.length() == 0 ? "" : " · " + title));
        } catch (Exception e) {
            logMsg("转发失败：" + e.getClass().getSimpleName());
        }
    }

    public static void offerRemoved(StatusBarNotification sbn) {
        final RelayService service = instance;
        if (service == null || !running || !senderMode || sbn == null) {
            return;
        }
        try {
            String pkg = sbn.getPackageName();
            if (pkg == null || pkg.equals(service.getPackageName())) {
                return;
            }
            JSONObject object = new JSONObject();
            object.put("t", "remove");
            object.put("id", sbn.getKey());
            service.writeOrQueue(object.toString());
        } catch (Exception ignored) {
        }
    }

    /**
     * 测试用：直接把一条假通知塞进传输通道，不经过通知监听。
     * 之前测试通知是"自己 App 发 → 自己监听 → 再转发"，绕了一圈，
     * 还会让连接莫名抖一下；改成直发就没有这个特殊路径了。
     * 返回是否真的发出去了。
     */
    public static boolean sendTestRelay() {
        RelayService service = instance;
        if (service == null || !running || !senderMode) {
            return false;
        }
        try {
            long now = System.currentTimeMillis();
            JSONObject object = new JSONObject();
            object.put("t", "post");
            object.put("id", "nb-test-" + now);
            object.put("pkg", service.getPackageName());
            object.put("app", "NotiBridge（测试）");
            object.put("title", "测试通知");
            object.put("text", "这条如果出现在备用机上，说明链路正常");
            object.put("when", now);
            object.put("ongoing", false);
            boolean sent = service.writeOrQueue(object.toString());
            logMsg((sent ? "已发出：" : "已排队：") + "测试通知");
            return sent;
        } catch (Exception e) {
            logMsg("测试发送失败：" + e.getClass().getSimpleName());
            return false;
        }
    }

    // ---------------------------------------------------------------- 自动发现
    /** 备用机调用：先认网关，再用 UDP 广播找，最后返回 null 让用户手填。 */
    public static String discoverSender(Context context) {
        String gateway = Util.gatewayIpv4(context);
        if (gateway != null && canConnect(gateway)) {
            return gateway;
        }
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(1500);
            byte[] request = "NB_DISCOVER".getBytes("UTF-8");
            socket.send(new DatagramPacket(request, request.length,
                    InetAddress.getByName("255.255.255.255"), DISCOVER_PORT));
            byte[] buffer = new byte[64];
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            socket.receive(packet);
            String message = new String(packet.getData(), 0, packet.getLength(), "UTF-8");
            if (message.startsWith("NB_HERE") && packet.getAddress() != null) {
                return packet.getAddress().getHostAddress();
            }
        } catch (Exception ignored) {
        } finally {
            if (socket != null) {
                socket.close();
            }
        }
        return null;
    }

    private static boolean canConnect(String ip) {
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(ip, PORT), 1200);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    // ---------------------------------------------------------------- 小工具

    private static String appLabel(RelayService service, String pkg) {
        try {
            PackageManager pm = service.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(info);
            return label == null ? pkg : label.toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    private static String text(CharSequence value) {
        return value == null ? "" : value.toString().trim();
    }

    /**
     * 逐字节读一行握手信息。故意不用 BufferedReader：
     * 那样会预读缓冲，把后面的正式数据一起吞掉。
     */
    private static String readHello(Socket socket) throws Exception {
        socket.setSoTimeout(1500);
        InputStream in = socket.getInputStream();
        StringBuilder sb = new StringBuilder();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (sb.length() >= 200) {
                break;
            }
            sb.append((char) b);
        }
        return sb.toString();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ignored) {
        }
    }
}
