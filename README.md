# 쇼츠 타이머 (Shorts Timer)

유튜브 **쇼츠**와 인스타그램 **릴스**를 보는 시간을 재다가, 정해 둔 시간(기본 3분)이 지나면
그 화면을 자동으로 닫아 주는 안드로이드 앱입니다.

## 무엇을 하나요

- 유튜브 쇼츠·인스타그램 릴스 화면이 나타나면 자동으로 타이머가 시작됩니다.
- 잠깐 화면 정보가 끊기는 것은 유예 시간(3초)을 두어 타이머가 초기화되지 않습니다.
- 피드·홈·일반 영상 등 다른 화면으로 넘어가면 타이머가 초기화됩니다.
- 제한 시간에 도달하면
  - **쇼츠·릴스만 닫기(기본)**: 뒤로가기로 그 화면만 닫고, “설정한 3분이 지나 종료했어요.” 안내를 띄웁니다.
  - **홈 화면으로 나가기**: 휴대폰 홈으로 빠져나옵니다.
- 설정 화면에서 앱 전체 ON/OFF, 감지 대상(유튜브/인스타그램), 제한 시간(1·3·5·10분), 종료 방식을 고를 수 있습니다.

## 동작 원리

`AccessibilityService`로 유튜브·인스타그램 패키지의 화면 이벤트만 받아,
현재 창에 쇼츠/릴스 전용 뷰 id(`reel_watch_fragment_root`, `clips_viewer_view_pager` 등)가 있는지 확인합니다.
화면의 글자나 입력 내용을 읽거나 저장하지 않고, 어떤 정보도 외부로 보내지 않습니다.

## 설치 방법 (APK)

1. GitHub 저장소의 **Actions** 탭 → 가장 최근 **Build APK** 실행 → 아래 **Artifacts**에서 `app-debug` 압축을 내려받습니다.
2. 압축을 풀면 `app-debug.apk`가 나옵니다. 휴대폰에서 열어 설치합니다.
   (처음 설치 시 “출처를 알 수 없는 앱 설치” 허용이 필요할 수 있습니다.)
3. 앱을 실행하고 **접근성 설정 열기** → 목록에서 **쇼츠 타이머**를 켜고 **허용**을 누릅니다.
4. 유튜브 쇼츠나 인스타그램 릴스를 열면 자동으로 시간을 재기 시작합니다.

## 직접 빌드하기

Android Studio에서 이 폴더를 열고 실행하거나, JDK 17 + Android SDK(compileSdk 35) 환경에서:

```bash
gradle assembleDebug
# 결과물: app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions(`.github/workflows/build-apk.yml`)는 push할 때마다 같은 명령으로 APK를 만들어 Artifacts로 올립니다.

## 프로젝트 구조

```
app/src/main/java/com/pool0825/shortstimer/
├── MainActivity.kt                        설정 화면 (권한 상태·대상 앱·제한 시간·종료 방식)
├── ShortsTimerAccessibilityService.kt     쇼츠/릴스 감지 + 타이머 + 종료 동작
└── Prefs.kt                               SharedPreferences 키/기본값
app/src/main/res/
├── layout/activity_main.xml
├── values/strings.xml, colors.xml, themes.xml
├── xml/accessibility_service_config.xml   접근성 서비스 설정(한국어 설명 포함)
└── drawable/, mipmap-anydpi-v26/          아이콘·상태 배지
```
