package com.team.mogolog;

import com.google.android.gms.tasks.Task;
import com.team.mogolog.model.Note;

import java.io.File;

interface PhotoUploadGateway {
    String currentUid();
    Task<String> upload(Note note, File jpeg, String path, Progress progress);
    Task<Void> savePhoto(Note note, String path, String url);
    void cancel();
    default void watchOwner(Runnable changed) {}
    default void close() { cancel(); }

    interface Progress { void changed(int percent); }
}
