package com.example.mychat.services;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import com.example.mychat.R;
import com.example.mychat.activities.ChatActivity;
import com.example.mychat.managers.ConnectionManager;
import timber.log.Timber;

public class ConnectionService extends Service {
    private static final String CHANNEL_ID = "ConnectionServiceChannel";
    private static final int NOTIFICATION_ID = 1;

    private final IBinder binder = new LocalBinder();
    private ConnectionManager connectionManager;

    public class LocalBinder extends Binder {
        public ConnectionService getService() {
            return ConnectionService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        connectionManager = ConnectionManager.getInstance();
        Timber.d("ConnectionService created.");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createNotificationChannel();

        Intent notificationIntent = new Intent(this, ChatActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this,
                0, notificationIntent, PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("MyChat Active")
                .setContentText("Connected to chat server.")
                .setSmallIcon(R.drawable.ic_chat_notification) // You'll need a small notification icon
                .setContentIntent(pendingIntent)
                .build();

        startForeground(NOTIFICATION_ID, notification);

        // Your connection logic can start here or when binded
        Timber.d("ConnectionService started in foreground.");

        return START_NOT_STICKY; // Or START_STICKY depending on desired behavior
    }

    // Public methods for the Activity to call
    public void connect(String ip, int port, String nickname) {
        connectionManager.connect(ip, port, nickname);
    }

    public void disconnect() {
        connectionManager.disconnect();
        stopForeground(true);
        stopSelf();
    }

    public void sendMessage(String message) {
        if(connectionManager != null && connectionManager.isConnected()) {
            connectionManager.sendMessage(message);
        }
    }

    public void changeNickname(String newNickname) {
        Timber.d("6. ConnectionService: changeNickname() called with new name: '%s'", newNickname);
        if(connectionManager != null && connectionManager.isConnected()) {
            Timber.d("7. ConnectionService: Manager exists and is connected. Passing call to ConnectionManager.");
            connectionManager.changeNickname(newNickname);
        } else {
            Timber.e("8. ConnectionService: SKIPPING NICKNAME CHANGE. connectionManager is null or not connected.");
        }
    }

    public boolean isConnected() {
        return connectionManager != null && connectionManager.isConnected();
    }

    public void setMessageListener(ConnectionManager.MessageListener listener) {
        if(connectionManager != null) {
            connectionManager.setMessageListener(listener);
        }
    }

    public String getMyServerId() {
        return connectionManager.getMyServerId();
    }

    public String getCurrentNickname() {
        if (connectionManager != null) {
            return connectionManager.getCurrentNickname();
        }
        return "Unknown"; // Return a safe default if not connected
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        // Make sure to disconnect if the service is destroyed
        if (connectionManager != null && connectionManager.isConnected()) {
            connectionManager.disconnect();
        }
        Timber.d("ConnectionService destroyed.");
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel serviceChannel = new NotificationChannel(
                    CHANNEL_ID,
                    "Connection Service Channel",
                    NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(serviceChannel);
        }
    }
}