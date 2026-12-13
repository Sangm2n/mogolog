package com.team.mogolog;

import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class MyQuestionsDialog extends DialogFragment {
    private final List<DocumentSnapshot> posts = new ArrayList<>();
    private final List<String> visibleIds = new ArrayList<>();
    private ArrayAdapter<String> rows;
    private EditText number;
    private TextView status;
    private ListenerRegistration registration;
    private String notice;
    private int revision;

    @NonNull @Override
    public Dialog onCreateDialog(Bundle state) {
        LinearLayout panel = new LinearLayout(requireContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setFocusableInTouchMode(true);
        int inset = Math.round(20 * getResources().getDisplayMetrics().density);
        panel.setPadding(inset, 0, inset, 0);
        number = new EditText(requireContext());
        number.setInputType(InputType.TYPE_CLASS_NUMBER);
        number.setSingleLine(true);
        number.setHint("내 질문에서 문항 번호 검색");
        if (state != null) number.setText(state.getString("number", ""));
        panel.addView(number);
        status = new TextView(requireContext());
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status);
        ListView list = new ListView(requireContext());
        rows = new ArrayAdapter<>(requireContext(), android.R.layout.simple_list_item_1);
        list.setAdapter(rows);
        panel.addView(list);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Intent intent = new Intent(requireContext(), PostDetailActivity.class);
            intent.putExtra(PostDetailActivity.EXTRA_POST_ID, visibleIds.get(position));
            startActivity(intent);
        });
        number.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { render(); }
            public void afterTextChanged(Editable text) {}
        });
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle("내 질문")
                .setView(panel).setPositiveButton("닫기", null).create();
        return dialog;
    }

    @Override public void onStart() {
        super.onStart();
        requireDialog().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        String uid = FirebaseAuth.getInstance().getUid();
        posts.clear();
        notice = uid == null ? "로그인 후 내 질문을 볼 수 있어요." : "내 질문을 불러오는 중입니다.";
        render();
        if (uid == null) return;
        int version = ++revision;
        registration = FirebaseFirestore.getInstance().collection("posts").whereEqualTo("uid", uid)
                .addSnapshotListener((snapshot, error) -> {
                    if (version != revision) return;
                    posts.clear();
                    notice = null;
                    if (!uid.equals(FirebaseAuth.getInstance().getUid())) {
                        notice = "다시 로그인해주세요.";
                    } else if (error != null || snapshot == null) {
                        notice = "내 질문을 불러오지 못했습니다. 잠시 후 다시 열어주세요.";
                    } else {
                        posts.addAll(snapshot.getDocuments());
                        posts.sort(Comparator.comparing((DocumentSnapshot doc) ->
                                doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                                Comparator.nullsLast(Comparator.<Timestamp>reverseOrder()))
                                .thenComparing(DocumentSnapshot::getId));
                    }
                    render();
                });
    }

    private void render() {
        rows.setNotifyOnChange(false);
        rows.clear();
        visibleIds.clear();
        String filter = number.getText().toString();
        CommunityFragment community = (CommunityFragment) requireParentFragment();
        for (DocumentSnapshot post : posts) {
            Long question = post.getLong("questionNumber");
            if (!filter.isEmpty() && !filter.equals(String.valueOf(question))) continue;
            String subject = post.getString("subject");
            String elective = post.getString("elective");
            String title = post.getString("title");
            String scope = community.examLabel(post.getString("examId"));
            if (subject != null) scope += " · " + subject;
            if (elective != null && !elective.isEmpty()) scope += " · " + elective;
            if (question != null) scope += " · " + question + "번";
            rows.add(scope + "\n" + (title == null ? "" : title));
            visibleIds.add(post.getId());
        }
        rows.notifyDataSetChanged();
        if (notice != null) status.setText(notice);
        else if (posts.isEmpty()) status.setText("아직 작성한 질문이 없습니다.");
        else if (visibleIds.isEmpty()) status.setText("해당 문항에 작성한 질문이 없습니다.");
        else status.setText("질문 " + visibleIds.size() + "개");
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("number", number.getText().toString());
    }

    @Override public void onStop() {
        revision++;
        if (registration != null) registration.remove();
        registration = null;
        super.onStop();
    }
}
