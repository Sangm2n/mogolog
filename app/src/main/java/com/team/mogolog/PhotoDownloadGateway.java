package com.team.mogolog;

import com.google.android.gms.tasks.Task;
import com.team.mogolog.model.Note;

interface PhotoDownloadGateway {
    long MAX_BYTES = 10L * 1024 * 1024;
    String currentUid();
    Task<RemotePhotoReference> read(Note note);
    Task<byte[]> download(Note note, RemotePhotoReference reference);
    default void watchOwner(Runnable changed) {}
    default void close() {}
}
