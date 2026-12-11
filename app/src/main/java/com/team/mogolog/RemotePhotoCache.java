package com.team.mogolog;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.AtomicFile;

import com.team.mogolog.model.Note;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** 서버 캐시는 촬영 원본과 업로드 재시도 파일을 변경하지 않는다. 작업 스레드 전용. */
final class RemotePhotoCache {
    private final File directory;
    private final String ownerQuestion;

    RemotePhotoCache(Context context, Note note) {
        directory = new File(context.getCacheDir(), "question_remote_photos");
        ownerQuestion = note.getUid() + "\n" + Note.makeId(note.getUid(), note.getExamId(),
                note.getSubject(), note.getQuestionNumber()) + "\n";
    }

    Bitmap read(RemotePhotoReference reference) {
        try { return PhotoPreview.read(new AtomicFile(file(reference))); }
        catch (IOException failure) { return null; }
    }

    Bitmap save(RemotePhotoReference reference, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > PhotoDownloadGateway.MAX_BYTES) {
            throw new IOException("Invalid photo download size");
        }
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create photo cache");
        File temporary = File.createTempFile("photo-", ".jpg", directory);
        Bitmap preview = null;
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) { output.write(bytes); }
            preview = PhotoPreview.read(new AtomicFile(temporary));
            AtomicFile destination = new AtomicFile(file(reference));
            FileOutputStream output = null;
            try {
                output = destination.startWrite();
                output.write(bytes);
                destination.finishWrite(output);
            } catch (IOException failure) {
                if (output != null) destination.failWrite(output);
                throw failure;
            }
            return preview;
        } catch (IOException | RuntimeException failure) {
            if (preview != null) preview.recycle();
            throw new IOException("Cannot prepare remote photo", failure);
        } finally { temporary.delete(); }
    }

    File file(RemotePhotoReference reference) {
        String name = UUID.nameUUIDFromBytes((ownerQuestion + reference.cacheKey())
                .getBytes(StandardCharsets.UTF_8)).toString();
        return new File(directory, name + ".jpg");
    }
}
