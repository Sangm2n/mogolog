package com.team.mogolog;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.AtomicFile;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class ReviewDrafts {
    private final Context context;
    private final SharedPreferences preferences;
    private final File photoDirectory;
    private final File captureDirectory;
    private final String owner;

    ReviewDrafts(Context context, String owner) {
        this.context = context.getApplicationContext();
        this.owner = owner;
        preferences = context.getSharedPreferences("question_review_drafts", Context.MODE_PRIVATE);
        photoDirectory = new File(context.getNoBackupFilesDir(), "question_review_photos");
        captureDirectory = new File(context.getCacheDir(), "question_captures");
    }

    private String key(String noteId) {
        return UUID.nameUUIDFromBytes((owner + "\n" + noteId)
                .getBytes(StandardCharsets.UTF_8)).toString();
    }

    Boolean done(String noteId) {
        String field = key(noteId) + ".done";
        return preferences.contains(field) ? preferences.getBoolean(field, false) : null;
    }

    String comment(String noteId, String fallback) {
        return preferences.getString(key(noteId) + ".comment", fallback);
    }

    void saveDone(String noteId, boolean done) {
        preferences.edit().putBoolean(key(noteId) + ".done", done).apply();
    }

    void saveComment(String noteId, String comment) {
        preferences.edit().putString(key(noteId) + ".comment", comment).apply();
    }

    boolean hasEdits(String noteId) {
        return preferences.contains(key(noteId) + ".comment")
                || preferences.contains(key(noteId) + ".done");
    }

    void clearEdits(String noteId) {
        preferences.edit().remove(key(noteId) + ".comment")
                .remove(key(noteId) + ".done").apply();
    }

    void clearDeletedQuestions(java.util.Set<String> ids) {
        SharedPreferences.Editor editor = preferences.edit();
        SharedPreferences.Editor uploads = context.getSharedPreferences(
                "question_photo_uploads", Context.MODE_PRIVATE).edit();
        for (String id : ids) {
            String prefix = key(id);
            editor.remove(prefix + ".comment").remove(prefix + ".done");
            uploads.remove(prefix + ".path").remove(prefix + ".hash")
                    .remove(prefix + ".url").remove(prefix + ".saved");
            new AtomicFile(photoFile(id)).delete();
        }
        editor.apply();
        uploads.apply();
    }

    Bitmap photo(String noteId) {
        try {
            return PhotoPreview.read(new AtomicFile(photoFile(noteId)));
        } catch (IOException failure) {
            return null;
        }
    }

    String createCapture(String noteId) throws IOException {
        if (!captureDirectory.isDirectory() && !captureDirectory.mkdirs()) {
            throw new IOException("Cannot create camera directory");
        }
        String name = key(noteId) + "_" + UUID.randomUUID() + ".jpg";
        if (!captureFile(noteId, name).createNewFile()) {
            throw new IOException("Cannot create camera file");
        }
        return name;
    }

    Uri captureUri(String noteId, String name) {
        return FileProvider.getUriForFile(context, context.getPackageName() + ".question-photos",
                captureFile(noteId, name));
    }

    // 성공한 촬영만 원본 그대로 원자적으로 교체한다. 실패 시 이전 파일은 유지된다.
    Bitmap acceptCapture(String noteId, String name) throws IOException {
        File source = captureFile(noteId, name);
        Bitmap preview = PhotoPreview.read(new AtomicFile(source));
        AtomicFile destination = new AtomicFile(photoFile(noteId));
        FileOutputStream output = null;
        boolean saved = false;
        try {
            if (!photoDirectory.isDirectory() && !photoDirectory.mkdirs()) {
                throw new IOException("Cannot create photo directory");
            }
            try (FileInputStream input = new FileInputStream(source)) {
                output = destination.startWrite();
                byte[] buffer = new byte[16 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            }
            destination.finishWrite(output);
            output = null;
            saved = true;
            return preview;
        } finally {
            if (!saved) {
                if (output != null) destination.failWrite(output);
                preview.recycle();
            }
        }
    }

    void discardCapture(String noteId, String name) {
        File file = captureFile(noteId, name);
        context.revokeUriPermission(captureUri(noteId, name),
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        // 카메라에 전달한 전용 임시 파일만 삭제한다. 기존 사진은 건드리지 않는다.
        file.delete();
    }

    private File captureFile(String noteId, String name) {
        String prefix = key(noteId) + "_";
        if (name == null || !name.startsWith(prefix)
                || !name.substring(prefix.length()).matches(
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg")) {
            throw new IllegalArgumentException("Capture file must belong to this account and question");
        }
        return new File(captureDirectory, name);
    }

    boolean savePhoto(String noteId, Bitmap photo) {
        if (!photoDirectory.isDirectory() && !photoDirectory.mkdirs()) {
            return false;
        }
        AtomicFile destination = new AtomicFile(photoFile(noteId));
        FileOutputStream output = null;
        try {
            output = destination.startWrite();
            if (!photo.compress(Bitmap.CompressFormat.JPEG, 90, output)) {
                destination.failWrite(output);
                return false;
            }
            destination.finishWrite(output);
            return true;
        } catch (IOException failure) {
            destination.failWrite(output);
            return false;
        }
    }

    File photoFile(String noteId) {
        return new File(photoDirectory, key(noteId) + ".jpg");
    }
}
