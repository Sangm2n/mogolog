package com.team.mogolog;

import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.util.Base64;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Subjects;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.Timestamp;

public final class CommunityChatController {
    private final View root;
    private final LinearLayout list;
    private final TextView status;
    private final EditText input;
    private final Button send;
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();
    private final Map<String,String> drafts = new HashMap<>();
    private ListenerRegistration listener;
    private static final int MESSAGE_LIMIT = 50;
    private String room, exam;
    private final Set<String> previousRooms = new LinkedHashSet<>();
    private final List<DocumentSnapshot> previousMessages = new ArrayList<>();
    private List<DocumentSnapshot> currentMessages = Collections.emptyList();
    private boolean historyFailed, loadingHistory, currentLoaded;
    private boolean active, destroyed, sending;
    private long revision;
    private DocumentReference retryRef;
    private String retryKey;

    public CommunityChatController(View root) {
        this.root=root;
        list=root.findViewById(R.id.communityMessages);
        status=root.findViewById(R.id.communityChatStatus);
        input=root.findViewById(R.id.communityChatInput);
        send=root.findViewById(R.id.communityChatSend);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1000)});
        send.setOnClickListener(v -> send());
        update();
    }
    private String encode(String text) {
        return Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
    }
    public void select(String examId, List<String> subjects) {
        String next = encode(examId);
        if (next.equals(room)) return;
        if (room != null) drafts.put(room, input.getText().toString());
        exam = examId;
        room = next;
        previousRooms.clear();
        for (String subject : subjects) {
            String prefix = room + "." + encode(subject) + ".";
            previousRooms.add(prefix);
            if (Subjects.COMMON[0].equals(subject)) {
                for (String elective : Subjects.KOREAN_ELECTIVES) previousRooms.add(prefix + encode(elective));
            } else if (Subjects.COMMON[1].equals(subject)) {
                for (String elective : Subjects.MATH_ELECTIVES) previousRooms.add(prefix + encode(elective));
            }
        }
        input.setText(drafts.getOrDefault(room, ""));
        listen();
        update();
    }
    public void clear() {
        if(room!=null) drafts.put(room,input.getText().toString());
        room=null;stop();list.removeAllViews();
        status.setText("시험을 선택해주세요.");update();
    }
    public void setActive(boolean value) {
        if(destroyed||active==value)return;
        active=value;if(value)listen();else stop();update();
    }
    private void stop(){revision++;if(listener!=null)listener.remove();listener=null;}
    private Query recentMessages(String roomId) {
        return db.collection("chats").document(roomId).collection("messages")
                .orderBy("createdAt", Query.Direction.DESCENDING).limit(MESSAGE_LIMIT);
    }

    private void listen() {
        stop();
        list.removeAllViews();
        if (!active || room == null) return;
        final long request = revision;
        previousMessages.clear();
        currentMessages = Collections.emptyList();
        currentLoaded = false;
        historyFailed = false;
        loadingHistory = !previousRooms.isEmpty();
        status.setText("채팅을 불러오는 중입니다.");
        listener = recentMessages(room).addSnapshotListener((snapshot, error) -> {
            if (request != revision) return;
            if (error != null || snapshot == null) {
                currentLoaded = false;
                status.setText("채팅을 불러오지 못했습니다. 새로고침해주세요.");
                return;
            }
            currentLoaded = true;
            currentMessages = snapshot.getDocuments();
            renderMessages();
        });
        if (!loadingHistory) return;
        List<Task<QuerySnapshot>> reads = new ArrayList<>();
        for (String previous : previousRooms) reads.add(recentMessages(previous).get());
        Tasks.whenAllComplete(reads).addOnCompleteListener(done -> {
            if (request != revision) return;
            loadingHistory = false;
            for (Task<QuerySnapshot> read : reads) {
                if (read.isSuccessful()) previousMessages.addAll(read.getResult().getDocuments());
                else historyFailed = true;
            }
            if (currentLoaded) renderMessages();
        });
    }

    private void renderMessages() {
        List<DocumentSnapshot> merged = new ArrayList<>(previousMessages);
        merged.addAll(currentMessages);
        merged.sort(Comparator.comparing((DocumentSnapshot doc) ->
                doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                Comparator.nullsLast(Comparator.<Timestamp>naturalOrder()))
                .thenComparing(doc -> doc.getReference().getPath()));
        list.removeAllViews();
        int start = Math.max(0, merged.size() - MESSAGE_LIMIT);
        for (int i = start; i < merged.size(); i++) addMessage(merged.get(i));
        if (historyFailed) status.setText("일부 이전 대화를 불러오지 못했습니다. 새로고침해주세요.");
        else if (loadingHistory && merged.isEmpty()) status.setText("이전 대화를 불러오는 중입니다.");
        else if (merged.isEmpty()) status.setText("아직 메시지가 없습니다. 첫 이야기를 남겨보세요.");
        else status.setText("최근 메시지 " + (merged.size() - start) + "개");
    }
    private void addMessage(DocumentSnapshot doc){
        boolean mine=Objects.equals(doc.getString("uid"),FirebaseAuth.getInstance().getUid());
        LinearLayout row=new LinearLayout(root.getContext());
        row.setOrientation(LinearLayout.VERTICAL);row.setGravity(mine?Gravity.END:Gravity.START);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=dp(16);row.setLayoutParams(rp);
        TextView name=new TextView(root.getContext());name.setText(mine?"나":doc.getString("nickname"));name.setTextSize(12);
        row.addView(name);
        TextView bubble=new TextView(root.getContext());bubble.setText(doc.getString("content"));bubble.setTextSize(14);
        bubble.setTextIsSelectable(true);bubble.setMaxWidth(dp(280));bubble.setPadding(dp(14),dp(10),dp(14),dp(10));
        GradientDrawable bg=new GradientDrawable();bg.setColor(color(mine?R.color.primary:R.color.card));bg.setCornerRadius(dp(16));
        bubble.setBackground(bg);bubble.setTextColor(color(mine?R.color.white:R.color.text_main));row.addView(bubble);
        TextView time=new TextView(root.getContext());time.setTextSize(11);time.setTextColor(color(R.color.text_hint));
        com.google.firebase.Timestamp stamp=doc.getTimestamp("createdAt");
        time.setText(stamp==null?"전송 중":new SimpleDateFormat("MM/dd HH:mm",Locale.KOREA).format(stamp.toDate()));
        row.addView(time);list.addView(row);
    }
    private void send(){
        final String uid=FirebaseAuth.getInstance().getUid();
        final String content=input.getText().toString().trim();
        if(sending||room==null||!active)return;
        if(uid==null){status.setText("로그인 후 채팅을 이용해주세요.");return;}
        if(content.isEmpty()){input.setError("메시지를 입력해주세요.");return;}
        final String targetRoom=room,targetExam=exam;
        String key=uid+"\n"+targetRoom+"\n"+content;
        if(!key.equals(retryKey)||retryRef==null){retryKey=key;retryRef=db.collection("chats").document(targetRoom).collection("messages").document();}
        final DocumentReference target=retryRef;
        sending=true;update();status.setText("전송 중입니다.");
        db.collection(FirestorePaths.USERS).document(uid).get().addOnCompleteListener(profile->{
            if(destroyed)return;
            String nickname=profile.isSuccessful()?profile.getResult().getString("nickname"):null;
            if(nickname==null||nickname.trim().isEmpty()||!uid.equals(FirebaseAuth.getInstance().getUid())){
                sending=false;update();status.setText("닉네임과 로그인 상태를 확인한 후 다시 전송해주세요.");return;
            }
            Map<String,Object> data=new HashMap<>();
            data.put("uid",uid);data.put("nickname",nickname);data.put("content",content);
            data.put("examId",targetExam);data.put("subject","전체");data.put("elective",null);
            data.put("createdAt",FieldValue.serverTimestamp());
            target.set(data).addOnCompleteListener(task->{
                if(destroyed)return;
                sending=false;update();
                if(task.isSuccessful()){
                    retryRef=null;retryKey=null;
                    if(targetRoom.equals(room)&&input.getText().toString().trim().equals(content))input.setText("");
                    drafts.remove(targetRoom);
                    if(targetRoom.equals(room))status.setText("메시지를 전송했습니다.");
                }else if(targetRoom.equals(room)){
                    status.setText("전송 실패: "+(task.getException()==null?"다시 시도해주세요.":task.getException().getLocalizedMessage()));
                }
            });
        });
    }
    private void update(){boolean enabled=active&&room!=null&&!sending;
        input.setEnabled(enabled);send.setEnabled(enabled);send.setText(sending?"…":"↑");}
    private int dp(int value){return Math.round(value*root.getResources().getDisplayMetrics().density);}
    private int color(int id){return androidx.core.content.ContextCompat.getColor(root.getContext(),id);}
    public void destroy(){destroyed=true;stop();send.setOnClickListener(null);}
}
