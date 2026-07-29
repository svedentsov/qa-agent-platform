package com.svedentsov.qa.pushquality.application;

public final class PushExportSnapshotChangedException
        extends RuntimeException {

    public PushExportSnapshotChangedException() {
        super("Push Quality export snapshot changed during capture");
    }
}
