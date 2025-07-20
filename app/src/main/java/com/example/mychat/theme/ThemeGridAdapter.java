package com.example.mychat.theme;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import com.example.mychat.R;

import java.util.List;

public class ThemeGridAdapter extends BaseAdapter {
    private final Context context;
    private final List<ThemeSelectorActivity.BackgroundOption> options;

    public ThemeGridAdapter(Context context, List<ThemeSelectorActivity.BackgroundOption> options) {
        this.context = context;
        this.options = options;
    }

    @Override
    public int getCount() {
        return options.size();
    }

    @Override
    public Object getItem(int position) {
        return options.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(context).inflate(R.layout.item_background_option, parent, false);
            holder = new ViewHolder();
            holder.imageView = convertView.findViewById(R.id.imageViewBackground);
            holder.textView = convertView.findViewById(R.id.textViewName);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        ThemeSelectorActivity.BackgroundOption option = options.get(position);
        if (option.isColor()) {
            holder.imageView.setImageDrawable(new ColorDrawable(context.getResources().getColor(option.getResId())));
        } else {
            holder.imageView.setImageResource(option.getResId());
        }
        holder.textView.setText(option.getName());
        return convertView;
    }

    static class ViewHolder {
        ImageView imageView;
        TextView textView;
    }
}
