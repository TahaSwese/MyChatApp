package com.example.mychat.managers;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.MediaStore;
import android.util.Base64;
import android.widget.Toast;

import com.example.mychat.models.ChatMessage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import timber.log.Timber;

public class ImageManager {

    // --- Listener for UI updates, just like VideoManager ---
    public interface ImageSendListener {
        void onImageSendStart(ChatMessage message);
        void onImageSendComplete(String messageId);
        void onImageSendFailed(String messageId);
    }

    public static final int PICK_IMAGE = 1001;
    private static final int MAX_IMAGE_SIZE = 800;
    private static final int IMAGE_QUALITY = 60;
    private static final int CHUNK_SIZE = 4096;

    private final Activity activity;
    private final ConnectionManager connectionManager;
    private final ImageSendListener listener;
    private final ExecutorService imageExecutor;

    public ImageManager(Activity activity, ConnectionManager connectionManager, ImageSendListener listener) {
        this.activity = activity;
        this.connectionManager = connectionManager;
        this.listener = listener;
        this.imageExecutor = Executors.newSingleThreadExecutor();
    }

    public void pickImage() {
        Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        activity.startActivityForResult(intent, PICK_IMAGE);
    }

    public void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == PICK_IMAGE && resultCode == Activity.RESULT_OK && data != null) {
            Uri imageUri = data.getData();
            if (imageUri != null) {
                processAndSendImage(imageUri);
            }
        }
    }

    private void processAndSendImage(Uri imageUri) {
        if (!connectionManager.isConnected()) {
            Toast.makeText(activity, "Not connected to server.", Toast.LENGTH_SHORT).show();
            return;
        }

        String messageId = "img_" + System.currentTimeMillis();
        String myNickname = connectionManager.getCurrentNickname();
        String myServerId = connectionManager.getMyServerId(); // <-- Get the stable ID

        // --- THIS IS THE CORRECTED CONSTRUCTOR CALL ---
        // We now include the 'myServerId' as required by the new ChatMessage model.
        ChatMessage placeholder = new ChatMessage(
                messageId,
                System.currentTimeMillis(),
                myNickname,
                myServerId, // <-- The missing argument
                ChatMessage.MessageType.IMAGE,
                imageUri.toString()
        );
        placeholder.setProgress(-1); // Use -1 as a special value for "loading"

        listener.onImageSendStart(placeholder);

        imageExecutor.execute(() -> {
            try {
                Bitmap bitmap = MediaStore.Images.Media.getBitmap(activity.getContentResolver(), imageUri);
                Bitmap compressed = compressBitmap(bitmap);
                String base64Image = bitmapToBase64(compressed);

                // The server needs the ID as well to identify the sender.
                sendImageInChunks(base64Image, myServerId, myNickname);

                activity.runOnUiThread(() -> listener.onImageSendComplete(messageId));
            } catch (IOException e) {
                Timber.e(e, "Failed to process image.");
                activity.runOnUiThread(() -> listener.onImageSendFailed(messageId));
            }
        });
    }

    private void sendImageInChunks(String base64Image, String serverId, String nickname) {
        try {
            connectionManager.sendMessage("/img_start " + serverId + " " + nickname);

            // Send the data in chunks (this part is unchanged)
            for (int i = 0; i < base64Image.length(); i += CHUNK_SIZE) {
                int end = Math.min(base64Image.length(), i + CHUNK_SIZE);
                String chunk = base64Image.substring(i, end);
                connectionManager.sendMessage("/img_data " + chunk);
            }

            connectionManager.sendMessage("/img_end");
        } catch (Exception e) {
            Timber.e(e, "Failed to send image in chunks");
            activity.runOnUiThread(() -> Toast.makeText(activity, "Error sending image.", Toast.LENGTH_SHORT).show());
        }
    }

    private Bitmap compressBitmap(Bitmap original) {
        int width = original.getWidth();
        int height = original.getHeight();
        if (width <= MAX_IMAGE_SIZE && height <= MAX_IMAGE_SIZE) {
            return original;
        }
        float ratio = (float) width / height;
        int newWidth, newHeight;
        if (ratio > 1) { // Landscape
            newWidth = MAX_IMAGE_SIZE;
            newHeight = (int) (newWidth / ratio);
        } else { // Portrait
            newHeight = MAX_IMAGE_SIZE;
            newWidth = (int) (newHeight * ratio);
        }
        return Bitmap.createScaledBitmap(original, newWidth, newHeight, true);
    }

    private String bitmapToBase64(Bitmap bitmap) {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, IMAGE_QUALITY, stream);
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP);
    }

    public void destroy() {
        if (imageExecutor != null && !imageExecutor.isShutdown()) {
            imageExecutor.shutdown();
        }
    }
}