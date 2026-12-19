# 모아 플레이어 — 작업 인계 문서 (Handoff)

> 갱신: 2026-12-19. 다음 세션은 이 문서 → `README.md` → `RELEASING.md` → `pc/README.md` · `android/README.md` 순서로 읽으면 됩니다.
> 원본: **GitHub `omokdie/moaplayer` (공개, main)**.

## 1. 사용자 요구사항 (반영 상태)

| # | 요구 | 상태 |
|---|---|---|
| 1 | MX Player와 똑같은 방식으로 쓰는 Android 앱 | ✅ Java + Media3 ExoPlayer 1.11.1. 폴더/목록, MX 제스처, HW/SW 디코더, SMI 등 자막, 백그라운드·PiP |
| 2 | 같은 방식의 PC 프로그램 | ✅ Electron 45 + FFmpeg. HW(Chromium)/SW(FFmpeg 변환 스트림) 디코더, 같은 제스처와 단축키 |
| 3 | Windows 버전을 "윈도우 앱 형태"로 | ✅ NSIS 설치 프로그램(시작 메뉴·바탕화면 바로가기, 앱 목록에서 제거, 설치 위치 선택), 동영상 파일 연결, 자동 업데이트, 어두운 제목 표시줄, 작업 표시줄 ⏮⏯⏭ 버튼, 미디어 키, 점프 목록 |
| 4 | JSE처럼 GitHub에 올리기 | ✅ 저장소 구성·Actions·Releases를 `omokdie/jse`와 같은 방식으로 (`version.json` 올려 main push → 자동 릴리스) |
| 5 | 영상 스킵할 때 딜레이 | ✅ 1.2.0 "빠른 탐색": 건너뛰기가 ±min(간격/2, 5초) 안의 키프레임으로 바로 이동. PC: `media:keyframes`(ffprobe 창 읽기, 캐시) + HW 긴 GOP 감지, SW 복사 모드는 따라잡기 없이 키프레임에서 시작, 연속 입력 합치기, fMP4 `-frag_duration`·x264 zerolatency. Android: `SeekParameters(tol, tol)` + 연속 탭 기준점 고정. Linux 측정: 긴 GOP HW 0.5–0.9→0.2초, SW 복사 0.5–2.5→0.3–0.5초 |
| 6 | 폴더 이름 변경·삭제 | ✅ PC: 폴더 오른쪽 클릭/⋮ (`lib:renameFolder`, `lib:deleteFolder` — 동영상+같은 이름 자막을 휴지통으로, 빈 폴더면 폴더도, Windows 기본 폴더 보호, 기록·라이브러리 경로 갱신). Android: 1.7.0부터 폴더 길게 누르기 = 여러 개 선택(17번), 삭제는 폴더 안의 모든 파일까지(모든 파일 접근 권한 필요, 없으면 동영상만 MediaStore 삭제 요청; 이름 변경은 권한 필요) |
| 7 | GitHub 작업은 사이트를 열어 직접 | ✅ 내장 브라우저로 진행. 단, 비밀번호·서명 키 값 입력은 Claude가 할 수 없어 사용자가 붙여 넣음 |
| 8 | 기능 문제 없이 최적화, 용량 줄이기 | ✅ 1.3.0: FFmpeg를 직접 빌드(`pc/scripts/build-ffmpeg.sh`: 내장 디코더·디먹서 전부 + dav1d + x264, 필요한 인코더·먹서·필터만, 네트워크·장치 없음, 185MB→25MB), 언어 파일 ko·en-US만, `dxcompiler.dll` 제외, 최대 압축 → 설치 파일 179→115MB, 설치 후 545→312MB. (`nsis.differentialPackage: false`로 105MB까지 줄일 수 있지만 차분 업데이트가 없어져 되돌림. electron-builder가 7z 필터를 끄고 압축해서(-mf=off) 더 줄이기 어려움) 썸네일·자막 캐시 자동 정리(오래된 것·용량 초과분), probe 캐시 6000개 상한, 플레이어를 닫으면 자막 루프 정지. 모든 UI 테스트를 작은 FFmpeg로 통과 |
| 9 | 고화질 영상도 원본 화질 그대로 | ✅ 1.3.0: SW 변환에서 1080p 강제 축소 제거(설정으로 선택), CRF 20→17, 4K는 superfast, 고품질 sws_flags. HEVC Main10 지원 여부 따로 확인. Android: 스트림 해상도 제한(화면 크기) 해제. HW·SW 복사 모드는 원래 원본 그대로 |
| 10 | 휴대폰에서 누르면 즉시 재생, 나가면 즉시 멈춤 | ✅ 1.4.0 (Android): 누르는 순간 `PlayerEngine.prepareAhead()`가 파일을 열고(일시정지·화면 없이 디코딩 시작) 플레이어 화면은 그걸 이어받음(`takeAhead`). 라이브러리 화면에서 예비 ExoPlayer를 미리 만들고(`warmUp`, IdleHandler) 코덱 목록을 백그라운드로 채움, 로컬 파일 시작 버퍼 250ms, API 34+ `BUFFER_FLAG_DECODE_ONLY`, `FLAG_ACTIVITY_NO_ANIMATION`·닫기 애니메이션 없음·회전 JUMPCUT·아이콘 없는 검은 스플래시(values-v31). 이어보기는 트랙이 확인되면 최대 2초 앞 키프레임으로 맞춤(빠른 탐색 켜짐일 때, `maybeSnap`) — 열었다 바로 닫아도 원래 위치를 유지(`keepMs`). 종료: 뒤로·닫기·오류·끝 → `exitPlayer()`가 그 자리에서 일시정지+위치 저장+`stop()`(예전엔 onStop까지 약 1초 더 재생), 홈·최근 앱은 onPause에서 멈춤(PiP·멀티 윈도우·백그라운드 재생 제외, onStop이 안 오면 onResume에서 다시 재생). 새 화면이 넘겨받은 뒤 닫히던 이전 화면은 플레이어를 건드리지 않음(`superseded`), 저장은 지금 플레이어가 가진 파일일 때만(`isCurrentItem`) |
| 11 | 자동 업데이트 (휴대폰) | ✅ 1.4.0: `UpdateInstaller`가 APK를 백그라운드로 받아 크기·SHA-256(GitHub digest)·패키지·minSdk·versionCode(같은 값은 이름이 새로우면 허용: 베타→정식)·서명 인증서를 확인. 설치할 수 없는 버전(서명 다름·기기 미지원·번호 낮음·잘못된 파일)은 `update_blocked`로 기억해 다시 받지 않고 한 번만 설명. 무확인 설치 조건: Android 12+ · "이 출처 허용" · 새 APK의 targetSdk가 Android별 하한 이상(`targetAllowsSilent`: 12→29, 13→30, 14→31, 15→33, 16→34, 17→35, 그 이후는 대화상자) · 앱 화면이 하나도 안 보이고 플레이어가 아예 없음(홈 버튼·화면 끔으로 일시정지된 플레이어가 남아 있으면 그 영상이 닫히므로 설치하지 않음). 그러면 1분(화면 꺼짐이면 5초) 뒤 JobScheduler 작업(`UpdateJobService`, 백그라운드 프로세스가 얼어 있어도 실행됨)이 세션에 APK를 쓰고, 커밋 직전에 메인 스레드에서 다시 확인한 뒤 PackageInstaller(USER_ACTION_NOT_REQUIRED)로 설치(최대 2번, 실패·확인 필요 시 대화상자) → 다음 시작 때 "업데이트했습니다"(+알림). 그 밖에는 폴더 화면 대화상자 [지금 설치] → `ACTION_INSTALL_PACKAGE`(content:// `UpdateFileProvider`) → Android 설치 화면(처음엔 출처 허용 → 업데이트 → 열기). "나중에"는 하루 동안 다시 묻지 않음, 무확인 설치가 하루 넘게 안 되면 대화상자. 확인 주기 3시간(폴더 화면 onResume). Windows는 이미 자동(electron-updater) |
| 12 | E-AC3 코덱이 없어 소리가 안 남 (휴대폰) | ✅ 1.4.1: Media3 1.11.1 FFmpeg 확장(`app/src/main/java/androidx/media3/decoder/ffmpeg`, JNI `app/src/main/cpp`)을 앱에 넣고 `EXTENSION_RENDERER_MODE_ON`(기기 코덱 우선, 없을 때만 FFmpeg). FFmpeg 6.0.1을 오디오 디코더 ac3·eac3·dca·truehd·mlp·alac + swresample만 넣어 arm64-v8a·armeabi-v7a 정적 라이브러리로 빌드(`android/scripts/build-ffmpeg-android.sh`, CI가 NDK r27c로 빌드·스크립트 해시로 캐시). libffmpegJNI.so 약 1.1MB/1.0MB, 압축 저장(useLegacyPackaging)으로 APK +1MB(3.2→4.2MB). arm64는 16KB 페이지 정렬. CI가 APK 안 .so 존재·JNI_OnLoad·TEXTREL 없음·의존 라이브러리·정렬을 검사 |

| 13 | 파일 여러 개 선택해서 삭제·이름 변경 등 (휴대폰) | ✅ 1.5.0: 동영상 길게 누르기 → 선택 모드(`BaseLibraryActivity`의 `onVideoLongPress`/`onVideoTapWhileSelecting`, 툴바 위에 겹친 `sel_header`, 아래 `sel_bar`). 툴바 메뉴를 다시 만들지 않아 폴더 화면의 검색 상자가 접히지 않음. 이동·복사: `DirPicker`(저장소·하위 폴더·새 폴더, `last_target_dir`) → `FileOps.transfer`(같은 저장소는 rename, 다른 저장소는 숨긴 임시 이름 `.이름.moa-part`에 복사+fsync → 제 이름으로 바꾼 뒤 원본 삭제, 앱이 도중에 꺼져도 반쪽 파일이 동영상으로 안 보임·10분 지난 임시 파일은 다음 복사 때 정리, 1MB 단위 진행률·취소, 이름이 겹치면 "이름 (1)", 공간 확인). 자막 짝: `FileOps.sidecarsOf`("이름.", "이름_", "이름 " 로 시작하는 자막, 더 긴 이름의 다른 동영상 것은 제외, 같은 이름의 다른 파일이 있으면(사진·nfo 등 확실히 동영상이 아닌 것 빼고, 모르는 확장자도 동영상으로 봄) 옮기지 않고 복사·지우지 않음). 기록: `HistoryDb.renameKey`로 이동(파일마다 바로)·이름 변경 후에도 이어보기·표시 유지(예전 이름 변경은 기록을 지웠음). MediaStore로 이름을 바꾼 경우(권한 없음, Android 11+)는 바뀐 실제 경로(DATA)를 읽어 그리로 옮김, Android 10 이하는 MediaStore 이름 변경을 쓰지 않음. 삭제: 권한 있으면 확인 후 파일 API(+자막), 없으면 `createDeleteRequest`(여러 URI). 이름 변경은 MX처럼 한 개 선택일 때만 |
| 14 | 첨부 이미지처럼 '새 파일'로 바꾸기 (표시) | ✅ 1.5.0: 선택 → 표시 → 마지막 재생 파일 / 새 파일 / 완료된 파일 / 없음(`HistoryDb.mark`, 스키마 그대로). 새 파일 = 기록 삭제(NEW, 자막 싱크 값이 있으면 행을 남기고 last_played=-1 → `HistoryDb.isNew`), 완료 = position=duration(진행 막대 가득, 길이 모르면 1), 없음 = position 0·last_played 0(NEW·진행·강조 없음), 마지막 재생 = last_played=now(이어보기 버튼, 이름 강조). `lastPlayed()`는 last_played>0만, `finished()`는 position>0일 때만 |
| 15 | 블루투스로 볼 때 레이턴시 (휴대폰) | ✅ 1.5.0: `AudioDelaySink`(ForwardingAudioSink)가 `getCurrentPositionUs`를 지연만큼(재생 속도 반영) 앞당겨 보고 → 영상·내장/외부 자막이 그만큼 늦게 나옴. 시작·탐색 직후엔 첫 샘플 시각 아래로 내려가지 않음(영상이 첫 화면에서 기다림). `AudioSync`가 지금 출력(블루투스 기기 이름별·유선·USB·HDMI·스피커)을 정하고 — Android 13+는 `getAudioDevicesForAttributes(USAGE_MEDIA)`(출력 선택 창으로 바꾼 것도 반영, 재생 상태 콜백으로 갱신), 그 아래는 `AudioDeviceCallback`의 연결 순서(나중에 연결된 것) — 기기별 값(`audio_sync:<키>`, -500~+1500ms, 기본 0)을 적용. 플레이어 ⋮ → 오디오 싱크, 오디오 버튼 → 싱크 조절, 설정 → 재생. 블루투스 기기를 처음 쓸 때 한 번 안내 토스트 |
| 16 | 위에서 아래로 쓸어내리면 폴더·파일 목록 새로고침, 자잘한 버그 (휴대폰) | ✅ 1.6.0: `PullRefreshLayout`(프레임워크만, SwipeRefreshLayout 방식: 목록이 맨 위일 때 아래로 끌면 가로채기 — 터치 슬롭·`AbsListView.canScrollList(-1)`, 길게 누르기(탭 대기+롱프레스 시간) 뒤에는 시작 안 함, `requestDisallowInterceptTouchEvent` 존중(빠른 스크롤 막대), 72dp에서 새로 고침, 원이 최소 0.5초 돌고 줄어들며 사라짐, 사라지는 중엔 새로 당기기 무시). `activity_list.xml`에서 목록 영역(FrameLayout)을 이것으로 바꿈. `BaseLibraryActivity.load(deep)`: 당기기·메뉴 "새로 고침"은 deep → `MediaRepo.syncWithStorage`(동영상이 있는 폴더들, 동영상 화면은 그 폴더만 `list()` → MediaStore에 없는 동영상 확장자 파일·디스크에 없는 행을 `MediaScannerConnection.scanFile`(없는 경로를 스캔하면 행이 지워짐), 숨김·3초 안에 바뀐(쓰는 중) 파일 제외, 이름 대소문자 무시, 폴더 자체가 없어졌으면 부모 폴더를 읽을 수 있을 때만 사라진 것으로(SD 카드 빠짐 보호), 최대 300개·목록 3초·스캔 대기 최대 12초, 스캔해도 동영상이 안 된 파일은 경로·크기·시각으로 기억해 다시 안 함) 후 다시 읽음. 선택 모드에서는 당기기 꺼짐. 목록 결과는 읽은 순서로만 반영(`readSeq`, 늦게 끝난 옛 결과가 새 목록을 덮지 않음), 실패해도 로딩 표시가 남지 않음. 버그: 폴더 삭제가 "이름." 자막만 지우고 파일 API만 쓰던 것 → `FileOps.deleteVideo`(SD 대체)·`FileOps.deleteSidecars`(동영상을 다 지운 뒤 자막을 찾아, 남은 동영상 중 더 가깝게 맞는 것이 없을 때만 지움 — 같은 이름 동영상을 함께 지우면 공유 자막도 지움), 여러 개 삭제도 같은 방식. `SubtitleParser.findSidecars`가 다른 더 긴 이름 동영상의 자막("Movie 2.srt")을 "Movie.mp4"에 붙이던 것. 폴더 정렬 "재생 시간"이 동영상 개수 순이던 것(`FolderItem.totalDuration`). 정렬 변경 때 MediaStore를 다시 읽던 것 → 다시 정렬만(`onSortChanged`). 이어보기 버튼으로 지워진 파일 → 안내 토스트. 스크린샷 실패 시 빈 사진 행·파일 정리, 비트맵 recycle |
| 17 | 폴더도 여러 개 선택, 폴더를 지우면 안의 모든 파일까지 (휴대폰) | ✅ 1.7.0: 폴더 목록에서 길게 누르기 → 폴더 선택 모드 (`BaseLibraryActivity.onFolderLongPress`/`onFolderTapWhileSelecting`, `selectingFolders`; 선택 키는 `FolderItem.path`, `FolderAdapter.setSelection` — 배경 강조 + 폴더 아이콘이 체크로). 예전 길게 누르기 메뉴(열기·전체 재생·이름 변경·삭제)는 없앰 → 탭/재생 버튼/이름 변경/삭제로. 위: "N / M 선택됨"·재생(폴더마다 현재 정렬로 이어 붙임)·정보(폴더 수·동영상·새 파일·크기·재생 시간)·⋮(처음부터 재생, 선택 반전; 공유 없음). 아래: 전체 선택 · 표시(폴더 안 모든 동영상에 새 파일/완료/없음 — "마지막 재생 파일"은 없음) · 이름 변경(한 개) · 삭제. 이동·복사는 폴더 선택 때 숨김. 검색 모드로 바뀌면 선택 해제, 다시 읽은 목록에서 없어진 폴더는 선택에서 빠짐. 삭제: `FileOps.planFolderDelete`(백그라운드)가 폴더를 나눔 — 통째로(`deleteTree`: 숨김 파일·하위 폴더까지, 반복문 DFS 후 깊은 폴더부터 rmdir, 심볼릭 링크는 링크만 지우고 따라가지 않음 — API 26+ `Files.isSymbolicLink`, 24·25는 실제 경로 비교; 선택한 폴더 안의 다른 선택 폴더는 빼고 셈) / 동영상만(`deleteVideosIn`: 동영상+같은 이름 자막, 남은 게 .nomedia·Thumbs.db뿐이면 폴더도): 저장소 루트·SD 루트(`/storage/XXXX`)·그 바로 아래 기본 폴더(DCIM·Download·Movies·Pictures·Music…)·Android/data·obb (`isProtected`, 경로와 실제 경로 둘 다) 와 DCIM·Pictures 안의 폴더(`isPhoto`, 카메라·스크린샷 사진 보호). 확인 창에 지워질 동영상·다른 파일·하위 폴더 개수와 크기, 동영상만 지우는 폴더 이름을 보여 줌. `deleteTree` 자체도 경로가 3단계 미만·보호 폴더·링크면 거부. 기록: 폴더가 없어지면 `HistoryDb.removePrefix`, 아니면 지운 경로만 `removeAll`(한 트랜잭션). `removePrefix`/`renamePrefix`는 키를 Java에서 비교(SQLite substr은 이모지 이름에서 어긋남 — 이름 변경 때 기록이 안 따라가던 버그도 고침). MediaStore: Android 11+는 FUSE가 알아서 반영(동영상 경로만 스캔), 10 이하는 지운 모든 경로를 스캔. 모든 파일 접근 권한이 없으면 "허용하러 가기 / 동영상만 삭제(createDeleteRequest) / 취소". 삭제 중 또 삭제하면 안내만. 시험: `tools/cloud/robolectric/test/.../FolderDeleteTest`(14개, 링크 안 따라감·보호/사진 폴더·중첩 선택·개수·기록 정리; 안전 검사를 일부러 빼면 실패하는 것 확인) |

이름: 'MX Player' 이름·로고는 쓰지 않고 "모아 플레이어 / MoaPlayer"로 만들었습니다. 패키지 `com.moa.player`, Windows appId 동일.

## 2. 구조 요약

- `pc/` — Electron 앱. `main.js`(moa:// 프로토콜: 앱 파일·로컬 미디어 Range·`moa://stream` FFmpeg 변환 fMP4, IPC, 창, 작업 표시줄 버튼),
  `updater.js`(electron-updater, 설치본에서만), `renderer/app.js`(라이브러리·플레이어·제스처·단축키·업데이트 UI·Media Session),
  `lib/ffmpeg.js`(probe·썸네일·자막 추출·키프레임·스트림 인자). SW 모드에서 영상 복사 가능하면 `-c:v copy` + 키프레임부터 8~16배속 무음
  "따라잡기"로 정확한 위치 맞춤.
- `android/` — `PlayerEngine`(ExoPlayer 싱글턴, SW = 소프트웨어 코덱 우선 선택기), `PlaybackService`(포그라운드 서비스, 알림),
  `PlayerActivity`(UI·제스처·PiP), `UpdateChecker`(GitHub `releases/latest` 확인) + `UpdateInstaller`/`UpdateFileProvider`/`UpdateReceiver`/`UpdateJobService`
  (APK 내려받기·확인·설치, 위 11번). `App`이 보이는 화면 수(`App.visible`)를 세어 무확인 설치 시점을 정함.
- 배포: `.github/workflows/release.yml` → `build-windows.yml`(ubuntu `ffmpeg` 작업이 `pc/scripts/build-ffmpeg.sh`로 mingw-w64 교차 빌드,
  스크립트 해시로 캐시 → windows-latest 작업이 아티팩트를 `pc/ffmpeg`에 받아 설치 프로그램에 넣음) + `build-android.yml`(JDK 17, AGP 8.10.1, Gradle 8.14.3 wrapper).
  이 클라우드 세션에서는 태그 push가 막혀 있을 수 있어, 워크플로가 직접 태그를 만듭니다(버전 올려 main push).
  클라우드 세션은 GitHub Release를 직접 만들거나 지울 수 없고(403), Actions Secrets도 설정할 수 없습니다 — 모두 워크플로나 사용자가 합니다.
- Android 서명: Secrets(`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, 별칭 기본 `moa`) — 2026-11-04 등록 완료, v1.2.0부터 정식 키 APK. 없으면 APK를 **릴리스에 올리지 않음**
  (디버그 키 APK는 정식 키 APK로 업데이트가 안 되므로). v1.1.0 첫 빌드 때 올라간 디버그 키 APK는 release.yml의 정리 단계가 지웁니다.

## 3. 테스트 / 검증 방법

```bash
# PC UI 테스트 (Linux, Xvfb) — pc/README.md
bash pc/tests/make-testmedia.sh /tmp/moa-testmedia
MOA_TESTMEDIA=/tmp/moa-testmedia xvfb-run -a -s "-screen 0 1366x800x24" node pc/tests/smoke.js   # formats/gestures/screens/audiotracks
# Android: 클라우드 세션에서는 Gradle 불가 → android/build-local.sh (tools/cloud/README.md), 정식 빌드는 Actions
# Android 일부 클래스 Robolectric 시험 (Maven Central·GitHub 필요, 처음 약 1분): 당겨서 새로 고침·저장소 맞추기·자막 짝·폴더 통째로 삭제
bash tools/cloud/robolectric/run.sh
# APK 서명 확인
apksigner verify --print-certs MoaPlayer-x.y.z.apk     # 정식 키 SHA-256 042d45bb68b51232…19dd787c
```
릴리스 확인: `gh run list --repo omokdie/moaplayer`, `gh release view v<버전> --repo omokdie/moaplayer`.

## 4. 남은 일 / 알려진 제한

1. Windows 실기 확인: 설치·제거, 파일 연결, 자동 업데이트(다음 버전을 낸 뒤 실제로 받아지는지), 작업 표시줄 버튼.
   클라우드에서는 Linux에서만 실행 테스트를 했습니다.
2. Android 실기 확인(에뮬레이터·실기기에서 돌려 본 적 없음 — 컴파일·API 레벨 검사·코드 리뷰까지만).
   1.4.0의 즉시 재생·즉시 종료, 그리고 자동 업데이트는 다음 버전(1.4.1 이상)을 낸 뒤 실제로 받아 설치되는지 확인 필요.
   Android 17(API 37)은 무확인 설치에 targetSdk 35 이상이 필요 → 지금(targetSdk 34)은 Android 17에서 대화상자 방식.
   targetSdk 35로 올리려면 Android 15의 edge-to-edge 강제(목록·설정 화면이 상태 표시줄 아래로 들어감)를 먼저 처리해야 함.
   이어보기 "매번 묻기"는 목록에서 열 때는 묻지 않고 바로 이어서 재생(즉시 재생 요구, 원래 그렇게 동작하던 것을 명시),
   플레이어 안에서 다음/이전 파일로 갈 때만 물음.
3. Windows 코드 서명 인증서 없음 → 처음 실행 시 SmartScreen 경고. (`CSC_LINK` Secret으로 서명 가능)
4. (해결 1.4.1) Android 오디오: 기기에 없는 E-AC3·AC3·DTS·TrueHD·ALAC는 FFmpeg 확장 디코더가 맡음. 실기기 확인 필요.
5. Android 내장 자막에는 싱크 조절이 적용되지 않음.
6. GitHub Actions의 Node 20 계열 액션 경고가 나오면 새 주 버전으로 올리기.
7. (1.5.0) 블루투스 지연은 기기마다 달라 자동으로 잴 수 없음 → 기본 0, 사용자가 한 번 맞추면 그 기기에 저장. 실기기에서
   싱크 변경이 바로 반영되는지(늘리면 영상이 잠깐 멈췄다가 맞춰짐, 줄이면 몇 프레임 건너뜀) 확인 필요.
   여러 개 선택·이동·복사·삭제·표시도 실기기 확인 필요(SD카드 쓰기는 Android 11+ "모든 파일 접근"에서만, Android 10 이하 SD카드 루트는 쓰기 불가로 표시됨).
8. (1.6.0) 당겨서 새로 고침의 저장소 확인은 이미 동영상이 있는 폴더만 봄 — MediaStore가 전혀 모르는 새 폴더는 찾지 못함
   (Android 11+는 다른 앱이 넣은 파일을 MediaStore가 바로 알기 때문에 대개 문제없음). 터치 처리는 Robolectric으로 시험했지만
   실기기에서 원 모양·움직임은 아직 못 봄.
9. (1.7.0) 폴더 통째로 삭제는 DCIM·Pictures 안의 폴더(카메라·스크린샷)와 기본 폴더에서는 일부러 동영상과 자막만 지움(사진 보호 —
   사용자가 원하면 `FileOps.planFolderDelete`의 `isPhoto` 조건을 빼면 됨). Android 9 이하 SD 카드에서는 동영상이 아닌 파일을
   지울 수 없어 "지우지 못한 파일"로 남음. 폴더 선택 화면(강조·체크 아이콘)은 실기기에서 아직 못 봄.
