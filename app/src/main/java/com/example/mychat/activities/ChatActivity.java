package com.example.mychat.activities;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Application;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.example.mychat.R;
import com.example.mychat.adapters.ChatAdapter;
import com.example.mychat.managers.ConnectionManager;
import com.example.mychat.managers.ImageManager;
import com.example.mychat.managers.VideoManager;
import com.example.mychat.models.ChatMessage;
import com.example.mychat.views.AboutActivity;
import com.example.mychat.views.NicknameActivity;
import com.github.chrisbanes.photoview.PhotoView;
import com.google.android.material.navigation.NavigationView;
import com.zegocloud.uikit.ZegoUIKit;
import com.zegocloud.uikit.prebuilt.call.ZegoUIKitPrebuiltCallService;
import com.zegocloud.uikit.prebuilt.call.invite.ZegoUIKitPrebuiltCallInvitationConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import timber.log.Timber;

public class ChatActivity extends AppCompatActivity
        implements NavigationView.OnNavigationItemSelectedListener,
        VideoManager.VideoSendListener,
        ImageManager.ImageSendListener {

    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    private Toolbar toolbar;
    private RecyclerView chatRecyclerView;
    private EditText messageInput;
    private ImageButton sendButton;

    private final ArrayList<ChatMessage> messages = new ArrayList<>();
    private ChatAdapter chatAdapter;
    private String nickname;
    private String myServerId;

    private ConnectionManager connectionManager;
    private VideoManager videoManager;
    private ImageManager imageManager;

    private boolean isInitialConnection = true;
    private long pingStartTime;

    private static final String SERVER_IP = "TahaSwese-20000.portmap.io";
    private static final int SERVER_PORT = 20000;
    private static final int NICKNAME_CHANGE_REQUEST = 100;
    private static final int STORAGE_PERMISSION_REQUEST = 112;

    // Utility method to show Toast at the top
    private void showTopToast(String message) {
        Toast toast = Toast.makeText(this, message, Toast.LENGTH_SHORT);
        toast.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 100);
        toast.show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chat);

        loadPrefs();
        initializeViews();
        setupManagers();
        setupToolbar();
        setupDrawer();
        setupRecyclerView();
        setupListeners();
        setupConnection();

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

    private void setupConnection() {
        sendButton.setEnabled(false);
        connectionManager.setMessageListener(new ConnectionManager.MessageListener() {
            @Override
            public void onMessageReceived(String rawMessage) {
                // --- PING TEST RESPONSE HANDLING IS RESTORED HERE ---
                if ("/pongtest".equals(rawMessage)) {
                    handlePingResponse();
                    return;
                }
                runOnUiThread(() -> handleIncomingMessage(rawMessage));
            }
            @Override
            public void onConnected() {
                runOnUiThread(() -> {
                    addSystemMessage("Connected to server!");
                    if (isInitialConnection) {
                        isInitialConnection = false;
                    }
                    setReconnectButtonEnabled(false);
                });
            }

            @Override
            public void onDisconnected() {
                runOnUiThread(() -> {
                    sendButton.setEnabled(false);
                    addSystemMessage("Disconnected from server.");
                    isInitialConnection = true;
                    setReconnectButtonEnabled(true);
                });
            }
            @Override
            public void onIdAssigned(String userId) {
                runOnUiThread(() -> {
                    myServerId = userId;
                    if (chatAdapter != null) chatAdapter.setMyServerId(myServerId);
                    if (userId != null) {
                        setupZegoUIKit(userId, nickname);
                        // ONLY enable sending now that we have a valid ID.
                        sendButton.setEnabled(true);
                    }
                });
            }
            @Override
            public void onConnectionFailed(String reason) {
                runOnUiThread(() -> {
                    addSystemMessage("Connection failed: " + reason);
                    setReconnectButtonEnabled(true);
                });
            }
        });
        connectionManager.connect(SERVER_IP, SERVER_PORT, nickname);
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
    @SuppressLint("SetTextI18n")
    public void showImageDialog(Uri imageUri) {
        final AlertDialog.Builder builder = new AlertDialog.Builder(this);
        final View dialogView = getLayoutInflater().inflate(R.layout.dialog_image_viewer, null);
        builder.setView(dialogView);

        final PhotoView photoView = dialogView.findViewById(R.id.dialog_image);
        final Button saveButton = dialogView.findViewById(R.id.btn_save_image);
        final Button rotateButton = dialogView.findViewById(R.id.btn_rotate_image);
        final Button shareButton = dialogView.findViewById(R.id.btn_share_image);

        Glide.with(this)
                .asBitmap()
                .load(imageUri)
                .into(new com.bumptech.glide.request.target.SimpleTarget<Bitmap>() {
                    @Override
                    public void onResourceReady(@NonNull Bitmap resource, @NonNull com.bumptech.glide.request.transition.Transition<? super Bitmap> transition) {
                        final Bitmap[] currentBitmap = {resource};
                        photoView.setImageBitmap(currentBitmap[0]);

                        saveButton.setOnClickListener(v -> saveImageToGallery(currentBitmap[0]));
                        shareButton.setOnClickListener(v -> shareImage(currentBitmap[0]));

                        rotateButton.setOnClickListener(v -> {
                            Matrix matrix = new Matrix();
                            matrix.postRotate(90);
                            currentBitmap[0] = Bitmap.createBitmap(currentBitmap[0], 0, 0,
                                    currentBitmap[0].getWidth(), currentBitmap[0].getHeight(), matrix, true);
                            photoView.setImageBitmap(currentBitmap[0]);
                        });
                    }
                });

        builder.setNegativeButton("Close", (dialog, which) -> dialog.dismiss())
                .create()
                .show();
    }
    private void saveImageToGallery(Bitmap bitmap) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 112);
            showTopToast("Storage permission is required to save images.");
            return;
        }
        String fileName = "MyChat_" + System.currentTimeMillis() + ".jpg";
        try {
            OutputStream fos;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = getContentResolver();
                ContentValues contentValues = new ContentValues();
                contentValues.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                contentValues.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
                contentValues.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/MyChat");
                Uri imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues);
                fos = imageUri != null ? resolver.openOutputStream(imageUri) : null;
            } else {
                String imagesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).toString() + "/MyChat";
                File dir = new File(imagesDir);
                if (!dir.exists()) dir.mkdirs();
                File file = new File(dir, fileName);
                fos = new FileOutputStream(file);
            }

            if (fos != null) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                fos.close();
                showTopToast("Image saved to Gallery!");
            }
        } catch (Exception e) {
            showTopToast("Failed to save image.");
            Timber.e(e, "Error saving image");
        }
    }
    private void shareImage(Bitmap bitmap) {
        try {
            File cachePath = new File(getCacheDir(), "images");
            cachePath.mkdirs();
            File file = new File(cachePath, "share_image.jpg");
            FileOutputStream fos = new FileOutputStream(file);
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            fos.close();

            // Use FileProvider to get a content URI
            Uri contentUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            if (contentUri == null) return;

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("image/jpeg");
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, "Share image via"));

        } catch (Exception e) {
            showTopToast("Failed to share image.");
            Timber.e(e, "Error sharing image");
        }
    }
    private void setReconnectButtonEnabled(boolean enabled) {
        // For Toolbar menu (top right)
        if (toolbar != null && toolbar.getMenu() != null) {
            MenuItem reconnectItem = toolbar.getMenu().findItem(R.id.action_reconnect);
            if (reconnectItem != null) {
                reconnectItem.setVisible(enabled); // It's better to show/hide it in the toolbar
            }
        }

        // For Navigation Drawer menu (the side panel)
        if (navigationView != null) {
            MenuItem reconnectItem = navigationView.getMenu().findItem(R.id.action_reconnect);
            if (reconnectItem != null) {
                reconnectItem.setEnabled(enabled);
                // Visually fade the icon when disabled
                if (reconnectItem.getIcon() != null) {
                    reconnectItem.getIcon().setAlpha(enabled ? 255 : 100);
                }
            }
        }
    }

    // =============================================================================================
    // SECTION: Initialization & Setup
    // =============================================================================================

    private void initializeViews() {
        toolbar = findViewById(R.id.toolbar);
        drawerLayout = findViewById(R.id.drawer_layout);
        navigationView = findViewById(R.id.nav_view);
        chatRecyclerView = findViewById(R.id.chatRecyclerView);
        messageInput = findViewById(R.id.messageInput);
        sendButton = findViewById(R.id.sendButton);
    }

    private void setupManagers() {
        connectionManager = ConnectionManager.getInstance();
        videoManager = new VideoManager(this, connectionManager, this);
        imageManager = new ImageManager(this, connectionManager, this);
    }

    private void setupToolbar() {
        setSupportActionBar(toolbar);
        if(getSupportActionBar() != null) getSupportActionBar().setTitle("MyChat");
    }

    private void setupDrawer() {
        navigationView.setNavigationItemSelectedListener(this);
        updateDrawerHeader();
    }

    private void setupRecyclerView() {
        chatAdapter = new ChatAdapter(messages, null);
        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        layoutManager.setStackFromEnd(true);
        chatRecyclerView.setLayoutManager(layoutManager);
        chatRecyclerView.setAdapter(chatAdapter);
    }

    private void setupListeners() {
        sendButton.setOnClickListener(v -> sendTextMessage());
        findViewById(R.id.attachButton).setOnClickListener(v -> showAttachmentDialog());
    }

    // =============================================================================================\\
    //                                SECTION: Message Handling                                        \\
    // =============================================================================================\\

    private void handleIncomingMessage(String rawMessage) {
        if (rawMessage.startsWith("/msg ")) {
            handleIncomingTextMessage(rawMessage.substring(5)); // remove "/msg "
        } else if (rawMessage.startsWith("/img ")) {
            handleIncomingImage(rawMessage.substring(5));
        } else if (rawMessage.startsWith("/video ")) {
            handleIncomingVideo(rawMessage.substring(7));
        } else if (rawMessage.startsWith("/nickchange ")) { // <-- NEW BLOCK
            handleNicknameChangeEvent(rawMessage.substring(12));
        } else if (rawMessage.startsWith("***")) {
            addSystemMessage(rawMessage.replace("***", "").trim());
        }
    }
    private void handleIncomingVideo(String message) {
        try {
            String[] parts = message.split(" ", 3);
            String senderId = parts[0];
            String messageId = parts[1];
            String base64Data = parts[2];
            String senderName = findSenderNameById(senderId);

            byte[] videoBytes = Base64.getDecoder().decode(base64Data);
            File videoFile = new File(getCacheDir(), messageId + ".mp4");
            try (FileOutputStream fos = new FileOutputStream(videoFile)) {
                fos.write(videoBytes);
            }
            addMessage(new ChatMessage(messageId, System.currentTimeMillis(), senderName, senderId, ChatMessage.MessageType.VIDEO, Uri.fromFile(videoFile).toString()));
        } catch (Exception e) {
            Timber.e(e, "Error handling incoming video");
        }
    }
    private void handleIncomingTextMessage(String message) {
        Pattern pattern = Pattern.compile("(\\S+) \\[(.*?)]:\\s(.*)");
        Matcher matcher = pattern.matcher(message);
        if (matcher.find()) {
            String senderId = matcher.group(1);
            String senderName = matcher.group(2);
            String content = matcher.group(3);
            addMessage(new ChatMessage("msg_" + System.currentTimeMillis(), content, System.currentTimeMillis(), senderName, senderId, ChatMessage.MessageType.TEXT));
        }
    }
    private void handleIncomingImage(String message) {
        try {
            Pattern pattern = Pattern.compile("(\\S+) \\[(.*?)] (.*)");
            Matcher matcher = pattern.matcher(message);

            if (matcher.find()) {
                String senderId = matcher.group(1);
                String senderName = matcher.group(2); // <-- We get the name directly now!
                String base64Data = matcher.group(3);

                byte[] imageBytes = Base64.getDecoder().decode(base64Data);
                Bitmap bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length);

                // Create a temporary file to store the image
                File imageFile = new File(getCacheDir(), "img_" + System.currentTimeMillis() + ".jpg");
                try (FileOutputStream fos = new FileOutputStream(imageFile)) {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                }

                // Add the message to the chat display
                addMessage(new ChatMessage("img_" + imageFile.getName(), System.currentTimeMillis(), senderName, senderId, ChatMessage.MessageType.IMAGE, Uri.fromFile(imageFile).toString()));

            } else {
                // Add a log in case the message format is unexpected
                Timber.e("Could not parse incoming image message: " + message);
            }

        } catch (Exception e) {
            Timber.e(e, "Error handling incoming image");
        }
    }
    private void handleNicknameChangeEvent(String message) {
        try {
            String[] parts = message.split(" ", 3);
            String senderId = parts[0];
            String oldNameWithUnderscores = parts[1];
            String newNameWithUnderscores = parts[2];
            String oldName = oldNameWithUnderscores.replace('_', ' ');
            String newName = newNameWithUnderscores.replace('_', ' ');
            boolean updated = false;
            for (ChatMessage msg : messages) {
                if (msg.getSenderId() != null && msg.getSenderId().equals(senderId)) {
                    msg.setSender(newName);
                    updated = true;
                }
            }
            if (updated) {
                chatAdapter.notifyDataSetChanged();
            }
            // Handle the special case where the user changing their nickname is YOU.
            if (senderId.equals(this.myServerId)) {
                // Also update the nickname stored in the activity for future messages
                this.nickname = newName;
                // Save the new nickname to SharedPreferences
                getSharedPreferences("ChatPrefs", MODE_PRIVATE).edit().putString("nickname", newName).apply();
                // Update the drawer header display
                updateDrawerHeader();
            }
            addSystemMessage(oldName + " Changed name to " + newName);
        } catch (Exception e) {
            Timber.e(e, "Error handling nickname change event: %s", message);
        }
    }
    private String findSenderNameById(String senderId) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessage msg = messages.get(i);
            if (senderId.equals(msg.getSenderId())) {
                return msg.getSender();
            }
        }
        return "Unknown"; // Fallback
    }

    private void sendTextMessage() {
        String content = messageInput.getText().toString().trim();
        if (content.isEmpty() || !connectionManager.isConnected()) return;
        connectionManager.sendMessage(content);
        addMessage(new ChatMessage("msg_" + System.currentTimeMillis(), content, System.currentTimeMillis(), nickname, myServerId, ChatMessage.MessageType.TEXT));
        messageInput.setText("");
    }
    private void addMessage(ChatMessage message) {
        messages.add(message);
        chatAdapter.notifyItemInserted(messages.size() - 1);
        chatRecyclerView.scrollToPosition(messages.size() - 1);
    }
    private void addSystemMessage(String content) {
        addMessage(new ChatMessage("sys_" + System.currentTimeMillis(), content, System.currentTimeMillis(), "System", "0", ChatMessage.MessageType.SYSTEM_INFO));
    }

    // =============================================================================================
    // SECTION: Listeners (Video, Image, Menu)
    // =============================================================================================

    @Override
    public void onVideoSendStart(ChatMessage message) { addMessage(message); }

    @Override
    public void onProgressUpdate(String messageId, int progress) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessage msg = messages.get(i);
            if (msg.getMessageId().equals(messageId)) {
                msg.setProgress(progress);
                chatAdapter.notifyItemChanged(i, "PROGRESS_UPDATE");
                return;
            }
        }
    }

    @Override
    public void onVideoSendComplete(String messageId) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessage msg = messages.get(i);
            if (msg.getMessageId().equals(messageId)) {
                msg.setType(ChatMessage.MessageType.VIDEO);
                chatAdapter.notifyItemChanged(i);
                return;
            }
        }
    }

    @Override
    public void onVideoSendFailed(String messageId) { addSystemMessage("Failed to send video."); }

    @Override
    public void onImageSendStart(ChatMessage message) { addMessage(message); }

    @Override
    public void onImageSendComplete(String messageId) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessage msg = messages.get(i);
            if (msg.getMessageId().equals(messageId)) {
                msg.setProgress(0);
                chatAdapter.notifyItemChanged(i);
                return;
            }
        }
    }

    @Override
    public void onImageSendFailed(String messageId) { addSystemMessage("Failed to send image."); }

    private void showAttachmentDialog() {
        final CharSequence[] items = {"Image", "Video"};
        new AlertDialog.Builder(this)
                .setTitle("Send Attachment")
                .setItems(items, (dialog, item) -> {
                    if (item == 0) imageManager.pickImage();
                    else if (item == 1) videoManager.pickVideo();
                })
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) return;
        if (requestCode == NICKNAME_CHANGE_REQUEST) {
            loadPrefs();
            updateDrawerHeader();
            if (connectionManager.isConnected()) connectionManager.changeNickname(nickname);
            if (chatAdapter != null) chatAdapter.notifyDataSetChanged();
        } else if (requestCode == VideoManager.PICK_VIDEO) {
            videoManager.handleActivityResult(requestCode, resultCode, data);
        } else if (requestCode == ImageManager.PICK_IMAGE) {
            imageManager.handleActivityResult(requestCode, resultCode, data);
        }
    }

    // =============================================================================================
    // SECTION: Utility & Misc
    // =============================================================================================

    @Override
    protected void onResume() {
        super.onResume();
        loadPrefs();
        updateDrawerHeader();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (videoManager != null) videoManager.destroy();
        if (imageManager != null) imageManager.destroy();
        if (connectionManager.isConnected()) connectionManager.disconnect();
        ZegoUIKitPrebuiltCallService.unInit();
    }

    private void loadPrefs() {
        nickname = getSharedPreferences("ChatPrefs", MODE_PRIVATE).getString("nickname", "Anonymous");
    }

    private void updateDrawerHeader() {
        if (navigationView != null) {
            View headerView = navigationView.getHeaderView(0);
            if (headerView != null) {
                ((TextView) headerView.findViewById(R.id.nav_header_nickname)).setText(nickname);
            }
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.toolbar_menu, menu);
        setReconnectButtonEnabled(false);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == R.id.action_settings) {
            drawerLayout.openDrawer(GravityCompat.END);
            return true;
        } else if (id == R.id.action_reconnect) {
            setReconnectButtonEnabled(false);
            connectionManager.connect(SERVER_IP, SERVER_PORT, nickname);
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
            showTopToast("Working on update... coming soon.");
        } else if (id == R.id.nav_about) {
            startActivity(new Intent(this, AboutActivity.class));
        } else if (id == R.id.nav_ping_test) {
            testPingToServer();
        } else if (id == R.id.action_reconnect) {
            setReconnectButtonEnabled(false);
            connectionManager.connect(SERVER_IP, SERVER_PORT, nickname);
        } else if (id == R.id.nav_logout) {
            logout();
        }
        drawerLayout.closeDrawer(GravityCompat.END);
        return true;
    }
    private void handleCallAction(boolean isVideo) {
        // 1. Check if the Zego service is even ready.
        if (ZegoUIKit.getLocalUser() == null || ZegoUIKit.getLocalUser().userID == null || ZegoUIKit.getLocalUser().userID.isEmpty()) {
            showTopToast("Still connecting to calling service, please wait a moment.");
            return;
        }

        // 2. Check if we are connected to our chat server.
        if (!connectionManager.isConnected()) {
            showTopToast("You must be connected to the server to make a call.");
            return;
        }

        // 3. Check if the server has assigned us an ID yet.
        String myIdFromServer = connectionManager.getMyServerId();
        if (myIdFromServer == null) {
            showTopToast("Still syncing user ID with server, please wait.");
            return;
        }

        // 4. All checks passed, start the UserSelectionActivity.
        Intent intent = new Intent(this, UserSelectionActivity.class);
        intent.putExtra("isVideo", isVideo);
        intent.putExtra("myUserID", myIdFromServer); // Pass the correct server-provided ID!
        startActivity(intent);
    }

    public void setupZegoUIKit(String userID, String userName) {
        Application application = getApplication();
        long appID = 521481496;
        String appSign = "d390cf47d8aae0494c2c2caa3397aff17f4c9d472fce4267b24233a56fa470a4";
        ZegoUIKitPrebuiltCallInvitationConfig callInvitationConfig = new ZegoUIKitPrebuiltCallInvitationConfig();
        ZegoUIKitPrebuiltCallService.init(getApplication(), appID, appSign, userID, userName, callInvitationConfig);
    }

    private void showExitDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Exit Application").setMessage("Are you sure you want to exit?")
                .setPositiveButton("Yes", (dialog, which) -> {
                    finishAffinity();
                    System.exit(0);
                }).setNegativeButton("No", null).show();
    }

    private void logout() {
        new AlertDialog.Builder(this)
                .setTitle("Logout").setMessage("Are you sure you want to logout?")
                .setPositiveButton("Yes", (dialog, which) -> {
                    connectionManager.disconnect();
                    getSharedPreferences("ChatPrefs", MODE_PRIVATE).edit().remove("nickname").apply();
                    startActivity(new Intent(this, NicknameActivity.class)
                            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    finish();
                }).setNegativeButton("No", null).show();
    }
}