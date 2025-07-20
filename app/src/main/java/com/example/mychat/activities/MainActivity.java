package com.example.mychat.activities;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import com.example.mychat.R;
import com.example.mychat.views.NicknameActivity;

public class MainActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        SharedPreferences prefs = getSharedPreferences("ChatPrefs", MODE_PRIVATE);
        String nickname = prefs.getString("nickname", "");

        if (!nickname.isEmpty()) {
            startActivity(new Intent(this, ChatActivity.class));
        } else {
            startActivity(new Intent(this, NicknameActivity.class));
        }
        finish();
    }
}