package com.atakmap.android.cottasking.plugin.Panes;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.atakmap.android.cottasking.plugin.Data.Platform;
import com.atakmap.android.cottasking.plugin.Data.Spotrep;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.image.ImageGalleryReceiver;
import com.atakmap.android.ipc.AtakBroadcast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Spotreps tab: every spot report, grouped by the platform that sent it, newest first.
 * Each row has a thumbnail of its first image; tapping it opens ATAK's own attachment viewer
 * for the marker and pans the map to it.
 */
final class SpotrepsTab {

    private static final SimpleDateFormat HMS = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private static final int THUMB_PX = 160;

    private final Context ctx;
    private final TaskingDataRegistry data;
    private final LinearLayout list;
    private final TextView empty;
    /** Decoded thumbnails by file path, so a redraw doesn't decode again. */
    private final Map<String, Bitmap> thumbs = new HashMap<>();

    SpotrepsTab(Context ctx, TaskingDataRegistry data, LinearLayout list, TextView empty) {
        this.ctx = ctx;
        this.data = data;
        this.list = list;
        this.empty = empty;
    }

    /** Redraws from the registry. Main thread. */
    void refresh() {
        List<Spotrep> all = data.spotreps();
        Map<String, List<Spotrep>> byPlatform = new LinkedHashMap<>();
        for (Spotrep s : all) {
            List<Spotrep> l = byPlatform.get(s.platformUid);
            if (l == null) byPlatform.put(s.platformUid, l = new ArrayList<>());
            l.add(s);
        }
        list.removeAllViews();
        for (Map.Entry<String, List<Spotrep>> e : byPlatform.entrySet()) {
            Platform p = data.get(e.getKey());
            TextView head = new TextView(ctx);
            head.setText((p == null ? e.getKey() : p.callsign) + "  (" + e.getValue().size() + ")");
            head.setTextColor(Color.WHITE);
            head.setTextSize(15);
            head.setPadding(0, 14, 0, 4);
            list.addView(head);
            for (Spotrep s : e.getValue()) list.addView(row(s));
        }
        empty.setVisibility(all.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private View row(Spotrep s) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 6, 0, 6);

        ImageView thumb = new ImageView(ctx);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(0xFF2A3440);
        Bitmap b = thumbnail(s);
        if (b != null) thumb.setImageBitmap(b);
        row.addView(thumb, new LinearLayout.LayoutParams(THUMB_PX, THUMB_PX));

        TextView text = new TextView(ctx);
        String files = s.files.isEmpty() ? "imagery pending" : s.files.size() + " file(s)";
        text.setText(s.title + "\n" + HMS.format(new Date(s.receivedMs)) + "  ·  " + files
                + (s.remarks.isEmpty() ? "" : "\n" + s.remarks));
        text.setTextColor(Color.WHITE);
        text.setPadding(14, 0, 0, 0);
        row.addView(text, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(v -> AtakBroadcast.getInstance().sendBroadcast(
                new Intent(ImageGalleryReceiver.VIEW_ATTACHMENTS)
                        .putExtra("uid", s.uid)
                        .putExtra("focusmap", true)));
        return row;
    }

    /** The first attachment that decodes as an image, scaled down; null if none yet. */
    private Bitmap thumbnail(Spotrep s) {
        for (File f : s.files) {
            String path = f.getAbsolutePath();
            if (thumbs.containsKey(path)) return thumbs.get(path);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            if (o.outWidth <= 0) continue;   // not an image
            o.inJustDecodeBounds = false;
            o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / THUMB_PX);
            Bitmap b = BitmapFactory.decodeFile(path, o);
            thumbs.put(path, b);
            if (b != null) return b;
        }
        return null;
    }
}
