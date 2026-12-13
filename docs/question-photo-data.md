# 문항 사진 데이터와 저장 경로

안재한 담당 B7-1(오답 정리 데이터 구조), B10-1(사용자별 사진 경로)의 기준입니다.
데이터 모델, 경로 생성, 부분 저장 값과 검증을 준비했고 원본 사진 촬영도 연결했습니다.
업로드용 축소·압축과 Firebase Storage 업로드, 사진 주소 저장을 연결했습니다.
서버 사진 조회·표시와 실패 시 재시도도 연결했습니다. 보안 규칙 배포는 별도 작업입니다.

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

## 촬영과 기기 내 사진 보존

`QuestionDetailFragment`는 `TakePicture` 계약에 전용 `FileProvider` URI를 전달해
원본 크기의 JPEG를 받습니다. 작은 비트맵만 반환하는 `TakePicturePreview`는 사용하지 않습니다.
문항 상세에 처음 진입하면 `RequestPermission` 계약으로 Android의 `CAMERA` 권한창을 표시합니다.
이미 허용된 경우에는 요청하지 않습니다. 허용 직후 자동 촬영은 하지 않으며 **사진 찍기**로 촬영을 시작합니다.
촬영 버튼에서 권한을 요청한 경우에는 허용 후 촬영을 이어갑니다. 공유 저장소 권한은 요청하지 않습니다.

- 첫 자동 요청 여부는 앱의 `question_camera_permission` 설정에 저장합니다. 거부 후 화면 재진입이나
  화면 회전으로 자동 재요청하지 않습니다. 이 설정은 백업·기기 전송에서 제외합니다.
- 권한이 없는 상태에서 **사진 찍기**를 누르면 사용 이유를 안내하고 재요청합니다.
  시스템이 추가 권한창을 표시하지 않는 상태에서는 화면의 **카메라 권한 설정**으로 앱 설정에 들어갈 수 있습니다.
- 권한을 거부해도 서버/기기 사진 보기와 풀이·코멘트·완료 상태 편집을 계속할 수 있습니다.
- 권한 요청 중 상태와 촬영 의도를 화면 재생성 시 복원합니다. 설정에서 돌아오면 현재 권한을 다시 확인합니다.
- Manifest에 `CAMERA` 권한을 선언했으므로 외부 카메라를 실행하기 전에도 허용 여부를 검사합니다.
  카메라와 자동 초점 하드웨어는 선택 기능으로 선언해 사진 촬영이 불가능한 기기에서도 나머지 기능을 사용할 수 있게 합니다.

`QuestionCameraPermissionTest`는 실제 시스템 권한창의 허용/거부, 재요청, 설정 이동과 회전 후 중복 요청 방지를 검증합니다.
이 테스트는 `cameraPermissionUi=true`로 선택 실행합니다. 각 테스트 메서드를 개별 실행하기 전에
테스트 기기의 CAMERA 권한과 user-set/user-fixed 플래그를 초기화해야 합니다.
일반 테스트 실행에서는 권한 UI 테스트를 건너뛰어 기존 테스트의 권한 상태와 충돌하지 않게 합니다.

- 촬영 파일: `cache/question_captures/{계정·문항 키}_{새 UUID}.jpg`.
  `FileProvider`는 이 폴더만 공유하며 기존 사진이 있는 앱 전용 저장소는 공유하지 않습니다.
- 촬영 성공 후 읽을 수 있는 JPEG인지 확인하고, 원본 바이트를 `AtomicFile`로
  기존 `noBackupFilesDir/question_review_photos/{계정·문항 키}.jpg`에 교체 저장합니다.
  원본 해상도와 EXIF는 유지합니다. 미리보기 비트맵만 긴 변 2048px 이하로 읽고
  EXIF의 회전·반전 정보를 반영합니다.
- 취소, 빈 파일, 읽을 수 없는 사진, 카메라 앱 부재/실행 거부는 기존 사진을 유지합니다.
  촬영 처리와 미리보기 읽기는 작업 스레드에서 수행합니다.
- 촬영 파일 이름과 성공 결과를 `SavedStateHandle`에 보관합니다. 화면 회전 시 진행 중
  작업은 `QuestionPhotoModel`에 유지되고, 상태 복원 시 같은 촬영 파일을 이어서 처리합니다.
- 촬영 중 중복 실행을 막고, 결과 처리 시 현재 계정을 다시 확인합니다.
  취소·실패·처리 완료 시 촬영 URI 권한을 회수하고 해당 임시 파일을 삭제합니다.
  카메라가 열린 동안 앱이 종료되고 복원되지 않으면 임시 파일은 앱 캐시에 남을 수 있습니다.

관련 검증은 `QuestionPhotoCaptureTest`, `QuestionCameraContractTest`, `ReviewDraftsTest`에 있습니다.
카메라 결과를 제어하는 에뮬레이터 테스트로 파일·수명 주기를 검증하며,
제조사별 실제 카메라 앱의 촬영 화질과 상호 운용성은 별도 실기기 확인 대상입니다.

## 서로 덮어쓰지 않는 저장

`NoteUpdates`가 반환하는 값은 반드시 `set(fields, SetOptions.merge())`로 부분 저장합니다.
사진 주소는 서버 응답을 확인하는 Firestore 트랜잭션 안에서 같은 merge 옵션으로 저장합니다.
전체 `Note` 객체 저장은 오래된 사진 주소나 코멘트를 덮어쓸 수 있으므로 사용하지 않습니다.

| 저장 작업 | 전송할 값 | 전송하지 않는 값 |
| --- | --- | --- |
| `NoteUpdates.content(note, comment, done)` | 문항 식별값, `comment`, `done` | `photoUrl`, `photoStoragePath` |
| `NoteUpdates.photo(note, storagePath, downloadUrl)` | 문항 식별값, `photoUrl`, `photoStoragePath` | `comment`, `done` |

코멘트 저장에는 이미 `NoteUpdates.content()`를 적용했습니다.
사진용 `NoteUpdates.photo()`는 아래 업로드 흐름에 적용했습니다.

1. 문항 사진을 JPEG로 준비하고 새 Storage 경로를 생성합니다.
2. 현재 로그인 UID와 문항 소유자가 같은지 확인하고 업로드합니다.
3. 업로드 성공 후 다운로드 URL을 받습니다.
4. 계정과 대상 문항을 다시 확인하고 `NoteUpdates.photo()`의 값으로 URL과 경로를 함께 저장합니다.
5. Firestore 저장 성공 후에만 화면·메모리의 사진 정보를 갱신하고 업로드 완료로 처리합니다.

업로드 또는 주소 저장 실패 시 기존 사진 정보와 코멘트·완료 상태를 유지하고 재시도를 제공합니다.
이 단계에서는 사진 삭제/기존 파일 정리를 실행하지 않습니다. 파일 정리는 후속 단계에서
실제 참조 여부와 저장 성공을 확인한 뒤 별도로 처리합니다.

## 축소·업로드와 재시도

문항 상세에서 촬영 후 **사진 업로드**를 누릅니다. 코멘트 저장 버튼과 독립적으로 동작합니다.
예시 데이터 모드는 기기에만 저장하며 실제 업로드를 시작하지 않습니다.

- `PhotoUploadStore`는 원본 SHA-256으로 사진 버전을 구분합니다. 같은 사진의 재시도는
  같은 Storage 경로를 사용하고, 내용이 바뀐 재촬영 사진에는 새 경로를 발급합니다.
- `PhotoPreview`로 긴 변 2048px 이하의 방향 보정된 비트맵을 읽고 JPEG 품질 85로 인코딩합니다.
  결과가 2MiB를 넘으면 가로·세로를 3/4로 줄여 다시 인코딩합니다. 원본 파일은 유지합니다.
  새 JPEG에는 원본의 EXIF/GPS 태그를 복사하지 않습니다.
- 압축 파일은 앱 캐시 `question_photo_uploads/{Storage 파일 UUID}.jpg`에 저장합니다.
  `FirebasePhotoUploadGateway`가 `image/jpeg` 메타데이터를 지정해 `putFile()`로 전송합니다.
- 파일 전송, 다운로드 URL 취득, URL의 기기 내 재시도 기록 저장, Firestore 부분 저장,
  서버 성공 응답 순으로 처리합니다. 업로드 100% 표시가 주소 저장 완료를 뜻하지 않습니다.
- 주소 저장은 `runTransaction()`으로 실행합니다. 오프라인 쓰기 큐의 완료를 성공으로 취급하지
  않으며, 서버 응답까지 **사진 저장을 마무리하고 있어요**를 표시합니다.
- 전송 실패 시 원본과 재시도 경로를 유지합니다. URL까지 받은 뒤 주소 저장이 실패하면
  화면을 닫았다 다시 열어도 파일 재전송 없이 주소 저장부터 재시도합니다.
- 성공 시 업로드 완료 기록을 남기고 압축 캐시를 삭제합니다. 기존 서버 사진과 실패한 업로드
  객체는 자동으로 삭제하지 않습니다. 참조 확인을 거친 정리는 별도 작업입니다.
- 업로드 중에는 촬영·업로드 중복 실행을 막고 코멘트 편집은 유지합니다.
  화면 회전 시 ViewModel의 작업을 재사용합니다. 화면을 완전히 닫거나 계정이 바뀌면
  진행 중 파일 전송을 취소하고 늦게 도착한 응답을 화면에 적용하지 않습니다.
  이미 서버에 보낸 트랜잭션은 취소되지 않을 수 있으며 대상은 시작 당시 사용자 문서입니다.
- 재시도 기록은 계정·문항별 앱 전용 SharedPreferences에 보관하고 백업·기기 전송에서 제외합니다.
  원본 사진이 같은 기기에 남아 있을 때 재시도할 수 있습니다.

`QuestionPhotoUploadTest`는 압축 결과, 진행률, 중복 실행, 실패 후 같은 경로 재시도,
주소만 재시도, 재촬영, 계정 전환, 화면 종료를 검증합니다.
`PhotoUploadFirebaseIntegrationTest`는 `liveFirebase=true`로 선택 실행하며, 기존 로그인 세션이
없는 테스트 기기에서 임시 Auth 계정과 생성 이미지로 업로드/서버 주소 저장을 확인합니다.
자체 생성한 Storage 객체·오답 문서·계정은 테스트 종료 시 정리합니다.

## 서버 사진 조회·표시

홈의 오답 목록과 시험 상세에서 여는 `QuestionDetailFragment`에 같은 조회 흐름을 적용했습니다.

- 기기에 촬영 원본이 있으면 해당 사진을 우선 표시합니다. 새 촬영본은 업로드 전에도 보존하며
  서버 조회 결과가 도착해도 덮어쓰지 않습니다. 기기 사진이 없을 때 서버 사진을 표시합니다.
- `QuestionRemotePhotoModel`은 로그인한 사용자의 해당 `notes` 문서를 서버에서 읽습니다.
  사진 필드가 없으면 정상적인 빈 사진 상태로 표시합니다. 코멘트·완료 상태는 변경하지 않습니다.
- `photoStoragePath`가 있으면 해당 사용자·시험·과목·문항 경로인지 검사한 뒤 사용합니다.
  경로가 없으면 기존 `photoUrl`의 Firebase Storage 참조를 사용합니다. 임의의 외부 URL을 직접
  HTTP로 요청하지 않으며, 현재 앱의 Storage 버킷과 인증 상태를 사용합니다.
  경로 필드가 있는데 잘못된 경로라면 URL로 우회하지 않고 오류로 처리합니다.
- 다운로드는 최대 10MiB로 제한합니다. 받은 JPEG는 작업 스레드에서 긴 변 2048px 이하로
  읽고 EXIF 방향을 보정합니다. 현재 업로드 제한은 계속 2MiB이며, 다운로드 상한은 예전 사진을 위한 값입니다.
- 서버 사진은 `cache/question_remote_photos/`에 계정·문항·사진 참조별로 구분해 저장합니다.
  다운로드 URL은 캐시 파일 이름에 그대로 넣지 않습니다. 같은 참조의 정상 캐시는 다시 사용합니다.
  촬영 원본이나 업로드 재시도 기록에는 복사하지 않으므로 서버 사진만 본 경우 업로드 버튼은 표시하지 않습니다.
- 조회·다운로드·이미지 읽기 실패 시 안내와 **사진 다시 불러오기** 버튼을 표시합니다.
  재시도는 문서 주소부터 다시 읽고 캐시를 우회합니다. 현재 표시 중인 사진이 있다면 실패해도 유지합니다.
  서버 메타데이터를 읽지 못한 첫 진입에서는 재연결 후 재시도가 필요합니다.
- 화면 회전 시 ViewModel이 조회와 사진을 유지합니다. 계정 변경 시 표시한 서버 사진을 지우며,
  재시도 이전 요청·다른 계정·닫힌 화면의 늦은 응답을 적용하지 않습니다. 예시 모드는 서버를 조회하지 않습니다.

`RemotePhotoReferenceTest`와 `QuestionRemotePhotoTest`가 경로 검증, 기존 URL 호환,
빈 사진, 실패·재시도, 잘못된 이미지, 캐시 재사용과 계정·요청 격리를 검증합니다.
실제 Firebase 통합 테스트는 업로드 후 기기 원본을 삭제하고 홈·시험 상세에서 사진을 표시하며,
홈 화면 재생성과 경로 없는 기존 URL 기록의 조회까지 확인합니다.

## 접근 권한과 후속 검증

경로 구분과 클라이언트 검사는 접근 권한을 보장하지 않습니다. 실제 서비스 사용 시
Storage 보안 규칙에서 해당 경로의 `uid`와 `request.auth.uid`를 비교해야 합니다.
하위 경로에 적용되는 기존의 광범위한 허용 규칙도 함께 확인해야 합니다.
다운로드 URL에는 접근 토큰이 포함될 수 있으므로 공개 게시글이나 로그에 남기지 않습니다.
기존 Firebase 프로젝트의 보안 규칙은 이번 단계에서 변경하지 않습니다.

후속 통합 확인: 새 문항의 첫 사진 저장, 재촬영, 업로드 실패, 주소 저장 실패,
URL만 있는 기존 기록, 재실행 후 조회, 계정 전환, 다른 사용자 파일 접근 거부.

참고: [Storage 참조](https://firebase.google.com/docs/storage/android/create-reference),
[Firestore 부분 저장](https://firebase.google.com/docs/firestore/manage-data/add-data),
[사용자별 Storage 접근 조건](https://firebase.google.com/docs/storage/security/rules-conditions),
[Android 파일 업로드](https://firebase.google.com/docs/storage/android/upload-files),
[Android 파일 다운로드](https://firebase.google.com/docs/storage/android/download-files),
[TakePicture 계약](https://developer.android.com/reference/androidx/activity/result/contract/ActivityResultContracts.TakePicture),
[외부 카메라 앱과 권한](https://developer.android.com/privacy-and-security/minimize-permission-requests).
[Android 런타임 권한 요청](https://developer.android.com/training/permissions/requesting).
