# 문항 사진 데이터와 저장 경로

안재한 담당 B7-1(오답 정리 데이터 구조), B10-1(사용자별 사진 경로)의 기준입니다.
현재 단계는 데이터 모델, 경로 생성, 부분 저장 값과 검증을 준비합니다.
촬영 화질 개선, 실제 Storage 업로드/다운로드, 보안 규칙 배포는 후속 단계입니다.

## Firestore 오답 문서

컬렉션은 `notes`, 문서 ID는 기존 `Note.makeId(uid, examId, subject, questionNumber)`를
그대로 사용합니다. 기존 기록의 ID나 선택과목 저장 방식을 변경하지 않습니다.

| 필드 | 자료형 | 기준 |
| --- | --- | --- |
| `uid` | String | 오답을 정리하는 로그인 사용자 UID |
| `examId` | String | 공용 시험 문서 ID |
| `subject` | String | 성적의 과목명. 국어/수학은 선택과목명이 아닌 `국어`/`수학` 사용 |
| `questionNumber` | int | 1부터 시작하는 문항 번호 |
| `photoUrl` | String 또는 null/필드 없음 | 업로드 후 SDK의 `getDownloadUrl()`로 받은 주소 |
| `photoStoragePath` | String 또는 null/필드 없음 | 업로드한 파일의 버킷 내 상대 경로. 새 사진은 URL과 함께 저장 |
| `comment` | String | 풀이·코멘트 |
| `done` | boolean | 정리 완료 여부 |

사진이 없는 기존 기록과 `photoUrl`만 있는 기존 기록을 모두 허용합니다.
`photoStoragePath`가 없다고 사진 URL을 지우거나 기록을 다시 만들지 않습니다.
URL의 토큰이나 파일 이름을 해석해서 Storage 경로를 추측하지 않습니다.
문항 편집기는 두 사진 필드를 함께 읽으며, 코멘트를 저장할 때는 둘 다 전송하지 않습니다.

## Storage 경로

`StoragePaths.newNotePhotoPath(uid, examId, subject, questionNumber)`로 생성합니다.

```text
users/{uid}/notes/{examId}/{subject}/{questionNumber}/{새 UUID}.jpg

예: users/abc123/notes/2026-11-kice/수학/21/8c75beee-f296-4d81-99c7-edc9dcbe2b62.jpg
```

- `uid`는 로그인 사용자, 나머지는 같은 `Note`의 식별값을 사용합니다.
- 경로는 버킷 상대 경로이며 `gs://`, 다운로드 URL, 기기 파일 경로를 넣지 않습니다.
- 경로 구분자가 들어간 식별값, 빈 식별값, 0 이하 문항 번호는 거부합니다.
- 재촬영할 때 새 UUID를 발급합니다. 업로드를 재시도할 때는 해당 업로드의 경로를 재사용합니다.
  기존 사진을 덮어쓰지 않아 후속 주소 저장이 실패해도 기존 사진은 유지됩니다.
- `NoteUpdates.photo()`는 경로가 해당 사용자·시험·과목·문항의 JPEG 경로인지 검사합니다.
  같은 문항의 두 사진 저장이 겹치면 마지막으로 서버에 저장된 메타데이터가 적용됩니다.

기존 `ReviewDrafts` 사진은 앱 전용 디렉터리의 계정·문항별 임시 JPEG입니다.
기존 파일명과 보존 방식은 유지하며, 이 로컬 경로를 Firestore에 저장하지 않습니다.

## 서로 덮어쓰지 않는 저장

`NoteUpdates`가 반환하는 값은 반드시 `set(fields, SetOptions.merge())`로 저장합니다.
전체 `Note` 객체 저장은 오래된 사진 주소나 코멘트를 덮어쓸 수 있으므로 사용하지 않습니다.

| 저장 작업 | 전송할 값 | 전송하지 않는 값 |
| --- | --- | --- |
| `NoteUpdates.content(note, comment, done)` | 문항 식별값, `comment`, `done` | `photoUrl`, `photoStoragePath` |
| `NoteUpdates.photo(note, storagePath, downloadUrl)` | 문항 식별값, `photoUrl`, `photoStoragePath` | `comment`, `done` |

코멘트 저장에는 이미 `NoteUpdates.content()`를 적용했습니다.
사진용 `NoteUpdates.photo()`는 후속 업로드 작업에서 아래 순서로 연결합니다.

1. 문항 사진을 JPEG로 준비하고 새 Storage 경로를 생성합니다.
2. 현재 로그인 UID와 문항 소유자가 같은지 확인하고 업로드합니다.
3. 업로드 성공 후 다운로드 URL을 받습니다.
4. 계정과 대상 문항을 다시 확인하고 `NoteUpdates.photo()`의 값으로 URL과 경로를 함께 저장합니다.
5. Firestore 저장 성공 후에만 화면·메모리의 사진 정보를 갱신하고 업로드 완료로 처리합니다.

업로드 또는 주소 저장 실패 시 기존 사진 정보와 코멘트·완료 상태를 유지하고 재시도를 제공합니다.
이 단계에서는 사진 삭제/기존 파일 정리를 실행하지 않습니다. 파일 정리는 후속 단계에서
실제 참조 여부와 저장 성공을 확인한 뒤 별도로 처리합니다.

## 접근 권한과 후속 검증

경로 구분과 클라이언트 검사는 접근 권한을 보장하지 않습니다. 실제 업로드 연결 전에
Storage 보안 규칙에서 해당 경로의 `uid`와 `request.auth.uid`를 비교해야 합니다.
하위 경로에 적용되는 기존의 광범위한 허용 규칙도 함께 확인해야 합니다.
다운로드 URL에는 접근 토큰이 포함될 수 있으므로 공개 게시글이나 로그에 남기지 않습니다.
기존 Firebase 프로젝트의 규칙이나 데이터는 이번 단계에서 변경하지 않습니다.

후속 통합 확인: 새 문항의 첫 사진 저장, 재촬영, 업로드 실패, 주소 저장 실패,
URL만 있는 기존 기록, 재실행 후 조회, 계정 전환, 다른 사용자 파일 접근 거부.

참고: [Storage 참조](https://firebase.google.com/docs/storage/android/create-reference),
[Firestore 부분 저장](https://firebase.google.com/docs/firestore/manage-data/add-data),
[사용자별 Storage 접근 조건](https://firebase.google.com/docs/storage/security/rules-conditions).
