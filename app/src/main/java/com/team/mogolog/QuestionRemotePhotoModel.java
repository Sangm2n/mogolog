package com.team.mogolog;

import android.app.Application;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.team.mogolog.model.Note;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 화면 회전 중 조회를 유지하며 계정 변경·재시도 이전 요청의 늦은 응답은 버린다. */
public final class QuestionRemotePhotoModel extends AndroidViewModel {
    private final PhotoDownloadGateway gateway;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private Note note;
    private HomeDataModel home;
    private RemotePhotoCache cache;
    private Bitmap photo;
    private boolean busy;
    private int message;
    private int version;
    private boolean cleared;

    public QuestionRemotePhotoModel(@NonNull Application application) {
        this(application, new FirebasePhotoDownloadGateway());
    }

    QuestionRemotePhotoModel(Application application, PhotoDownloadGateway gateway) {
        super(application); this.gateway = gateway;
    }

    void initialize(String owner, String exam, String subject, int number, HomeDataModel home) {
        if (note != null) return;
        this.home = home;
        note = new Note();
        note.setUid(owner); note.setExamId(exam); note.setSubject(subject); note.setQuestionNumber(number);
        cache = new RemotePhotoCache(getApplication(), note);
        gateway.watchOwner(() -> main.post(() -> {
            if (!cleared && !currentOwner()) invalidate();
        }));
        load(false);
    }

    LiveData<State> state() { return state; }
    void retry() { load(true); }

    private boolean currentOwner() {
        return note.getUid() != null && note.getUid().equals(gateway.currentUid())
                && (home == null || (!home.isDemo() && note.getUid().equals(home.owner())));
    }

    private void load(boolean force) {
        if (cleared) return;
        if (!currentOwner()) { invalidate(); return; }
        int request = ++version;
        busy = true;
        message = R.string.question_photo_remote_loading;
        publish();
        try {
            gateway.read(note).addOnCompleteListener(task -> {
                if (!active(request)) return;
                if (!task.isSuccessful()) { fail(request); return; }
                RemotePhotoReference reference = task.getResult();
                if (reference == null) {
                    photo = null; busy = false; message = 0; publish(); return;
                }
                try { reference.validate(note); } catch (IllegalArgumentException invalid) { fail(request); return; }
                io.execute(() -> {
                    Bitmap cached = force ? null : cache.read(reference);
                    main.post(() -> {
                        if (!active(request)) return;
                        if (cached != null) finish(cached);
                        else download(request, reference);
                    });
                });
            });
        } catch (RuntimeException failure) { fail(request); }
    }

    private void download(int request, RemotePhotoReference reference) {
        if (!active(request)) return;
        try {
            gateway.download(note, reference).addOnCompleteListener(task -> {
                if (!active(request)) return;
                if (!task.isSuccessful()) { fail(request); return; }
                byte[] bytes = task.getResult();
                io.execute(() -> {
                    try {
                        Bitmap loaded = cache.save(reference, bytes);
                        main.post(() -> { if (active(request)) finish(loaded); });
                    } catch (IOException failure) { main.post(() -> fail(request)); }
                });
            });
        } catch (RuntimeException failure) { fail(request); }
    }

    private boolean active(int request) {
        if (cleared || version != request) return false;
        if (!currentOwner()) { invalidate(); return false; }
        return true;
    }

    private void finish(Bitmap loaded) {
        photo = loaded; busy = false; message = 0; publish();
    }

    private void fail(int request) {
        if (!active(request)) return;
        busy = false;
        message = R.string.question_photo_remote_failed;
        publish();
    }

    private void invalidate() {
        ++version; photo = null; busy = false;
        message = home != null && home.isDemo() ? 0 : R.string.question_photo_upload_account;
        publish();
    }

    private void publish() { state.setValue(new State(photo, busy, message)); }

    @Override protected void onCleared() {
        cleared = true; ++version; gateway.close(); io.shutdown();
    }

    static final class State {
        final Bitmap photo;
        final boolean busy;
        final int message;
        State(Bitmap photo, boolean busy, int message) {
            this.photo = photo; this.busy = busy; this.message = message;
        }
    }
}
