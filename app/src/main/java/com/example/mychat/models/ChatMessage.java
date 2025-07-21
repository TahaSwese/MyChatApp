package com.example.mychat.models;

import android.net.Uri;

public class ChatMessage {

    public enum MessageType {
        TEXT,
        IMAGE,
        VIDEO_SENDING,
        VIDEO,
        SYSTEM_INFO
    }

    private final String messageId;
    private String content; // Content for text messages
    private final long timestamp;
    private String sender; // The DISPLAY name of the sender (can change)
    private final String senderId; // The STABLE, unique ID of the sender
    private MessageType type;
    private String mediaPath; // URI/Path for media files
    private int progress;

    // Main constructor
    public ChatMessage(String messageId, String content, long timestamp, String sender, String senderId, MessageType type) {
        this.messageId = messageId;
        this.content = content;
        this.timestamp = timestamp;
        this.sender = sender;
        this.senderId = senderId;
        this.type = type;
    }

    // Convenience constructor for media
    public ChatMessage(String messageId, long timestamp, String sender, String senderId, MessageType type, String mediaPath) {
        this(messageId, "", timestamp, sender, senderId, type); // Reuse main constructor
        this.mediaPath = mediaPath;
    }

    // Getters
    public String getMessageId() { return messageId; }
    public String getContent() { return content; }
    public long getTimestamp() { return timestamp; }
    public String getSender() { return sender; }
    public String getSenderId() { return senderId; }
    public MessageType getType() { return type; }
    public String getMediaPath() { return mediaPath; }
    public int getProgress() { return progress; }

    // Setters
    public void setSender(String sender) { this.sender = sender; } // To update name after a /nickchange
    public void setType(MessageType type) { this.type = type; }
    public void setProgress(int progress) { this.progress = progress; }
    public void setMediaPath(String mediaPath) { this.mediaPath = mediaPath; }
}