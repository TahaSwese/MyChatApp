package com.example.mychat.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ImageSpan;
import android.util.AttributeSet;
import android.util.Base64;
import android.util.Log;
import androidx.appcompat.widget.AppCompatTextView;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ImageAwareTextView extends AppCompatTextView {
    private static final String IMAGE_PATTERN = "\\[IMAGE:(.*?)\\]";
    private static final Pattern pattern = Pattern.compile(IMAGE_PATTERN);
    private static final int MAX_IMAGE_WIDTH = 100;
    private static final int MAX_IMAGE_HEIGHT = 100;

    public ImageAwareTextView(Context context) {
        super(context);
        init();
    }

    public ImageAwareTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public ImageAwareTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        // Enable link movement for clickable spans
        setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        if (text == null) {
            super.setText("", type);
            return;
        }

        if (text instanceof Spannable) {
            super.setText(text, type);
            return;
        }

        SpannableString spannable = new SpannableString(text);
        Matcher matcher = pattern.matcher(text);

        while (matcher.find()) {
            String base64 = matcher.group(1);
            Bitmap bitmap = decodeBase64(base64);

            if (bitmap != null) {
                // Scale bitmap to reasonable size
                Bitmap scaledBitmap = scaleBitmap(bitmap);
                Drawable drawable = new BitmapDrawable(getResources(), scaledBitmap);
                drawable.setBounds(0, 0, scaledBitmap.getWidth(), scaledBitmap.getHeight());
                ImageSpan span = new ImageSpan(drawable, ImageSpan.ALIGN_BOTTOM);
                spannable.setSpan(span, matcher.start(), matcher.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }

        super.setText(spannable, BufferType.SPANNABLE);
    }

    private Bitmap scaleBitmap(Bitmap original) {
        int width = original.getWidth();
        int height = original.getHeight();

        if (width <= MAX_IMAGE_WIDTH && height <= MAX_IMAGE_HEIGHT) {
            return original;
        }

        float ratio = Math.min((float) MAX_IMAGE_WIDTH / width, (float) MAX_IMAGE_HEIGHT / height);
        int newWidth = Math.round(width * ratio);
        int newHeight = Math.round(height * ratio);

        return Bitmap.createScaledBitmap(original, newWidth, newHeight, true);
    }

    private Bitmap decodeBase64(String base64) {
        try {
            byte[] decodedBytes = Base64.decode(base64, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.length);
        } catch (Exception e) {
            Log.e("ImageDecode", "Error decoding image: " + e.getMessage());
            return null;
        }
    }
}