package com.example.mychat.activities;

import android.os.Bundle;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.mychat.R;
import com.example.mychat.adapters.UserAdapter;
import com.example.mychat.managers.ConnectionManager;
import com.zegocloud.uikit.plugin.common.PluginCallbackListener;
import com.zegocloud.uikit.prebuilt.call.invite.ZegoUIKitPrebuiltCallInvitationService;
import com.zegocloud.uikit.service.defines.ZegoUIKitUser;
import com.zegocloud.uikit.plugin.invitation.ZegoInvitationType;
import java.util.Collections;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;

import timber.log.Timber;


public class UserSelectionActivity extends AppCompatActivity {

    private boolean isVideoCall;
    private UserAdapter userAdapter;
    private ConnectionManager connectionManager;
    private String myUserID;
    private static final String TAG = "UserFilterDebug";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_user_selection);

        isVideoCall = getIntent().getBooleanExtra("isVideo", false);
        myUserID = getIntent().getStringExtra("myUserID");
        Timber.tag(TAG).d("My own User ID received is: '" + myUserID + "'");

        connectionManager = ConnectionManager.getInstance();
        setupRecyclerView();

        connectionManager.setUserListListener(new ConnectionManager.UserListListener() {
            @Override
            public void onUserListReceived(List<UserAdapter.User> usersFromServer) {

                Timber.tag(TAG).d("--- Received list from server. Now filtering... ---");

                List<UserAdapter.User> filteredList = new ArrayList<>();
                for (UserAdapter.User user : usersFromServer) {
                    // --- DIAGNOSTIC STEP 3: Log every user from the server ---
                    Timber.tag(TAG).d("Checking user from server: ID='" + user.userId + "', Nickname='" + user.nickname + "'");

                    // The actual comparison logic
                    boolean isMe = user.userId != null && user.userId.equals(myUserID);
                    if (!isMe) {
                        filteredList.add(user);
                    } else {
                        // We found ourselves! Let's log it.
                        Timber.tag(TAG).d("FILTERED OUT this user because they are me.");
                    }
                }

                Timber.tag(TAG).d("--- Filtering complete. ---");
                // --- END OF FIX ---

                runOnUiThread(() -> userAdapter.setUserList(filteredList));
            }
            @Override
            public void onUserStatusChanged(String userId, String status) {
                runOnUiThread(() -> userAdapter.updateUserStatus(userId, status));
            }
        });

        connectionManager.sendMessage("/listusers");
    }

    private void setupRecyclerView() {
        RecyclerView recyclerView = findViewById(R.id.user_recycler_view);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        userAdapter = new UserAdapter(user -> {
            if ("busy".equals(user.status)) {
                Toast.makeText(this, user.nickname + " is currently in a call.", Toast.LENGTH_SHORT).show();
                return;
            }
            List<ZegoUIKitUser> invitees = Collections.singletonList(new ZegoUIKitUser(user.userId, user.nickname));

            ZegoInvitationType callType = isVideoCall ?
                    ZegoInvitationType.VIDEO_CALL : ZegoInvitationType.VOICE_CALL;

            ZegoUIKitPrebuiltCallInvitationService.sendInvitationWithUIChange(
                    this,
                    invitees,
                    callType,
                    // Provide the correctly implemented callback listener.
                    new PluginCallbackListener() {
                        @Override
                        public void callback(Map<String, Object> errorInfo) {
                            runOnUiThread(() -> {
                                // The REAL success condition is when the list of failed invitees is empty.
                                List<ZegoUIKitUser> failedInvitees = (List<ZegoUIKitUser>) errorInfo.get("errorInvitees");

                                if (failedInvitees == null || failedInvitees.isEmpty()) {
                                    // SUCCESS!
                                    // The Zego UI is taking over. It is now safe to close this screen.
                                    finish();
                                } else {
                                    // FAILURE! Some users could not be invited.
                                    String message = "Failed to send invitation to some users: " + errorInfo.toString();
                                    Toast.makeText(UserSelectionActivity.this, message, Toast.LENGTH_LONG).show();
                                    Timber.tag("ZegoCallFail").e("Zego Call Failed: %s", errorInfo);
                                }
                            });
                        }
                    }
            );
        });
        recyclerView.setAdapter(userAdapter);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (connectionManager != null) {
            connectionManager.setUserListListener(null);
        }
    }
}