package com.team.mogolog;

import android.app.Application;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.SavedStateHandle;

import com.google.firebase.auth.FirebaseAuth;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 촬영 중 파일 이름은 상태에 저장하고, 이미지 작업은 화면 재생성과 별도로 진행한다. */
public final class QuestionPhotoModel extends AndroidViewModel {
    private static final String CAPTURE = "questionPhotoCapture";
    private static final String ACCEPTED = "questionPhotoAccepted";
    private final SavedStateHandle savedState;
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private ReviewDrafts drafts;
    private HomeDataModel home;
    private String owner;
    private String noteId;
    private String capture;
    private Bitmap photo;
    private boolean busy;
    private boolean committing;
    private volatile boolean cleared;
    private int version;
    private int message;

    public QuestionPhotoModel(@NonNull Application application, SavedStateHandle savedState) {
        super(application);
        this.savedState = savedState;
    }

    void initialize(String owner, String noteId, HomeDataModel home) {
        if (drafts != null) return;
        this.owner = owner;
        this.home = home;
        this.noteId = noteId;
        drafts = new ReviewDrafts(getApplication(), owner);
        capture = savedState.get(CAPTURE);
        if (capture != null) {
            try {
                drafts.captureUri(noteId, capture);
            } catch (IllegalArgumentException invalid) {
                capture = null;
                savedState.remove(CAPTURE);
                savedState.remove(ACCEPTED);
            }
        }
        load();
    }

    LiveData<State> state() { return state; }

    private void load() {
        busy = true;
        int request = ++version;
        publish();
        io.execute(() -> {
            Bitmap loaded = drafts.photo(noteId);
            main.post(() -> {
                if (cleared || version != request) return;
                photo = loaded;
                busy = false;
                publish();
                if (capture != null && Boolean.TRUE.equals(savedState.get(ACCEPTED))) {
                    finishCapture(true);
                }
            });
        });
    }

    Uri beginCapture() {
        if (busy || capture != null || cleared || !currentOwner()) return null;
        message = 0;
        try {
            capture = drafts.createCapture(noteId);
            savedState.set(CAPTURE, capture);
            savedState.set(ACCEPTED, false);
            Uri uri = drafts.captureUri(noteId, capture);
            publish();
            return uri;
        } catch (IOException | IllegalArgumentException failure) {
            launchFailed(R.string.question_photo_save_error);
            return null;
        }
    }

    void launchFailed(int error) {
        if (capture != null) drafts.discardCapture(noteId, capture);
        clearCapture();
        message = error;
        publish();
    }

    void finishCapture(boolean success) {
        if (capture == null || committing || cleared) return;
        if (!success || !currentOwner()) {
            launchFailed(0);
            return;
        }
        savedState.set(ACCEPTED, true);
        committing = true;
        busy = true;
        message = 0;
        int request = ++version;
        String pending = capture;
        publish();
        io.execute(() -> {
            Bitmap replacement = null;
            try {
                if (!cleared) replacement = drafts.acceptCapture(noteId, pending);
            } catch (IOException failure) {
                // 원본 사진은 AtomicFile로 유지된다.
            } finally {
                drafts.discardCapture(noteId, pending);
            }
            boolean saved = replacement != null;
            if (!saved && !cleared) replacement = drafts.photo(noteId);
            Bitmap result = replacement;
            main.post(() -> {
                if (cleared || version != request) return;
                photo = result;
                message = saved ? 0 : R.string.question_photo_save_error;
                busy = false;
                committing = false;
                clearCapture();
                publish();
            });
        });
    }

    private boolean currentOwner() {
        return owner != null && owner.equals(home == null
                ? FirebaseAuth.getInstance().getUid() : home.owner());
    }

    private void clearCapture() {
        capture = null;
        savedState.remove(CAPTURE);
        savedState.remove(ACCEPTED);
    }

    private void publish() {
        state.setValue(new State(photo, busy, capture != null, message));
    }

    @Override protected void onCleared() {
        cleared = true;
        if (capture != null && !committing) drafts.discardCapture(noteId, capture);
        io.shutdown();
    }

    static final class State {
        final Bitmap photo;
        final boolean busy;
        final boolean capturing;
        final int message;

        State(Bitmap photo, boolean busy, boolean capturing, int message) {
            this.photo = photo;
            this.busy = busy;
            this.capturing = capturing;
            this.message = message;
        }
    }
}
