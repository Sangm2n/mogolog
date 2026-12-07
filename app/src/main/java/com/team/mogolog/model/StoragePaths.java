package com.team.mogolog.model;

import java.util.UUID;
import java.util.regex.Pattern;

/** 문항 사진의 버킷 내 상대 경로. 경로 구분은 Storage 보안 규칙을 대체하지 않는다. */
public final class StoragePaths {
    private static final Pattern PHOTO_FILE = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg");

    private StoragePaths() {}

    // Note.makeId()와 동일하게 선택과목 대신 성적의 subject(국어/수학 등)를 사용한다.
    public static String notePhotoDirectory(String uid, String examId, String subject, int number) {
        requireSegment(uid, "uid");
        requireSegment(examId, "examId");
        requireSegment(subject, "subject");
        if (number <= 0) throw new IllegalArgumentException("questionNumber must be positive");
        return "users/" + uid + "/notes/" + examId + "/" + subject + "/" + number;
    }

    /** 재촬영은 새 파일에 업로드한다. 주소 저장에 실패해도 기존 사진을 덮어쓰지 않는다. */
    public static String newNotePhotoPath(String uid, String examId, String subject, int number) {
        return notePhotoDirectory(uid, examId, subject, number) + "/" + UUID.randomUUID() + ".jpg";
    }

    /** 다른 계정/문항의 경로나 하위 디렉터리가 사진 메타데이터에 섞이지 않도록 검사한다. */
    public static boolean isNotePhotoPath(String uid, String examId, String subject,
                                          int number, String path) {
        String prefix = notePhotoDirectory(uid, examId, subject, number) + "/";
        return path != null && path.startsWith(prefix)
                && PHOTO_FILE.matcher(path.substring(prefix.length())).matches();
    }

    private static void requireSegment(String value, String name) {
        if (value == null || value.trim().isEmpty() || value.equals(".") || value.equals("..")
                || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0) {
            throw new IllegalArgumentException(name + " must be a non-empty path segment");
        }
        for (int index = 0; index < value.length(); index++) {
            if (Character.isISOControl(value.charAt(index))) {
                throw new IllegalArgumentException(name + " must not contain control characters");
            }
        }
    }
}
