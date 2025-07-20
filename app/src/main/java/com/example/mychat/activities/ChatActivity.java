package com.example.mychat.activities;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.example.mychat.R;
import com.example.mychat.views.AboutActivity;
import com.example.mychat.managers.ConnectionManager;
import com.example.mychat.managers.ImageManager;
import com.example.mychat.views.NicknameActivity;
import com.example.mychat.theme.ThemeSelectorActivity;
import com.google.android.material.navigation.NavigationView;
import com.zegocloud.uikit.ZegoUIKit;
import com.zegocloud.uikit.prebuilt.call.ZegoUIKitPrebuiltCallService;
import com.zegocloud.uikit.prebuilt.call.invite.ZegoUIKitPrebuiltCallInvitationConfig;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatActivity extends AppCompatActivity
        implements NavigationView.OnNavigationItemSelectedListener, ImageManager.ImageAppendListener {

    // --- Core UI and Connection Components ---
    private TextView chatDisplay;
    private EditText messageInput;
    private Button sendButton;
    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    private Toolbar toolbar;
    private String nickname;
    // --- Managers ---
    private ConnectionManager connectionManager;
    private ImageManager imageManager;
    // --- Handlers & Other Utilities ---
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long pingStartTime;
    // --- Constants ---
    private static final String SERVER_IP = "TahaSwese-20000.portmap.io";
    private static final int SERVER_PORT = 20000;
    private static final int NICKNAME_CHANGE_REQUEST = 100;
    // --- Color Constants ---
    private static final int SYSTEM_MESSAGE_COLOR = Color.parseColor("#ba0419");
    private static final int YOUR_USERNAME_COLOR = Color.parseColor("#f59f22");
    private static final int YOUR_MESSAGE_COLOR = Color.parseColor("#e6ba7a");
    private static final int TIMESTAMP_COLOR = Color.parseColor("#f5eded");
    private static final int USERNAME_COLOR = Color.parseColor("#f75f28");
    private static final int MESSAGE_COLOR = Color.parseColor("#00f7ff");

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        initializeViews();
        setupToolbar();
        loadPrefs();

        // Instantiate ConnectionManager first, as other managers depend on it.
        connectionManager = ConnectionManager.getInstance();

        // Instantiate ImageManager, passing necessary contexts and listeners.
        imageManager = new ImageManager(this, connectionManager, () -> nickname, this);

        setupDrawer();
        setupChatDisplay();
        applyChatBackground();

        // Set initial state for input fields
        sendButton.setEnabled(false);
        messageInput.setEnabled(false);

        // Set up listeners and connect to the server
        setupConnectionManager();
        connectionManager.connect(SERVER_IP, SERVER_PORT, nickname);
        setupSendButtonListener();

        // Handle the back press event
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawerLayout.isDrawerOpen(GravityCompat.END)) {
                    drawerLayout.closeDrawer(GravityCompat.END);
                } else {
                    showExitDialog();
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadPrefs(); // Reload nickname in case it was changed
        updateDrawerHeader();
        applyChatBackground(); // Re-apply theme/background
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (imageManager != null) {
            imageManager.destroy(); // Clean up image executor service
        }
        ZegoUIKitPrebuiltCallService.unInit(); // Un-initialize Zego Cloud service
    }


    // =============================================================================================
    // SECTION: Setup Methods (Initialization)
    // =============================================================================================

    private void initializeViews() {
        chatDisplay = findViewById(R.id.chatDisplay);
        messageInput = findViewById(R.id.messageInput);
        sendButton = findViewById(R.id.sendButton);
        drawerLayout = findViewById(R.id.drawer_layout);
        navigationView = findViewById(R.id.nav_view);
        toolbar = findViewById(R.id.toolbar);

        // Delegate image picking to the ImageManager
        findViewById(R.id.attachButton).setOnClickListener(v -> imageManager.handleImagePickRequest());
    }

    private void setupToolbar() {
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(false); // We use a custom icon
        }
    }

    private void setupDrawer() {
        navigationView.setNavigationItemSelectedListener(this);
        updateDrawerHeader();
    }

    private void setupChatDisplay() {
        chatDisplay.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
    }

    private void setupSendButtonListener() {
        sendButton.setOnClickListener(v -> {
            String message = messageInput.getText().toString().trim();
            if (!message.isEmpty()) {
                connectionManager.sendMessage(message);
                appendYourMessage(nickname, message); // Display your own message immediately
                messageInput.setText("");
            }
        });
    }


    // =============================================================================================
    // SECTION: Connection Manager and Call Service Setup
    // =============================================================================================

    private void setupConnectionManager() {
        connectionManager.setMessageListener(new ConnectionManager.MessageListener() {
            @Override
            public void onMessageReceived(String message) {
                // Ping test response
                if ("/pongtest".equals(message)) {
                    handlePingResponse();
                    return;
                }

                // Delegate image messages to the ImageManager
                if (message.startsWith("/img ")) {
                    String[] parts = message.split(" ", 3);
                    if (parts.length >= 3) {
                        imageManager.handleIncomingImageMessage(parts[1], parts[2]); // sender, base64Image
                    }
                    return;
                }

                // Handle regular text messages on the UI thread
                runOnUiThread(() -> appendColoredChatMessage(message));
            }

            @Override
            public void onConnected() {
                runOnUiThread(() -> {
                    appendColoredMessage("Connected to server!", SYSTEM_MESSAGE_COLOR);
                    sendButton.setEnabled(true);
                    messageInput.setEnabled(true);
                    setReconnectButtonEnabled(false);
                });
            }

            @Override
            public void onIdAssigned(String userId) {
                runOnUiThread(() -> {
                    if (userId != null) {
                        setupZegoUIKit(userId, nickname);
                        Log.d("ZegoInit", "ZegoUIKit initialized with UserID: " + userId);
                    } else {
                        Toast.makeText(ChatActivity.this, "Error: Could not get a valid ID from server.", Toast.LENGTH_LONG).show();
                    }
                });
            }

            @Override
            public void onDisconnected() {
                runOnUiThread(() -> {
                    appendColoredMessage("Disconnected from server", SYSTEM_MESSAGE_COLOR);
                    sendButton.setEnabled(false);
                    messageInput.setEnabled(false);
                    setReconnectButtonEnabled(true);
                    showServerShutdownDialog();
                });
            }

            @Override
            public void onConnectionFailed(String reason) {
                runOnUiThread(() -> {
                    String failureMsg = "Connection failed: " + reason;
                    appendColoredMessage(failureMsg, SYSTEM_MESSAGE_COLOR);
                    Toast.makeText(ChatActivity.this, failureMsg, Toast.LENGTH_SHORT).show();
                    setReconnectButtonEnabled(true);
                });
            }
        });
    }

    public void setupZegoUIKit(String userID, String userName) {
        Application application = getApplication();
        long appID = 521481496;
        String appSign = "d390cf47d8aae0494c2c2caa3397aff17f4c9d472fce4267b24233a56fa470a4";

        ZegoUIKitPrebuiltCallInvitationConfig callInvitationConfig = new ZegoUIKitPrebuiltCallInvitationConfig();
        ZegoUIKitPrebuiltCallService.init(getApplication(), appID, appSign, userID, userName, callInvitationConfig);
    }


    // =============================================================================================
    // SECTION: Activity Result and Permissions Handling
    // =============================================================================================

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (resultCode == RESULT_OK) {
            // Nickname change result
            if (requestCode == NICKNAME_CHANGE_REQUEST) {
                loadPrefs();
                updateDrawerHeader();
                if (connectionManager.isConnected()) {
                    connectionManager.changeNickname(nickname);
                }
            }
            // Delegate image picker result to ImageManager
            else if (requestCode == ImageManager.PICK_IMAGE) {
                imageManager.handleActivityResult(requestCode, resultCode, data);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        // Delegate image storage permission result to ImageManager
        if (requestCode == ImageManager.REQUEST_WRITE_STORAGE) {
            imageManager.handlePermissionsResult(requestCode, grantResults);
        }
    }


    // =============================================================================================
    // SECTION: Menu and Navigation Handling
    // =============================================================================================

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.toolbar_menu, menu);
        setReconnectButtonEnabled(false); // Initially disabled in toolbar
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_settings) {
            drawerLayout.openDrawer(GravityCompat.END);
            return true;
        } else if (id == R.id.action_reconnect) {
            connectionManager.connect(SERVER_IP, SERVER_PORT, nickname);
            setReconnectButtonEnabled(false);
            return true;
        } else if (id == R.id.action_call || id == R.id.action_video_call) {
            handleCallAction(id == R.id.action_video_call);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.nav_change_nickname) {
            startActivityForResult(new Intent(this, NicknameActivity.class), NICKNAME_CHANGE_REQUEST);
        } else if (id == R.id.nav_theme) {
            startActivity(new Intent(this, ThemeSelectorActivity.class));
        } else if (id == R.id.nav_about) {
            startActivity(new Intent(this, AboutActivity.class));
        } else if (id == R.id.nav_ping_test) {
            testPingToServer();
        } else if (id == R.id.action_reconnect) {
            connectionManager.connect(SERVER_IP, SERVER_PORT, nickname);
            setReconnectButtonEnabled(false);
        } else if (id == R.id.nav_logout) {
            logout();
        }

        drawerLayout.closeDrawer(GravityCompat.END);
        return true;
    }

    private void handleCallAction(boolean isVideo) {
        if (ZegoUIKit.getLocalUser() == null || ZegoUIKit.getLocalUser().userID == null || ZegoUIKit.getLocalUser().userID.isEmpty()) {
            Toast.makeText(this, "Still connecting to calling service, please wait.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!connectionManager.isConnected()) {
            Toast.makeText(this, "You must be connected to a server to make a call.", Toast.LENGTH_SHORT).show();
            return;
        }
        String myIdFromServer = connectionManager.getMyServerId();
        if (myIdFromServer == null) {
            Toast.makeText(this, "Still syncing user ID, please wait a moment.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, UserSelectionActivity.class);
        intent.putExtra("isVideo", isVideo);
        intent.putExtra("myUserID", myIdFromServer);
        startActivity(intent);
    }


    // =============================================================================================
    // SECTION: Chat Display and Appending Logic
    // =============================================================================================

    /**
     * This method is the required callback for the ImageManager.ImageAppendListener interface.
     * It receives a ready-to-display SpannableString from ImageManager and appends it to the chat.
     *
     * @param spannable The formatted message containing a clickable thumbnail.
     */
    @Override
    public void onImageReadyToAppend(SpannableString spannable) {
        chatDisplay.append(spannable);
    }

    private void appendColoredChatMessage(String message) {
        if (message.startsWith("***") && message.endsWith("***")) {
            appendColoredMessage(message, SYSTEM_MESSAGE_COLOR);
            return;
        }
        Pattern pattern = Pattern.compile("\\[(.*?)]: (.*)");
        Matcher matcher = pattern.matcher(message);
        if (matcher.find()) {
            String username = matcher.group(1);
            String messageText = matcher.group(2);
            String time = new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date());
            String fullMessage = "[" + time + " " + username + "]: " + messageText + "\n\n";

            SpannableString spannableMessage = new SpannableString(fullMessage);
            // Color timestamp, username, and message text
            colorText(spannableMessage, 1, time.length(), TIMESTAMP_COLOR, 0.8f);
            assert username != null;
            colorText(spannableMessage, time.length() + 2, username.length(), USERNAME_COLOR, 1.0f);
            colorText(spannableMessage, fullMessage.indexOf(": ") + 2, messageText.length(), MESSAGE_COLOR, 1.0f);

            chatDisplay.append(spannableMessage);
        } else {
            appendColoredMessage(message, MESSAGE_COLOR);
        }
    }

    private void appendYourMessage(String username, String messageText) {
        String time = new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date());
        String fullMessage = "[" + time + " " + username + "]: " + messageText + "\n\n";

        SpannableString spannableMessage = new SpannableString(fullMessage);
        // Color timestamp, your username, and your message text
        colorText(spannableMessage, 1, time.length(), TIMESTAMP_COLOR, 0.8f);
        colorText(spannableMessage, time.length() + 2, username.length(), YOUR_USERNAME_COLOR, 1.0f);
        colorText(spannableMessage, fullMessage.indexOf(": ") + 2, messageText.length(), YOUR_MESSAGE_COLOR, 1.0f);

        chatDisplay.append(spannableMessage);
    }

    private void appendColoredMessage(String message, int color) {
        SpannableString spannableMessage = new SpannableString(message + "\n");
        spannableMessage.setSpan(new ForegroundColorSpan(color), 0, message.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        chatDisplay.append(spannableMessage);
    }


    // =============================================================================================
    // SECTION: Utility Methods (UI Helpers, Dialogs, etc.)
    // =============================================================================================

    private void updateDrawerHeader() {
        if (navigationView != null) {
            View headerView = navigationView.getHeaderView(0);
            if (headerView != null) {
                TextView headerNickname = headerView.findViewById(R.id.nav_header_nickname);
                headerNickname.setText(nickname);
            }
        }
    }

    private void setReconnectButtonEnabled(boolean enabled) {
        // For Toolbar
        if (toolbar != null && toolbar.getMenu() != null) {
            MenuItem reconnectItem = toolbar.getMenu().findItem(R.id.action_reconnect);
            if (reconnectItem != null) {
                reconnectItem.setVisible(enabled); // Use visibility for toolbar item
            }
        }
        // For Drawer
        if (navigationView != null) {
            MenuItem reconnectItem = navigationView.getMenu().findItem(R.id.action_reconnect);
            if (reconnectItem != null) {
                reconnectItem.setEnabled(enabled);
                if (reconnectItem.getIcon() != null) {
                    reconnectItem.getIcon().setAlpha(enabled ? 255 : 100);
                }
            }
        }
    }

    private void applyChatBackground() {
        View scrollView = findViewById(R.id.chatScrollView);
        SharedPreferences prefs = getSharedPreferences("ChatBackgroundPrefs", MODE_PRIVATE);
        int resId = prefs.getInt("chat_background", R.drawable.ic_background1);
        boolean isColor = prefs.getBoolean("chat_background_isColor", false);

        if (isColor) {
            try {
                int color = androidx.core.content.ContextCompat.getColor(this, resId);
                scrollView.setBackgroundColor(color);
            } catch (Exception e) {
                // fallback if resId is not a color resource
                scrollView.setBackgroundColor(resId);
            }
        } else {
            scrollView.setBackgroundResource(resId);
        }
    }

    private void testPingToServer() {
        if (connectionManager.isConnected()) {
            pingStartTime = System.currentTimeMillis();
            connectionManager.sendMessage("/pingtest");
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("Ping Test Failed")
                    .setMessage("You are not connected to the server.")
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private void handlePingResponse() {
        long ping = System.currentTimeMillis() - pingStartTime;
        runOnUiThread(() -> new AlertDialog.Builder(ChatActivity.this)
                .setTitle("Ping Test")
                .setMessage("Ping to server: " + ping + " ms")
                .setPositiveButton("OK", null)
                .show());
    }

    private void logout() {
        new AlertDialog.Builder(this)
                .setTitle("Logout")
                .setMessage("Are you sure you want to logout? This will clear your nickname and disconnect you.")
                .setPositiveButton("Yes", (dialog, which) -> {
                    if (connectionManager.isConnected()) {
                        connectionManager.disconnect();
                    }
                    getSharedPreferences("ChatPrefs", MODE_PRIVATE).edit().remove("nickname").apply();
                    Intent intent = new Intent(this, NicknameActivity.class);
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                })
                .setNegativeButton("No", null)
                .setIcon(R.drawable.ic_logout) // Better icon for logout
                .show();
    }

    private void showExitDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Exit Application")
                .setMessage("Are you sure you want to exit?")
                .setPositiveButton("Yes", (dialog, which) -> {
                    if (connectionManager.isConnected()) {
                        connectionManager.disconnect();
                    }
                    finishAffinity();
                    System.exit(0);
                })
                .setNegativeButton("No", null)
                .setIcon(R.drawable.ic_info)
                .show();
    }

    private void showServerShutdownDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Connection Lost")
                .setMessage("The connection to the server was closed.")
                .setPositiveButton("OK", null)
                .setIcon(android.R.drawable.ic_dialog_alert)
                .show();
    }

    private void loadPrefs() {
        SharedPreferences prefs = getSharedPreferences("ChatPrefs", MODE_PRIVATE);
        nickname = prefs.getString("nickname", "Anonymous");
    }

    private void colorText(SpannableString spannable, int start, int length, int color, float size) {
        int end = start + length;
        if (start >= 0 && end <= spannable.length()) {
            spannable.setSpan(new ForegroundColorSpan(color), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (size != 1.0f) {
                spannable.setSpan(new android.text.style.RelativeSizeSpan(size), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }
}