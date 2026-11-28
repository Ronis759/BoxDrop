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

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {

    public static final String PREFS_NAME = "boxdrop_prefs";
    public static final String KEY_PORT = "ftp_port";
    public static final String KEY_PASSWORD = "ftp_password";
    public static final String DEFAULT_PORT = "2121";
    public static final String DEFAULT_PASSWORD = "boxdrop";
    public static final String GITHUB_LATEST_RELEASE = "https://api.github.com/repos/Ronis759/BoxDrop/releases/latest";

    private static final int REQUEST_WRITE_STORAGE = 1001;

    private FtpServerManager ftpServerManager;
    private TextView statusTextView;
    private EditText portEditText;
    private EditText passwordEditText;
    private Button startButton;
    private Button stopButton;
    private Button checkUpdateButton;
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

    private void startFtpServer() {
        if (hasStoragePermission()) {
            pendingStart = false;
            startServerNow();
            return;
        }
        pendingStart = true;
        boolean opened = requestStoragePermission();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !opened) {
            // Settings page is unavailable (happens on TV boxes) - start anyway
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

        try {
            ftpServerManager.start(port, password);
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
                + getString(R.string.status_creds, FtpServerManager.USER_NAME, password));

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

    private void checkForUpdates() {
        checkUpdateButton.setEnabled(false);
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

                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                checkUpdateButton.setEnabled(true);
                                showUpdateDialog(tagName, htmlUrl);
                            }
                        });
                    } else {
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                checkUpdateButton.setEnabled(true);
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
                            Toast.makeText(MainActivity.this, R.string.update_error, Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }).start();
    }

    private void showUpdateDialog(final String tagName, final String htmlUrl) {
        String currentVersion = BuildConfig.VERSION_NAME;
        String latestVersion = tagName.startsWith("v") ? tagName.substring(1) : tagName;

        if (!currentVersion.equals(latestVersion)) {
            new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.app_name)
                    .setMessage(getString(R.string.update_available, tagName))
                    .setPositiveButton(android.R.string.ok, new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface dialog, int which) {
                            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(htmlUrl));
                            startActivity(intent);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else {
            Toast.makeText(this, R.string.update_no, Toast.LENGTH_SHORT).show();
        }
    }
}
