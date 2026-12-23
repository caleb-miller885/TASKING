package com.atakmap.android.cottasking.plugin.Panes;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.atak.plugins.impl.PluginLayoutInflater;
import com.atakmap.android.cottasking.plugin.Data.TaskingDataRegistry;
import com.atakmap.android.cottasking.plugin.R;
import com.atakmap.android.cottasking.plugin.Services.TaskingServiceRegistry;
import com.atakmap.android.image.ImageGalleryReceiver;
import com.atakmap.android.ipc.AtakBroadcast;
import com.atakmap.android.maps.MapItem;
import com.atakmap.android.maps.MapTouchController;
import com.atakmap.android.maps.MapView;
import com.atakmap.android.util.AttachmentManager;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import gov.tak.api.ui.Pane;
import gov.tak.api.ui.PaneBuilder;

/**
 * The spotreps pane: every platform's spot reports, newest first. ATAK receives, stores and deletes
 * them (as markers with attachments); this only lists them. Tapping one pans the map to it, and
 * opens ATAK's attachment viewer if it has imagery.
 */
final class SpotrepsPane {

    private static final int THUMB_PX = 200;

    private final SimpleDateFormat hms = new SimpleDateFormat("HH:mm:ss", Locale.US);
    private final Pane pane;
    private final PaneTabs tabs;
    private final Context ctx;
    private final TaskingServiceRegistry services;
    private final TaskingDataRegistry data;
    private final ViewGroup list;
    private final View empty;
    /** Decoded thumbnails by file path. */
    private final Map<String, Bitmap> thumbs = new HashMap<>();
    /** What is drawn now, so an unchanged list isn't rebuilt under the user's finger. */
    private List<Spot> drawn = new ArrayList<>();

    /** What a row shows. */
    private static final class Spot {
        final String uid, title, detail, remarks;
        final List<File> files;

        Spot(String uid, String title, String detail, String remarks, List<File> files) {
            this.uid = uid;
            this.title = title;
            this.detail = detail;
            this.remarks = remarks;
            this.files = files;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Spot)) return false;
            Spot s = (Spot) o;
            return uid.equals(s.uid) && title.equals(s.title) && detail.equals(s.detail)
                    && remarks.equals(s.remarks) && files.equals(s.files);
        }

        @Override
        public int hashCode() {
            return uid.hashCode();
        }
    }

    SpotrepsPane(Context pluginContext, TaskingServiceRegistry services, TaskingDataRegistry data,
            TaskingPaneRegistry registry) {
        this.ctx = pluginContext;
        this.services = services;
        this.data = data;

        View root = PluginLayoutInflater.inflate(ctx, R.layout.spotreps_pane, null);
        list = root.findViewById(R.id.spotreps);
        empty = root.findViewById(R.id.tv_no_spotreps);
        tabs = new PaneTabs(root, registry, true);

        pane = new PaneBuilder(root)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.4D)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.6D)
                .setMetaValue(Pane.RETAIN, true)   // stays open under another pane
                .build();
    }

    Pane getPane() {
        return pane;
    }

    /** Redraws everything. */
    void refresh() {
        List<Spot> spots = new ArrayList<>();
        for (MapItem m : services.spotreps()) spots.add(spot(m));   // newest first
        tabs.showCounts(data.all().size(), spots.size());
        if (spots.equals(drawn)) return;
        drawn = spots;
        list.removeAllViews();
        for (Spot s : spots) list.addView(row(s));
        empty.setVisibility(spots.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private Spot spot(MapItem m) {
        String title = m.getTitle();
        List<File> files = AttachmentManager.getAttachments(m.getUID());
        String from = data.get(m.getMetaString("parent_uid", "")).callsign;
        return new Spot(m.getUID(),
                title == null || title.isEmpty() ? "Spot report" : title,
                from + "  ·  " + hms.format(new Date(m.getMetaLong("lastUpdateTime", 0)))
                        + (files.size() > 1 ? "  ·  " + files.size() + " files" : ""),
                m.getMetaString("remarks", ""), files);
    }

    private View row(Spot s) {
        View v = PluginLayoutInflater.inflate(ctx, R.layout.row_spotrep, null);
        ((TextView) v.findViewById(R.id.row_title)).setText(s.title);
        ((TextView) v.findViewById(R.id.row_detail)).setText(s.detail);
        TextView remarks = v.findViewById(R.id.row_remarks);
        remarks.setText(s.remarks);
        remarks.setVisibility(s.remarks.isEmpty() ? View.GONE : View.VISIBLE);
        Bitmap b = thumbnail(s.files);
        ((ImageView) v.findViewById(R.id.row_image)).setImageBitmap(b);
        v.findViewById(R.id.row_no_image).setVisibility(b == null ? View.VISIBLE : View.GONE);
        v.setOnClickListener(x -> open(s));
        return v;
    }

    private void open(Spot s) {
        if (!s.files.isEmpty()) {
            AtakBroadcast.getInstance().sendBroadcast(
                    new Intent(ImageGalleryReceiver.VIEW_ATTACHMENTS)
                            .putExtra("uid", s.uid)
                            .putExtra("focusmap", true));
            return;
        }
        MapItem marker = MapView.getMapView().getMapItem(s.uid);
        if (marker != null) MapTouchController.goTo(marker, false);
    }

    /** The first file that decodes as an image, scaled down; null if none yet. */
    private Bitmap thumbnail(List<File> files) {
        for (File f : files) {
            String path = f.getAbsolutePath();
            Bitmap b = thumbs.get(path);
            if (b == null) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(path, o);
                o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / THUMB_PX);
                o.inJustDecodeBounds = false;
                b = BitmapFactory.decodeFile(path, o);
            }
            if (b == null) continue;
            thumbs.put(path, b);
            return b;
        }
        return null;
    }
}
