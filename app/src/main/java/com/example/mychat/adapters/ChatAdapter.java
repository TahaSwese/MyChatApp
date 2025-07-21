package com.example.mychat.adapters;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.example.mychat.R;
import com.example.mychat.activities.ChatActivity;
import com.example.mychat.views.VideoPlayerActivity;
import com.example.mychat.models.ChatMessage;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ChatAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private final List<ChatMessage> messages;
    private String myServerId;

    private static final int VIEW_TYPE_TEXT_SENT = 1;
    private static final int VIEW_TYPE_TEXT_RECEIVED = 2;
    private static final int VIEW_TYPE_MEDIA_SENT = 3;
    private static final int VIEW_TYPE_MEDIA_RECEIVED = 4;
    private static final int VIEW_TYPE_SYSTEM = 5;

    public ChatAdapter(List<ChatMessage> messages, String myServerId) {
        this.messages = messages;
        this.myServerId = myServerId;
    }

    public void setMyServerId(String newId) {
        this.myServerId = newId;
    }

    @Override
    public int getItemViewType(int position) {
        ChatMessage message = messages.get(position);

        // The robust isMine() check using the stable server ID
        boolean isMine = myServerId != null && myServerId.equals(message.getSenderId());

        switch (message.getType()) {
            case TEXT:
                return isMine ? VIEW_TYPE_TEXT_SENT : VIEW_TYPE_TEXT_RECEIVED;
            case IMAGE:
            case VIDEO:
            case VIDEO_SENDING:
                return isMine ? VIEW_TYPE_MEDIA_SENT : VIEW_TYPE_MEDIA_RECEIVED;
            case SYSTEM_INFO:
            default:
                return VIEW_TYPE_SYSTEM;
        }
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        View view;
        switch (viewType) {
            case VIEW_TYPE_TEXT_SENT:
                view = inflater.inflate(R.layout.item_message_sent, parent, false);
                return new TextMessageViewHolder(view);
            case VIEW_TYPE_TEXT_RECEIVED:
                view = inflater.inflate(R.layout.item_message_received, parent, false);
                return new TextMessageViewHolder(view);
            case VIEW_TYPE_MEDIA_SENT:
            case VIEW_TYPE_MEDIA_RECEIVED:
                view = inflater.inflate(viewType == VIEW_TYPE_MEDIA_SENT ? R.layout.item_message_sent : R.layout.item_message_received, parent, false);
                LinearLayout root = view.findViewById(R.id.message_root);
                View mediaView = inflater.inflate(R.layout.item_media_message, root, false);
                root.removeView(root.findViewById(R.id.message_content));
                root.addView(mediaView, 1);
                return new MediaMessageViewHolder(view);
            case VIEW_TYPE_SYSTEM:
            default:
                view = inflater.inflate(R.layout.item_system_info, parent, false);
                return new SystemMessageViewHolder(view);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ChatMessage message = messages.get(position);
        switch (holder.getItemViewType()) {
            case VIEW_TYPE_TEXT_SENT:
            case VIEW_TYPE_TEXT_RECEIVED:
                ((TextMessageViewHolder) holder).bind(message);
                break;
            case VIEW_TYPE_MEDIA_SENT:
            case VIEW_TYPE_MEDIA_RECEIVED:
                ((MediaMessageViewHolder) holder).bind(message, holder.itemView.getContext());
                break;
            case VIEW_TYPE_SYSTEM:
                ((SystemMessageViewHolder) holder).bind(message);
                break;
        }
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    static class TextMessageViewHolder extends RecyclerView.ViewHolder {
        TextView sender, content, timestamp;
        TextMessageViewHolder(View itemView) {
            super(itemView);
            sender = itemView.findViewById(R.id.message_sender);
            content = itemView.findViewById(R.id.message_content);
            timestamp = itemView.findViewById(R.id.message_timestamp);
        }
        void bind(ChatMessage message) {
            sender.setText(message.getSender());
            content.setText(message.getContent());
            timestamp.setText(formatTime(message.getTimestamp()));
        }
    }

    static class MediaMessageViewHolder extends RecyclerView.ViewHolder {
        TextView sender, timestamp;
        ImageView thumbnail, playIcon;
        FrameLayout progressOverlay;
        ProgressBar progressBar;
        TextView progressText;

        MediaMessageViewHolder(View itemView) {
            super(itemView);
            sender = itemView.findViewById(R.id.message_sender);
            timestamp = itemView.findViewById(R.id.message_timestamp);
            thumbnail = itemView.findViewById(R.id.media_thumbnail);
            playIcon = itemView.findViewById(R.id.play_icon);
            progressOverlay = itemView.findViewById(R.id.progress_overlay);
            progressBar = itemView.findViewById(R.id.media_progress_bar);
            progressText = itemView.findViewById(R.id.progress_text);
        }

        void bind(ChatMessage message, Context context) {
            sender.setText(message.getSender());
            timestamp.setText(formatTime(message.getTimestamp()));
            Uri mediaUri = Uri.parse(message.getMediaPath());

            Glide.with(context).load(mediaUri).centerCrop().into(thumbnail);

            if (message.getType() == ChatMessage.MessageType.VIDEO || message.getType() == ChatMessage.MessageType.VIDEO_SENDING) {
                playIcon.setVisibility(View.VISIBLE);
                thumbnail.setOnClickListener(v -> {
                    Intent intent = new Intent(context, VideoPlayerActivity.class);
                    intent.putExtra(VideoPlayerActivity.EXTRA_VIDEO_URI, message.getMediaPath());
                    context.startActivity(intent);
                });
            } else { // Image
                playIcon.setVisibility(View.GONE);
                thumbnail.setOnClickListener(v -> {
                    if (context instanceof ChatActivity) {
                        ((ChatActivity) context).showImageDialog(mediaUri);
                    }
                });
            }

            if (message.getType() == ChatMessage.MessageType.VIDEO_SENDING) {
                progressOverlay.setVisibility(View.VISIBLE);
                progressBar.setIndeterminate(false);
                progressBar.setProgress(message.getProgress());
                progressText.setText(message.getProgress() + "%");
            } else if (message.getType() == ChatMessage.MessageType.IMAGE && message.getProgress() == -1) {
                progressOverlay.setVisibility(View.VISIBLE);
                progressBar.setIndeterminate(true);
                progressText.setText("");
            } else {
                progressOverlay.setVisibility(View.GONE);
            }
        }
    }

    static class SystemMessageViewHolder extends RecyclerView.ViewHolder {
        TextView messageText;
        SystemMessageViewHolder(View itemView) {
            super(itemView);
            messageText = itemView.findViewById(R.id.system_message_text);
        }
        void bind(ChatMessage message) {
            messageText.setText(message.getContent());
        }
    }

    private static String formatTime(long timestamp) {
        return new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date(timestamp));
    }
}