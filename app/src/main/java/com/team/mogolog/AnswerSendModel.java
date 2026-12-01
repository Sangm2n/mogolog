package com.team.mogolog;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.team.mogolog.model.FirestorePaths;

import java.util.HashMap;
import java.util.Map;

/** Keeps an in-flight send across rotation; writes answer and count atomically. */
public class AnswerSendModel extends ViewModel {
    public static class State {
        final boolean sending;
        final boolean success;
        final String content;
        final String message;

        State(boolean sending, boolean success, String content, String message) {
            this.sending = sending;
            this.success = success;
            this.content = content;
            this.message = message;
        }
    }

    private final MutableLiveData<State> state = new MutableLiveData<>(
            new State(false, false, "", ""));
    private String retryKey;
    private DocumentReference answerRef;

    public LiveData<State> state() { return state; }

    public void acknowledge() {
        State current = state.getValue();
        if (current != null && current.success) {
            state.setValue(new State(false, false, "", ""));
        }
    }

    public void send(String postId, String text) {
        State current = state.getValue();
        if (current != null && current.sending) return;
        String content = text.trim();
        String uid = FirebaseAuth.getInstance().getUid();
        if (uid == null) { fail(content, "로그인이 필요합니다."); return; }
        if (content.isEmpty() || content.length() > 2000) {
            fail(content, "답변을 1~2000자로 입력해주세요.");
            return;
        }
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        DocumentReference postRef = db.collection("posts").document(postId);
        String key = uid + "\n" + postId + "\n" + content;
        // Reuse the document ID when retrying an identical failed submission.
        if (!key.equals(retryKey) || answerRef == null) {
            retryKey = key;
            answerRef = postRef.collection("answers").document();
        }
        DocumentReference targetAnswer = answerRef;
        state.setValue(new State(true, false, content, "답변을 등록하고 있습니다."));

        db.collection(FirestorePaths.USERS).document(uid).get()
                .addOnCompleteListener(profileTask -> {
                    if (!profileTask.isSuccessful()) {
                        fail(content, "작성자 정보를 불러오지 못했습니다. 다시 시도해주세요.");
                        return;
                    }
                    String nickname = profileTask.getResult().getString("nickname");
                    if (nickname == null || nickname.trim().isEmpty()) {
                        fail(content, "프로필에 닉네임이 없습니다. 사용자 정보를 확인해주세요.");
                        return;
                    }
                    if (!uid.equals(FirebaseAuth.getInstance().getUid())) {
                        fail(content, "로그인 상태가 변경되었습니다.");
                        return;
                    }
                    db.runTransaction(transaction -> {
                        DocumentSnapshot post = transaction.get(postRef);
                        DocumentSnapshot answer = transaction.get(targetAnswer);
                        if (!post.exists()) {
                            throw new IllegalStateException("삭제되었거나 존재하지 않는 질문입니다.");
                        }
                        if (!answer.exists()) {
                            Map<String, Object> data = new HashMap<>();
                            data.put("uid", uid);
                            data.put("nickname", nickname);
                            data.put("content", content);
                            data.put("createdAt", FieldValue.serverTimestamp());
                            transaction.set(targetAnswer, data);
                            transaction.update(postRef, "answerCount", FieldValue.increment(1));
                        }
                        return null;
                    }).addOnCompleteListener(task -> {
                        if (task.isSuccessful()) {
                            retryKey = null;
                            answerRef = null;
                            state.setValue(new State(false, true, content, "답변이 등록되었습니다."));
                        } else {
                            Exception error = task.getException();
                            fail(content, "답변 등록 실패: " + (error == null
                                    ? "연결을 확인하고 다시 시도해주세요." : error.getLocalizedMessage()));
                        }
                    });
                });
    }

    private void fail(String content, String message) {
        state.setValue(new State(false, false, content, message));
    }
}
