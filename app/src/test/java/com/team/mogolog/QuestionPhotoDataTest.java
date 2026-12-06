package com.team.mogolog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.team.mogolog.model.Note;
import com.team.mogolog.model.NoteUpdates;
import com.team.mogolog.model.StoragePaths;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class QuestionPhotoDataTest {
    @Test
    public void photoPathsSeparateUsersExamsSubjectsAndQuestions() {
        String path = StoragePaths.newNotePhotoPath("user", "2026-11-kice", "수학", 21);
        assertTrue(path.startsWith("users/user/notes/2026-11-kice/수학/21/"));
        assertTrue(StoragePaths.isNotePhotoPath("user", "2026-11-kice", "수학", 21, path));
        assertFalse(StoragePaths.isNotePhotoPath("user-other", "2026-11-kice", "수학", 21, path));
        assertFalse(StoragePaths.isNotePhotoPath("user", "2026-10-edu", "수학", 21, path));
        assertFalse(StoragePaths.isNotePhotoPath("user", "2026-11-kice", "국어", 21, path));
        assertFalse(StoragePaths.isNotePhotoPath("user", "2026-11-kice", "수학", 2, path));
        assertNotEquals(StoragePaths.notePhotoDirectory("user", "exam_a", "b", 1),
                StoragePaths.notePhotoDirectory("user", "exam", "a_b", 1));
    }

    @Test
    public void retakesUseNewFilesAndOnlyDirectJpegPathsAreAccepted() {
        String path = StoragePaths.newNotePhotoPath("user", "exam", "수학", 21);
        assertNotEquals(path, StoragePaths.newNotePhotoPath("user", "exam", "수학", 21));
        String directory = StoragePaths.notePhotoDirectory("user", "exam", "수학", 21);
        assertFalse(StoragePaths.isNotePhotoPath("user", "exam", "수학", 21, null));
        assertFalse(StoragePaths.isNotePhotoPath("user", "exam", "수학", 21, directory));
        assertFalse(StoragePaths.isNotePhotoPath("user", "exam", "수학", 21, path + "/extra.jpg"));
        assertFalse(StoragePaths.isNotePhotoPath("user", "exam", "수학", 21,
                path.replace(".jpg", ".png")));
        assertFalse(StoragePaths.isNotePhotoPath("user", "exam", "수학", 21,
                directory + "/../other.jpg"));
    }

    @Test
    public void missingIdentityAndPathSeparatorsCannotCreatePhotoDirectories() {
        for (String invalid : new String[]{null, "", " ", ".", "..", "a/b", "a\\b", "a\nb"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> StoragePaths.notePhotoDirectory(invalid, "exam", "수학", 21));
            assertThrows(IllegalArgumentException.class,
                    () -> StoragePaths.notePhotoDirectory("user", invalid, "수학", 21));
            assertThrows(IllegalArgumentException.class,
                    () -> StoragePaths.notePhotoDirectory("user", "exam", invalid, 21));
        }
        assertThrows(IllegalArgumentException.class,
                () -> StoragePaths.notePhotoDirectory("user", "exam", "수학", 0));
        assertThrows(IllegalArgumentException.class,
                () -> StoragePaths.notePhotoDirectory("user", "exam", "수학", -1));
    }

    @Test
    public void savingContentPreservesLegacyUrlAndNewPhotoMetadata() {
        Note note = note(); // 편집기가 읽은 기록에 사진 정보가 없어도 서버 사진을 지우면 안 된다.
        Map<String, Object> fields = NoteUpdates.content(note, "조건 확인", true);
        assertFalse(fields.containsKey("photoUrl"));
        assertFalse(fields.containsKey("photoStoragePath"));

        Map<String, Object> server = new HashMap<>();
        server.put("photoUrl", "https://example.com/legacy.jpg");
        server.putAll(fields);
        assertEquals("https://example.com/legacy.jpg", server.get("photoUrl"));
        assertFalse(server.containsKey("photoStoragePath"));

        String path = StoragePaths.newNotePhotoPath("user", "exam", "수학", 21);
        server.putAll(NoteUpdates.photo(note, path, "https://example.com/new.jpg"));
        server.putAll(NoteUpdates.content(note, "다시 확인", false));
        assertEquals("https://example.com/new.jpg", server.get("photoUrl"));
        assertEquals(path, server.get("photoStoragePath"));
        assertEquals("다시 확인", server.get("comment"));
        assertEquals(false, server.get("done"));
    }

    @Test
    public void photoAndContentWritesPreserveEachOtherInEitherOrder() {
        Note note = note();
        // 서버의 완료 상태보다 오래된 Note 객체로 사진을 저장하는 경우도 포함한다.
        note.setComment("오래된 코멘트");
        note.setDone(false);
        String path = StoragePaths.newNotePhotoPath("user", "exam", "수학", 21);
        Map<String, Object> photo = NoteUpdates.photo(note, path, "https://example.com/new.jpg");
        assertFalse(photo.containsKey("comment"));
        assertFalse(photo.containsKey("done"));
        Map<String, Object> content = NoteUpdates.content(note, "새 코멘트", true);
        Map<String, Object> photoFirst = new HashMap<>(photo);
        photoFirst.putAll(content);
        Map<String, Object> contentFirst = new HashMap<>(content);
        contentFirst.putAll(photo);
        assertEquals(contentFirst, photoFirst);
        assertEquals("새 코멘트", photoFirst.get("comment"));
        assertEquals(true, photoFirst.get("done"));
        assertEquals(path, photoFirst.get("photoStoragePath"));
        assertEquals("user", photoFirst.get("uid"));
        assertEquals("exam", photoFirst.get("examId"));
        assertEquals("수학", photoFirst.get("subject"));
        assertEquals(21, photoFirst.get("questionNumber"));
    }

    @Test
    public void photoUpdatesRejectOtherQuestionsAndIncompleteUploadResults() {
        Note note = note();
        for (String path : new String[]{null,
                StoragePaths.newNotePhotoPath("other", "exam", "수학", 21),
                StoragePaths.newNotePhotoPath("user", "other-exam", "수학", 21),
                StoragePaths.newNotePhotoPath("user", "exam", "국어", 21),
                StoragePaths.newNotePhotoPath("user", "exam", "수학", 22)}) {
            assertThrows(IllegalArgumentException.class,
                    () -> NoteUpdates.photo(note, path, "https://example.com/photo.jpg"));
        }
        String path = StoragePaths.newNotePhotoPath("user", "exam", "수학", 21);
        for (String url : new String[]{null, "", " "}) {
            assertThrows(IllegalArgumentException.class, () -> NoteUpdates.photo(note, path, url));
        }
        note.setUid(null);
        assertThrows(IllegalArgumentException.class, () -> NoteUpdates.content(note, "풀이", true));
    }

    private static Note note() {
        Note note = new Note();
        note.setUid("user");
        note.setExamId("exam");
        note.setSubject("수학");
        note.setQuestionNumber(21);
        return note;
    }
}
