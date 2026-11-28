package ru.ronis759.boxdrop;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    public static final String PREFS_NAME = "boxdrop_prefs";
    public static final String KEY_PORT = "ftp_port";
    public static final String KEY_PASSWORD = "ftp_password";
    public static final String KEY_TREE_URI = "tree_uri";
    public static final String DEFAULT_PORT = "2121";
    public static final String DEFAULT_PASSWORD = "boxdrop";
    public static final String GITHUB_LATEST_RELEASE = "https://api.github.com/repos/Ronis759/BoxDrop/releases/latest";

    private static final int REQUEST_WRITE_STORAGE = 1001;
    private static final int REQUEST_PICK_FOLDER = 2001;

    private FtpServerManager ftpServerManager;
    private TextView statusTextView;
    private EditText portEditText;
    private EditText passwordEditText;
    private Button startButton;
    private Button stopButton;
    private Button checkUpdateButton;
    private Button pickFolderButton;
    private ImageView qrImageView;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean pendingStart = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusTextView = (TextView) findViewById(R.id.statusTextView);
        portEditText = (EditText) findViewById(R.id.portEditText);
        passwordEditText = (EditText) findViewById(R.id.passwordEditText);
        startButton = (Button) findViewById(R.id.startButton);
        stopButton = (Button) findViewById(R.id.stopButton);
        checkUpdateButton = (Button) findViewById(R.id.checkUpdateButton);
        pickFolderButton = (Button) findViewById(R.id.pickFolderButton);
        qrImageView = (ImageView) findViewById(R.id.qrImageView);

        ftpServerManager = new FtpServerManager(this);
        loadSettings();

        startButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startFtpServer();
            }
        });

        stopButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopFtpServer();
            }
        });

        checkUpdateButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkForUpdates();
            }
        });

        pickFolderButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchFolderPicker();
            }
        });

        // First launch: automatically ask the user to pick the storage folder (one click)
        if (loadTreeUri() == null) {
            Toast.makeText(this, R.string.pick_folder_hint, Toast.LENGTH_LONG).show();
            launchFolderPicker();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // When the user returns from the storage settings, continue the pending start
        if (pendingStart && hasStoragePermission()) {
            pendingStart = false;
            startServerNow();
        }
    }

    private void loadSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String port = prefs.getString(KEY_PORT, DEFAULT_PORT);
        String password = prefs.getString(KEY_PASSWORD, DEFAULT_PASSWORD);
        portEditText.setText(port);
        passwordEditText.setText(password);
        statusTextView.setText(R.string.status_stopped);
    }

    // ===== Folder access (SAF) =====

    private void launchFolderPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            startActivityForResult(intent, REQUEST_PICK_FOLDER);
        } catch (Exception e) {
            Toast.makeText(this, R.string.using_app_folder, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_PICK_FOLDER) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri uri = data.getData();
                try {
                    final int takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
                    getContentResolver().takePersistableUriPermission(uri, takeFlags);
                } catch (Exception e) {
                    // Persistable grant may fail on some devices; URI still saved
                }
                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                prefs.edit().putString(KEY_TREE_URI, uri.toString()).apply();
                Toast.makeText(this, R.string.folder_saved, Toast.LENGTH_SHORT).show();
            } else {
                // User cancelled - app-private folder will be used
                Toast.makeText(this, R.string.using_app_folder, Toast.LENGTH_LONG).show();
            }
            if (pendingStart) {
                pendingStart = false;
                startServerNow();
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    private Uri loadTreeUri() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String saved = prefs.getString(KEY_TREE_URI, null);
        if (saved == null) {
            return null;
        }
        try {
            return Uri.parse(saved);
        } catch (Exception e) {
            return null;
        }
    }

    // ===== FTP server =====

    private void startFtpServer() {
        if (hasStoragePermission()) {
            pendingStart = false;
            startServerNow();
            return;
        }
        pendingStart = true;
        boolean opened = requestStoragePermission();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !opened) {
            // Settings page is unavailable (happens on TV boxes) - start anyway,
            // SAF folder (chosen at first launch) provides the access
            pendingStart = false;
            Toast.makeText(this, R.string.storage_no_settings, Toast.LENGTH_LONG).show();
            startServerNow();
        }
        // For Android < 11: wait for the permission dialog result
    }

    private void startServerNow() {
        int port;
        try {
            port = Integer.parseInt(portEditText.getText().toString().trim());
        } catch (Exception e) {
            port = 0;
        }
        if (port < 1 || port > 65535) {
            Toast.makeText(this, R.string.error_port, Toast.LENGTH_SHORT).show();
            return;
        }

        String password = passwordEditText.getText().toString().trim();
        Uri treeUri = loadTreeUri();

        try {
            ftpServerManager.start(port, password, treeUri);
        } catch (Exception e) {
            // Show the error on screen instead of crashing
            statusTextView.setText(getString(R.string.start_error, e.toString()));
            Toast.makeText(this, getString(R.string.start_error, e.getMessage()), Toast.LENGTH_LONG).show();
            return;
        }

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        prefs.edit().putString(KEY_PORT, String.valueOf(port)).putString(KEY_PASSWORD, password).apply();

        List<String> ips = ftpServerManager.getAllIps();
        String ipDisplay = ips.isEmpty() ? "127.0.0.1" : TextUtils.join("  /  ", ips);
        statusTextView.setText(getString(R.string.status_running, ipDisplay, port)
                + "\n"
                + getString(R.string.status_creds, FtpServerManager.USER_NAME, password)
                + (treeUri == null ? "\n" + getString(R.string.using_app_folder) : ""));

        String qrIp = ips.isEmpty() ? "127.0.0.1" : ips.get(0);
        generateQrCode("ftp://" + FtpServerManager.USER_NAME + ":" + password + "@" + qrIp + ":" + port);
    }

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    /**
     * Best-effort storage permission request.
     * Returns true when a settings screen or permission dialog was opened.
     */
    private boolean requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                Toast.makeText(this, R.string.grant_all_files, Toast.LENGTH_LONG).show();
                return true;
            } catch (Exception e1) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                    Toast.makeText(this, R.string.grant_all_files, Toast.LENGTH_LONG).show();
                    return true;
                } catch (Exception e2) {
                    return false;
                }
            }
        } else {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_WRITE_STORAGE);
            return true;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQUEST_WRITE_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pendingStart = false;
                startServerNow();
            } else {
                pendingStart = false;
                Toast.makeText(this, R.string.storage_denied, Toast.LENGTH_LONG).show();
            }
        } else {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    private void stopFtpServer() {
        try {
            ftpServerManager.stop();
        } catch (Exception e) {
            // Ignore stop errors
        }
        statusTextView.setText(R.string.status_stopped);
        qrImageView.setVisibility(View.GONE);
    }

    // ===== QR code =====

    private void generateQrCode(String content) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix matrix = writer.encode(content, BarcodeFormat.QR_CODE, 400, 400, hints);
            int width = matrix.getWidth();
            int height = matrix.getHeight();
            int[] pixels = new int[width * height];
            for (int y = 0; y < height; y++) {
                int offset = y * width;
                for (int x = 0; x < width; x++) {
                    pixels[offset + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
            qrImageView.setImageBitmap(bitmap);
            qrImageView.setVisibility(View.VISIBLE);
        } catch (WriterException e) {
            e.printStackTrace();
        }
    }

    // ===== Updates =====

    private void checkForUpdates() {
        checkUpdateButton.setEnabled(false);
        statusTextView.setText(R.string.checking_update);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    URL url = new URL(GITHUB_LATEST_RELEASE);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(10000);
                    conn.setRequestMethod("GET");

                    int responseCode = conn.getResponseCode();
                    if (responseCode == 200) {
                        java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(conn.getInputStream()));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) {
                            sb.append(line);
                        }
                        br.close();

                        JSONObject json = new JSONObject(sb.toString());
                        final String tagName = json.getString("tag_name");
                        final String htmlUrl = json.getString("html_url");

                        // Find the APK download URL among release assets
                        String apkUrl = null;
                        try {
                            JSONArray assets = json.getJSONArray("assets");
                            for (int i = 0; i < assets.length(); i++) {
                                JSONObject asset = assets.getJSONObject(i);
                                if (asset.getString("name").endsWith(".apk")) {
                                    apkUrl = asset.getString("browser_download_url");
                                    break;
                                }
                            }
                        } catch (Exception ignored) {
                        }

                        final String downloadUrl = apkUrl;
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                checkUpdateButton.setEnabled(true);
                                showUpdateDialog(tagName, htmlUrl, downloadUrl);
                            }
                        });
                    } else {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                checkUpdateButton.setEnabled(true);
                                statusTextView.setText(R.string.status_stopped);
                                Toast.makeText(MainActivity.this, R.string.update_error, Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                    conn.disconnect();
                } catch (Exception e) {
                    e.printStackTrace();
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            checkUpdateButton.setEnabled(true);
                            statusTextView.setText(R.string.status_stopped);
                            Toast.makeText(MainActivity.this, R.string.update_error, Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void showUpdateDialog(final String tagName, final String htmlUrl, final String downloadUrl) {
        String currentVersion = BuildConfig.VERSION_NAME;
        String latestVersion = tagName.startsWith("v") ? tagName.substring(1) : tagName;

        if (currentVersion.equals(latestVersion)) {
            Toast.makeText(this, R.string.update_no, Toast.LENGTH_SHORT).show();
            return;
        }

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(getString(R.string.update_found_dl, tagName));

        if (downloadUrl != null) {
            // In-app download and install
            builder.setPositiveButton(R.string.update_download_install, new android.content.DialogInterface.OnClickListener() {
                @Override
                public void onClick(android.content.DialogInterface dialog, int which) {
                    downloadAndInstall(tagName, downloadUrl);
                }
            });
        }

        builder.setNeutralButton(R.string.update_open_browser, new android.content.DialogInterface.OnClickListener() {
            @Override
            public void onClick(android.content.DialogInterface dialog, int which) {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(htmlUrl));
                startActivity(intent);
            }
        });

        builder.setNegativeButton(android.R.string.cancel, null);
        builder.show();
    }

    private void downloadAndInstall(final String tagName, final String downloadUrl) {
        Toast.makeText(this, R.string.update_downloading_started, Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // Download into the app-private update folder
                    File dir = new File(getExternalFilesDir(null), "update");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    // Clean old updates
                    File[] oldFiles = dir.listFiles();
                    if (oldFiles != null) {
                        for (File f : oldFiles) {
                            f.delete();
                        }
                    }
                    File apkFile = new File(dir, "BoxDrop-" + tagName + ".apk");
                    File tmpFile = new File(dir, "download.tmp");

                    URL url = new URL(downloadUrl);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    conn.setRequestMethod("GET");
                    conn.connect();

                    int responseCode = conn.getResponseCode();
                    if (responseCode != 200) {
                        throw new Exception("HTTP " + responseCode);
                    }

                    long total = conn.getContentLength();
                    InputStream in = conn.getInputStream();
                    FileOutputStream out = new FileOutputStream(tmpFile);
                    byte[] buffer = new byte[8192];
                    long read = 0;
                    int lastPercentShown = -10;
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        read += count;
                        out.write(buffer, 0, count);
                        if (total > 0) {
                            int percent = (int) (read * 100 / total);
                            if (percent - lastPercentShown >= 10) {
                                lastPercentShown = percent;
                                final int p = percent;
                                mainHandler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        statusTextView.setText(getString(R.string.update_downloading, p));
                                    }
                                });
                            }
                        }
                    }
                    out.flush();
                    out.close();
                    in.close();
                    conn.disconnect();

                    if (!tmpFile.renameTo(apkFile)) {
                        // Fallback: copy
                        FileInputStream fin = new FileInputStream(tmpFile);
                        FileOutputStream fout = new FileOutputStream(apkFile);
                        while ((count = fin.read(buffer)) != -1) {
                            fout.write(buffer, 0, count);
                        }
                        fout.flush();
                        fout.close();
                        fin.close();
                        tmpFile.delete();
                    }

                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            showInstallConfirm(tagName, apkFile);
                        }
                    });
                } catch (final Exception e) {
                    e.printStackTrace();
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            statusTextView.setText(R.string.status_stopped);
                            Toast.makeText(MainActivity.this,
                                    getString(R.string.download_error, e.getMessage()), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void showInstallConfirm(final String tagName, final File apkFile) {
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(getString(R.string.downloaded_ready, tagName))
                .setPositiveButton(R.string.update_install, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        installApk(apkFile);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void installApk(File apkFile) {
        try {
            Intent install = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Uri apkUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile);
                install.setData(apkUri);
                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                install.setDataAndType(Uri.fromFile(apkFile), "application/vnd.android.package-archive");
                install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            startActivity(install);
        } catch (Exception e) {
            e.printStackTrace();
            // Likely "Install unknown apps" is not allowed - open the settings page
            try {
                Intent settingsIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivity(settingsIntent);
            } catch (Exception ignored) {
                Toast.makeText(this, R.string.install_error, Toast.LENGTH_LONG).show();
            }
        }
    }
}
