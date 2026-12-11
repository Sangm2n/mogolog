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

public final class CommunityChatController {
    private final View root;
    private final LinearLayout list;
    private final TextView status;
    private final EditText input;
    private final Button send;
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();
    private final Map<String,String> drafts = new HashMap<>();
    private ListenerRegistration listener;
    private String room, exam, subject, elective;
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
    public void select(String exam,String subject,String elective) {
        String next=encode(exam)+"."+encode(subject)+"."+encode(elective==null?"":elective);
        if(next.equals(room)) return;
        if(room!=null) drafts.put(room,input.getText().toString());
        this.exam=exam;this.subject=subject;this.elective=elective;room=next;
        input.setText(drafts.containsKey(room)?drafts.get(room):"");
        listen();update();
    }
    public void clear() {
        if(room!=null) drafts.put(room,input.getText().toString());
        room=null;stop();list.removeAllViews();
        status.setText("시험과 과목을 선택해주세요.");update();
    }
    public void setActive(boolean value) {
        if(destroyed||active==value)return;
        active=value;if(value)listen();else stop();update();
    }
    private void stop(){revision++;if(listener!=null)listener.remove();listener=null;}
    private void listen(){
        stop();list.removeAllViews();
        if(!active||room==null)return;
        final long request=revision;
        status.setText("채팅을 불러오는 중입니다.");
        listener=db.collection("chats").document(room).collection("messages")
                .orderBy("createdAt",Query.Direction.DESCENDING).limit(50)
                .addSnapshotListener((snapshot,error)->{
                    if(destroyed||!active||request!=revision)return;
                    list.removeAllViews();
                    if(error!=null){status.setText("채팅 조회 실패: "+error.getLocalizedMessage());return;}
                    if(snapshot==null||snapshot.isEmpty()){
                        status.setText("아직 메시지가 없습니다. 첫 이야기를 남겨보세요.");return;
                    }
                    status.setText("최근 메시지 "+snapshot.size()+"개 · 사진 없이 글로 대화해요");
                    List<DocumentSnapshot> docs=snapshot.getDocuments();
                    for(int i=docs.size()-1;i>=0;i--)addMessage(docs.get(i));
                });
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
        final String targetRoom=room,targetExam=exam,targetSubject=subject,targetElective=elective;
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
            data.put("examId",targetExam);data.put("subject",targetSubject);data.put("elective",targetElective);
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
