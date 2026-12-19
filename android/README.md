# 모아 플레이어 — Android 앱

MX Player와 같은 방식으로 쓰는 안드로이드 동영상 플레이어입니다.
재생 엔진은 Google의 **Media3 ExoPlayer 1.11.1**, UI는 안드로이드 기본 프레임워크(Java)로 만들었습니다.

## 설치 (APK)
1. [Releases](https://github.com/omokdie/moaplayer/releases/latest)에서 `MoaPlayer-x.y.z.apk`를 휴대폰으로 내려받습니다.
2. 파일을 눌러 설치합니다. "출처를 알 수 없는 앱" 경고가 나오면 해당 앱(브라우저/파일 관리자)에 설치 권한을 허용하세요.
3. 처음 실행하면 동영상 접근 권한을 허용합니다. Android 11 이상에서는 자막 파일(SMI·SRT)을 자동으로 불러오기 위해
   **모든 파일 접근** 권한을 묻습니다(설정에서 나중에 켜도 됩니다).
4. 그다음부터는 **자동으로 업데이트**됩니다(설정 → 업데이트 → 자동 업데이트 / 지금 업데이트 확인).
   앱을 열면 GitHub에서 새 버전을 확인해 내려받고(크기·SHA-256·패키지·버전·서명 확인), Android 12~16은
   앱을 쓰지 않을 때(화면을 다 닫고 재생 중이 아닐 때) 묻지 않고 설치합니다. 처음 한 번은 Android가
   "이 출처 허용"을 묻습니다. 그 밖의 버전은 [지금 설치] → [업데이트]를 누릅니다.

- 지원: Android 7.0 (API 24) 이상

## 기능
| 구분 | 내용 |
|---|---|
| 라이브러리 | 폴더별 목록 → 동영상 목록(목록/격자), 썸네일·재생 시간·해상도, NEW 표시, 시청 진행 막대(끝까지 본 것은 가득), 마지막 재생 파일 이름 강조, 정렬(이름·날짜·크기·길이 — 폴더는 전체 재생 시간, 숫자 자연 정렬), 검색, 마지막 재생 이어보기 버튼, **목록을 맨 위에서 아래로 당겨 새로 고침**(1.6.0~, ⋮ → 새로 고침도 같음: 동영상이 있는 폴더를 직접 살펴 다른 앱이 넣거나 지운 파일도 반영) |
| 여러 개 선택 (1.5.0~) | MX Player처럼 동영상을 길게 누르면 선택 모드: 누를 때마다 선택/해제, 위쪽에 "N / M 선택됨"·선택한 것 재생·정보·⋮(처음부터 재생, 공유, 선택 반전), 아래쪽에 **전체 선택 · 이동 · 복사 · 표시 · 이름 변경(한 개일 때) · 삭제**. 이동·복사는 폴더 선택 창(저장소·하위 폴더·새 폴더, 마지막 위치 기억)으로, 진행률·취소, 같은 이름이 있으면 "이름 (1)"로, 다른 저장소로 옮길 때는 숨긴 임시 파일에 복사·fsync한 뒤 제 이름으로 바꾸고 원본 삭제(도중에 앱이 꺼져도 원본은 그대로). 같은 이름의 자막(Movie.smi, Movie.ko.srt, Movie_eng.srt)도 함께 옮기고·복사하고·지움. 이동·이름 변경해도 이어보기 위치와 표시가 따라감. 이동·복사는 "모든 파일 접근" 권한 필요, 삭제는 권한이 없으면 Android 삭제 확인 창 |
| 폴더 여러 개 선택 (1.7.0~) | 폴더 목록에서 폴더를 길게 누르면 같은 선택 모드: 위쪽에 선택한 폴더 재생(폴더마다 현재 정렬 순서로 이어서)·정보·⋮(처음부터 재생, 선택 반전), 아래쪽에 **전체 선택 · 표시(폴더 안 모든 동영상) · 이름 변경(한 개일 때) · 삭제**. **삭제하면 폴더 안의 모든 파일과 하위 폴더까지 지움** — 먼저 지울 동영상·다른 파일·하위 폴더 개수와 크기를 보여 주고 묻습니다. 단 Download·Movies 같은 기본 폴더와 DCIM·Pictures 안의 사진 폴더(카메라·스크린샷)는 동영상과 같은 이름의 자막만 지우고 나머지는 남깁니다. "모든 파일 접근" 권한이 필요하고, 없으면 동영상만 지울 수 있습니다(Android 삭제 확인 창) |
| 표시 | 마지막 재생 파일(이어보기 버튼·이름 강조) · 새 파일(NEW) · 완료된 파일 · 없음 — 한 개 또는 여러 개에 |
| 제스처 | 탭: 컨트롤 표시 · 좌/우 더블 탭: 10초 탐색(연속 탭 누적, 빠른 탐색: 가까운 키프레임으로 바로 이동) · 가운데 더블 탭: 재생/일시정지 · 좌우 스와이프: 탐색 · 왼쪽 상하: 밝기 · 오른쪽 상하: 볼륨(부스트 최대 +10단계) · 핀치: 확대/이동 · 길게 누르기: 2배속 |
| 컨트롤 | 잠금, 이전/재생/다음, 화면 비율(맞춤·늘이기·자르기·100%·16:9·4:3), 화면 회전, 재생 속도(0.25~4배), 남은 시간 표시 |
| 디코더 | **HW / SW 전환**(SW = 기기의 소프트웨어 코덱 우선). HW 디코딩 실패 시 SW로 자동 전환 |
| 자막 | 같은 이름의 SMI·SRT·ASS·SSA·VTT 자동 로드, 한글 EUC-KR(CP949)/UTF-8/UTF-16 자동 인식, SMI 다국어(한국어/영어) 선택, MKV·MP4 내장 자막(SRT·ASS·PGS·VobSub), 파일 선택기로 열기, 싱크 조절(파일별 저장), 크기·색·테두리·배경·위치 |
| 오디오 | 오디오 트랙 선택(언어·코덱·채널 표시), 지원 안 되는 코덱 안내, **오디오 싱크**(⋮ → 오디오 싱크, 오디오 버튼 → 싱크 조절, 설정 → 재생): 소리가 늦게 들리는 블루투스 이어폰에 맞춰 영상·자막을 늦춤(-0.5~+1.5초, 0.05초 단위). 출력 기기(블루투스 기기별·유선·USB·스피커)마다 따로 기억해 그 기기로 들을 때 저절로 적용 |
| 기타 | 이어보기(묻기/항상/안 함), 다음 파일 자동 재생, 반복(한 개/전체), A-B 구간 반복, 수면 타이머, 백그라운드 재생(알림 컨트롤), 팝업(PiP) 재생, 스크린샷(사진/MoaPlayer), 동영상 정보, 네트워크 스트림(HTTP·HLS·DASH·RTSP), 다른 앱의 "열기"로 재생, 자동 업데이트(GitHub Releases) |

## 소스에서 빌드
### Android Studio / Gradle
1. 이 `android/` 폴더를 Android Studio로 엽니다 (JDK 17, Android SDK 36).
2. Build ▸ Build APK(s), 또는 명령줄에서 `./gradlew assembleRelease`.
   - 버전은 저장소 맨 위의 `../version.json`에서 읽습니다.
   - 서명: 환경 변수 `KEYSTORE_PATH`/`KEYSTORE_PASSWORD`/`KEY_ALIAS`/`KEY_PASSWORD`(GitHub Actions) →
     `keystore.properties`(로컬, 커밋 금지) → 없으면 디버그 키. 자세한 내용은 [RELEASING.md](../RELEASING.md).

### Gradle 없이 (클라우드 작업 환경)
`build-local.sh`는 Android SDK 빌드 도구(aapt2·d8·apksigner)와 소스에서 컴파일한 Media3로 APK를 만드는
스크립트입니다. 인터넷이 막혀 Gradle을 쓸 수 없는 환경용이며, 도구 준비는 `../tools/cloud/`와 `../HANDOFF.md`를 보세요.

## 구조
```
app/src/main/java/com/moa/player/
  MainActivity          폴더 목록 (첫 화면), 권한 처리, 시작 시 업데이트 확인
  VideoListActivity     폴더 안 동영상 목록
  BaseLibraryActivity   정렬·검색·여러 개 선택(MX 방식)·정보·공유·이름 변경·이동·복사·삭제·표시 공통 기능, 새로 고침
  PullRefreshLayout     목록을 아래로 당겨 새로 고침(돌아가는 원, 프레임워크만 사용)
  FileOps / DirPicker   파일 이동·복사(진행률·취소)·삭제와 같은 이름 자막 처리, 폴더 통째로 삭제(기본·사진 폴더 보호,
                        링크는 따라가지 않음) / 폴더 선택 창
  PlayerActivity        플레이어 화면 (컨트롤, 제스처 처리, 자막/오디오/속도 등 메뉴, PiP)
  PlayerEngine          ExoPlayer와 재생 목록을 가진 싱글턴 (백그라운드 재생 유지, HW/SW 코덱 선택,
                        누르는 순간 파일을 미리 여는 빠른 시작, 예비 플레이어·코덱 목록 미리 준비)
  AudioSync             지금 소리가 나가는 기기(블루투스·유선·USB·스피커)를 따라가며 기기별 오디오 싱크 적용, 싱크 창
  AudioDelaySink        오디오 위치를 그만큼 옮겨 영상·자막이 늦게 들리는 소리에 맞게 함(Media3 ForwardingAudioSink)
  PlaybackService       백그라운드 재생 포그라운드 서비스 + 미디어 알림
  GestureView           MX 방식 터치 제스처
  VideoFrameLayout      화면 비율·확대·이동 배치
  SubtitleParser/View   SMI·SRT·ASS·VTT 파서와 테두리 자막 렌더러
  UpdateChecker         GitHub Releases에서 새 버전 확인
  UpdateInstaller       새 APK 내려받기·확인, 설치(Android 12+ 무확인 설치 / 시스템 설치 화면)
  UpdateFileProvider    내려받은 APK를 설치 화면에 넘기는 content:// 제공자
  UpdateReceiver        설치 결과, "앱이 업데이트됨"(MY_PACKAGE_REPLACED)
  UpdateJobService      앱을 쓰지 않을 때 무확인 설치를 실행하는 JobScheduler 작업
  androidx.media3.decoder.ffmpeg   Media3 1.11.1의 FFmpeg 오디오 확장(그대로 복사, 널 주석만 뺌) + src/main/cpp의 JNI
                        FFmpeg 정적 라이브러리는 scripts/build-ffmpeg-android.sh(FFmpeg 6.0.1, LGPL, 오디오 디코더
                        ac3·eac3·dca·truehd·mlp·alac만)로 만들어 ffmpeg-android/에 둠 — CI가 NDK r27c로 빌드·캐시.
                        없으면 이 디코더 없이 빌드됨(build-local.sh도 마찬가지)
  MediaRepo             MediaStore에서 동영상 읽기·폴더 묶기·정렬, 새로 고침 때 폴더를 직접 살펴 MediaStore 맞추기
  ThumbLoader, HistoryDb, Prefs, SettingsActivity
```

## 알려진 제한
- 동영상은 기기 코덱(HW/SW)으로 재생합니다. 오디오는 기기 코덱이 우선이고, 기기에 없는 E-AC3·AC3·DTS·TrueHD·ALAC는
  앱에 넣은 FFmpeg 디코더(1.4.1~, arm64-v8a·armeabi-v7a)가 맡습니다. 그 밖에 기기도 FFmpeg도 못 푸는 오디오는 소리 없이
  재생되고 안내가 나옵니다.
- 내장 자막에는 싱크 조절이 적용되지 않고, 외부 자막에만 적용됩니다.
- Play 스토어 배포가 아니므로 자동 업데이트에는 "출처를 알 수 없는 앱 설치" 허용이 한 번 필요합니다.
  지금 설치된 앱과 서명이 다른 APK(예: 직접 디버그 키로 빌드한 것)는 그 위에 설치할 수 없어, 지우고 다시 설치해야 합니다.
