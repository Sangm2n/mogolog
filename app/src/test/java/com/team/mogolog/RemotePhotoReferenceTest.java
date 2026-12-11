package com.team.mogolog;

import static org.junit.Assert.*;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.StoragePaths;
import org.junit.Test;

public class RemotePhotoReferenceTest {
    @Test public void absentPhotoAndLegacyUrlOnlyNotesAreSupported() {
        Note expected = note("user");
        assertNull(RemotePhotoReference.from(expected, null));
        assertNull(RemotePhotoReference.from(expected, new Note()));
        Note legacy = new Note();
        legacy.setPhotoUrl("https://firebasestorage.googleapis.com/v0/b/bucket/o/old.jpg");
        RemotePhotoReference reference = RemotePhotoReference.from(expected, legacy);
        assertNull(reference.path);
        assertEquals(legacy.getPhotoUrl(), reference.url);
    }

    @Test public void pathsMustBelongToTheExactOwnerAndQuestionEvenWhenUrlIsPresent() {
        Note expected = note("user");
        Note stored = note("user");
        stored.setPhotoUrl("https://example.com/photo.jpg");
        stored.setPhotoStoragePath(StoragePaths.newNotePhotoPath("other", "exam", "수학", 21));
        assertThrows(IllegalArgumentException.class, () -> RemotePhotoReference.from(expected, stored));
        stored.setPhotoStoragePath(StoragePaths.newNotePhotoPath("user", "exam", "수학", 22));
        assertThrows(IllegalArgumentException.class, () -> RemotePhotoReference.from(expected, stored));
        stored.setPhotoStoragePath(StoragePaths.newNotePhotoPath("user", "exam", "수학", 21));
        assertEquals(stored.getPhotoStoragePath(), RemotePhotoReference.from(expected, stored).path);
    }

    @Test public void mismatchedDocumentIdentityAndLocalUrlsAreRejected() {
        Note expected = note("user");
        Note other = note("other");
        other.setPhotoUrl("https://example.com/photo.jpg");
        assertThrows(IllegalArgumentException.class, () -> RemotePhotoReference.from(expected, other));
        for (String url : new String[]{"file:///private/photo.jpg", "content://photos/1", "http://example.com/p.jpg"}) {
            Note stored = note("user"); stored.setPhotoUrl(url);
            assertThrows(IllegalArgumentException.class, () -> RemotePhotoReference.from(expected, stored));
        }
    }

    private static Note note(String uid) {
        Note note = new Note(); note.setUid(uid); note.setExamId("exam");
        note.setSubject("수학"); note.setQuestionNumber(21); return note;
    }
}
