package com.team.mogolog;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.Source;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.NoteUpdates;

import java.util.Map;

/** Owns the request across view recreation; never keeps a Fragment or View reference. */
public final class QuestionNoteModel extends AndroidViewModel {
    private final MutableLiveData<Integer> status = new MutableLiveData<>();
    private HomeDataModel home;
    private ReviewDrafts drafts;
    private Note note;
    private String id;
    private boolean demo;
    private boolean loading;
    private boolean loaded;
    private boolean saving;
    private boolean cleared;
    private boolean photoUpdated;
    private String comment;
    private boolean done;

    public QuestionNoteModel(@NonNull Application application) {
        super(application);
    }

    void initialize(String owner, String exam, String subject, int number, HomeDataModel home) {
        if (note != null) return;
        this.home = home; // 시험 상세에서 열면 null
        demo = home != null && home.isDemo();
        drafts = new ReviewDrafts(getApplication(), owner);
        id = Note.makeId(owner, exam, subject, number);
        note = new Note();
        note.setUid(owner);
        note.setExamId(exam);
        note.setSubject(subject);
        note.setQuestionNumber(number);
        load();
    }

    LiveData<Integer> status() { return status; }
    boolean editable() { return loaded && !saving && currentOwner(); }
    boolean isSaving() { return saving; }
    boolean isLoaded() { return loaded; }
    String comment() { return comment; }
    boolean done() { return done; }

    private boolean currentOwner() {
        if (cleared) return false;
        if (home != null && !note.getUid().equals(home.owner())) return false;
        return demo || note.getUid().equals(FirebaseAuth.getInstance().getUid());
    }

    void load() {
        if (loading || loaded || !currentOwner()) return;
        loading = true;
        status.setValue(R.string.question_note_loading);
        if (demo) {
            finishLoad(home.current().note(id));
            return;
        }
        // A failed read must not turn an existing note into an empty editable note.
        FirebaseFirestore.getInstance().collection(FirestorePaths.NOTES).document(id)
                .get(Source.SERVER).addOnCompleteListener(task -> {
                    if (!currentOwner()) return;
                    loading = false;
                    if (!task.isSuccessful()) {
                        status.setValue(R.string.question_note_load_failed);
                        return;
                    }
                    try {
                        finishLoad(task.getResult().toObject(Note.class));
                    } catch (RuntimeException malformed) {
                        status.setValue(R.string.question_note_load_failed);
                    }
                });
    }

    private void finishLoad(Note remote) {
        loading = false;
        loaded = true;
        if (!photoUpdated) {
            note.setPhotoUrl(remote == null ? null : remote.getPhotoUrl());
            note.setPhotoStoragePath(remote == null ? null : remote.getPhotoStoragePath());
        }
        comment = drafts.comment(id, remote == null ? "" : remote.getComment());
        if (comment == null) comment = "";
        Boolean localDone = drafts.done(id);
        done = localDone != null ? localDone : remote != null && remote.isDone();
        status.setValue(demo ? R.string.question_note_demo : drafts.hasEdits(id)
                ? R.string.question_note_unsaved : R.string.question_note_ready);
    }

    void editComment(String value) {
        if (!editable() || value.equals(comment)) return;
        comment = value;
        drafts.saveComment(id, value);
        status.setValue(demo ? R.string.question_note_demo : R.string.question_note_unsaved);
    }

    void photoSaved(String path, String url) {
        if (!currentOwner()) return;
        photoUpdated = true;
        note.setPhotoUrl(url);
        note.setPhotoStoragePath(path);
    }

    void editDone(boolean value) {
        if (!editable() || value == done) return;
        done = value;
        drafts.saveDone(id, value);
        if (home != null) home.draftChanged();
        status.setValue(demo ? R.string.question_note_demo : R.string.question_note_unsaved);
    }

    void save() {
        if (!editable()) return;
        if (demo) {
            status.setValue(R.string.question_note_demo);
            return;
        }
        saving = true;
        status.setValue(R.string.question_note_saving);
        Map<String, Object> fields = NoteUpdates.content(note, comment, done);
        // Merge only edited fields: preserve the photo URL and any other existing metadata.
        FirebaseFirestore.getInstance().collection(FirestorePaths.NOTES).document(id)
                .set(fields, SetOptions.merge()).addOnCompleteListener(task -> {
                    if (!currentOwner()) return;
                    saving = false;
                    if (!task.isSuccessful()) {
                        status.setValue(R.string.question_note_save_failed);
                        return;
                    }
                    note.setComment(comment);
                    note.setDone(done);
                    drafts.clearEdits(id);
                    if (home != null) home.noteSaved(note);
                    status.setValue(R.string.question_note_saved);
                });
    }

    @Override protected void onCleared() {
        cleared = true;
    }
}
