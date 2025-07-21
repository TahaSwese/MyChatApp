package com.example.mychat.managers;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;
import android.widget.Toast;
import com.example.mychat.models.ChatMessage;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import timber.log.Timber;

public class VideoManager {

    // --- Listener for UI updates ---
    public interface VideoSendListener {
        void onVideoSendStart(ChatMessage message); // Tell UI to add a placeholder with progress bar
        void onProgressUpdate(String messageId, int progress);
        void onVideoSendComplete(String messageId);
        void onVideoSendFailed(String messageId);
    }

    public static final int PICK_VIDEO = 2001;
    private static final int CHUNK_SIZE = 16384; // Send video in 16KB chunks

    private final Activity activity;
    private final ConnectionManager connectionManager;
    private final VideoSendListener listener;
    private final ExecutorService videoExecutor;

    public VideoManager(Activity activity, ConnectionManager connectionManager, VideoSendListener listener) {
        this.activity = activity;
        this.connectionManager = connectionManager;
        this.listener = listener;
        this.videoExecutor = Executors.newSingleThreadExecutor();
    }

    public void pickVideo() {
        Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
        activity.startActivityForResult(intent, PICK_VIDEO);
    }

    public void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == PICK_VIDEO && resultCode == Activity.RESULT_OK && data != null) {
            Uri videoUri = data.getData();
            if (videoUri != null) {
                sendVideo(videoUri);
            }
        }
    }
    private void sendVideo(Uri videoUri) {
        if (!connectionManager.isConnected()) {
            Toast.makeText(activity, "Not connected to server.", Toast.LENGTH_SHORT).show();
            return;
        }

        String messageId = "vid_" + System.currentTimeMillis();
        String myNickname = connectionManager.getCurrentNickname();
        String myServerId = connectionManager.getMyServerId(); // <-- Get the stable ID

        // --- THIS IS THE CORRECTED CONSTRUCTOR CALL ---
        ChatMessage placeholder = new ChatMessage(
                messageId,
                System.currentTimeMillis(),
                myNickname,
                myServerId, // <-- The missing argument
                ChatMessage.MessageType.VIDEO_SENDING,
                videoUri.toString()
        );

        listener.onVideoSendStart(placeholder);

        // Pass the ID to the background sending task
        videoExecutor.execute(() -> sendVideoInChunks(videoUri, messageId, myServerId, myNickname));
    }

    private void sendVideoInChunks(Uri videoUri, String messageId, String serverId, String nickname) {
        try (InputStream inputStream = activity.getContentResolver().openInputStream(videoUri)) {
            if (inputStream == null) { throw new Exception("Could not open video file."); }

            @SuppressLint("Recycle") long fileSize = Objects.requireNonNull(activity.getContentResolver().openFileDescriptor(videoUri, "r")).getStatSize();
            long totalBytesSent = 0;

            // Send ID and nickname in the start command
            connectionManager.sendMessage("/video_start " + serverId + " " + messageId + " " + nickname);

            byte[] buffer = new byte[CHUNK_SIZE];
            int bytesRead;

            while ((bytesRead = inputStream.read(buffer)) != -1) {
                String chunk = Base64.encodeToString(buffer, 0, bytesRead, Base64.NO_WRAP);
                connectionManager.sendMessage("/video_data " + chunk);

                totalBytesSent += bytesRead;
                int progress = (int) ((totalBytesSent * 100) / fileSize);
                activity.runOnUiThread(() -> listener.onProgressUpdate(messageId, progress));
            }

            connectionManager.sendMessage("/video_end");
            activity.runOnUiThread(() -> listener.onVideoSendComplete(messageId));

        } catch (Exception e) {
            Timber.e(e, "Failed to send video in chunks");
            activity.runOnUiThread(() -> listener.onVideoSendFailed(messageId));
        }
    }

    public void destroy() {
        if (videoExecutor != null && !videoExecutor.isShutdown()) {
            videoExecutor.shutdown();
        }
    }
}