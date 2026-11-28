package ru.ronis759.boxdrop;

import android.content.Context;
import android.net.Uri;
import android.util.Log;
import com.stupidbeauty.ftpserver.lib.ErrorListener;
import com.stupidbeauty.ftpserver.lib.FtpServer;
import com.stupidbeauty.ftpserver.lib.UserManager;

import java.io.File;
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

    /**
     * Start the FTP server.
     *
     * @param treeUri SAF tree URI chosen by the user (gives full storage access),
     *                or null to use the app-private folder as root.
     */
    public void start(int port, String password, Uri treeUri) {
        stop();

        File root;
        if (treeUri != null) {
            // Real path is used for path resolution; SAF access is mounted below
            root = new File("/storage/emulated/0");
        } else {
            // Fallback: app-private folder (always accessible, no permissions needed)
            File external = context.getExternalFilesDir(null);
            root = external != null ? external : new File(context.getFilesDir(), "ftp");
            if (!root.exists() && !root.mkdirs()) {
                root = context.getFilesDir();
            }
        }

        FtpServer server = new FtpServer("0.0.0.0", port, context, true, new ErrorListener() {
            @Override
            public void onError(Integer errorCode) {
                Log.e(TAG, "FTP server error: " + errorCode);
            }
        }, getCurrentIp());

        server.setRootDirectory(root);
        server.setAutoDetectIp(true);
        server.setUserManager(createUserManager(password));

        if (treeUri != null) {
            // Mount the SAF tree URI at the FTP root - gives read/write access via DocumentFile
            try {
                server.mountVirtualPath("/", treeUri);
            } catch (Exception e) {
                Log.e(TAG, "mountVirtualPath failed", e);
            }
        }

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
