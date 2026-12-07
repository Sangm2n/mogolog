package com.team.mogolog;

import android.app.Application;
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

/** 사진 전송과 주소 저장을 분리한다. 화면 회전 시 작업을 유지하고 재시도 기록은 기기에 남긴다. */
public final class QuestionPhotoUploadModel extends AndroidViewModel {
    enum Phase { CHECKING, READY, PREPARING, UPLOADING, SAVING, SAVED, ERROR }
    private final PhotoUploadGateway gateway;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private PhotoUploadStore store;
    private Note note;
    private HomeDataModel home;
    private PhotoUploadStore.Entry entry;
    private Phase phase = Phase.CHECKING;
    private int progress;
    private int message;
    private int version;
    private volatile boolean cleared;

    public QuestionPhotoUploadModel(@NonNull Application application) {
        this(application, new FirebasePhotoUploadGateway());
    }

    QuestionPhotoUploadModel(Application application, PhotoUploadGateway gateway) {
        super(application);
        this.gateway = gateway;
    }

    void initialize(String owner, String exam, String subject, int number, HomeDataModel home) {
        if (note != null) return;
        this.home = home;
        note = new Note();
        note.setUid(owner); note.setExamId(exam); note.setSubject(subject); note.setQuestionNumber(number);
        store = new PhotoUploadStore(getApplication(), note);
        gateway.watchOwner(() -> main.post(() -> {
            if (!cleared && !currentOwner()) {
                ++version;
                gateway.cancel();
                phase = Phase.ERROR;
                message = demo() ? R.string.question_photo_upload_demo : R.string.question_photo_upload_account;
                publish();
            }
        }));
        refresh();
    }

    LiveData<State> state() { return state; }

    void refresh() {
        if (cleared || phase == Phase.PREPARING || phase == Phase.UPLOADING || phase == Phase.SAVING) return;
        int request = ++version;
        phase = Phase.CHECKING;
        message = 0;
        publish();
        io.execute(() -> {
            PhotoUploadStore.Entry found = null;
            boolean failed = false;
            try { found = store.inspect(); } catch (IOException | IllegalArgumentException failure) { failed = true; }
            PhotoUploadStore.Entry result = found;
            boolean error = failed;
            main.post(() -> {
                if (cleared || version != request) return;
                entry = result;
                phase = error ? Phase.ERROR : entry != null && entry.saved ? Phase.SAVED : Phase.READY;
                message = error ? R.string.question_photo_upload_prepare_failed : 0;
                publish();
            });
        });
    }

    void upload() {
        State current = state.getValue();
        if (current == null || !current.canUpload) return;
        int request = ++version;
        phase = Phase.PREPARING;
        progress = 0;
        message = 0;
        publish();
        io.execute(() -> {
            try {
                PhotoUploadStore.Entry prepared = store.prepare();
                main.post(() -> {
                    if (!active(request)) return;
                    entry = prepared;
                    if (entry.url != null) saveMetadata(request, entry.url);
                    else transfer(request);
                });
            } catch (IOException | IllegalArgumentException failure) {
                main.post(() -> fail(request, R.string.question_photo_upload_prepare_failed));
            }
        });
    }

    private void transfer(int request) {
        if (!active(request)) return;
        phase = Phase.UPLOADING;
        publish();
        try {
            gateway.upload(note, entry.jpeg, entry.path, percent -> main.post(() -> {
                if (!active(request) || phase != Phase.UPLOADING) return;
                progress = Math.max(progress, Math.min(99, Math.max(0, percent)));
                publish();
            })).addOnCompleteListener(task -> {
                if (!active(request)) return;
                if (!task.isSuccessful()) { fail(request, R.string.question_photo_upload_failed); return; }
                String url = task.getResult();
                PhotoUploadStore.Entry uploaded = entry;
                phase = Phase.SAVING;
                progress = 100;
                publish();
                io.execute(() -> {
                    try {
                        store.rememberUrl(uploaded, url);
                        main.post(() -> saveMetadata(request, url));
                    } catch (IOException failure) {
                        main.post(() -> fail(request, R.string.question_photo_upload_save_failed));
                    }
                });
            });
        } catch (RuntimeException failure) {
            fail(request, R.string.question_photo_upload_failed);
        }
    }

    private void saveMetadata(int request, String url) {
        if (!active(request)) return;
        PhotoUploadStore.Entry attempted = entry;
        phase = Phase.SAVING;
        publish();
        try {
            gateway.savePhoto(note, attempted.path, url).addOnCompleteListener(task -> {
                if (!active(request)) return;
                if (!task.isSuccessful()) { fail(request, R.string.question_photo_upload_save_failed); return; }
                io.execute(() -> {
                    try {
                        store.confirm(attempted);
                        main.post(() -> {
                            if (!active(request)) return;
                            entry = new PhotoUploadStore.Entry(attempted.hash, attempted.path, attempted.jpeg, url, true);
                            phase = Phase.SAVED;
                            message = 0;
                            publish();
                            if (home != null) home.reload();
                        });
                    } catch (IOException failure) {
                        main.post(() -> fail(request, R.string.question_photo_upload_save_failed));
                    }
                });
            });
        } catch (RuntimeException failure) {
            fail(request, R.string.question_photo_upload_save_failed);
        }
    }

    private boolean active(int request) {
        if (cleared || version != request) return false;
        if (!currentOwner()) {
            fail(request, R.string.question_photo_upload_account);
            gateway.cancel();
            ++version;
            return false;
        }
        return true;
    }

    private boolean demo() { return home != null && home.isDemo(); }

    private boolean currentOwner() {
        return !demo() && note.getUid() != null && note.getUid().equals(gateway.currentUid())
                && (home == null || note.getUid().equals(home.owner()));
    }

    private void fail(int request, int error) {
        if (cleared || version != request) return;
        phase = Phase.ERROR;
        message = error;
        publish();
    }

    private void publish() {
        boolean busy = phase == Phase.CHECKING || phase == Phase.PREPARING
                || phase == Phase.UPLOADING || phase == Phase.SAVING;
        int status = message;
        if (status == 0 && demo()) status = R.string.question_photo_upload_demo;
        if (status == 0) {
            switch (phase) {
                case PREPARING: status = R.string.question_photo_upload_preparing; break;
                case UPLOADING: status = R.string.question_photo_upload_progress; break;
                case SAVING: status = R.string.question_photo_upload_saving; break;
                case SAVED: status = R.string.question_photo_upload_saved; break;
                default: break;
            }
        }
        state.setValue(new State(phase, busy, progress, status, entry != null,
                (entry != null || phase == Phase.ERROR) && !busy && phase != Phase.SAVED && currentOwner(),
                entry == null ? null : entry.path, entry == null ? null : entry.url));
    }

    @Override protected void onCleared() {
        cleared = true;
        ++version;
        gateway.close();
        io.shutdown();
    }

    static final class State {
        final Phase phase;
        final boolean busy;
        final int progress;
        final int message;
        final boolean hasPhoto;
        final boolean canUpload;
        final String storagePath;
        final String url;

        State(Phase phase, boolean busy, int progress, int message, boolean hasPhoto,
              boolean canUpload, String storagePath, String url) {
            this.phase = phase; this.busy = busy; this.progress = progress; this.message = message;
            this.hasPhoto = hasPhoto; this.canUpload = canUpload; this.storagePath = storagePath; this.url = url;
        }
    }
}
