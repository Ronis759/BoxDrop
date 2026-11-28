package ru.ronis759.boxdrop;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.util.Log;
import com.stupidbeauty.ftpserver.lib.ErrorListener;
import com.stupidbeauty.ftpserver.lib.FtpServer;
import com.stupidbeauty.ftpserver.lib.UserManager;

public class FtpServerManager {

    private static final String TAG = "BoxDropFtpServer";
    private static final String USER_NAME = "boxdrop";

    private FtpServer ftpServer;
    private final Context context;

    public FtpServerManager(Context context) {
        this.context = context;
    }

    public void start(int port, String password) {
        stop();

        FtpServer server = new FtpServer("0.0.0.0", port, context, true, new ErrorListener() {
            @Override
            public void onError(Integer errorCode) {
                Log.e(TAG, "FTP server error: " + errorCode);
            }
        }, getIpAddress());

        server.setRootDirectory(Environment.getExternalStorageDirectory());
        server.setAutoDetectIp(true);
        server.setUserManager(createUserManager(password));

        this.ftpServer = server;
    }

    public void stop() {
        if (ftpServer != null) {
            ftpServer.stop();
            ftpServer = null;
        }
    }

    public boolean isRunning() {
        return ftpServer != null;
    }

    public String getCurrentIp() {
        return getIpAddress();
    }

    private UserManager createUserManager(String password) {
        UserManager userManager = new UserManager();
        userManager.addUser(USER_NAME, password == null || password.trim().isEmpty() ? "boxdrop" : password);
        return userManager;
    }

    private String getIpAddress() {
        // Enumerate network interfaces: works for both Wi-Fi and Ethernet (TV boxes often use cable)
        try {
            java.util.Enumeration<java.net.NetworkInterface> interfaces = java.net.NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                java.net.NetworkInterface networkInterface = interfaces.nextElement();
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                java.util.Enumeration<java.net.InetAddress> addresses = networkInterface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    java.net.InetAddress address = addresses.nextElement();
                    if (!address.isLoopbackAddress() && address instanceof java.net.Inet4Address) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to get IP address from network interfaces", e);
        }
        // Fallback: WifiManager returns the IP in little-endian order (lowest byte first)
        try {
            WifiManager wifiManager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            int ipAddressInt = wifiManager.getConnectionInfo().getIpAddress();
            if (ipAddressInt != 0) {
                byte[] bytes = new byte[]{
                        (byte) (ipAddressInt & 0xff),
                        (byte) ((ipAddressInt >> 8) & 0xff),
                        (byte) ((ipAddressInt >> 16) & 0xff),
                        (byte) ((ipAddressInt >> 24) & 0xff)
                };
                return java.net.InetAddress.getByAddress(bytes).getHostAddress();
            }
        } catch (Exception e) {
            Log.e(TAG, "WifiManager fallback failed", e);
        }
        return "127.0.0.1";
    }
}
