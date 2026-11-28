package ru.ronis759.boxdrop;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Environment;
import android.util.Log;
import com.stupidbeauty.ftpserver.lib.ErrorListener;
import com.stupidbeauty.ftpserver.lib.FtpServer;
import com.stupidbeauty.ftpserver.lib.UserManager;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

public class FtpServerManager {

    public static final String USER_NAME = "boxdrop";

    private static final String TAG = "BoxDropFtpServer";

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
        }, getCurrentIp());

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

    /**
     * Returns all local network IPv4 addresses of this device.
     * Addresses from common interfaces (wlan0, eth0) come first.
     */
    public List<String> getAllIps() {
        List<String> preferred = new ArrayList<>();
        List<String> others = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface networkInterface = interfaces.nextElement();
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                String name = networkInterface.getName() == null ? "" : networkInterface.getName().toLowerCase();
                Enumeration<InetAddress> addresses = networkInterface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && !address.isLoopbackAddress() && address.isSiteLocalAddress()) {
                        String ip = address.getHostAddress();
                        if (name.startsWith("wlan") || name.startsWith("eth") || name.contains("lan")) {
                            if (!preferred.contains(ip)) {
                                preferred.add(ip);
                            }
                        } else {
                            if (!others.contains(ip)) {
                                others.add(ip);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to enumerate network interfaces", e);
        }

        List<String> result = new ArrayList<>(preferred);
        result.addAll(others);

        if (result.isEmpty()) {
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
                    result.add(InetAddress.getByAddress(bytes).getHostAddress());
                }
            } catch (Exception e) {
                Log.e(TAG, "WifiManager fallback failed", e);
            }
        }
        return result;
    }

    public String getCurrentIp() {
        List<String> ips = getAllIps();
        return ips.isEmpty() ? "127.0.0.1" : ips.get(0);
    }

    private UserManager createUserManager(String password) {
        UserManager userManager = new UserManager();
        userManager.addUser(USER_NAME, password == null || password.trim().isEmpty() ? "boxdrop" : password);
        return userManager;
    }
}
