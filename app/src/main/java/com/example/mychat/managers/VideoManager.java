// File: VideoManager.java (The Corrected Version)
package com.example.mychat.managers;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;
import android.widget.Toast;

import com.example.mychat.models.ChatMessage;
import com.example.mychat.services.ConnectionService; // Ensure service is imported

import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import timber.log.Timber;

public class VideoManager {

    public interface VideoSendListener {
        void onVideoSendStart(ChatMessage message);
        void onProgressUpdate(String messageId, int progress);
        void onVideoSendComplete(String messageId);
        void onVideoSendFailed(String messageId);
    }

    public static final int PICK_VIDEO = 2001;
    private static final int CHUNK_SIZE = 16384; // 16KB chunks for video

    private final Activity activity;
    private ConnectionService connectionService; // This will be set by the activity
    private final VideoSendListener listener;
    private final ExecutorService videoExecutor;

    public VideoManager(Activity activity, ConnectionService connectionService, VideoSendListener listener) {
        this.activity = activity;
        this.connectionService = connectionService; // Can be initially null
        this.listener = listener;
        this.videoExecutor = Executors.newSingleThreadExecutor();
    }

    public void setConnectionManager(ConnectionService service) {
        this.connectionService = service;
    }

    public void pickVideo() {
        Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
        activity.startActivityForResult(intent, PICK_VIDEO);
    }

    public void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == PICK_VIDEO && resultCode == Activity.RESULT_OK && data != null) {
            Uri videoUri = data.getData();
            if (videoUri != null) {
                // Call the sending logic
                sendVideo(videoUri);
            }
        }
    }

    private void sendVideo(Uri videoUri) {
        // --- CRITICAL CHECK ---
        // Ensure the service is bound and the connection is active.
        if (connectionService == null || !connectionService.isConnected()) {
            Toast.makeText(activity, "Not connected to server.", Toast.LENGTH_SHORT).show();
            Timber.e("sendVideo failed: service is null or not connected.");
            return;
        }

        String messageId = "vid_" + System.currentTimeMillis();
        String myNickname = connectionService.getCurrentNickname();
        String myServerId = connectionService.getMyServerId();

        // Create the placeholder message for the UI
        ChatMessage placeholder = new ChatMessage(
                messageId,
                System.currentTimeMillis(),
                myNickname,
                myServerId,
                ChatMessage.MessageType.VIDEO_SENDING, // This type will show the progress bar
                videoUri.toString()
        );

        // Add the placeholder to the UI immediately
        listener.onVideoSendStart(placeholder);

        // Start the background task to read the file and send it
        videoExecutor.execute(() -> sendVideoInChunks(videoUri, messageId, myServerId, myNickname));
    }

    private void sendVideoInChunks(Uri videoUri, String messageId, String serverId, String nickname) {
        // Check again inside the background thread just to be safe.
        if (connectionService == null) {
            Timber.e("sendVideoInChunks failed: connectionService is null!");
            activity.runOnUiThread(() -> listener.onVideoSendFailed(messageId));
            return;
        }

        try (InputStream inputStream = activity.getContentResolver().openInputStream(videoUri)) {
            if (inputStream == null) {
                throw new Exception("Could not open video file stream from URI.");
            }

            @SuppressLint("Recycle")
            long fileSize = Objects.requireNonNull(activity.getContentResolver().openFileDescriptor(videoUri, "r")).getStatSize();
            long totalBytesSent = 0;

            Timber.d("Sending /video_start command...");
            // Use the connectionService to send the START command
            connectionService.sendMessage("/video_start " + serverId + " " + messageId + " " + nickname);

            byte[] buffer = new byte[CHUNK_SIZE];
            int bytesRead;

            while ((bytesRead = inputStream.read(buffer)) != -1) {
                // Encode each chunk and send it using the service
                String chunk = Base64.encodeToString(buffer, 0, bytesRead, Base64.NO_WRAP);
                connectionService.sendMessage("/video_data " + chunk);

                // Update the progress bar on the UI thread
                totalBytesSent += bytesRead;
                int progress = (int) ((totalBytesSent * 100) / fileSize);
                final int finalProgress = progress;
                activity.runOnUiThread(() -> listener.onProgressUpdate(messageId, finalProgress));
            }

            // Send the final END command
            Timber.d("Sending /video_end command.");
            connectionService.sendMessage("/video_end");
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