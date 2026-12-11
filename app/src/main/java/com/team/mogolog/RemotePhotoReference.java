package com.team.mogolog;

import com.team.mogolog.model.Note;
import com.team.mogolog.model.StoragePaths;

/** 문항 사진의 서버 참조. 다운로드 URL을 로그나 파일 이름에 그대로 사용하지 않는다. */
final class RemotePhotoReference {
    final String path;
    final String url;

    RemotePhotoReference(String path, String url) {
        this.path = emptyToNull(path);
        this.url = emptyToNull(url);
    }

    static RemotePhotoReference from(Note expected, Note stored) {
        if (stored == null) return null;
        if ((stored.getUid() != null && !stored.getUid().equals(expected.getUid()))
                || (stored.getExamId() != null && !stored.getExamId().equals(expected.getExamId()))
                || (stored.getSubject() != null && !stored.getSubject().equals(expected.getSubject()))
                || (stored.getQuestionNumber() != 0 && stored.getQuestionNumber() != expected.getQuestionNumber())) {
            throw new IllegalArgumentException("Photo metadata belongs to another question");
        }
        RemotePhotoReference reference = new RemotePhotoReference(stored.getPhotoStoragePath(), stored.getPhotoUrl());
        reference.validate(expected);
        return reference.path == null && reference.url == null ? null : reference;
    }

    void validate(Note expected) {
        if (path != null && !StoragePaths.isNotePhotoPath(expected.getUid(), expected.getExamId(),
                expected.getSubject(), expected.getQuestionNumber(), path)) {
            throw new IllegalArgumentException("Photo path belongs to another question");
        }
        if (path == null && url != null && !url.startsWith("https://") && !url.startsWith("gs://")) {
            throw new IllegalArgumentException("Expected a Firebase Storage URL");
        }
    }

    String cacheKey() { return (path == null ? "" : path) + "\n" + (url == null ? "" : url); }

    private static String emptyToNull(String value) {
        return value == null || value.trim().isEmpty() ? null : value;
    }
}
