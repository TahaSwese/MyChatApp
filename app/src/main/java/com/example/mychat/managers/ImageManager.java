package com.example.mychat.managers;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.RelativeSizeSpan;
import android.util.Base64;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import com.example.mychat.R;
import com.github.chrisbanes.photoview.PhotoView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import timber.log.Timber;
public class ImageManager {

    public interface ImageAppendListener {
        void onImageReadyToAppend(SpannableString spannable);
    }

    public interface NicknameProvider {
        String getNickname();
    }
    public static final int PICK_IMAGE = 1001;
    public static final int REQUEST_WRITE_STORAGE = 112;
    private static final int MAX_IMAGE_SIZE = 600;
    private static final int THUMBNAIL_SIZE = 300;
    private static final int IMAGE_QUALITY = 50;
    private static final int CHUNK_SIZE = 4096;
    private static final int TIMESTAMP_COLOR = 0xFFf5eded;
    private static final int USERNAME_COLOR = 0xFFf75f28;
    private static final int YOUR_USERNAME_COLOR = 0xFFf59f22;
    private final Activity activity;
    private final Context context;
    private final ConnectionManager connectionManager;
    private final ExecutorService imageExecutor;
    private final NicknameProvider nicknameProvider;
    private final ImageAppendListener imageAppendListener;
    private Bitmap currentDialogImage;

    public ImageManager(Activity activity, ConnectionManager connectionManager, NicknameProvider nicknameProvider, ImageAppendListener listener) {
        this.activity = activity;
        this.context = activity.getApplicationContext();
        this.connectionManager = connectionManager;
        this.nicknameProvider = nicknameProvider;
        this.imageAppendListener = listener;
        this.imageExecutor = Executors.newSingleThreadExecutor();
    }

    public void handleImagePickRequest() {
        Intent intent = new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        activity.startActivityForResult(intent, PICK_IMAGE);
    }

    public void handleActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == PICK_IMAGE && resultCode == Activity.RESULT_OK && data != null) {
            Uri imageUri = data.getData();
            processAndSendImage(imageUri);
        }
    }

    public void handlePermissionsResult(int requestCode, @NonNull int[] grantResults) {
        if (requestCode == REQUEST_WRITE_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (currentDialogImage != null) {
                    saveImageToGallery(currentDialogImage);
                }
            } else {
                Toast.makeText(context, "Permission denied. Cannot save image.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    public void handleIncomingImageMessage(String sender, String base64Image) {
        imageExecutor.execute(() -> {
            Bitmap image = base64ToBitmap(base64Image);
            if (image != null) {
                SpannableString spannable = createIncomingImageSpannable(sender, image);
                activity.runOnUiThread(() -> imageAppendListener.onImageReadyToAppend(spannable));
            } else {
                Timber.e("Failed to decode image from %s", sender);
            }
        });
    }

    public void destroy() {
        if (imageExecutor != null && !imageExecutor.isShutdown()) {
            imageExecutor.shutdown();
        }
    }

    private void processAndSendImage(Uri imageUri) {
        imageExecutor.execute(() -> {
            try {
                Bitmap bitmap = MediaStore.Images.Media.getBitmap(activity.getContentResolver(), imageUri);
                Bitmap compressed = compressBitmap(bitmap);
                String base64Image = bitmapToBase64(compressed);

                if (connectionManager.isConnected()) {
                    // We show the image locally immediately for a responsive feel.
                    SpannableString spannable = createYourImageSpannable(compressed);
                    activity.runOnUiThread(() -> imageAppendListener.onImageReadyToAppend(spannable));

                    // And send the image in the background using our new chunking method.
                    sendImageInChunks(base64Image);
                } else {
                    activity.runOnUiThread(() -> Toast.makeText(context, "You must be connected to send images.", Toast.LENGTH_SHORT).show());
                }
            } catch (IOException e) {
                activity.runOnUiThread(() -> Toast.makeText(context, "Failed to load image", Toast.LENGTH_SHORT).show());
                Timber.e(e, "Error processing image from URI");
            }
        });
    }
    private void sendImageInChunks(String base64Image) {
        try {
            // Signal the start of an image transfer
            connectionManager.sendMessage("/img_start");

            // Send the data in chunks
            for (int i = 0; i < base64Image.length(); i += CHUNK_SIZE) {
                int end = Math.min(base64Image.length(), i + CHUNK_SIZE);
                String chunk = base64Image.substring(i, end);
                connectionManager.sendMessage("/img_data " + chunk);
            }

            // Signal the end of the transfer
            connectionManager.sendMessage("/img_end");
        } catch (Exception e) {
            Timber.e(e, "Failed to send image in chunks");
            activity.runOnUiThread(() -> Toast.makeText(context, "Error sending image.", Toast.LENGTH_SHORT).show());
        }
    }
    private SpannableString createYourImageSpannable(Bitmap image) {
        return createImageSpannable(nicknameProvider.getNickname(), image, YOUR_USERNAME_COLOR);
    }

    private SpannableString createIncomingImageSpannable(String sender, Bitmap image) {
        return createImageSpannable(sender, image, USERNAME_COLOR);
    }
    private SpannableString createImageSpannable(String username, Bitmap image, int usernameColor) {
        String time = new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date());
        Bitmap thumbnail = createThumbnail(image);

        String messageText = "[" + time + " " + username + "]: [IMAGE]\n\n";
        SpannableString spannable = new SpannableString(messageText);

        ImageSpan imageSpan = new ImageSpan(context, thumbnail, ImageSpan.ALIGN_BOTTOM);
        int imageStart = messageText.indexOf("[IMAGE]");
        int imageEnd = imageStart + "[IMAGE]".length();
        spannable.setSpan(imageSpan, imageStart, imageEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

        int timeStart = 1;
        int timeEnd = timeStart + time.length();
        spannable.setSpan(new ForegroundColorSpan(TIMESTAMP_COLOR), timeStart, timeEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        spannable.setSpan(new RelativeSizeSpan(0.8f), timeStart, timeEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

        int usernameStart = timeEnd + 1;
        int usernameEnd = usernameStart + username.length();
        spannable.setSpan(new ForegroundColorSpan(usernameColor), usernameStart, usernameEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

        // ALWAYS make the image clickable to open the full-screen dialog
        spannable.setSpan(new ClickableSpan() {
            @Override
            public void onClick(@NonNull View widget) {
                showImageDialog(image);
            }
        }, imageStart, imageEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

        return spannable;
    }

    private Bitmap createThumbnail(Bitmap original) {
        return Bitmap.createScaledBitmap(original, THUMBNAIL_SIZE,
                (int) (THUMBNAIL_SIZE * ((float) original.getHeight() / original.getWidth())), true);
    }

    private Bitmap compressBitmap(Bitmap original) {
        int width = original.getWidth();
        int height = original.getHeight();
        float ratio = (float) width / height;

        if (width > MAX_IMAGE_SIZE || height > MAX_IMAGE_SIZE) {
            if (ratio > 1) {
                width = MAX_IMAGE_SIZE;
                height = (int) (width / ratio);
            } else {
                height = MAX_IMAGE_SIZE;
                width = (int) (height * ratio);
            }
        }
        return Bitmap.createScaledBitmap(original, width, height, true);
    }

    private String bitmapToBase64(Bitmap bitmap) {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, IMAGE_QUALITY, stream);
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP);
    }

    private Bitmap base64ToBitmap(String base64String) {
        try {
            byte[] decodedBytes = Base64.decode(base64String, Base64.NO_WRAP);
            return BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.length);
        } catch (Exception e) {
            Timber.e(e, "Error decoding base64 image");
            return null;
        }
    }

    private void showImageDialog(Bitmap image) {
        currentDialogImage = image;
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        View dialogView = LayoutInflater.from(activity).inflate(R.layout.image_dialog, null);

        PhotoView photoView = dialogView.findViewById(R.id.dialog_image);
        photoView.setImageBitmap(image);

        Button saveButton = dialogView.findViewById(R.id.btn_save_image);
        Button rotateButton = dialogView.findViewById(R.id.btn_rotate_image);
        Button shareButton = dialogView.findViewById(R.id.btn_share_image);
        final Bitmap[] currentRotatedImage = {image};

        saveButton.setOnClickListener(v -> saveImageToGallery(currentRotatedImage[0]));
        shareButton.setOnClickListener(v -> shareImage(currentRotatedImage[0]));

        rotateButton.setOnClickListener(v -> {
            Matrix matrix = new Matrix();
            matrix.postRotate(90);
            currentRotatedImage[0] = Bitmap.createBitmap(currentRotatedImage[0], 0, 0, currentRotatedImage[0].getWidth(), currentRotatedImage[0].getHeight(), matrix, true);
            photoView.setImageBitmap(currentRotatedImage[0]);
        });

        builder.setView(dialogView)
                .setNegativeButton("Close", null)
                .create()
                .show();
    }

    private void saveImageToGallery(Bitmap bitmap) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_WRITE_STORAGE);
            return;
        }

        String fileName = "MyChat_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date()) + ".jpg";
        try {
            OutputStream fos;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = context.getContentResolver();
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

                Intent mediaScanIntent = new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE);
                mediaScanIntent.setData(Uri.fromFile(file));
                context.sendBroadcast(mediaScanIntent);
            }
            if (fos != null) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                fos.close();
                Toast.makeText(context, "Image saved to Gallery!", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(context, "Failed to save image.", Toast.LENGTH_SHORT).show();
            Timber.e(e, "Error saving image");
        }
    }

    private void shareImage(Bitmap bitmap) {
        try {
            File cachePath = new File(context.getCacheDir(), "images");
            cachePath.mkdirs();
            File file = new File(cachePath, "share_image.jpg");
            FileOutputStream fos = new FileOutputStream(file);
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            fos.close();

            Uri contentUri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
            if (contentUri == null) return;

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("image/jpeg");
            shareIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(shareIntent, "Share image via"));
        } catch (Exception e) {
            Toast.makeText(context, "Failed to share image.", Toast.LENGTH_SHORT).show();
            Timber.e(e, "Error sharing image");
        }
    }
}