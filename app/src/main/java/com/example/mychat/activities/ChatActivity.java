package com.example.mychat.activities;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Application;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.IBinder;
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
import com.example.mychat.services.ConnectionService;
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
    private VideoManager videoManager;
    private ImageManager imageManager;

    private boolean isInitialConnection = true;
    private long pingStartTime;
    private ConnectionService connectionService;
    private boolean isServiceBound = false;
    private String pendingNicknameChange = null;
    private static final String SERVER_IP = "TahaSwese-20000.portmap.io";
    private static final int SERVER_PORT = 20000;
    private static final int NICKNAME_CHANGE_REQUEST = 100;
    private static final int STORAGE_PERMISSION_REQUEST = 112;

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName className, IBinder service) {
            ConnectionService.LocalBinder binder = (ConnectionService.LocalBinder) service;
            connectionService = binder.getService();
            isServiceBound = true;
            Timber.d("ChatActivity connected to ConnectionService.");

            setupConnection();

            videoManager.setConnectionManager(connectionService);
            imageManager.setConnectionManager(connectionService);
            // After the service is connected and ready, check for any pending tasks.
            if (pendingNicknameChange != null) {
                Timber.d("Service is now connected. Sending pending nickname change: '%s'", pendingNicknameChange);
                connectionService.changeNickname(pendingNicknameChange);
                // Clear the pending task so it doesn't run again.
                pendingNicknameChange = null;
            }
        }
        @Override
        public void onServiceDisconnected(ComponentName arg0) {
            isServiceBound = false;
            connectionService = null;
            Timber.d("ChatActivity disconnected from ConnectionService.");
        }
    };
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
    protected void onStart() {
        super.onStart();
        // Start the service to ensure it runs in the foreground, and then bind to it.
        Intent intent = new Intent(this, ConnectionService.class);
        startService(intent);
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Unbind from the service when the activity is no longer visible.
        // This prevents memory leaks and still allows the service to run in the background.
        if (isServiceBound) {
            // Remove the listener to avoid the service trying to talk to a non-visible activity.
            connectionService.setMessageListener(null);
            unbindService(serviceConnection);
            isServiceBound = false;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (videoManager != null) videoManager.destroy();
        if (imageManager != null) imageManager.destroy();
        ZegoUIKitPrebuiltCallService.unInit();

        // If the activity is being permanently destroyed, we should disconnect and stop the service.
        if (isFinishing()) {
            if (isServiceBound) {
                connectionService.disconnect(); // disconnect() will call stopSelf()
            }
        }
    }
    // ============================================================================ \\
    //                 SETUP THE CONNECTION                                         \\
    //============================================================================= \\
    private void setupConnection() {
        if (!isServiceBound || connectionService == null) {
            Timber.e("setupConnection called but service is not bound!");
            return;
        }

        sendButton.setEnabled(false); // Always start disabled.
        connectionService.setMessageListener(new ConnectionManager.MessageListener() {
            @Override
            public void onMessageReceived(String rawMessage) {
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
                    if (isInitialConnection) isInitialConnection = false;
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
                        sendButton.setEnabled(true);
                    }
                });
            }
            @Override
            public void onConnectionFailed(String reason) {
                runOnUiThread(() -> {
                    addSystemMessage("Connection failed: \n"+"Your not connected to the internet" );
                    setReconnectButtonEnabled(true);
                });
            }
        });

        // Connect only if the service isn't already connected.
        if (!connectionService.isConnected()) {
            connectionService.connect(SERVER_IP, SERVER_PORT, nickname);
        } else {
            // If we are already connected, update the UI to reflect the state
            sendButton.setEnabled(true);
            myServerId = connectionService.getMyServerId();
            if (chatAdapter != null) chatAdapter.setMyServerId(myServerId);
            setReconnectButtonEnabled(false);
        }
    }
    private void testPingToServer() {
        if (isServiceBound && connectionService.isConnected()) {
            pingStartTime = System.currentTimeMillis();
            connectionService.sendMessage("/pingtest");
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
        videoManager = new VideoManager(this, null, this);
        imageManager = new ImageManager(this, null, this);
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
        Timber.d("Handling incoming video message: %s", message);
        try {
            // Regex for: <senderId> [Sender Name] <messageId> <base64Data>
            Pattern pattern = Pattern.compile("(\\S+) \\[(.*?)] (\\S+) (.*)");
            Matcher matcher = pattern.matcher(message);

            if (matcher.find()) {
                String senderId = matcher.group(1);
                String senderName = matcher.group(2);
                String messageId = matcher.group(3);
                String base64Data = matcher.group(4);
                Timber.d("Successfully parsed video. Sender: %s, Name: %s, MsgID: %s", senderId, senderName, messageId);

                byte[] videoBytes = Base64.getDecoder().decode(base64Data);

                // Use the unique messageId for the filename to avoid collisions and ensure it's found later
                File videoFile = new File(getCacheDir(), messageId + ".mp4");
                try (FileOutputStream fos = new FileOutputStream(videoFile)) {
                    fos.write(videoBytes);
                }

                // Get the URI of the successfully saved file
                Uri videoFileUri = Uri.fromFile(videoFile);
                Timber.d("Video saved to cache at: %s", videoFileUri.toString());

                // Create a new ChatMessage with the correct, playable file path
                addMessage(new ChatMessage(
                        messageId,
                        System.currentTimeMillis(),
                        senderName,
                        senderId,
                        ChatMessage.MessageType.VIDEO,
                        videoFileUri.toString() // Use the URI of the saved file
                ));
            } else {
                Timber.e("Could not parse incoming video message: " + message);
            }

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
        Timber.d("Handling incoming image message: %s", message);
        try {
            // Regex for: <senderId> [Sender Name] <base64Data>
            Pattern pattern = Pattern.compile("(\\S+) \\[(.*?)] (.*)");
            Matcher matcher = pattern.matcher(message);

            if (matcher.find()) {
                String senderId = matcher.group(1);
                String senderName = matcher.group(2);
                String base64Data = matcher.group(3);
                Timber.d("Successfully parsed image. Sender: %s, Name: %s", senderId, senderName);

                byte[] imageBytes = Base64.getDecoder().decode(base64Data);
                Bitmap bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length);

                // Use a unique name for the image file
                File imageFile = new File(getCacheDir(), "img_" + System.currentTimeMillis() + ".jpg");
                try (FileOutputStream fos = new FileOutputStream(imageFile)) {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                }

                // Get the URI of the saved image file
                Uri imageFileUri = Uri.fromFile(imageFile);
                Timber.d("Image saved to cache at: %s", imageFileUri.toString());

                // Create a ChatMessage with the correct, viewable file path
                addMessage(new ChatMessage(
                        "img_" + imageFile.getName(), // message ID can be simpler here
                        System.currentTimeMillis(),
                        senderName,
                        senderId,
                        ChatMessage.MessageType.IMAGE,
                        imageFileUri.toString() // Use the URI of the saved file
                ));

            } else {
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
        if (content.isEmpty() || !isServiceBound || !connectionService.isConnected()) return;
        connectionService.sendMessage(content);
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
            String newNickname = getSharedPreferences("ChatPrefs", MODE_PRIVATE).getString("nickname", "Anonymous");
            Timber.d("onActivityResult: New nickname loaded: '%s'", newNickname);

            // Update local UI immediately for a responsive feel
            this.nickname = newNickname;
            updateDrawerHeader();

            // --- NEW, ROBUST LOGIC ---
            if (isServiceBound && connectionService.isConnected()) {
                // The ideal case: service is ready, send the command now.
                Timber.d("Service is ready. Sending nickname change command immediately.");
                connectionService.changeNickname(newNickname);
            } else {
                // The race condition case: service is not ready.
                // Store the new nickname to be sent later.
                Timber.w("Service not bound. Storing '%s' as a pending nickname change.", newNickname);
                this.pendingNicknameChange = newNickname;
            }
            if (chatAdapter != null) {
                chatAdapter.notifyDataSetChanged();
            }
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
            if(isServiceBound && !connectionService.isConnected()) {
                setReconnectButtonEnabled(false);
                connectionService.connect(SERVER_IP, SERVER_PORT, nickname);
            }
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
            if (isServiceBound && !connectionService.isConnected()) {
                setReconnectButtonEnabled(false);
                connectionService.connect(SERVER_IP, SERVER_PORT, nickname);
            }
        } else if (id == R.id.nav_logout) {
            logout();
        }
        drawerLayout.closeDrawer(GravityCompat.END);
        return true;
    }
    private void handleCallAction(boolean isVideo) {
        if (!isServiceBound || !connectionService.isConnected()) {
            showTopToast("You must be connected to the server to make a call.");
            return;
        }
        if (ZegoUIKit.getLocalUser() == null || ZegoUIKit.getLocalUser().userID == null || ZegoUIKit.getLocalUser().userID.isEmpty()) {
            showTopToast("Still connecting to calling service, please wait a moment.");
            return;
        }
        String myIdFromServer = connectionService.getMyServerId();
        if (myIdFromServer == null) {
            showTopToast("Still syncing user ID with server, please wait.");
            return;
        }
        Intent intent = new Intent(this, UserSelectionActivity.class);
        intent.putExtra("isVideo", isVideo);
        intent.putExtra("myUserID", myIdFromServer);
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
                    if (isServiceBound) {
                        connectionService.disconnect();
                    }
                    getSharedPreferences("ChatPrefs", MODE_PRIVATE).edit().remove("nickname").apply();
                    startActivity(new Intent(this, NicknameActivity.class)
                            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    finish();
                }).setNegativeButton("No", null).show();
    }
}