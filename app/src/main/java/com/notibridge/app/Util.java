package com.notibridge.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.RouteInfo;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;

/** 网络相关的工具方法。 */
public final class Util {

    private Util() {
    }

    /** 本机所有 IPv4 地址，发送端用来提示备用机该填什么。 */
    public static List<String> localIpv4() {
        List<String> result = new ArrayList<String>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return result;
            }
            for (NetworkInterface ni : Collections.list(interfaces)) {
                if (!ni.isUp() || ni.isLoopback() || !isLanInterface(ni.getName())) {
                    continue;
                }
                for (InetAddress address : Collections.list(ni.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        String ip = address.getHostAddress();
                        if (ip != null && !result.contains(ip)) {
                            result.add(ip);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // 拿不到就返回空列表，界面上会提示"未获取到"
        }
        // 热点/局域网地址排在前面，蜂窝网的地址排在后面
        Collections.sort(result, new Comparator<String>() {
            @Override
            public int compare(String left, String right) {
                return score(left) - score(right);
            }
        });
        return result;
    }

    /**
     * 过滤掉蜂窝网、VPN 等接口。
     * 之前把 4G 的 10.x 地址也列出来，用户照着填就连不上，这是实践里踩到的坑。
     */
    private static boolean isLanInterface(String name) {
        if (name == null) {
            return false;
        }
        String n = name.toLowerCase();
        return !(n.startsWith("rmnet")
                || n.startsWith("ccmni")
                || n.startsWith("pdp")
                || n.startsWith("clat")
                || n.startsWith("dummy")
                || n.startsWith("tun")
                || n.startsWith("ppp")
                || n.startsWith("rev_rmnet"));
    }

    /** 越小越优先：192.168.x 是热点/家用路由最常见的网段。 */
    private static int score(String ip) {
        if (ip.startsWith("192.168.")) {
            return 0;
        }
        if (ip.startsWith("10.")) {
            return 1;
        }
        if (ip.startsWith("172.")) {
            return 2;
        }
        return 3;
    }

    /**
     * 当前 Wi-Fi 的网关地址。备用机连在主力机热点上时，
     * 网关就是主力机，这是最可靠的默认地址。
     */
    public static String gatewayIpv4(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return null;
            }
            Network network = cm.getActiveNetwork();
            if (network == null) {
                return null;
            }
            LinkProperties lp = cm.getLinkProperties(network);
            if (lp == null) {
                return null;
            }
            for (RouteInfo route : lp.getRoutes()) {
                if (route.isDefaultRoute()
                        && route.getGateway() != null
                        && route.getGateway() instanceof Inet4Address) {
                    return route.getGateway().getHostAddress();
                }
            }
        } catch (Exception ignored) {
            // 某些 ROM 上会抛异常，忽略即可
        }
        return null;
    }

    public static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append("  ,  ");
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }
}
