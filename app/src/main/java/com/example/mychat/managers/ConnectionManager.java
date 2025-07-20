package com.example.mychat.managers;

import android.os.Handler;
import android.os.Looper;
import com.example.mychat.adapters.UserAdapter;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
            String line;
            while (isConnected && (line = in.readLine()) != null) {

                // --- ADD THIS LINE FOR DEBUGGING ---
                Timber.tag("ServerMessage").d("RAW: %s", line);
                // --- END OF ADDED LINE ---

                if ("/ping".equalsIgnoreCase(line)) {
                    // The server is checking if we're alive. We must respond immediately.
                    sendMessage("/pong");
                    // We don't want to show "ping" in the chat, so we skip to the next message.
                    continue;
                }

                Pattern idPattern = Pattern.compile("\\(Your ID: (\\d+)\\)");
                Matcher idMatcher = idPattern.matcher(line);
                if (idMatcher.find()) {
                    // If we find it, store the captured number (group 1)
                    myServerId = idMatcher.group(1);
                    Timber.tag("ConnectionManager").d("SUCCESS: Captured my server ID as: " + myServerId);
                    if (listener != null) {
                        handler.post(() -> listener.onIdAssigned(myServerId));
                    }
                    continue;
                }
                if (line.startsWith("/userlist ")) {
                    if (userListListener != null) {
                        try {
                            String jsonString = line.substring("/userlist ".length());
                            JSONObject json = new JSONObject(jsonString);
                            List<UserAdapter.User> users = new ArrayList<>();

                            Iterator<String> keys = json.keys();
                            while(keys.hasNext()) {
                                String userId = keys.next();
                                JSONObject userData = json.getJSONObject(userId);
                                String nickname = userData.getString("nickname");
                                String status = userData.getString("status");
                                users.add(new UserAdapter.User(userId, nickname, status));
                            }
                            handler.post(() -> userListListener.onUserListReceived(users));

                        } catch (JSONException e) {/* ... */ }
                    }
                    continue;
                }
                else if (line.startsWith("/statusupdate ")) {
                    if (userListListener != null) {
                        String[] parts = line.split(" ");
                        if (parts.length == 3) {
                            String userId = parts[1];
                            String status = parts[2];
                            handler.post(() -> userListListener.onUserStatusChanged(userId, status));
                        }
                    }
                    continue;
                }
                // Handle image start marker (Your existing code)
                if (line.startsWith("/img_start ")) {
                    String sender = line.substring(11);
                    StringBuilder imageData = new StringBuilder();
                    // Collect image chunks
                    String chunk;
                    while ((chunk = in.readLine()) != null) {
                        if (chunk.equals("/img_end")) {
                            break;
                        }
                        imageData.append(chunk);
                    }
                    String finalMessage = "/img " + sender + " " + imageData.toString();
                    // Post to main handler
                    String finalMessageForHandler = finalMessage;
                    handler.post(() -> handleIncomingMessage(finalMessageForHandler));
                } else {
                    // Regular message (Your existing code)
                    String finalLine = line;
                    handler.post(() -> handleIncomingMessage(finalLine));
                }
            }
        } catch (IOException e) {
            Timber.tag("ListenThread").e(e, "Error reading from server, connection likely lost.");
        } finally {
            if (isConnected) { // Prevent calling disconnect twice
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
        if (isConnected() && out != null && !newNickname.equals(currentNickname)) {
            currentNickname = newNickname;
            new Thread(() -> {
                out.println("/nick " + newNickname);
            }).start();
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