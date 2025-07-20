package com.example.mychat.theme;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.GridView;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import com.example.mychat.R;

import java.util.ArrayList;
import java.util.List;

public class ThemeSelectorActivity extends AppCompatActivity {
    public static final String PREFS_NAME = "ChatBackgroundPrefs";
    public static final String KEY_BACKGROUND = "chat_background";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_theme_selector);

        GridView gridView = findViewById(R.id.gridViewBackgrounds);
        List<BackgroundOption> options = new ArrayList<>();
        options.add(new BackgroundOption(R.color.white, "White", true));
        options.add(new BackgroundOption(R.color.call_background, "Dark Blue", true));
        options.add(new BackgroundOption(R.drawable.ic_background1, "Background 1", false));
        options.add(new BackgroundOption(R.drawable.ic_background2, "Background 2", false));

        // Add more backgrounds here as needed

        ThemeGridAdapter adapter = new ThemeGridAdapter(this, options);
        gridView.setAdapter(adapter);

        gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                BackgroundOption selected = options.get(position);
                SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                SharedPreferences.Editor editor = prefs.edit();
                editor.putInt(KEY_BACKGROUND, selected.getResId());
                editor.putBoolean(KEY_BACKGROUND + "_isColor", selected.isColor());
                editor.apply();
                setResult(RESULT_OK);
                finish();
            }
        });
    }

    public static class BackgroundOption {
        private final int resId;
        private final String name;
        private final boolean isColor;
        public BackgroundOption(int resId, String name, boolean isColor) {
            this.resId = resId;
            this.name = name;
            this.isColor = isColor;
        }
        public int getResId() { return resId; }
        public String getName() { return name; }
        public boolean isColor() { return isColor; }
    }
}
