package com.example.mychat.views;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;
import android.view.Gravity;
import androidx.appcompat.app.AppCompatActivity;
import com.example.mychat.R;
import com.example.mychat.activities.ChatActivity;


public class NicknameActivity extends AppCompatActivity {

    EditText nicknameInput;
    Button saveNicknameBtn;
    private boolean isChangingNickname = false;

    // Utility method to show Toast at the top
    private void showTopToast(String message) {
        Toast toast = Toast.makeText(this, message, Toast.LENGTH_SHORT);
        toast.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 100);
        toast.show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_nickname);

        nicknameInput = findViewById(R.id.nicknameInput);
        saveNicknameBtn = findViewById(R.id.saveNicknameBtn);

        SharedPreferences prefs = getSharedPreferences("ChatPrefs", MODE_PRIVATE);
        String currentNickname = prefs.getString("nickname", "");
        nicknameInput.setText(currentNickname);

        // Check if this is called from settings (nickname change) or initial setup
        isChangingNickname = !currentNickname.isEmpty();

        saveNicknameBtn.setOnClickListener(v -> {
            String newNickname = nicknameInput.getText().toString().trim();

            if (newNickname.isEmpty()) {
                showTopToast("Please enter a nickname");
                return;
            }

            if (newNickname.length() > 20) {
                showTopToast("Nickname too long (max 20 characters)");
                return;
            }

            SharedPreferences.Editor editor = prefs.edit();
            editor.putString("nickname", newNickname);
            editor.apply();

            showTopToast("Nickname saved!");

            if (isChangingNickname) {
                // Return result to ChatActivity
                setResult(RESULT_OK);
                finish();
            } else {
                // First time setup - go to ChatActivity
                Intent intent = new Intent(NicknameActivity.this, ChatActivity.class);
                startActivity(intent);
                finish();
            }
        });
    }
}