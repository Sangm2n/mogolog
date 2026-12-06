package com.team.mogolog;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.util.AtomicFile;

import com.team.mogolog.model.Note;
import com.team.mogolog.model.StoragePaths;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** 계정·문항별 재시도 기록. 원본은 보존하고 업로드할 JPEG만 캐시에 만든다. 작업 스레드 전용. */
final class PhotoUploadStore {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int JPEG_QUALITY = 85;
    private final Note note;
    private final File original;
    private final File directory;
    private final SharedPreferences preferences;
    private final String key;

    PhotoUploadStore(Context context, Note note) {
        this.note = note;
        String id = Note.makeId(note.getUid(), note.getExamId(), note.getSubject(), note.getQuestionNumber());
        original = new ReviewDrafts(context, note.getUid()).photoFile(id);
        directory = new File(context.getCacheDir(), "question_photo_uploads");
        preferences = context.getSharedPreferences("question_photo_uploads", Context.MODE_PRIVATE);
        key = UUID.nameUUIDFromBytes((note.getUid() + "\n" + id)
                .getBytes(StandardCharsets.UTF_8)).toString();
    }

    Entry inspect() throws IOException {
        if (!original.isFile()) return null;
        String hash = hash(original);
        String path = preferences.getString(key + ".path", null);
        if (!hash.equals(preferences.getString(key + ".hash", null))
                || !StoragePaths.isNotePhotoPath(note.getUid(), note.getExamId(), note.getSubject(),
                note.getQuestionNumber(), path)) {
            path = StoragePaths.newNotePhotoPath(note.getUid(), note.getExamId(), note.getSubject(),
                    note.getQuestionNumber());
            if (!preferences.edit().putString(key + ".hash", hash).putString(key + ".path", path)
                    .remove(key + ".url").putBoolean(key + ".saved", false).commit()) {
                throw new IOException("Cannot persist photo upload identity");
            }
        }
        String url = preferences.getString(key + ".url", null);
        return new Entry(hash, path, new File(directory, path.substring(path.lastIndexOf('/') + 1)),
                url, url != null && preferences.getBoolean(key + ".saved", false));
    }

    Entry prepare() throws IOException {
        Entry entry = inspect();
        if (entry == null) throw new IOException("No local photo to upload");
        if (entry.url != null) return entry; // 파일 전송이 끝났으면 주소 저장부터 재시도한다.
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create upload cache");
        Bitmap photo = PhotoPreview.read(new AtomicFile(original));
        AtomicFile destination = new AtomicFile(entry.jpeg);
        FileOutputStream output = null;
        boolean saved = false;
        try {
            while (true) {
                output = destination.startWrite();
                if (!photo.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)) {
                    throw new IOException("Cannot encode upload JPEG");
                }
                output.flush();
                if (output.getChannel().size() <= MAX_BYTES) break;
                destination.failWrite(output);
                output = null;
                int width = photo.getWidth(), height = photo.getHeight();
                if (Math.max(width, height) <= 1024) throw new IOException("Upload JPEG is too large");
                Bitmap smaller = Bitmap.createScaledBitmap(photo, Math.max(1, width * 3 / 4),
                        Math.max(1, height * 3 / 4), true);
                photo.recycle();
                photo = smaller;
            }
            // 다른 화면에서 사진이 바뀌었다면 오래된 사진의 주소를 새 사진에 붙이지 않는다.
            if (!entry.hash.equals(hash(original))) throw new IOException("Local photo changed during preparation");
            destination.finishWrite(output);
            output = null;
            saved = true;
            return entry;
        } catch (RuntimeException | OutOfMemoryError failure) {
            throw new IOException("Cannot prepare upload JPEG", failure);
        } finally {
            photo.recycle();
            if (!saved && output != null) destination.failWrite(output);
        }
    }

    void rememberUrl(Entry entry, String url) throws IOException {
        if (url == null || url.trim().isEmpty()) throw new IOException("Missing download URL");
        if (!matches(entry) || !preferences.edit().putString(key + ".url", url).commit()) {
            throw new IOException("Cannot persist uploaded photo URL");
        }
    }

    void confirm(Entry entry) throws IOException {
        if (!matches(entry) || !preferences.edit().putBoolean(key + ".saved", true).commit()) {
            throw new IOException("Cannot persist photo confirmation");
        }
        new AtomicFile(entry.jpeg).delete();
    }

    private boolean matches(Entry entry) {
        return entry.hash.equals(preferences.getString(key + ".hash", null))
                && entry.path.equals(preferences.getString(key + ".path", null));
    }

    private static String hash(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (FileInputStream input = new AtomicFile(file).openRead()) {
                byte[] buffer = new byte[16 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            StringBuilder result = new StringBuilder();
            for (byte value : digest.digest()) result.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    static final class Entry {
        final String hash;
        final String path;
        final File jpeg;
        final String url;
        final boolean saved;

        Entry(String hash, String path, File jpeg, String url, boolean saved) {
            this.hash = hash; this.path = path; this.jpeg = jpeg; this.url = url; this.saved = saved;
        }
    }
}
