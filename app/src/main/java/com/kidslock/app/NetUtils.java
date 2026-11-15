package com.kidslock.app;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

/** 局域网地址工具：用于展示 Web 远程管理地址。 */
public final class NetUtils {

    private NetUtils() {
    }

    /** 取本机第一个可用的 IPv4 局域网地址，取不到时返回 127.0.0.1。 */
    public static String getLocalIpAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        String host = address.getHostAddress();
                        if (host != null && !host.startsWith("169.254.")) {
                            return host;
                        }
                    }
                }
            }
        } catch (Exception ignore) {
        }
        return "127.0.0.1";
    }

    public static String webUrl(int port) {
        return "http://" + getLocalIpAddress() + ":" + port;
    }
}
