package com.example.mychat.adapters;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.example.mychat.R;
import java.util.ArrayList;
import java.util.List;

public class UserAdapter extends RecyclerView.Adapter<UserAdapter.UserViewHolder> {

    private List<User> userList = new ArrayList<>();
    private OnUserClickListener listener;

    public interface OnUserClickListener {
        void onUserClick(User user);
    }
    public static class User {
        public String userId;
        public String nickname;
        public String status;

        public User(String userId, String nickname, String status) {
            this.userId = userId;
            this.nickname = nickname;
            this.status = status;
        }
    }

    public UserAdapter(OnUserClickListener listener) {
        this.listener = listener;
    }

    public void setUserList(List<User> userList) {
        this.userList = userList;
        notifyDataSetChanged();
    }
    public void updateUserStatus(String userId, String newStatus) {
        for (int i = 0; i < userList.size(); i++) {
            User user = userList.get(i);
            if (user.userId.equals(userId)) {
                user.status = newStatus;
                notifyItemChanged(i);
                return;
            }
        }
    }

    @NonNull
    @Override
    public UserViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.list_item_user, parent, false);
        return new UserViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull UserViewHolder holder, int position) {
        holder.bind(userList.get(position), listener);
    }

    @Override
    public int getItemCount() {
        return userList.size();
    }

    static class UserViewHolder extends RecyclerView.ViewHolder {
        TextView nicknameText;

        public UserViewHolder(@NonNull View itemView) {
            super(itemView);
            nicknameText = itemView.findViewById(R.id.user_nickname_text);
        }

        public void bind(final User user, final OnUserClickListener listener) {
            nicknameText.setText(user.nickname);

            // UI logic to show busy users
            if ("busy".equals(user.status)) {
                nicknameText.setTextColor(Color.GRAY);
                itemView.setEnabled(false);
            } else {
                nicknameText.setTextColor(Color.BLACK); // Or your default color
                itemView.setEnabled(true);
            }

            itemView.setOnClickListener(v -> listener.onUserClick(user));
        }
    }
}