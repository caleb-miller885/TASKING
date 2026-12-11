package com.atakmap.android.cottasking.plugin.Data;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** One spot report: a marker a platform sent, and the files (imagery) ATAK attached to it. */
public final class Spotrep {

    /** The spot report marker's uid. */
    public final String uid;
    /** The platform that sent it (the marker's {@code <link uid>}, ATAK's parent_uid). */
    public final String platformUid;
    public String title;
    public String remarks;
    /** When we first saw it, in ms. */
    public final long receivedMs;
    /** ATAK's attachments for the marker (attachments/&lt;uid&gt;/), from the data package. */
    public List<File> files = new ArrayList<>();

    public Spotrep(String uid, String platformUid, String title, String remarks, long receivedMs) {
        this.uid = uid;
        this.platformUid = platformUid;
        this.title = title;
        this.remarks = remarks;
        this.receivedMs = receivedMs;
    }
}
