package com.team.mogolog;

import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.team.mogolog.model.FirestorePaths;

import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;

public class PostDetailActivity extends AppCompatActivity {
    public static final String EXTRA_POST_ID = "postId";
    private DocumentReference postRef;
    private ListenerRegistration postListener;
    private ListenerRegistration answerListener;
    private AnswerSendModel model;
    private TextView badge, title, content, author, answerHeading, status, sendStatus;
    private LinearLayout answers;
    private EditText input;
    private Button send;
    private boolean postAvailable;
    private boolean sending;
    private boolean started;
    private long generation;
    private String examId;
    private String examName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_post_detail);
        View root = findViewById(R.id.postDetailRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, Math.max(safe.bottom, keyboard.bottom));
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
        findViewById(R.id.postDetailBack).setOnClickListener(v -> finish());
        badge = findViewById(R.id.postDetailBadge);
        title = findViewById(R.id.postDetailTitle);
        content = findViewById(R.id.postDetailContent);
        author = findViewById(R.id.postDetailAuthor);
        answerHeading = findViewById(R.id.postDetailAnswerHeading);
        status = findViewById(R.id.postDetailStatus);
        sendStatus = findViewById(R.id.postDetailSendStatus);
        answers = findViewById(R.id.postDetailAnswers);
        input = findViewById(R.id.postDetailInput);
        send = findViewById(R.id.postDetailSend);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
        String postId = getIntent().getStringExtra(EXTRA_POST_ID);
        if (postId == null || postId.trim().isEmpty() || postId.contains("/")) {
            Toast.makeText(this, "질문 정보를 확인할 수 없습니다.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        postRef = FirebaseFirestore.getInstance().collection("posts").document(postId);
        findViewById(R.id.postDetailDelete).setOnClickListener(v ->
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle("질문 삭제")
                        .setMessage("이 질문을 삭제할까요? 목록에서 사라지고 이 글의 답변도 볼 수 없게 됩니다.")
                        .setNegativeButton("취소", null)
                        .setPositiveButton("삭제", (dialog, which) -> deleteMyPost())
                        .show());
        model = new ViewModelProvider(this).get(AnswerSendModel.class);
        model.state().observe(this, state -> {
            sending = state.sending;
            updateInput();
            sendStatus.setText(state.message);
            sendStatus.setVisibility(state.message.isEmpty() ? View.GONE : View.VISIBLE);
            if (state.success) {
                if (input.getText().toString().trim().equals(state.content)) input.setText("");
                Toast.makeText(this, state.message, Toast.LENGTH_SHORT).show();
                model.acknowledge();
            }
        });
        send.setOnClickListener(v -> {
            if (!postAvailable) return;
            if (input.getText().toString().trim().isEmpty()) {
                input.setError("답변을 입력해주세요.");
                return;
            }
            model.send(postId, input.getText().toString());
        });
        updateInput();
    }

    private void deleteMyPost() {
        String uid = FirebaseAuth.getInstance().getUid();
        if (uid == null) return;
        View button = findViewById(R.id.postDetailDelete);
        button.setEnabled(false);
        FirebaseFirestore.getInstance().runTransaction(transaction -> {
            DocumentSnapshot post = transaction.get(postRef);
            if (post.exists()) {
                if (!uid.equals(post.getString("uid")) || !uid.equals(FirebaseAuth.getInstance().getUid())) {
                    throw new IllegalStateException("작성자만 삭제할 수 있습니다.");
                }
                transaction.delete(postRef);
            }
            return null;
        }).addOnCompleteListener(this, task -> {
            button.setEnabled(true);
            if (task.isSuccessful()) finish();
            Toast.makeText(this, task.isSuccessful() ? "질문을 삭제했습니다."
                    : "질문을 삭제하지 못했습니다. 연결과 권한을 확인해주세요.", Toast.LENGTH_LONG).show();
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (postRef == null) return;
        started = true;
        final long request = ++generation;
        status.setText("질문과 답변을 불러오고 있습니다.");
        postListener = postRef.addSnapshotListener((post, error) -> {
            if (!started || request != generation) return;
            postAvailable = error == null && post != null && post.exists();
            updateInput();
            String uid = FirebaseAuth.getInstance().getUid();
            findViewById(R.id.postDetailDelete).setVisibility(postAvailable && uid != null
                    && uid.equals(post.getString("uid")) ? View.VISIBLE : View.GONE);
            answers.setVisibility(postAvailable ? View.VISIBLE : View.GONE);
            answerHeading.setVisibility(postAvailable ? View.VISIBLE : View.GONE);
            status.setVisibility(postAvailable ? View.VISIBLE : View.GONE);
            if (!postAvailable) {
                title.setText(error == null ? "삭제되었거나 존재하지 않는 질문입니다." : "질문 조회 실패");
                content.setText(error == null ? "" : error.getLocalizedMessage());
                author.setText("");
                badge.setText("");
                return;
            }
            title.setText(text(post, "title"));
            content.setText(text(post, "content"));
            author.setText(text(post, "nickname") + " · " + date(post.getTimestamp("createdAt")));
            Object count = post.get("answerCount");
            answerHeading.setText("답변 " + (count instanceof Number ? ((Number) count).longValue() : 0));
            showBadge(post);
            String requestedExam = text(post, "examId");
            if (!requestedExam.equals(examId)) {
                examId = requestedExam;
                examName = requestedExam;
                if (!requestedExam.isEmpty()) {
                    FirebaseFirestore.getInstance().collection(FirestorePaths.EXAMS)
                            .document(requestedExam).get().addOnSuccessListener(exam -> {
                                if (!started || request != generation || !requestedExam.equals(examId)) return;
                                String name = exam.getString("name");
                                examName = name == null ? requestedExam : name;
                                showBadge(post);
                            });
                }
            }
        });
        // Recent 100 answers; reverse the result to display them oldest first.
        answerListener = postRef.collection("answers")
                .orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
                .addSnapshotListener((snapshot, error) -> {
                    if (!started || request != generation) return;
                    answers.removeAllViews();
                    if (error != null) {
                        status.setText("답변 조회 실패: " + error.getLocalizedMessage());
                        return;
                    }
                    if (snapshot == null || snapshot.isEmpty()) {
                        status.setText("아직 답변이 없습니다. 첫 답변을 남겨보세요.");
                        return;
                    }
                    status.setText(snapshot.size() >= 100 ? "최근 답변 100개를 표시합니다." : "");
                    List<DocumentSnapshot> documents = snapshot.getDocuments();
                    for (int i = documents.size() - 1; i >= 0; i--) addAnswer(documents.get(i));
                });
    }

    private void showBadge(DocumentSnapshot post) {
        String elective = text(post, "elective");
        Object number = post.get("questionNumber");
        String name = examName == null || !text(post, "examId").equals(examId)
                ? text(post, "examId") : examName;
        badge.setText(name + " · " + text(post, "subject")
                + (elective.isEmpty() ? "" : "(" + elective + ")")
                + " · " + (number instanceof Number ? ((Number) number).intValue() + "번" : "질문"));
    }

    private void addAnswer(DocumentSnapshot document) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackgroundResource(R.drawable.bg_card);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(12);
        card.setLayoutParams(params);
        String nickname = text(document, "nickname");
        if (text(document, "uid").equals(FirebaseAuth.getInstance().getUid())) nickname += " · 나";
        TextView writer = label(nickname, 14, R.color.text_main);
        writer.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(writer);
        TextView body = label(text(document, "content"), 14, R.color.text_sub);
        body.setPadding(0, dp(8), 0, dp(8));
        body.setTextIsSelectable(true);
        card.addView(body);
        card.addView(label(date(document.getTimestamp("createdAt")), 12, R.color.text_hint));
        answers.addView(card);
    }

    private void updateInput() {
        boolean allowed = postAvailable && FirebaseAuth.getInstance().getUid() != null;
        input.setEnabled(allowed && !sending);
        send.setEnabled(allowed && !sending);
        send.setText(sending ? "…" : "↑");
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(ContextCompat.getColor(this, color));
        return view;
    }

    private String text(DocumentSnapshot document, String key) {
        String value = document.getString(key);
        return value == null ? "" : value;
    }

    private String date(Timestamp timestamp) {
        if (timestamp == null) return "전송 중";
        return new SimpleDateFormat("MM/dd HH:mm", Locale.KOREA).format(timestamp.toDate());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onStop() {
        started = false;
        generation++;
        if (postListener != null) postListener.remove();
        if (answerListener != null) answerListener.remove();
        postListener = null;
        answerListener = null;
        super.onStop();
    }
}
