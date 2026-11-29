package com.team.mogolog;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class ReviewDraftsTest {
    @Test
    public void acknowledgedEditsStopOverridingServerButKeepPhotoAndOtherAccounts() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String owner = UUID.randomUUID().toString();
        ReviewDrafts drafts = new ReviewDrafts(context, owner);
        ReviewDrafts other = new ReviewDrafts(context, owner + "-other");
        String id = "exam_math_21";
        drafts.saveComment(id, "임시 풀이");
        drafts.saveDone(id, true);
        other.saveDone(id, false);
        Bitmap photo = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        assertTrue(drafts.savePhoto(id, photo));
        assertTrue(drafts.hasEdits(id));

        // Represents clearing only after an acknowledged server write.
        drafts.clearEdits(id);
        ReviewDrafts reopened = new ReviewDrafts(context, owner);
        assertFalse(reopened.hasEdits(id));
        assertNull(reopened.done(id));
        assertEquals("서버 풀이", reopened.comment(id, "서버 풀이"));
        assertNotNull(reopened.photo(id));
        assertEquals(Boolean.FALSE, other.done(id));
        other.clearEdits(id);
    }
}
