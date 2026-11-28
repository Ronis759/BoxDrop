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
    public static final String KEY_TREE_DOC_ID = "tree_doc_id";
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
    private Button fullAccessButton;
    private Button pickFolderButton;
    private ImageView qrImageView;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean pendingStart = false;
    private boolean fullAccess = false;
    private boolean pickingFolder = false;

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
        fullAccessButton = (Button) findViewById(R.id.fullAccessButton);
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

        fullAccessButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestFullAccess();
            }
        });

        pickFolderButton = (Button) findViewById(R.id.pickFolderButton);
        pickFolderButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchFolderPicker();
            }
        });

        // First launch: if full storage access is not granted yet,
        // immediately open the system settings where the user can allow it
        refreshFullAccessState();
        if (!fullAccess) {
            requestFullAccess();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFullAccessState();
        // Continue the pending start (user pressed Start, went to settings, came back)
        if (pendingStart && fullAccess) {
            pendingStart = false;
            startServerNow();
        }
    }

    private void refreshFullAccessState() {
        boolean hasPermission;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            hasPermission = Environment.isExternalStorageManager();
        } else {
            hasPermission = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        }
        fullAccess = hasPermission;
    }

    private void loadSettings() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String port = prefs.getString(KEY_PORT, DEFAULT_PORT);
        String password = prefs.getString(KEY_PASSWORD, DEFAULT_PASSWORD);
        portEditText.setText(port);
        passwordEditText.setText(password);
        statusTextView.setText(R.string.status_stopped);
    }

    // ===== Full storage access =====

    /**
     * Opens the system settings for full storage access.
     */
    private void requestFullAccess() {
        boolean opened = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                Toast.makeText(this, R.string.full_access_settings_hint, Toast.LENGTH_LONG).show();
                opened = true;
            } catch (Exception e1) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                    Toast.makeText(this, R.string.full_access_settings_hint, Toast.LENGTH_LONG).show();
                    opened = true;
                } catch (Exception e2) {
                    opened = false;
                }
            }
        } else {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_WRITE_STORAGE);
            opened = true;
        }

        if (!opened) {
            Toast.makeText(this, R.string.full_access_open_fail, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQUEST_WRITE_STORAGE) {
            refreshFullAccessState();
            if (fullAccess) {
                Toast.makeText(this, R.string.full_access_on, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.storage_denied, Toast.LENGTH_LONG).show();
            }
        } else {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    // ===== SAF folder picker (with permission granted it may work on TV boxes) =====

    private void launchFolderPicker() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            startActivityForResult(intent, REQUEST_PICK_FOLDER);
            pickingFolder = true;
        } catch (Exception e) {
            pickingFolder = false;
            Toast.makeText(this, R.string.picker_not_available, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_PICK_FOLDER && pickingFolder) {
            pickingFolder = false;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Uri treeUri = data.getData();
                String docId = null;
                try {
                    docId = android.provider.DocumentsContract.getTreeDocumentId(treeUri);
                } catch (Exception ignored) {
                }
                if (docId != null) {
                    SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                    prefs.edit().putString(KEY_TREE_DOC_ID, docId).apply();
                    Toast.makeText(this, getString(R.string.picker_ok, docId), Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, R.string.picker_bad_uri, Toast.LENGTH_LONG).show();
                }
            } else {
                Toast.makeText(this, R.string.picker_cancelled, Toast.LENGTH_SHORT).show();
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    // ===== FTP server =====

    private void startFtpServer() {
        refreshFullAccessState();

        if (!fullAccess) {
            // Without storage access folders will be empty - ask for permission first
            pendingStart = true;
            Toast.makeText(this, R.string.need_access_warning, Toast.LENGTH_LONG).show();
            requestFullAccess();
            return;
        }

        startServerNow();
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

        // Storage tree doc id: saved from the SAF picker, or fall back to known variants
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String savedDocId = prefs.getString(KEY_TREE_DOC_ID, null);

        File root;
        String mountInfo;
        if (savedDocId != null) {
            root = ftpServerManager.start(port, password, savedDocId);
            String err = ftpServerManager.getLastMountError();
            mountInfo = "SAF:" + savedDocId + (err != null ? " ОШИБКА: " + err : "");
        } else {
            // Try the first known doc id; the diagnostics will show whether it worked
            root = ftpServerManager.start(port, password, FtpServerManager.TREE_DOCUMENT_IDS[0]);
            String err = ftpServerManager.getLastMountError();
            mountInfo = "SAF:" + FtpServerManager.TREE_DOCUMENT_IDS[0] + (err != null ? " ОШИБКА: " + err : " (проверь папки)");
        }

        SharedPreferences.Editor ed = prefs.edit();
        ed.putString(KEY_PORT, String.valueOf(port));
        ed.putString(KEY_PASSWORD, password);
        ed.apply();

        List<String> ips = ftpServerManager.getAllIps();
        String ipDisplay = ips.isEmpty() ? "127.0.0.1" : TextUtils.join("  /  ", ips);
        statusTextView.setText(getString(R.string.status_running, ipDisplay, port)
                + "\n"
                + getString(R.string.status_creds, FtpServerManager.USER_NAME, password)
                + "\n"
                + mountInfo
                + "\n"
                + getString(R.string.folder_line, root.getAbsolutePath()));

        String qrIp = ips.isEmpty() ? "127.0.0.1" : ips.get(0);
        generateQrCode("ftp://" + FtpServerManager.USER_NAME + ":" + password + "@" + qrIp + ":" + port);

        // If the first known doc id failed, try the remaining ones right away
        if (savedDocId == null && ftpServerManager.getLastMountError() != null) {
            tryRemainingDocIds(port, password);
        }
    }

    private void tryRemainingDocIds(final int port, final String password) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String working = null;
                String lastErr = null;
                for (String docId : FtpServerManager.TREE_DOCUMENT_IDS) {
                    // stop() inside start() shuts the previous server down
                    ftpServerManager.start(port, password, docId);
                    lastErr = ftpServerManager.getLastMountError();
                    if (lastErr == null) {
                        working = docId;
                        break;
                    }
                }
                final String fWorking = working;
                final String fLastErr = lastErr;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (fWorking != null) {
                            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                            prefs.edit().putString(KEY_TREE_DOC_ID, fWorking).apply();
                            updateStatusLine("SAF:" + fWorking + " ✓");
                        } else {
                            updateStatusLine("SAF: не сработал ни один вариант. Ошибка: " + fLastErr
                                    + "\nНажми «Выбрать папку» и выбери «Внутренняя память»");
                        }
                    }
                });
            }
        }).start();
    }

    private void updateStatusLine(String mountLine) {
        String current = statusTextView.getText().toString();
        // Replace or append the mount info line
        String[] lines = current.split("\n");
        StringBuilder sb = new StringBuilder();
        boolean replaced = false;
        for (String line : lines) {
            if (line.startsWith("SAF:")) {
                sb.append(mountLine);
                replaced = true;
            } else {
                sb.append(line);
            }
            sb.append("\n");
        }
        if (!replaced) {
            sb.append(mountLine);
        }
        statusTextView.setText(sb.toString().trim());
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
                    File dir = new File(getExternalFilesDir(null), "update");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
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
