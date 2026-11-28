package ru.ronis759.boxdrop;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import android.app.Activity;

public class MainActivity extends Activity {

    public static final String PREFS_NAME = "boxdrop_prefs";
    public static final String KEY_PORT = "ftp_port";
    public static final String KEY_PASSWORD = "ftp_password";
    public static final String DEFAULT_PORT = "2121";
    public static final String DEFAULT_PASSWORD = "boxdrop";

    private FtpServerManager ftpServerManager;
    private TextView statusTextView;
    private EditText portEditText;
    private EditText passwordEditText;
    private Button startButton;
    private Button stopButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusTextView = (TextView) findViewById(R.id.statusTextView);
        portEditText = (EditText) findViewById(R.id.portEditText);
        passwordEditText = (EditText) findViewById(R.id.passwordEditText);
        startButton = (Button) findViewById(R.id.startButton);
        stopButton = (Button) findViewById(R.id.stopButton);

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

        String password = passwordEditText.getText().toString();
        ftpServerManager.start(port, password);

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        prefs.edit().putString(KEY_PORT, String.valueOf(port)).putString(KEY_PASSWORD, password).apply();

        statusTextView.setText(R.string.status_started);
    }

    private void stopFtpServer() {
        ftpServerManager.stop();
        statusTextView.setText(R.string.status_stopped);
    }
}
