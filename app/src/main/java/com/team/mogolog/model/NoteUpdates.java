package com.team.mogolog.model;

import java.util.HashMap;
import java.util.Map;

/** notes 문서의 부분 저장 값. 반드시 set(fields, SetOptions.merge())와 함께 사용한다. */
public final class NoteUpdates {
    private NoteUpdates() {}

    /** 코멘트 저장은 사진 메타데이터를 포함하지 않아 기존/동시 업로드된 사진을 보존한다. */
    public static Map<String, Object> content(Note note, String comment, boolean done) {
        Map<String, Object> fields = identity(note);
        fields.put("comment", comment == null ? "" : comment);
        fields.put("done", done);
        return fields;
    }

    /** 업로드 및 다운로드 URL 취득 성공 후에만 호출한다. 코멘트/완료 상태는 보존한다. */
    public static Map<String, Object> photo(Note note, String storagePath, String downloadUrl) {
        Map<String, Object> fields = identity(note);
        if (!StoragePaths.isNotePhotoPath(note.getUid(), note.getExamId(), note.getSubject(),
                note.getQuestionNumber(), storagePath)) {
            throw new IllegalArgumentException("Photo path must belong to this user's question");
        }
        if (downloadUrl == null || downloadUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("An uploaded photo must have a download URL");
        }
        fields.put("photoUrl", downloadUrl);
        fields.put("photoStoragePath", storagePath);
        return fields;
    }

    private static Map<String, Object> identity(Note note) {
        // 누락된 uid나 잘못된 문항 번호로 새 문서를 만들지 않는다.
        StoragePaths.notePhotoDirectory(note.getUid(), note.getExamId(), note.getSubject(),
                note.getQuestionNumber());
        Map<String, Object> fields = new HashMap<>();
        fields.put("uid", note.getUid());
        fields.put("examId", note.getExamId());
        fields.put("subject", note.getSubject());
        fields.put("questionNumber", note.getQuestionNumber());
        return fields;
    }
}
