package com.team.mogolog;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageReference;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.StoragePaths;

final class FirebasePhotoDownloadGateway implements PhotoDownloadGateway {
    private FirebaseAuth.AuthStateListener listener;

    @Override public String currentUid() { return FirebaseAuth.getInstance().getUid(); }

    @Override public Task<RemotePhotoReference> read(Note note) {
        if (!note.getUid().equals(currentUid())) return Tasks.forException(new SecurityException("Photo owner changed"));
        return FirebaseFirestore.getInstance().collection(FirestorePaths.NOTES).document(Note.makeId(
                note.getUid(), note.getExamId(), note.getSubject(), note.getQuestionNumber()))
                .get(Source.SERVER).continueWith(task -> {
                    if (!task.isSuccessful()) throw task.getException();
                    if (!note.getUid().equals(currentUid())) throw new SecurityException("Photo owner changed");
                    return RemotePhotoReference.from(note, task.getResult().toObject(Note.class));
                });
    }

    @Override public Task<byte[]> download(Note note, RemotePhotoReference reference) {
        try {
            if (!note.getUid().equals(currentUid())) throw new SecurityException("Photo owner changed");
            reference.validate(note);
            FirebaseStorage storage = FirebaseStorage.getInstance();
            StorageReference file = reference.path != null ? storage.getReference().child(reference.path)
                    : storage.getReferenceFromUrl(reference.url);
            if (!file.getBucket().equals(storage.getReference().getBucket())) {
                throw new IllegalArgumentException("Photo must be in the app's Storage bucket");
            }
            // URL만 있는 예전 기록도 지원하되 새 사용자 경로는 소유 문항을 다시 검사한다.
            String path = file.getPath().substring(1);
            if (path.startsWith("users/") && !StoragePaths.isNotePhotoPath(note.getUid(), note.getExamId(),
                    note.getSubject(), note.getQuestionNumber(), path)) {
                throw new SecurityException("Photo path belongs to another question");
            }
            return file.getBytes(MAX_BYTES);
        } catch (RuntimeException failure) { return Tasks.forException(failure); }
    }

    @Override public void watchOwner(Runnable changed) {
        listener = auth -> changed.run();
        FirebaseAuth.getInstance().addAuthStateListener(listener);
    }

    @Override public void close() {
        if (listener != null) FirebaseAuth.getInstance().removeAuthStateListener(listener);
    }
}
