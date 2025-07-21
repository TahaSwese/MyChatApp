package com.example.mychat.managers;

import android.os.Handler;
import android.os.Looper;
import com.example.mychat.adapters.UserAdapter;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.List;
import timber.log.Timber;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ConnectionManager {
    private static ConnectionManager instance;
    private String myServerId = null;
    private Socket socket;
    private PrintWriter out;
    private BufferedReader in;
    private Handler handler = new Handler(Looper.getMainLooper());
    private boolean isConnected = false;
    private Thread listenThread;
    private String currentNickname;
    private ExecutorService networkExecutor = Executors.newSingleThreadExecutor();
    private ConnectionManager() {}

    public static synchronized ConnectionManager getInstance() {
        if (instance == null) {
            instance = new ConnectionManager();
        }
        return instance;
    }

    public interface MessageListener {
        void onMessageReceived(String message);
        void onDisconnected();
        void onConnected();
        void onConnectionFailed(String reason);
        void onIdAssigned(String userId); // <-- ADD THIS NEW LINE
    }
    public String getMyServerId() {
        return this.myServerId;
    }
    public interface UserListListener {
        void onUserListReceived(List<UserAdapter.User> users);
        void onUserStatusChanged(String userId, String status);
    }
    // --- END NEW ---

    private MessageListener listener;
    private UserListListener userListListener; // --- NEW ---

    public void setMessageListener(MessageListener listener) {
        this.listener = listener;
    }

    // --- NEW --- Setter for our new listener
    public void setUserListListener(UserListListener userListListener) {
        this.userListListener = userListListener;
    }
    // --- END NEW ---

    public boolean isConnected() {
        return isConnected && socket != null && socket.isConnected() && !socket.isClosed();
    }

    public void connect(String ip, int port, String nickname) {

        if (networkExecutor == null || networkExecutor.isShutdown()) {
            networkExecutor = Executors.newSingleThreadExecutor();
        }

        networkExecutor.execute(() -> {
            try {
                if (socket != null) closeResources();

                socket = new Socket();
                socket.connect(new InetSocketAddress(ip, port), 5000); // 5-second timeout
                out = new PrintWriter(socket.getOutputStream(), true);
                in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                isConnected = true;
                currentNickname = nickname;

                if (out != null) {
                    out.println("/nick " + nickname);
                }

                if (listener != null) {
                    handler.post(() -> listener.onConnected());
                }
                startListening();

            } catch (SocketTimeoutException e) {
                if (listener != null) {
                    handler.post(() -> listener.onConnectionFailed("Server not online"));
                }
            } catch (IOException e) {
                isConnected = false;
                if (listener != null) {
                    handler.post(() -> listener.onConnectionFailed(e.getMessage()));
                }
            }
        });
    }

    private void startListening() {
        // Stop any existing listener thread
        if (listenThread != null && listenThread.isAlive()) {
            listenThread.interrupt();
        }

        listenThread = new Thread(this::listenForMessages);
        listenThread.start();
    }
    private void listenForMessages() {
        try {
            StringBuilder chunkedData = new StringBuilder();
            boolean isReceivingImage = false;
            boolean isReceivingVideo = false;
            String currentVideoMessageId = "";
            String currentSender = "";

            String line;
            while (isConnected && (line = in.readLine()) != null) {
                Timber.tag("ServerMessage").d("RAW: %s", line);

                if (line.startsWith("(Your ID: ") && line.endsWith(")")) {
                    // Parse the ID from the string, e.g., "(Your ID: 1234)" -> "1234"
                    String newId = line.substring("(Your ID: ".length(), line.length() - 1);
                    this.myServerId = newId;
                    if (listener != null) {
                        handler.post(() -> listener.onIdAssigned(newId));
                    }
                    continue;
                }
                if ("/ping".equalsIgnoreCase(line)) {
                    sendMessage("/pong");
                    continue;
                }
                // --- NEW/MODIFIED CHUNKING LOGIC ---
                if (line.startsWith("/img_start ")) {
                    isReceivingImage = true;
                    chunkedData.setLength(0);
                    currentSender = line.substring(11);
                    continue;
                } else if (line.startsWith("/video_start ")) {
                    isReceivingVideo = true;
                    chunkedData.setLength(0);
                    String[] parts = line.substring(13).split(" ", 2); // id sender
                    currentVideoMessageId = parts[0];
                    currentSender = parts[1];
                    continue;
                }
                if (isReceivingImage) {
                    if (line.equals("/img_end")) {
                        isReceivingImage = false;
                        String finalMessage = "/img " + currentSender + " " + chunkedData.toString();
                        handler.post(() -> handleIncomingMessage(finalMessage));
                    } else if(line.startsWith("/img_data ")) { // Defensive check
                        chunkedData.append(line.substring(10));
                    }
                    continue;
                }
                if (isReceivingVideo) {
                    if (line.equals("/video_end")) {
                        isReceivingVideo = false;
                        // Assemble message in format: /video <sender> <id> <data>
                        String finalMessage = "/video " + currentSender + " " + currentVideoMessageId + " " + chunkedData.toString();
                        handler.post(() -> handleIncomingMessage(finalMessage));
                    } else if (line.startsWith("/video_data ")){ // Defensive check
                        chunkedData.append(line.substring(12));
                    }
                    continue;
                }
                // Handle all other non-chunked messages
                final String finalLine = line;
                handler.post(() -> handleIncomingMessage(finalLine));
            }
        } catch (IOException e) {
            Timber.tag("ListenThread").e(e, "Error reading from server, connection likely lost.");
        } finally {
            if (isConnected) {
                disconnect();
            }
        }
    }
    private void handleIncomingMessage(String message) {
        if (listener != null) {
            // Your existing logic for filtering out your own messages is fine.
            // Since we intercepted /userlist earlier, this method won't even see it.
            if (message.startsWith("/img ")) {
                String[] parts = message.split(" ", 3);
                if (parts.length >= 3) {
                    String sender = parts[1];
                    if (!sender.equals(currentNickname)) {
                        listener.onMessageReceived(message);
                    }
                }
            } else {
                if (message.contains("[" + currentNickname + "]:")) {
                    return;
                }
                listener.onMessageReceived(message);
            }
        }
    }

    public void sendMessage(String message) {
        // *** ADDED/MODIFIED *** Use executor instead of new Thread()
        networkExecutor.execute(() -> {
            if (out != null && isConnected()) {
                out.println(message);
            }
        });
    }

    public void changeNickname(String newNickname) {
        Timber.d("9. ConnectionManager: changeNickname() called with new name: '%s'", newNickname);
        Timber.d("   - Current internal nickname is: '%s'", currentNickname);
        Timber.d("   - Are the nicknames different? %s", !newNickname.equals(currentNickname));
        Timber.d("   - Is connected? %s", isConnected());

        if (isConnected() && out != null && !newNickname.equals(currentNickname)) {
            Timber.d("10. ConnectionManager: All conditions MET. Preparing to send command.");
            this.currentNickname = newNickname;


            networkExecutor.execute(() -> {
                Timber.d("11. ConnectionManager: EXECUTOR is now sending '/nick %s' to the server.", newNickname);
                out.println("/nick " + newNickname);
            });
        } else {
            Timber.e("12. ConnectionManager: SKIPPING NICKNAME CHANGE COMMAND. A condition was not met.");
        }
    }

    public String getCurrentNickname() {
        return currentNickname;
    }

    public void disconnect() {
        if (networkExecutor == null || networkExecutor.isShutdown() || !isConnected) return;

        networkExecutor.execute(() -> {
            if (!isConnected) return; // Prevent multiple calls
            isConnected = false;
            closeResources();
            if (listener != null) {
                handler.post(() -> listener.onDisconnected());
            }
        });
    }

    private void closeResources() {
        // *** ADDED/MODIFIED *** Stop the new Executor
        if (networkExecutor != null) {
            networkExecutor.shutdown(); // This will try to finish queued tasks
        }

        try {
            if (listenThread != null) {
                listenThread.interrupt();
            }
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
            if (out != null) out.close();
            if (in != null) in.close();

            // *** MODIFIED FOR ROBUSTNESS ***
            // Now we shut down the executor cleanly after its task is done.
            if (networkExecutor != null && !networkExecutor.isShutdown()) {
                networkExecutor.shutdown();
            }
        } catch (IOException e) {
            Timber.tag("Cleanup").e(e, "Error during resource cleanup");
        } finally {
            socket = null;
            out = null;
            in = null;
            listenThread = null;
        }
    }
}