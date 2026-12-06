package com.team.mogolog;

import android.net.Uri;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageMetadata;
import com.google.firebase.storage.StorageReference;
import com.google.firebase.storage.UploadTask;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.NoteUpdates;
import com.team.mogolog.model.StoragePaths;

import java.io.File;
import java.util.Map;

final class FirebasePhotoUploadGateway implements PhotoUploadGateway {
    private UploadTask active;
    private FirebaseAuth.AuthStateListener ownerListener;

    @Override public String currentUid() { return FirebaseAuth.getInstance().getUid(); }

    @Override public Task<String> upload(Note note, File jpeg, String path, Progress progress) {
        if (!note.getUid().equals(currentUid()) || !StoragePaths.isNotePhotoPath(note.getUid(),
                note.getExamId(), note.getSubject(), note.getQuestionNumber(), path)) {
            return Tasks.forException(new SecurityException("Photo owner changed"));
        }
        StorageReference reference = FirebaseStorage.getInstance().getReference().child(path);
        active = reference.putFile(Uri.fromFile(jpeg), new StorageMetadata.Builder()
                .setContentType("image/jpeg").build());
        active.addOnProgressListener(snapshot -> progress.changed(snapshot.getTotalByteCount() <= 0 ? 0
                : (int) (100L * snapshot.getBytesTransferred() / snapshot.getTotalByteCount())));
        return active.continueWithTask(task -> {
            if (!task.isSuccessful()) throw task.getException() != null
                    ? task.getException() : new IllegalStateException("Photo upload canceled");
            if (!note.getUid().equals(currentUid())) throw new SecurityException("Photo owner changed");
            return reference.getDownloadUrl();
        }).onSuccessTask(uri -> Tasks.forResult(uri.toString()));
    }

    @Override public Task<Void> savePhoto(Note note, String path, String url) {
        Map<String, Object> fields = NoteUpdates.photo(note, path, url);
        // 오프라인 쓰기 큐에 남기지 않고 서버의 성공 응답을 기다린다.
        return FirebaseFirestore.getInstance().runTransaction(transaction -> {
            if (!note.getUid().equals(currentUid())) throw new SecurityException("Photo owner changed");
            transaction.set(FirebaseFirestore.getInstance().collection(FirestorePaths.NOTES).document(
                    Note.makeId(note.getUid(), note.getExamId(), note.getSubject(), note.getQuestionNumber())),
                    fields, SetOptions.merge());
            return null;
        });
    }

    @Override public void cancel() {
        if (active != null) active.cancel();
        active = null;
    }

    @Override public void watchOwner(Runnable changed) {
        ownerListener = auth -> changed.run();
        FirebaseAuth.getInstance().addAuthStateListener(ownerListener);
    }

    @Override public void close() {
        cancel();
        if (ownerListener != null) FirebaseAuth.getInstance().removeAuthStateListener(ownerListener);
    }
}
