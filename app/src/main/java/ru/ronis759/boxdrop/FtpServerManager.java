package ru.ronis759.boxdrop;

import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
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
    public static final String FULL_ACCESS_ROOT = "/storage/emulated/0";

    private static final String TAG = "BoxDropFtpServer";
    private static final String EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents";

    /** Known tree document IDs for the primary shared storage on different devices. */
    public static final String[] TREE_DOCUMENT_IDS = {
            "primary:",
            "sdcard:",
            "internal:",
            "emulated:0;",
            "emulated:0"
    };

    private FtpServer ftpServer;
    private final Context context;
    private File rootDir;
    private String lastMountError = null;
    private String mountedDocId = null;

    public FtpServerManager(Context context) {
        this.context = context;
    }

    /**
     * Standard SAF tree URI of the primary shared storage.
     * Built manually - the SAF picker dialog is not available on many TV boxes.
     */
    public static Uri buildTreeUri(String docId) {
        return DocumentsContract.buildTreeDocumentUri(EXTERNAL_STORAGE_AUTHORITY, docId);
    }

    public String getLastMountError() {
        return lastMountError;
    }

    public String getMountedDocId() {
        return mountedDocId;
    }

    /**
     * Start the FTP server.
     *
     * @param treeDocId SAF tree document id of the storage root (e.g. "primary:"),
     *                  or null to use the app-private folder as root.
     * @return the root folder actually used by the server.
     */
    public File start(int port, String password, String treeDocId) {
        stop();

        lastMountError = null;
        mountedDocId = null;

        File root;
        if (treeDocId != null) {
            // Dummy physical root: ALL FTP paths resolve through SAF virtual paths,
            // so subdirectories work via DocumentFile (works on Android TV boxes)
            root = new File(context.getFilesDir(), "ftp_virtual_root");
            if (!root.exists() && !root.mkdirs()) {
                root = context.getFilesDir();
            }
        } else {
            // App folder on shared storage - writable without any permissions
            File external = context.getExternalFilesDir(null);
            root = external != null ? external : new File(context.getFilesDir(), "ftp");
            if (!root.exists() && !root.mkdirs()) {
                root = context.getFilesDir();
            }
        }
        rootDir = root;

        FtpServer server = new FtpServer("0.0.0.0", port, context, true, new ErrorListener() {
            @Override
            public void onError(Integer errorCode) {
                Log.e(TAG, "FTP server error: " + errorCode);
            }
        }, getCurrentIp());

        server.setRootDirectory(root);
        server.setAutoDetectIp(true);
        server.setUserManager(createUserManager(password));

        if (treeDocId != null) {
            // Mount the storage tree URI at the FTP root.
            // takePermission=false: the tree URI is built manually (no SAF picker on TV boxes),
            // access is allowed by the storage permission the user granted.
            try {
                Uri treeUri = buildTreeUri(treeDocId);
                server.mountVirtualPath("/", treeUri, false);
                mountedDocId = treeDocId;
                Log.i(TAG, "Virtual path mounted, docId: " + treeDocId);
            } catch (Exception e) {
                lastMountError = e.getClass().getSimpleName() + ": " + e.getMessage();
                Log.e(TAG, "mountVirtualPath failed for " + treeDocId, e);
            }
        }

        this.ftpServer = server;
        return root;
    }

    public File getRootDir() {
        return rootDir;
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
