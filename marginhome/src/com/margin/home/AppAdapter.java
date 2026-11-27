package com.margin.home;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

public class AppAdapter extends BaseAdapter {

    private final Context ctx;
    private final LayoutInflater inflater;
    private final ArrayList<AppInfo> all = new ArrayList<>();
    private final ArrayList<AppInfo> shown = new ArrayList<>();
    private String query = "";

    public AppAdapter(Context ctx) {
        this.ctx = ctx;
        this.inflater = LayoutInflater.from(ctx);
    }

    public void setData(List<AppInfo> data) {
        all.clear();
        all.addAll(data);
        applyFilter();
    }

    public void setQuery(String q) {
        query = q == null ? "" : q.trim().toLowerCase();
        applyFilter();
    }

    private void applyFilter() {
        shown.clear();
        if (query.isEmpty()) {
            shown.addAll(all);
        } else {
            for (AppInfo a : all) {
                if (a.label.toLowerCase().contains(query) || a.packageName.contains(query)) {
                    shown.add(a);
                }
            }
        }
        notifyDataSetChanged();
    }

    @Override public int getCount() { return shown.size(); }
    @Override public Object getItem(int i) { return shown.get(i); }
    @Override public long getItemId(int i) { return shown.get(i).packageName.hashCode(); }

    @Override
    public View getView(int pos, View convert, ViewGroup parent) {
        View v = convert != null ? convert : inflater.inflate(R.layout.app_card, parent, false);
        AppInfo info = shown.get(pos);
        ImageView icon = (ImageView) v.findViewById(R.id.icon);
        TextView label = (TextView) v.findViewById(R.id.label);
        if (info.icon != null) icon.setImageDrawable(info.icon);
        label.setText(info.label);
        // 列表项是复用/后续 inflate 的，不经过 MainActivity 的夜间遍历，这里显式取当前语义色
        boolean night = Colors.isNight();
        v.setBackgroundResource(night ? R.drawable.card_dark : R.drawable.card_light);
        label.setTextColor(Colors.primary());
        return v;
    }
}
